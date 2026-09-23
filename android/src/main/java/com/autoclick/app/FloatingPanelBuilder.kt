package com.autoclick.app

import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

// ── Floating panel builder ─────────────────────────────────────────────────
// Builds FloatingButtonService's draggable control panel (createFloatingPanel),
// re-parents its buttons on a reorder (relayoutButtons/buttonForKey), and
// applies live size/transparency/dark-mode styling (applyPanelStyle).
//
// Extracted out of FloatingButtonService.kt as extension functions — see the
// multi-axis code review's "large, multi-responsibility files" finding
// (docs/superpowers/specs/2026-07-30-multi-axis-code-review.md, finding
// #10). They still read/mutate FloatingButtonService's own panel-view
// fields, all exposed as `internal` for exactly this purpose — behavior is
// unchanged, only the file/call convention (extension fn instead of member
// fn) differs.

@SuppressLint("ClickableViewAccessibility")
internal fun FloatingButtonService.createFloatingPanel() {
    // TYPE_ACCESSIBILITY_OVERLAY — added through AutoClickService below —
    // is exempt from the "Display over other apps" permission entirely.
    layoutParams =
        WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            )
            .apply {
                gravity = Gravity.TOP or Gravity.START
                x = dp(14)
                y = dp(260)
            }

    // ── Outer container ────────────────────────────────────────────────────
    val container =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            elevation = dp(8).toFloat()
        }
    panelContainer = container

    // ── Drag grip (three dots) ─────────────────────────────────────────────
    gripView =
        makeDragGrip().also { it.setOnTouchListener(makeDragHandler(container, layoutParams)) }
    topDivider = makeDivider()

    // ── Silent-failure warning badge (hidden until the first failure) ──────
    warnBadge =
        TextView(this).apply {
            text = "⚠"
            textSize = 14f
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(0, dp(2), 0, dp(2))
            layoutParams =
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
        }

    // ── Pause / Resume toggle ──────────────────────────────────────────────
    // Sessions start paused (see AutoClickService.start()), so the panel
    // opens showing ▶ (tap to resume) in amber, not the running state.
    pauseBtn =
        makeIconBtn("▶").apply {
            applyPanelButtonDescription(OverlaySettings.PanelButton.PAUSE, isPaused = true)
        }
    pauseBtn.setOnClickListener {
        val svc = AutoClickService.instance ?: return@setOnClickListener
        if (svc.isPaused()) {
            // The job must have at least one gesture prepared before it's
            // allowed to run — resuming with an empty gesture set would
            // otherwise just spin the click loop waiting for one to be
            // added while "running", which is confusing and unsafe.
            if (!svc.hasGestures()) {
                Toast.makeText(this, "Gesture empty", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            svc.resume()
            isPausedUi = false
            pauseBtn.text = "⏸"
            pauseBtn.applyPanelButtonDescription(
                OverlaySettings.PanelButton.PAUSE,
                isPaused = false,
            )
            // Resuming: markers must stop intercepting touches so live
            // auto-taps reach the app underneath again.
            GestureOverlayManager.setTouchable(false)
        } else {
            svc.pause()
            isPausedUi = true
            pauseBtn.text = "▶"
            pauseBtn.applyPanelButtonDescription(OverlaySettings.PanelButton.PAUSE, isPaused = true)
            // Paused: safe to let markers accept touch for dragging/removal.
            GestureOverlayManager.setTouchable(true)
        }
        applyPanelStyle()
    }
    // Pause/Resume stays visible even when collapsed — see stopBtn below for
    // why: collapsing is for hiding the less-used gesture-editing buttons,
    // not the two controls needed to operate a session that's already set up.

    // ── Add tap ───────────────────────────────────────────────────────────
    addBtn =
        makeIconBtn("+").apply {
            applyPanelButtonDescription(OverlaySettings.PanelButton.ADD, isPaused = true)
        }
    addBtn.setOnClickListener { addTapFromOverlay() }
    collapsibleViews.add(addBtn)

    // ── Record a freehand-drawn gesture ─────────────────────────────────────
    freehandBtn =
        makeIconBtn("✎").apply {
            applyPanelButtonDescription(OverlaySettings.PanelButton.FREEHAND, isPaused = true)
        }
    freehandBtn.setOnClickListener { startGestureRecording() }
    collapsibleViews.add(freehandBtn)

    // ── Record a pinch/zoom gesture ─────────────────────────────────────────
    pinchBtn =
        makeIconBtn("🤏").apply {
            applyPanelButtonDescription(OverlaySettings.PanelButton.PINCH, isPaused = true)
        }
    pinchBtn.setOnClickListener { startPinchRecording() }
    collapsibleViews.add(pinchBtn)

    // ── Remove last gesture ───────────────────────────────────────────────
    removeBtn =
        makeIconBtn("−").apply {
            applyPanelButtonDescription(OverlaySettings.PanelButton.REMOVE, isPaused = true)
        }
    removeBtn.setOnClickListener { removeLastGestureFromOverlay() }
    collapsibleViews.add(removeBtn)

    // ── Show / hide gesture markers ────────────────────────────────────────
    // This button ONLY toggles marker dot visibility (a pure display
    // setting). It must never touch AutoClickService.pause()/resume() or
    // the running click thread — auto-tapping keeps going in the
    // background whether markers are shown or hidden. The Toast below
    // makes that explicit to the user in the moment they tap it.
    eyeBtn =
        makeIconBtn(if (areGesturesVisible) "👁" else "🚫").apply {
            applyPanelButtonDescription(OverlaySettings.PanelButton.EYE, isPaused = true)
        }
    eyeBtn.setOnClickListener {
        areGesturesVisible = !areGesturesVisible
        eyeBtn.text = if (areGesturesVisible) "👁" else "🚫"
        GestureOverlayManager.setVisible(areGesturesVisible)
        Toast.makeText(
                this,
                if (areGesturesVisible) "Gestures shown"
                else "Gestures hidden — auto tap keeps running",
                Toast.LENGTH_SHORT,
            )
            .show()
    }
    collapsibleViews.add(eyeBtn)

    // ── Switch saved setup ──────────────────────────────────────────────────
    // Opens a small popup listing saved presets so the user can flip
    // between tuned setups (e.g. one per game) without leaving the app
    // they're currently tapping in. Selecting one hot-swaps the running
    // session's gestures/timing via AutoClickService.switchConfig() — see
    // selectPreset() in PresetPopup.kt.
    presetsBtn =
        makeIconBtn("⇄").apply {
            applyPanelButtonDescription(OverlaySettings.PanelButton.PRESETS, isPaused = true)
        }
    presetsBtn.setOnClickListener { togglePresetPopup() }
    collapsibleViews.add(presetsBtn)

    // ── Add navigation step: Back / Home / Notification shade / Recents ────
    // Like the "+" (tap) button, these insert a new step into the gesture
    // sequence rather than firing the action immediately — see
    // addNavStepFromOverlay(). The action itself only runs when the click
    // loop reaches that step during playback (via performGlobalAction()).
    backBtn =
        makeIconBtn("←").apply {
            applyPanelButtonDescription(OverlaySettings.PanelButton.BACK, isPaused = true)
        }
    backBtn.setOnClickListener { addNavStepFromOverlay("back") }
    collapsibleViews.add(backBtn)

    homeBtn =
        makeIconBtn("⌂").apply {
            applyPanelButtonDescription(OverlaySettings.PanelButton.HOME, isPaused = true)
        }
    homeBtn.setOnClickListener { addNavStepFromOverlay("home") }
    collapsibleViews.add(homeBtn)

    notificationsBtn =
        makeIconBtn("🔔").apply {
            applyPanelButtonDescription(OverlaySettings.PanelButton.NOTIFICATIONS, isPaused = true)
        }
    notificationsBtn.setOnClickListener { addNavStepFromOverlay("notifications") }
    collapsibleViews.add(notificationsBtn)

    // Opens the system Recents / task-switcher screen (GLOBAL_ACTION_RECENTS)
    // as a sequence step, so a session can hop to another already-open app.
    recentsBtn =
        makeIconBtn("☰").apply {
            applyPanelButtonDescription(OverlaySettings.PanelButton.RECENTS, isPaused = true)
        }
    recentsBtn.setOnClickListener { addNavStepFromOverlay("recents") }
    collapsibleViews.add(recentsBtn)

    // ── Add "Open App" step ──────────────────────────────────────────────────
    // Opens a picker overlay listing every launchable app on the device (see
    // AppPickerOverlay.showAppPicker()); tapping one inserts an "open_app"
    // step targeting that app's package into the sequence — the building
    // block for a cycle like "Tap, Tap, Select App (Chrome), Home, Select
    // App (Gallery)".
    openAppBtn =
        makeIconBtn("📱").apply {
            applyPanelButtonDescription(OverlaySettings.PanelButton.OPEN_APP, isPaused = true)
        }
    openAppBtn.setOnClickListener { showAppPicker() }
    collapsibleViews.add(openAppBtn)

    // ── Save current setup as preset ─────────────────────────────────────────
    // Captures the RUNNING session (live gestures + timing) into a named preset
    // via a small name-entry popup — the overlay counterpart of MainActivity's
    // "Save" button, so a sequence tuned through this panel can be kept without
    // leaving the app being tapped. See SavePresetPopup.kt.
    savePresetBtn =
        makeIconBtn("💾").apply {
            applyPanelButtonDescription(OverlaySettings.PanelButton.SAVE_PRESET, isPaused = true)
        }
    savePresetBtn.setOnClickListener { showSavePresetPopup() }
    collapsibleViews.add(savePresetBtn)

    // ── Stop (× closes the service) ────────────────────────────────────────
    // AutoClickService.stop() deterministically invokes the session's
    // onStop, which stops this service itself — no need to also call
    // stopSelf() here.
    stopBtn =
        makeIconBtn("✕").apply {
            applyPanelButtonDescription(OverlaySettings.PanelButton.STOP, isPaused = false)
        }
    stopBtn.setOnClickListener {
        AutoClickService.instance?.stop()
    }
    // Also stays visible when collapsed (see pauseBtn above) — Stop must
    // always be one tap away, collapsed or not.

    // ── Collapse / expand chevron ──────────────────────────────────────────
    collapseBtn =
        makeIconBtn("∧").apply {
            applyPanelButtonDescription(OverlaySettings.PanelButton.COLLAPSE, isPaused = true)
        }
    collapseBtn.setOnClickListener {
        isCollapsed = !isCollapsed
        collapseBtn.text = if (isCollapsed) "∨" else "∧"
        collapsibleViews.forEach { v ->
            v.visibility = if (isCollapsed) View.GONE else View.VISIBLE
        }
        AutoClickService.instance?.updateOverlayView(container, layoutParams)
    }

    relayoutButtons()
    // If the panel fails to attach the service is running but invisible — the
    // user has no way to pause, stop, or interact with it. Stop immediately so
    // the session doesn't run silently in the background.
    if (AutoClickService.instance?.addOverlayView(container, layoutParams) != true) {
        Log.w(
            "FloatingPanelBuilder",
            "addOverlayView failed — panel could not attach; stopping service",
        )
        stopSelf()
        return
    }
    Toast.makeText(this, "Ready — tap ▶ to start automatic clicking", Toast.LENGTH_LONG).show()
}

/**
 * Rebuilds the panel's children in the order [OverlaySettings.getButtonOrder] specifies. Views are
 * built once (see [createFloatingPanel]) and simply re-parented here — `removeAllViews()` + re-add
 * is safe and preserves each button's click listener, text and collapse-visibility state.
 */
internal fun FloatingButtonService.relayoutButtons() {
    val container = panelContainer ?: return
    container.removeAllViews()
    gripView?.let { container.addView(it) }
    topDivider?.let { container.addView(it) }
    // Always placed right after the grip/divider, outside the reorderable
    // button list — a silent-failure warning must stay visible regardless
    // of button order or collapse state.
    warnBadge?.let { container.addView(it) }
    OverlaySettings.getButtonOrder(this).forEach { key ->
        buttonForKey(key)?.let { container.addView(it) }
    }
    AutoClickService.instance?.updateOverlayView(container, layoutParams)
}

internal fun FloatingButtonService.buttonForKey(key: OverlaySettings.PanelButton): View? =
    when (key) {
        OverlaySettings.PanelButton.PAUSE -> pauseBtn
        OverlaySettings.PanelButton.ADD -> addBtn
        OverlaySettings.PanelButton.FREEHAND -> freehandBtn
        OverlaySettings.PanelButton.PINCH -> pinchBtn
        OverlaySettings.PanelButton.REMOVE -> removeBtn
        OverlaySettings.PanelButton.EYE -> eyeBtn
        OverlaySettings.PanelButton.PRESETS -> presetsBtn
        OverlaySettings.PanelButton.BACK -> backBtn
        OverlaySettings.PanelButton.HOME -> homeBtn
        OverlaySettings.PanelButton.NOTIFICATIONS -> notificationsBtn
        OverlaySettings.PanelButton.RECENTS -> recentsBtn
        OverlaySettings.PanelButton.OPEN_APP -> openAppBtn
        OverlaySettings.PanelButton.SAVE_PRESET -> savePresetBtn
        OverlaySettings.PanelButton.STOP -> stopBtn
        OverlaySettings.PanelButton.COLLAPSE -> collapseBtn
    }

/**
 * Applies the current [OverlaySettings] panel size/transparency/dark-mode to the control panel.
 * Safe to call repeatedly — e.g. live while a slider drags.
 */
internal fun FloatingButtonService.applyPanelStyle() {
    val scale = OverlaySettings.getPanelSizeScale(this)
    val alpha = OverlaySettings.getPanelAlpha(this)
    val dark = OverlaySettings.getPanelDarkMode(this)
    val size = dp((44 * scale).toInt())
    val iconTextSize = 20f * scale
    val emojiTextSize = 18f * scale

    val bg =
        if (dark) OverlayPalette.PANEL_BG_DARK.toInt() else OverlayPalette.PANEL_BG_LIGHT.toInt()
    val border =
        if (dark) OverlayPalette.PANEL_BORDER_DARK.toInt()
        else OverlayPalette.PANEL_BORDER_LIGHT.toInt()
    val icon =
        if (dark) OverlayPalette.PANEL_ICON_DARK.toInt()
        else OverlayPalette.PANEL_ICON_LIGHT.toInt()
    val muted =
        if (dark) OverlayPalette.PANEL_MUTED_DARK.toInt()
        else OverlayPalette.PANEL_MUTED_LIGHT.toInt()
    val gripC =
        if (dark) OverlayPalette.PANEL_GRIP_DARK.toInt()
        else OverlayPalette.PANEL_GRIP_LIGHT.toInt()
    val divC =
        if (dark) OverlayPalette.PANEL_DIVIDER_DARK.toInt()
        else OverlayPalette.PANEL_DIVIDER_LIGHT.toInt()
    val pauseBg =
        if (dark) OverlayPalette.PANEL_PAUSE_BG_DARK.toInt()
        else OverlayPalette.PANEL_PAUSE_BG_LIGHT.toInt()
    val pauseText =
        if (dark) OverlayPalette.PANEL_PAUSE_TEXT_DARK.toInt()
        else OverlayPalette.PANEL_PAUSE_TEXT_LIGHT.toInt()
    val resumeBg =
        if (dark) OverlayPalette.PANEL_RESUME_BG_DARK.toInt()
        else OverlayPalette.PANEL_RESUME_BG_LIGHT.toInt()
    val resumeText =
        if (dark) OverlayPalette.PANEL_RESUME_TEXT_DARK.toInt()
        else OverlayPalette.PANEL_RESUME_TEXT_LIGHT.toInt()
    val stopBg =
        if (dark) OverlayPalette.PANEL_STOP_BG_DARK.toInt()
        else OverlayPalette.PANEL_STOP_BG_LIGHT.toInt()
    val stopText =
        if (dark) OverlayPalette.PANEL_STOP_TEXT_DARK.toInt()
        else OverlayPalette.PANEL_STOP_TEXT_LIGHT.toInt()

    fun styleButton(btn: TextView, bgColor: Int, textColor: Int) {
        val txt = btn.text
        btn.textSize = if (txt.length == 1 && txt[0].code > 127) emojiTextSize else iconTextSize
        btn.setTextColor(textColor)
        (btn.background as? GradientDrawable)?.setColor(bgColor)
        btn.layoutParams =
            LinearLayout.LayoutParams(size, size).apply { gravity = Gravity.CENTER_HORIZONTAL }
    }

    warnBadge?.setTextColor(pauseText)
    warnBadge?.textSize = emojiTextSize

    styleButton(
        pauseBtn,
        if (isPausedUi) pauseBg else resumeBg,
        if (isPausedUi) pauseText else resumeText,
    )
    styleButton(addBtn, 0x00000000, icon)
    styleButton(freehandBtn, 0x00000000, icon)
    styleButton(pinchBtn, 0x00000000, icon)
    styleButton(removeBtn, 0x00000000, icon)
    styleButton(eyeBtn, 0x00000000, icon)
    styleButton(presetsBtn, 0x00000000, icon)
    styleButton(backBtn, 0x00000000, icon)
    styleButton(homeBtn, 0x00000000, icon)
    styleButton(notificationsBtn, 0x00000000, icon)
    styleButton(recentsBtn, 0x00000000, icon)
    styleButton(openAppBtn, 0x00000000, icon)
    styleButton(stopBtn, stopBg, stopText)
    styleButton(collapseBtn, 0x00000000, muted)

    (gripView as? LinearLayout)?.let { grip ->
        for (i in 0 until grip.childCount) {
            (grip.getChildAt(i).background as? GradientDrawable)?.setColor(gripC)
        }
    }
    (topDivider?.background as? GradientDrawable)?.setColor(divC)

    panelContainer?.background = panelBg(bg, border)

    layoutParams.alpha = alpha
    panelContainer?.let { AutoClickService.instance?.updateOverlayView(it, layoutParams) }
}
