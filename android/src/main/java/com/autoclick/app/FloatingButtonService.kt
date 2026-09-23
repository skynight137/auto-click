package com.autoclick.app

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Foreground service that shows a draggable floating control panel while a click session is active.
 *
 * Control panel — a slim vertical strip. Layout (top → bottom): Drag grip — three horizontal dots;
 * drag the whole panel anywhere divider
 * [ Pause/Resume, Add tap, Add freehand, Add pinch, Add Back/Home/ Notification/Recents step, Remove last, Show/hide, Switch setup, Stop, Collapse ]
 * — in whatever order OverlaySettings.getButtonOrder() specifies (see the Personalization screen's
 * "Reorder" tab); rebuilt live via relayoutButtons() whenever that order changes. "Add ___" buttons
 * all append a new step to the running gesture SEQUENCE (see
 * addTapFromOverlay()/addNavStepFromOverlay()) rather than firing anything immediately — the click
 * loop in AutoClickService is what actually performs each step, in order, during playback.
 *
 * Collapsing (∧/∨) hides everything except the drag grip, the warning badge, Pause/Resume and Stop
 * — those three stay reachable in one tap even collapsed, since they're the controls needed to
 * operate an already-configured session, not to edit its gesture sequence.
 *
 * "Switch setup" opens a small popup listing saved presets (see showPresetPopup()/selectPreset())
 * so the user can flip between tuned setups without leaving the app they're tapping in — it
 * hot-swaps the running session in place via AutoClickService.switchConfig() rather than stopping
 * and restarting the whole session (which would tear this panel down too).
 *
 * The panel's size, transparency and light/dark styling are driven by [OverlaySettings] (see
 * [applyPanelStyle]) and update live while a session is showing, so changes made on the
 * Personalization screen take effect immediately without needing to stop/restart the session.
 *
 * Pass [EXTRA_GESTURES_VISIBLE] (Boolean) in the start Intent to control initial marker visibility.
 */
class FloatingButtonService : Service() {

    companion object {
        internal const val CHANNEL_ID = "autoclick_control"
        internal const val NOTIF_ID = 1001
        const val EXTRA_GESTURES_VISIBLE = "gestures_visible"
        /**
         * Floor applied to a recorded gesture's draw time before it's used as a freehand gesture's
         * Duration — guards against a near-instant flick producing an unplayable near-zero-duration
         * gesture.
         */
        internal const val MIN_GESTURE_DURATION_MS = 150L
    }

    // ── Control panel ───────────────────────────────────────────────────────
    // Most of these are `internal` (not `private`) — not because they're part
    // of this class's public API, but because FloatingPanelBuilder.kt,
    // PresetPopup.kt, and GestureOverlayWiring.kt (extension functions on
    // this class, same module) need to read/mutate them. See those files'
    // header comments and the multi-axis code review's "large,
    // multi-responsibility files" finding (docs/superpowers/specs/
    // 2026-07-30-multi-axis-code-review.md, finding #10).
    internal var panelContainer: LinearLayout? = null
    internal lateinit var layoutParams: WindowManager.LayoutParams
    internal var gripView: View? = null
    internal var topDivider: View? = null
    /**
     * Small "⚠" indicator shown briefly (see [showFailureBadge]) whenever
     * [AutoClickService.onActionFailed] fires — a tap/nav/gesture action silently failed in the
     * field. Always present in the panel (not part of [collapsibleViews]) so it's visible even
     * while the panel is collapsed, since that's exactly when a silent failure would otherwise go
     * unnoticed.
     */
    internal var warnBadge: TextView? = null
    /**
     * Pending hide callback for [warnBadge] — cancelled/replaced on each new failure so rapid
     * repeated failures don't cut the badge's visible time short.
     */
    internal var hideWarnBadgeRunnable: Runnable? = null
    internal lateinit var pauseBtn: TextView
    internal lateinit var addBtn: TextView
    internal lateinit var freehandBtn: TextView
    internal lateinit var pinchBtn: TextView
    internal lateinit var removeBtn: TextView
    internal lateinit var eyeBtn: TextView
    internal lateinit var presetsBtn: TextView
    internal lateinit var backBtn: TextView
    internal lateinit var homeBtn: TextView
    internal lateinit var notificationsBtn: TextView
    internal lateinit var recentsBtn: TextView
    internal lateinit var openAppBtn: TextView
    internal lateinit var savePresetBtn: TextView
    internal lateinit var stopBtn: TextView
    internal lateinit var collapseBtn: TextView

