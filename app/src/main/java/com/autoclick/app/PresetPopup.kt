package com.autoclick.app

import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

// ── Saved-setup switcher popup ─────────────────────────────────────────────
// The small popup (opened via the panel's "⇄" button) listing saved presets
// so the user can flip between tuned setups without leaving the app they're
// tapping in — hot-swaps the running session in place via
// AutoClickService.switchConfig() rather than stopping/restarting the whole
// session.
//
// Extracted out of FloatingButtonService.kt as extension functions — see the
// multi-axis code review's "large, multi-responsibility files" finding
// (docs/superpowers/specs/2026-07-30-multi-axis-code-review.md, finding
// #10). They still read/mutate FloatingButtonService's own fields
// (presetPopupRoot, presetPopupParams, activePresetName, plus shared panel
// fields), all exposed as `internal` for exactly this purpose — behavior is
// unchanged, only the file/call convention (extension fn instead of member
// fn) differs.

internal fun FloatingButtonService.togglePresetPopup() {
    if (presetPopupRoot != null) {
        closePresetPopup()
    } else {
        showPresetPopup()
    }
}

/**
 * Builds and shows the preset list popup beside the panel. No-op with a hint toast if there are no
 * saved presets.
 */
@SuppressLint("ClickableViewAccessibility")
internal fun FloatingButtonService.showPresetPopup() {
    val presets = PresetStore.loadAll(this)
    if (presets.isEmpty()) {
        Toast.makeText(
                this,
                "No saved setups yet — save one from the app first.",
                Toast.LENGTH_SHORT,
            )
            .show()
        return
    }

    val dark = OverlaySettings.getPanelDarkMode(this)
    val bg =
        if (dark) OverlayPalette.PANEL_BG_DARK.toInt() else OverlayPalette.PANEL_BG_LIGHT.toInt()
    val border =
        if (dark) OverlayPalette.PANEL_BORDER_DARK.toInt()
        else OverlayPalette.PANEL_BORDER_LIGHT.toInt()
    val textColor =
        if (dark) OverlayPalette.PANEL_ICON_DARK.toInt()
        else OverlayPalette.PANEL_ICON_LIGHT.toInt()
    val activeColor =
        if (dark) OverlayPalette.PANEL_RESUME_TEXT_DARK.toInt()
        else OverlayPalette.PANEL_RESUME_TEXT_LIGHT.toInt()
    val divider =
        if (dark) OverlayPalette.PANEL_DIVIDER_DARK.toInt()
        else OverlayPalette.PANEL_DIVIDER_LIGHT.toInt()
    val rowWidth = dp(180)

    val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    presets.forEachIndexed { index, preset ->
        val isActive = preset.name == activePresetName
        val row =
            TextView(this).apply {
                text = if (isActive) "✓ ${preset.name}" else preset.name
                setTextColor(if (isActive) activeColor else textColor)
                textSize = 15f
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(14), dp(12), dp(14), dp(12))
                setOnClickListener { selectPreset(preset) }
            }
        list.addView(
            row,
            LinearLayout.LayoutParams(rowWidth, LinearLayout.LayoutParams.WRAP_CONTENT),
        )
        if (index != presets.lastIndex) list.addView(makeDivider(divider))
    }

    // Cap the popup's visible height and let it scroll past ~6 rows,
    // instead of growing tall enough to run off the bottom of the screen.
    val maxVisibleRows = 6
    val approxRowHeight = dp(45)
    val scroll =
        ScrollView(this).apply {
            addView(list)
            isVerticalScrollBarEnabled = false
        }
    val root =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBg(bg, border)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            addView(
                scroll,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    if (presets.size > maxVisibleRows) approxRowHeight * maxVisibleRows
                    else LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }

    presetPopupParams =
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
                // Anchor beside the panel's current position, not a fixed spot —
                // the panel can be dragged anywhere before this is opened.
                x = layoutParams.x + dp(56)
                y = layoutParams.y
                alpha = OverlaySettings.getPanelAlpha(this@showPresetPopup)
            }

    if (AutoClickService.instance?.addOverlayView(root, presetPopupParams) != true) {
        Log.w("PresetPopup", "addOverlayView failed — preset popup not shown")
        return
    }
    presetPopupRoot = root
}

internal fun FloatingButtonService.closePresetPopup() {
    presetPopupRoot?.let { AutoClickService.instance?.removeOverlayView(it) }
    presetPopupRoot = null
}

/**
 * Hot-swaps the running session to [preset] via [AutoClickService.switchConfig] — no restart, no
 * touching the floating panel/onStop callback. Re-syncs the gesture markers to the new preset's
 * gestures and lands the pause button/markers in the paused state that a switch always begins in
 * (see switchConfig's doc).
 */
internal fun FloatingButtonService.selectPreset(preset: ClickPreset) {
    closePresetPopup()
    val svc = AutoClickService.instance
    if (svc == null) {
        Toast.makeText(this, "Service not connected.", Toast.LENGTH_SHORT).show()
        return
    }
    val config =
        try {
            preset.toClickConfig()
        } catch (_: IllegalArgumentException) {
            Toast.makeText(this, "Couldn't switch — that preset is invalid.", Toast.LENGTH_SHORT)
                .show()
            return
        }
    val currentGestures = svc.getGestures()
    val switchResult =
        switchPresetOverlayTransaction(
            currentGestures = currentGestures,
            nextGestures = config.gestures,
            syncOverlay = { gestures -> GestureOverlayManager.sync(this, gestures) },
            switchService = { svc.switchConfig(config) },
        )
    when (switchResult) {
        PresetSwitchResult.SWITCHED -> Unit
        PresetSwitchResult.MARKER_SYNC_FAILED -> {
            Toast.makeText(
                    this,
                    "Couldn't switch — gesture markers couldn't be displayed.",
                    Toast.LENGTH_SHORT,
                )
                .show()
            return
        }
        PresetSwitchResult.SERVICE_SWITCH_FAILED -> {
            Toast.makeText(this, "Couldn't switch — the session isn't running.", Toast.LENGTH_SHORT)
                .show()
            return
        }
    }
    activePresetName = preset.name
    areGesturesVisible = preset.gesturesVisible
    GestureOverlayManager.setVisible(areGesturesVisible)
    // switchConfig() always lands the session paused — mirror that in the
    // panel's pause button and marker touchability (same as onStartCommand's
    // initial-paused setup / the pause button's own paused branch).
    isPausedUi = true
    pauseBtn.text = "▶"
    GestureOverlayManager.setTouchable(true)
    applyPanelStyle()
    Toast.makeText(
            this,
            "Switched to \"${preset.name}\"",
            Toast.LENGTH_SHORT,
        )
        .show()
}
