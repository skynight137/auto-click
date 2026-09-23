package com.autoclick.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.GestureResultCallback
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.annotation.RequiresApi
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Accessibility Service that performs screen taps via dispatchGesture().
 *
 * Each gesture can carry its own holdDurationMs, actionDelayMs, and repetitions that override the
 * global config values. The action delay is applied before every single tap — including every
 * repetition on the same gesture — not just once per gesture.
 *
 * It also hosts every overlay window the app draws (the floating control panel + gesture markers) —
 * see the "Overlay window hosting" section below.
 */
class AutoClickService : AccessibilityService() {

    companion object {
        private const val TAG = "AutoClickService"
        /** Live reference set when the service connects; null when disconnected. */
        @Volatile var instance: AutoClickService? = null

        /**
         * Notified right before [instance] is cleared, so UI whose windows are only valid through
         * this service's window token — the floating panel (FloatingButtonService) and gesture
         * markers (GestureOverlayManager) — can tear itself down instead of being left as inert,
         * orphaned overlays.
         *
         * This is a listener list, not a single overwritable slot: each owner adds its own callback
         * with [addOnDisconnectedListener] and removes the exact same reference with
         * [removeOnDisconnectedListener] when it tears down, so a second owner can never silently
         * clobber the first one's teardown. `CopyOnWriteArrayList` keeps iteration in `onDestroy()`
         * safe even if a listener removes itself (or another listener) while being invoked.
         */
        private val onDisconnectedListeners = CopyOnWriteArrayList<() -> Unit>()

        fun addOnDisconnectedListener(listener: () -> Unit) {
            onDisconnectedListeners.add(listener)
        }

        fun removeOnDisconnectedListener(listener: () -> Unit) {
            onDisconnectedListeners.remove(listener)
        }

        /**
         * Floor applied to the delay before each tap and to each tap's hold duration. Without a
         * floor, a "0" or blank timing field (or an old preset saved before this floor existed)
         * lets the click loop fire gestures as fast as the CPU allows — draining battery and
         * risking the OS flagging the input as synthetic-flood abuse. Clamping here, at dispatch
         * time, means even directly-loaded presets are protected without silently rejecting them
         * (see threat_model.md's DoS section).
         */
        const val MIN_ACTION_DELAY_MS = 5L
        const val MIN_HOLD_DURATION_MS = 5L

        /**
         * Ceiling applied to each tap's hold/traversal duration (global and per-gesture overrides,
         * including the "freehand"/"pinch" duration field). `dispatchGesture()` can't be cancelled
         * mid-flight once fired (see threat_model.md / the click-loop race writeup), so an
         * unbounded hold duration would let Stop's worst-case latency grow without limit — the
         * physical tap/drag the OS is already animating keeps running for the full holdMs
         * regardless of what our loop does next. 15s is generous enough for a deliberate slow
         * freehand/pinch drag while still keeping Stop's worst case human-scale.
         */
        const val MAX_HOLD_DURATION_MS = 15_000L

        /**
         * [ClickGesture.type] values that are a fixed action rather than a coordinate-based gesture
         * — "back"/"home"/"notifications"/"recents" (see the "Navigation actions" section below,
         * routed to [performGlobalAction]) and "open_app" (routed to [openApp], an Intent-based
         * launch — see AutoClickAppLauncher.kt). Checked by the click loop to skip building a
         * [GestureDescription] for any of these, and reused by
         * [GestureOverlayManager]/[GestureSettingsDialog] so every fixed-action step shares the
         * same marker/dialog treatment as a nav action (distinct fill colour, glyph instead of a
         * sequence number, no position-jitter).
         */
        val NAV_ACTION_TYPES = setOf("back", "home", "notifications", "recents", "open_app")

        /**
         * Minimum gap enforced between real `GLOBAL_ACTION_RECENTS` invocations — see
         * [openRecents]. Comfortably above the OS's own double-tap/quick- switch detection window
         * so consecutive "recents" steps always read as separate deliberate taps, never as the
         * toggle-into-last-app gesture.
         */
        internal const val RECENTS_MIN_GAP_MS = 700L
    }

    private var clickThread: Thread? = null

    /**
     * Notified (on the main thread — see [notifyActionFailed]) whenever a
     * dispatch/navigation/overlay action fails. [FloatingButtonService] is the sole owner: it
     * registers a lambda here while its panel is showing (to flash a small warning badge) and
     * clears it in `onDestroy()` — a single overwritable slot, matching
     * [OverlaySettings.onPanelStyleChanged]'s pattern, since there's exactly one owner (unlike
     * [onDisconnectedListeners], which genuinely needs multiple independent owners).
     */
    var onActionFailed: ((String) -> Unit)? = null