    internal var areGesturesVisible = true
    internal var isCollapsed = false

    // ── Saved-setup switcher popup ──────────────────────────────────────────
    /** Root view of the open preset-picker popup, or null when it's closed. */
    internal var presetPopupRoot: View? = null
    internal lateinit var presetPopupParams: WindowManager.LayoutParams
    /**
     * Name of the preset the running session was last switched to, if any — used to mark the active
     * row.
     */
    internal var activePresetName: String? = null

    // ── App picker popup (📱 button) ─────────────────────────────────────────
    /** Root view of the open "select an app" picker, or null when it's closed. */
    internal var appPickerRoot: View? = null

    // ── Save-as-preset popup (💾 button) ─────────────────────────────────────
    /** Root view of the open "save current setup" popup, or null when it's closed. */
    internal var savePresetPopupRoot: View? = null

    /**
     * Mirrors the pause button's current logical state. Sessions start paused (see
     * AutoClickService.start()), so this defaults true. Needed so [applyPanelStyle] can reapply the
     * correct amber/green tint after a live style change (e.g. toggling Dark mode) without
     * guessing.
     */
    internal var isPausedUi = true

    // Views that are shown/hidden on collapse
    internal val collapsibleViews = mutableListOf<View>()

    /**
     * Stored as a single property (not a fresh `{ ... }` literal at each call site) so
     * [AutoClickService.removeOnDisconnectedListener] in [onDestroy] removes the exact same
     * listener instance that [onCreate] registered — the listener list is keyed by reference.
     */
    private val disconnectListener: () -> Unit = { stopSelf() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIF_ID, buildMinimalNotification())
        // The panel's window is only valid while AutoClickService is bound —
        // if it disconnects (e.g. the user turns Accessibility off from
        // Settings while a session is active), stop instead of being left
        // behind as a dead, uncontrollable overlay.
        AutoClickService.addOnDisconnectedListener(disconnectListener)
        // Personalization screen changes — apply live if we're already showing.
        OverlaySettings.onPanelStyleChanged = { applyPanelStyle() }
        OverlaySettings.onButtonOrderChanged = { relayoutButtons() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        areGesturesVisible = intent?.getBooleanExtra(EXTRA_GESTURES_VISIBLE, true) ?: true
        if (panelContainer == null && AutoClickService.instance != null) {
            createFloatingPanel()
            applyPanelStyle()
            setupGestureOverlay()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        closePresetPopup()
        closeAppPicker()
        closeSavePresetPopup()
        // A recording overlay is a full-screen touchable window — if the
        // service is torn down (e.g. Accessibility disabled) while one is
        // showing, it must never be left behind as an unclosable window that
        // blocks all touch input. cancel() skips the onCancelled callback
        // since there's no longer a panel/gesture overlay left to react to it.
        GestureRecorder.cancel()
        removeFloatingView()
        AutoClickService.removeOnDisconnectedListener(disconnectListener)
        OverlaySettings.onPanelStyleChanged = null
        OverlaySettings.onButtonOrderChanged = null
        GestureOverlayManager.onMoved = null
        GestureOverlayManager.onRemoved = null
        GestureOverlayManager.clear()
        AutoClickService.instance?.onActionFailed = null
        warnBadge?.let { badge -> hideWarnBadgeRunnable?.let { badge.removeCallbacks(it) } }
        super.onDestroy()
    }

    // Gesture overlay wiring (setupGestureOverlay/showFailureBadge/isJobRunning/
    // warnMustPauseToEdit/addTapFromOverlay/addNavStepFromOverlay/
    // removeLastGestureFromOverlay/startGestureRecording/startPinchRecording)
    // moved to GestureOverlayWiring.kt as extension functions on this class —
    // see that file's header comment.

    // ── Floating panel ─────────────────────────────────────────────────────────
    // createFloatingPanel/relayoutButtons/buttonForKey/applyPanelStyle moved to
    // FloatingPanelBuilder.kt as extension functions on this class — see that
    // file's header comment.

    // ── Saved-setup switcher popup ───────────────────────────────────────────
    // togglePresetPopup/showPresetPopup/closePresetPopup/selectPreset moved to
    // PresetPopup.kt as extension functions on this class — see that file's
    // header comment.

    // Drag handling, UI helper builders (makeDragGrip/makeIconBtn/makeDivider/
    // panelBg/dp), removeFloatingView, and the minimal foreground notification
    // builders moved to FloatingPanelUiHelpers.kt as extension functions on
    // this class — see that file's header comment.
}