    /**
     * Dispatch/navigation failures are detected from the background [clickThread] (and
     * overlay-window failures can happen from whichever thread calls
     * [addOverlayView]/[updateOverlayView]/[removeOverlayView]), but [onActionFailed] typically
     * drives a UI affordance — so [notifyActionFailed] always posts the listener invocation here
     * rather than calling it inline.
     */
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * Wall-clock time of the last real `GLOBAL_ACTION_RECENTS` call — see [openRecents]
     * (AutoClickNavigationActions.kt).
     */
    @Volatile internal var lastRecentsActionAtMs = 0L

    /**
     * Pause-aware elapsed time bookkeeping. `accumulatedActiveMs` holds all completed running
     * spans; `lastResumeTime` marks when the current running span began. A session starts paused
     * (see [start]), so the displayed timer holds at zero until the user first presses ▶ — exactly
     * like a stopwatch next to a pause button, rather than a raw wall clock that would jump forward
     * to include paused time once resumed.
     *
     * Both fields are stamped with [SystemClock.elapsedRealtime] rather than
     * [System.currentTimeMillis] — the wall clock can jump (manual clock change, NTP sync, timezone
     * update) at any point during a long "timed" session, which would corrupt this session's
     * elapsed-time accounting (e.g. a clock set backward makes the session look like it hasn't
     * elapsed at all, overrunning `stopAfterMs` indefinitely). `elapsedRealtime` only moves
     * forward, driven by the device uptime clock, so it's immune to wall-clock adjustments.
     */
    @Volatile private var accumulatedActiveMs = 0L
    @Volatile private var lastResumeTime = 0L
    @Volatile private var currentExecutionMode = "forever"
    @Volatile private var currentStopAfterMs = 0L

    /**
     * The timing/gestures config the click loop currently reads from. Unlike the `config` parameter
     * captured by [start]'s thread closure, this is mutable — [switchConfig] replaces it so the
     * floating panel's "switch saved setup" button can hot-swap a running session's gestures, hold
     * duration, execution mode, jitter, etc. without stopping the click thread or the floating
     * panel service.
     */
    @Volatile private var activeConfig: ClickConfig? = null

    /**
     * Set once when a session first starts (from [ClickConfig.onStop]) and invoked when the click
     * loop exits for any reason. [switchConfig] never touches this — a preset switch must never
     * tear down the floating panel, only a real stop (explicit Stop, or the active preset's own
     * count/timed completion) should.
     */
    private var sessionOnStop: (() -> Unit)? = null

    /**
     * Serializes every [start]/[stop] session transition so they can never interleave. An
     * `AtomicBoolean` guard around [stop] alone was not enough: it made a single [stop] call's own
     * teardown atomic, but [start] and [stop] still raced across *different* sessions — e.g. the
     * click loop's `finally` block ending session A concurrently with a new [start] call for
     * session B could see [start] publish session B's `activeConfig`/`liveGestures`/`sessionOnStop`
     * before session A's [stop] finished nulling them out, so [stop] would wipe out session B's
     * state, or worse, invoke session B's brand-new `onStop` instead of session A's. Holding this
     * lock for the full body of both [start] and [stop] (everything except invoking the captured
     * callback itself, which runs after the lock is released to avoid reentrancy deadlock)
     * guarantees one of them fully completes before the other's checks even run, so a session
     * boundary is always a single atomic step regardless of which thread reaches it or in what
     * order.
     */
    private val lifecycleLock = Any()

    /** True while a session's [start]-initialized state is live. Guarded by [lifecycleLock]. */
    private var sessionActive = false

    /**
     * Monitor the click loop blocks on instead of busy-polling with `Thread.sleep(...)` while
     * paused or while there are no gestures to dispatch. [pause], [resume], [addGesture], and
     * [switchConfig] all notify it so the loop wakes immediately when there's a reason to re-check
     * state, rather than the loop waking on a fixed 100–200ms timer regardless of whether anything
     * changed — the old approach kept the CPU/radio scheduler busy for the entire paused/idle
     * duration of a session, which for a long paused session (left open in the background)
     * meaningfully adds up in battery drain. A plain `java.lang.Object` is used (rather than
     * Kotlin's `Any`) because `wait()`/`notifyAll()` aren't exposed on `Any` — only on the
     * underlying `java.lang.Object` type. The suppression below silences Kotlin's "not recommended,
     * use Any" warning, which doesn't apply here since `Any` can't call `wait`/`notifyAll`.
     */
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN") private val pauseLock = java.lang.Object()

    /**
     * Set by [switchConfig] to tell the click loop to restart its gesture index and loop-round
     * counter on its next iteration — otherwise a switch to a preset with fewer gestures, or a
     * different "count" loopCount, would carry over stale progress from the previous setup.
     */
    @Volatile private var resetProgress = false

    // ── Overlay window hosting ────────────────────────────────────────────────
    // TYPE_ACCESSIBILITY_OVERLAY windows may only be added through a window
    // token owned by a currently-bound AccessibilityService. Routing every
    // addView/updateViewLayout/removeView call for the floating control panel
    // and gesture markers through this service (instead of a plain Service's own
    // WindowManager) is what lets them draw over other apps without the user
    // ever granting "Display over other apps" (SYSTEM_ALERT_WINDOW).
    internal var overlayWindowManager: WindowManager? = null
    internal val overlayViews = CopyOnWriteArrayList<View>()

    @Volatile private var running = false

    @Volatile private var paused = false

    /**
     * "Repeat per gesture" the active session was started with. Exposed so the floating overlay's
     * "+" button can stamp newly created gestures with the same repeat count instead of silently
     * hardcoding a single click.
     */
    @Volatile private var defaultRepetitions = 1

    /**
     * Live, mutable copy of the gestures being dispatched. Seeded from ClickConfig.gestures at
     * start() but can be modified while the loop is running via
     * addGesture/removeGesture/updateGesturePosition — this is what lets the floating overlay's +/-
     * buttons and marker dragging affect an already-running click loop, not just the next time it's
     * started.
     */
    private val liveGestures = CopyOnWriteArrayList<ClickGesture>()

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    override fun onServiceConnected() {
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        /* not needed */
    }

    override fun onInterrupt() {
        stop()
    }

    override fun onDestroy() {
        stop()
        // This service's window token is about to become invalid — proactively
        // drop any overlay windows still attached through it (floating panel +
        // gesture markers) instead of leaving orphaned views behind, then let
        // dependents (FloatingButtonService) tear themselves down too.
        overlayViews.toList().forEach { v ->
            try {
                overlayWindowManager?.removeView(v)
            } catch (e: Exception) {
                Log.w(TAG, "onDestroy overlay cleanup failed: ${e.javaClass.simpleName}")
            }
        }
        overlayViews.clear()
        instance = null
        onDisconnectedListeners.forEach { it.invoke() }
        super.onDestroy()
    }

    // Overlay window hosting (addOverlayView/updateOverlayView/removeOverlayView)
    // moved to AutoClickOverlayHosting.kt as extension functions on this class —
    // see that file's header comment and the field comment above
    // overlayWindowManager for why this must be the AccessibilityService
    // itself, not a plain Service/Activity context.

    // ── Data ──────────────────────────────────────────────────────────────────
    // PathPoint / ClickGesture / ClickConfig moved to ClickModels.kt (top-level,
    // shared by every consumer) — see that file's header comment.

    // ── Public API ────────────────────────────────────────────────────────────

    @RequiresApi(Build.VERSION_CODES.N)
    fun start(config: ClickConfig): Boolean =
        synchronized(lifecycleLock) {
            if (sessionActive) return@synchronized false
            sessionActive = true
            running = true
            // Sessions start paused by default — the floating panel opens in a
            // paused state so the user can review/reposition gestures before any
            // gesture is dispatched. The user resumes via the panel's ▶ button.
            paused = true
            defaultRepetitions = config.defaultRepetitions.coerceAtLeast(1)
            liveGestures.clear()
            liveGestures.addAll(config.gestures)
            activeConfig = config
            sessionOnStop = config.onStop

            // Reset the pause-aware timer bookkeeping for the new session.
            accumulatedActiveMs = 0L
            lastResumeTime = SystemClock.elapsedRealtime()
            currentExecutionMode = config.executionMode
            currentStopAfterMs = config.stopAfterMs

            clickThread =
                Thread {
                        try {
                            var roundCount = 0
                            var gestureIndex = 0

                            outer@ while (running) {
                                // Read the live config on every pass so a mid-session
                                // switchConfig() (floating panel's "switch saved setup")
                                // takes effect on the very next iteration.
                                val cfg = activeConfig ?: config
                                if (resetProgress) {
                                    gestureIndex = 0
                                    roundCount = 0
                                    resetProgress = false
                                }

                                // Timed stop — pause-aware, so a long pause doesn't
                                // silently eat into the configured run time.
                                if (
                                    isTimedDeadlineExceeded(
                                        currentActiveElapsedMs(),
                                        cfg.executionMode,
                                        cfg.stopAfterMs,
                                    )
                                )
                                    break

                                // Snapshot so add/remove/move from the floating overlay
                                // (which mutate liveGestures from the UI thread) can't race
                                // an in-flight iteration.
                                // Pause support — block without dispatching gestures until
                                // [resume] (or [switchConfig]/[addGesture]) notifies
                                // [pauseLock], instead of spin-polling on a fixed timer.
                                // No deadline re-check is needed here: while paused, no
                                // active time accrues (see [currentActiveElapsedMs]), so a
                                // "timed" session's deadline can never be reached during
                                // this wait. The condition check and the wait() itself run
                                // under the SAME synchronized block (a `while` re-check,
                                // not `if`) so a [resume] that flips `paused` and notifies
                                // between our check and our wait() can never be missed —
                                // [resume] mutates `paused` and calls `notifyAll()` while
                                // holding this same lock, so it can't interleave with the
                                // gap between checking and waiting here.
                                if (paused) {
                                    synchronized(pauseLock) {
                                        while (paused) pauseLock.wait()
                                    }
                                    continue
                                }

                                val snapshot = liveGestures.toList()
                                if (snapshot.isEmpty()) {
                                    // All gestures were removed via the overlay — block
                                    // until one is added back (see [addGesture]) rather
                                    // than polling. Same race-free while-inside-lock
                                    // pattern as the pause wait above.
                                    synchronized(pauseLock) {
                                        while (liveGestures.isEmpty()) pauseLock.wait()
                                    }
                                    continue
                                }
                                if (gestureIndex >= snapshot.size) gestureIndex = 0

                                val activeGesture = snapshot[gestureIndex]

                                // ── Repetitions for this gesture ───────────────────────────
                                // "recents" is always forced to exactly 1 real invocation per
                                // visit, regardless of its configured/stored repetitions value
                                // — see the comment on openRecents() for why repeating it is
                                // unsafe (it toggles into the last app instead of re-opening
                                // the overview).
                                val reps =
                                    clampRepetitions(activeGesture.type, activeGesture.repetitions)
                                val baseHold =
                                    if (activeGesture.holdDurationMs >= 0)
                                        activeGesture.holdDurationMs
                                    else cfg.holdDurationMs
                                val baseDelay =
                                    if (activeGesture.actionDelayMs >= 0)
                                        activeGesture.actionDelayMs
                                    else cfg.actionDelayMs

                                for (rep in 0 until reps) {
                                    if (!running) break

                                    // ── Action delay before EVERY tap — each gesture, each
                                    // repetition ──
                                    val delayJitter =
                                        if (cfg.antiDetection && cfg.jitterIntervalMs > 0) {
                                            ((Math.random() * 2 - 1) * cfg.jitterIntervalMs)
                                                .toLong()
                                        } else 0L
                                    val effectiveDelay =
                                        (baseDelay + delayJitter).coerceAtLeast(MIN_ACTION_DELAY_MS)
                                    // Routed through sleepRespectingDeadline (not a raw
                                    // Thread.sleep) so a "timed" session's stopAfterMs is
                                    // re-checked WHILE this delay is elapsing, not just
                                    // before/after it — otherwise the deadline could be
                                    // overrun by up to this delay's full length.
                                    if (!sleepRespectingDeadline(effectiveDelay, cfg)) break@outer

                                    if (!running) break

                                    // Re-check pause/deadline immediately before dispatching —
                                    // not just once at the top of the outer loop — so Pause
                                    // pressed during the delay above never lets this tap fire
                                    // anyway, and a "timed" session can't be kept alive by a
                                    // gesture with many repetitions running past its deadline.
                                    // continue@outer (re-enters the pause spin-wait / deadline
                                    // check at the top) rather than plain `continue`, since a
                                    // paused gesture's remaining repetitions should restart
                                    // fresh on resume rather than skip ahead mid-count.
                                    if (paused) continue@outer
                                    if (
                                        isTimedDeadlineExceeded(
                                            currentActiveElapsedMs(),
                                            cfg.executionMode,
                                            cfg.stopAfterMs,
                                        )
                                    )
                                        break@outer

                                    // Apply hold duration jitter — also doubles as the
                                    // swipe traversal duration for "freehand" gestures.
                                    val holdMs =
                                        if (cfg.antiDetection && cfg.jitterDurationMs > 0) {
                                            val jitter =
                                                ((Math.random() * 2 - 1) * cfg.jitterDurationMs)
                                                    .toLong()
                                            clampHoldDuration(baseHold + jitter)
                                        } else {
                                            clampHoldDuration(baseHold)
                                        }

                                    if (activeGesture.type in NAV_ACTION_TYPES) {
                                        // A "back"/"home"/"notifications"/"recents" step is a
                                        // fixed system action, not a coordinate-based gesture —
                                        // no Path/GestureDescription, no position jitter
                                        // (there's no position), and no dispatchGesture() call.
                                        // It's just one more step in the sequence, in its own
                                        // list position alongside tap/freehand/pinch gestures.
                                        when (activeGesture.type) {
                                            "back" -> navigateBack()
                                            "home" -> navigateHome()
                                            "notifications" -> openNotifications()
                                            "recents" -> openRecents()
                                            "open_app" -> openApp(activeGesture.packageName)
                                        }
                                    } else {
                                        val gesture =
                                            if (
                                                activeGesture.type == "pinch" &&
                                                    activeGesture.path.size >= 2 &&
                                                    activeGesture.path2.size >= 2
                                            ) {
                                                // Apply the SAME position jitter offset to both
                                                // fingers'
                                                // recorded paths so the whole pinch shifts together
                                                // instead of distorting the two-finger motion.
                                                val (jx, jy) =
                                                    if (
                                                        cfg.antiDetection && cfg.jitterRadiusPx > 0
                                                    ) {
                                                        randomInCircle(0f, 0f, cfg.jitterRadiusPx)
                                                    } else {
                                                        Pair(0f, 0f)
                                                    }
                                                fun toPath(samples: List<PathPoint>) =
                                                    Path().apply {
                                                        val first = samples.first()
                                                        moveTo(first.x + jx, first.y + jy)
                                                        samples.drop(1).forEach { p ->
                                                            lineTo(p.x + jx, p.y + jy)
                                                        }
                                                    }
                                                // Two concurrent strokes, both starting at time 0
                                                // and
                                                // lasting holdMs — this is what makes it a genuine
                                                // simultaneous two-finger gesture rather than two
                                                // taps.
                                                GestureDescription.Builder()
                                                    .addStroke(
                                                        GestureDescription.StrokeDescription(
                                                            toPath(activeGesture.path),
                                                            0L,
                                                            holdMs,
                                                        )
                                                    )
                                                    .addStroke(
                                                        GestureDescription.StrokeDescription(
                                                            toPath(activeGesture.path2),
                                                            0L,
                                                            holdMs,
                                                        )
                                                    )
                                                    .build()
                                            } else {
                                                val gesturePath =
                                                    if (
                                                        activeGesture.type == "freehand" &&
                                                            activeGesture.path.size >= 2
                                                    ) {
                                                        // Apply the SAME position jitter offset to
                                                        // every
                                                        // recorded sample so the whole gesture
                                                        // shifts
                                                        // together instead of distorting its drawn
                                                        // shape.
                                                        val (jx, jy) =
                                                            if (
                                                                cfg.antiDetection &&
                                                                    cfg.jitterRadiusPx > 0
                                                            ) {
                                                                randomInCircle(
                                                                    0f,
                                                                    0f,
                                                                    cfg.jitterRadiusPx,
                                                                )
                                                            } else {
                                                                Pair(0f, 0f)
                                                            }
                                                        Path().apply {
                                                            val first = activeGesture.path.first()
                                                            moveTo(first.x + jx, first.y + jy)
                                                            activeGesture.path.drop(1).forEach { p
                                                                ->
                                                                lineTo(p.x + jx, p.y + jy)
                                                            }
                                                        }
                                                    } else {
                                                        // Apply position jitter
                                                        val (tapX, tapY) =
                                                            if (
                                                                cfg.antiDetection &&
                                                                    cfg.jitterRadiusPx > 0
                                                            ) {
                                                                randomInCircle(
                                                                    activeGesture.x,
                                                                    activeGesture.y,
                                                                    cfg.jitterRadiusPx,
                                                                )
                                                            } else {
                                                                Pair(
                                                                    activeGesture.x,
                                                                    activeGesture.y,
                                                                )
                                                            }
                                                        Path().apply { moveTo(tapX, tapY) }
                                                    }
                                                val stroke =
                                                    GestureDescription.StrokeDescription(
                                                        gesturePath,
                                                        0L,
                                                        holdMs,
                                                    )
                                                GestureDescription.Builder()
                                                    .addStroke(stroke)
                                                    .build()
                                            }
                                        // GestureResultCallback runs on this service's main
                                        // thread (handler = null) — see notifyActionFailed's
                                        // doc comment for why it always re-posts there
                                        // regardless of which thread called it.
                                        val dispatchAccepted =
                                            dispatchGesture(
                                                gesture,
                                                object : GestureResultCallback() {
                                                    override fun onCancelled(
                                                        gestureDescription: GestureDescription?
                                                    ) {
                                                        notifyActionFailed(
                                                            "dispatchGesture cancelled (type=${activeGesture.type})"
                                                        )
                                                    }
                                                },
                                                null,
                                            )
                                        if (!dispatchAccepted) {
                                            // dispatchGesture() returning false means the OS
                                            // rejected it outright (e.g. not connected, or
                                            // throttled) — it never got a chance to run, so
                                            // onCancelled above will never fire for this one.
                                            notifyActionFailed(
                                                "dispatchGesture rejected (type=${activeGesture.type})"
                                            )
                                        }
                                    }

                                    // Wait before continuing to the next repetition/gesture.
                                    // For tap/freehand/pinch this is essential: dispatchGesture()
                                    // is non-blocking, so without this sleep the thread races
                                    // ahead and fires overlapping gestures (Android cancels the
                                    // previous one, causing rapid uncontrolled tapping). For a
                                    // nav action performGlobalAction() already returned by the
                                    // time we get here, but the same wait is kept so a step's
                                    // configured "wait after" (holdDurationMs) still governs
                                    // pacing between sequence steps either way.
                                    //
                                    // Routed through sleepRespectingDeadline for the same
                                    // reason as the action delay above: this hold can be up
                                    // to MAX_HOLD_DURATION_MS (15s), and a raw Thread.sleep
                                    // here let a "timed" session overrun stopAfterMs by up
                                    // to that whole duration if the deadline landed
                                    // mid-hold. The gesture has already been dispatched by
                                    // this point either way (dispatchGesture() can't be
                                    // cancelled once fired — see MAX_HOLD_DURATION_MS's
                                    // doc comment), so breaking out here only stops the
                                    // NEXT step from firing, exactly like the other
                                    // deadline checks in this loop.
                                    if (!sleepRespectingDeadline(holdMs, cfg)) break@outer
                                }

                                // Advance to next gesture
                                gestureIndex = (gestureIndex + 1) % snapshot.size
                                if (gestureIndex == 0) {
                                    roundCount++
                                    if (
                                        cfg.executionMode == "count" &&
                                            cfg.loopCount > 0 &&
                                            roundCount >= cfg.loopCount
                                    )
                                        break

                                    // Inter-cycle delay — slept in small chunks (re-checking
                                    // the timed-mode deadline between each) so a large
                                    // loopDelayMs can't make a "timed" session overrun its
                                    // stopAfterMs by the full delay; an explicit Stop still
                                    // interrupts this immediately regardless of chunking.
                                    if (cfg.loopDelayMs > 0) {
                                        if (!sleepRespectingDeadline(cfg.loopDelayMs, cfg))
                                            break@outer
                                    }
                                }
                            }
                        } catch (_: InterruptedException) {
                            // Normal stop path
                        } finally {
                            // Route every exit — natural completion (count/timed) just as
                            // much as an external interrupt — through the same guarded
                            // teardown as an explicit stop() call. See [lifecycleLock].
                            stop()
                        }
                    }
                    .also { it.isDaemon = true }

            clickThread?.start()
            return true
        }

    fun stop() {
        // The callback runs INSIDE the same lock as the state mutation, not
        // after releasing it — a version that released the lock first (then
        // invoked the callback) left a window where a new start() could
        // become active before the old callback ran, so the old session's
        // teardown (stopping the floating panel, resetting the caller's UI
        // "running" state) could fire after the new session had already
        // started and land on the new session's UI/panel instead of the one
        // it was meant for. Keeping the callback under the lock makes a
        // session boundary fully atomic: [start] cannot proceed until the
        // previous session's callback has completely finished running. This
        // is safe from deadlock because [sessionOnStop]'s implementation
        // (see [ClickConfig.onStop] / AutoClickController.start) only flips
        // a UI flag and calls Context.stopService — neither call re-enters
        // [start]/[stop] synchronously.
        synchronized(lifecycleLock) {
            if (!sessionActive) return
            sessionActive = false
            running = false
            paused = false
            // Wake the loop if it's currently blocked in the pause/empty-list
            // wait (see [pauseLock]) so it notices `running == false`
            // immediately rather than relying solely on interrupt() below —
            // harmless if it's already dispatching or not waiting at all.
            synchronized(pauseLock) { pauseLock.notifyAll() }
            clickThread?.interrupt()
            clickThread = null
            liveGestures.clear()
            activeConfig = null
            val callback = sessionOnStop
            sessionOnStop = null
            callback?.invoke()
        }
    }

    /**
     * Hot-swaps the running session's gestures/timing to [newConfig] without stopping the click
     * thread, resetting [sessionOnStop], or touching the floating panel — this is what lets the
     * floating panel's "switch saved setup" button flip between presets while auto-tapping
     * continues in another app. [newConfig]'s own `onStop` is never used; only the very first
     * session's onStop (captured in [sessionOnStop] by [start]) can ever tear the panel down.
     * Returns false if no session is running.
     *
     * Mirrors [start]'s "sessions start paused" behaviour: the switched-to setup always lands
     * paused, so the user can review/reposition its gestures before the first tap of the new preset
     * fires.
     *
     * Runs under [lifecycleLock] — the same lock [start]/[stop] use — so a switch can never
     * interleave with a concurrent stop+restart. Without this, a switch could read `running ==
     * true`, then have a stop() (session A ending) and a start() (session B beginning) both
     * complete before the switch went on to publish its state, silently overwriting session B's
     * freshly-started config/gestures with session A's replacement instead of being rejected
     * outright. Re-checking [sessionActive] AFTER acquiring the lock (not just relying on the
     * caller's earlier `running` read) is what guarantees the switch only ever applies to whichever
     * session is genuinely active at the moment it actually runs.
     */
    fun switchConfig(newConfig: ClickConfig): Boolean =
        synchronized(lifecycleLock) {
            if (!sessionActive) return@synchronized false
            activeConfig = newConfig
            defaultRepetitions = newConfig.defaultRepetitions.coerceAtLeast(1)
            liveGestures.clear()
            liveGestures.addAll(newConfig.gestures)
            accumulatedActiveMs = 0L
            lastResumeTime = SystemClock.elapsedRealtime()
            currentExecutionMode = newConfig.executionMode
            currentStopAfterMs = newConfig.stopAfterMs
            resetProgress = true
            paused = true
            // Wake a loop blocked waiting for gestures (the previous config may
            // have left it with an empty list) so it re-reads the freshly
            // swapped-in state on its next pass instead of sitting on a stale
            // wait — see [pauseLock].
            synchronized(pauseLock) { pauseLock.notifyAll() }
            true
        }

    /** Pauses gesture dispatching without stopping the loop. */
    fun pause() {
        if (!paused) {
            accumulatedActiveMs += SystemClock.elapsedRealtime() - lastResumeTime
        }
        paused = true
    }

    /**
     * Resumes gesture dispatching after a [pause]. Mutates `paused` and notifies [pauseLock] under
     * the SAME lock — required so the click loop's check-then-wait on `paused` (see [start]'s loop)
     * can never miss this wakeup (a classic lost-wakeup: without sharing the lock, this method
     * could flip `paused` and notify in the gap between the loop checking `paused == true` and it
     * actually calling `wait()`).
     */
    fun resume() {
        synchronized(pauseLock) {
            if (paused) {
                lastResumeTime = SystemClock.elapsedRealtime()
            }
            paused = false
            pauseLock.notifyAll()
        }
    }

    fun isPaused() = paused

    /** Returns whether the active session has gestures ready to dispatch. */
    fun hasGestures(): Boolean = liveGestures.isNotEmpty()

    // Navigation actions (Back / Home / Notification shade / Recents) —
    // navigateBack/navigateHome/openNotifications/openRecents — moved to
    // AutoClickNavigationActions.kt as extension functions on this class;
    // see that file's header comment.

    /**
     * The "Repeat per gesture" value this session was started with — see
     * [ClickConfig.defaultRepetitions].
     */
    fun getDefaultRepetitions(): Int = defaultRepetitions

    /**
     * The timing/gestures config the click loop is currently reading from, or null when no session
     * is active. Exposed (as a read-only snapshot value) so the floating panel's "save as preset"
     * button can capture the running session's timing settings — see [presetSnapshot].
     */
    fun getActiveConfig(): ClickConfig? = activeConfig

    // ── Live gesture editing (floating overlay +/-/drag) ──────────────────────────
    // These mutate the list the running loop reads from, so changes made from
    // the floating overlay while backgrounded take effect immediately —
    // without needing to stop and restart the click loop.

    fun addGesture(gesture: ClickGesture): Boolean =
        synchronized(lifecycleLock) {
            if (!sessionActive) return@synchronized false
            liveGestures.add(gesture)
            // Wake a loop currently blocked on an empty gesture list (see
            // [pauseLock] in [start]'s loop) so the new gesture is picked up
            // immediately instead of waiting indefinitely for an unrelated
            // wakeup.
            synchronized(pauseLock) { pauseLock.notifyAll() }
            true
        }

    /** Removes and returns the most recently added gesture, if any. */
    fun removeLastGesture(): ClickGesture? {
        val gesture = liveGestures.lastOrNull() ?: return null
        liveGestures.remove(gesture)
        return gesture
    }

    fun removeGesture(id: String): ClickGesture? {
        val gesture = liveGestures.find { it.id == id } ?: return null
        liveGestures.remove(gesture)
        return gesture
    }

    fun updateGesturePosition(id: String, x: Float, y: Float) {
        val idx = liveGestures.indexOfFirst { it.id == id }
        if (idx >= 0) {
            val old = liveGestures[idx]
            liveGestures[idx] =
                if (old.type == "freehand" && old.path.isNotEmpty()) {
                    // Dragging a gesture's start marker translates every
                    // recorded sample by the same delta, preserving its shape.
                    val dx = x - old.x
                    val dy = y - old.y
                    old.copy(x = x, y = y, path = old.path.map { PathPoint(it.x + dx, it.y + dy) })
                } else if (old.type == "pinch" && old.path.isNotEmpty() && old.path2.isNotEmpty()) {
                    // Same rigid-translate idea as "freehand", but both fingers'
                    // recorded paths must move together to keep the pinch shape intact.
                    val dx = x - old.x
                    val dy = y - old.y
                    old.copy(
                        x = x,
                        y = y,
                        path = old.path.map { PathPoint(it.x + dx, it.y + dy) },
                        path2 = old.path2.map { PathPoint(it.x + dx, it.y + dy) },
                    )
                } else {
                    old.copy(x = x, y = y)
                }
        }
    }

    /** Snapshot of the currently active gestures — used to seed the overlay markers. */
    fun getGestures(): List<ClickGesture> = liveGestures.toList()

    /** Looks up a single live gesture by id — used to prefill the gesture settings dialog. */
    fun getGesture(id: String): ClickGesture? = liveGestures.find { it.id == id }

    /**
     * Applies edits made from the gesture settings dialog (name, per-gesture hold duration / action
     * delay overrides, repetitions) to the live gesture. Takes effect immediately — including
     * mid-loop — since the click thread always re-reads [liveGestures] fresh on each pass. Returns
     * false if [id] isn't a currently live gesture.
     */
    fun updateGestureConfig(
        id: String,
        name: String,
        holdDurationMs: Long,
        actionDelayMs: Long,
        repetitions: Int,
    ): Boolean {
        val idx = liveGestures.indexOfFirst { it.id == id }
        if (idx < 0) return false
        liveGestures[idx] =
            liveGestures[idx].copy(
                name = name,
                holdDurationMs = holdDurationMs,
                actionDelayMs = actionDelayMs,
                repetitions = repetitions.coerceAtLeast(1),
            )
        return true
    }

    /**
     * Active (non-paused) milliseconds elapsed so far this session — used by the timed-mode stop
     * check.
     */
    private fun currentActiveElapsedMs(): Long =
        accumulatedActiveMs + if (!paused) (SystemClock.elapsedRealtime() - lastResumeTime) else 0L

    /**
     * Sleeps up to [totalMs], but in small chunks so a "timed" session's deadline is re-checked
     * throughout instead of only before/after the whole sleep — otherwise a single long wait (e.g.
     * the inter-cycle loopDelayMs) could let `stopAfterMs` overrun by that wait's full length. An
     * explicit Stop (thread interrupt) still wakes this immediately regardless of chunk size —
     * chunking only affects how soon the *voluntary* timed-mode deadline is noticed.
     *
     * Returns false if the sleep was cut short (deadline reached, or [running] flipped false) — the
     * caller should treat that as "stop the session" — true if the full [totalMs] elapsed normally.
     */
    private fun sleepRespectingDeadline(totalMs: Long, cfg: ClickConfig): Boolean =
        sleepRespectingDeadlineImpl(
            totalMs = totalMs,
            chunkMs = 100L,
            isRunning = { running },
            isDeadlineExceeded = {
                isTimedDeadlineExceeded(
                    currentActiveElapsedMs(),
                    cfg.executionMode,
                    cfg.stopAfterMs,
                )
            },
            sleepChunk = { Thread.sleep(it) },
        )

    // ── Helpers ───────────────────────────────────────────────────────────────

    /**
     * Logs a sanitized breadcrumb (gesture/action type only — never coordinates or preset content)
     * for a dispatch/navigation failure, and notifies [onActionFailed] on the main thread. Always
     * posts rather than invoking inline: the caller may be [clickThread] (a background thread) or,
     * for overlay-window callers, whatever thread happens to be adding/ updating/removing a view,
     * but [onActionFailed]'s only current consumer (the floating panel's warning badge) touches
     * Views and must run on the main thread regardless of which thread detected the failure.
     */
    internal fun notifyActionFailed(reason: String) {
        Log.w(TAG, reason)
        mainHandler.post { onActionFailed?.invoke(reason) }
    }

    /** Returns a uniformly distributed random point inside a circle of the given radius. */
    private fun randomInCircle(cx: Float, cy: Float, radius: Float): Pair<Float, Float> {
        val angle = Math.random() * 2 * Math.PI
        val r = radius * sqrt(Math.random())
        return Pair(
            (cx + r * cos(angle)).toFloat(),
            (cy + r * sin(angle)).toFloat(),
        )
    }
}
