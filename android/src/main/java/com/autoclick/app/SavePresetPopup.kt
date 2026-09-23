package com.autoclick.app

import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

// ── "Save as preset" popup (💾 button) ───────────────────────────────────────
// The small name-entry popup opened by the floating panel's 💾 button: captures
// the RUNNING session's live gestures + timing config into a ClickPreset named
// by the user and stores it via PresetStore — the overlay-side counterpart of
// MainActivity's "Save" button, so a sequence tuned through the panel (steps
// added with +/✎/🤏/←/📱, markers dragged) can be kept without going back to
// the main screen mid-session. Same file-per-concern split as PresetPopup.kt.
//
// The snapshot itself is [presetSnapshot] (Presets.kt) — a pure function, so
// the round-trip is unit-tested there; this file is only overlay plumbing.
//
// NOTE: `this` inside the SAVE button's click listener is the TextView, not the
// service — every call that needs a Context, the service's fields, or sibling
// extension functions below must go through `this@showSavePresetPopup`.

/** True while the save-preset popup is showing. */
internal fun FloatingButtonService.isSavePresetPopupOpen(): Boolean = savePresetPopupRoot != null

/**
 * Builds and shows the name-entry popup beside the panel. Unlike the preset switcher (which only
 * lists rows and stays FLAG_NOT_FOCUSABLE), this overlay must accept keyboard input for the name
 * field, so its layout params deliberately omit FLAG_NOT_FOCUSABLE and use SOFT_INPUT_ADJUST_PAN —
 * the same recipe as the app-picker's search field (AppPickerOverlay.kt). Tapping 💾 again while
 * it's open closes it, mirroring togglePresetPopup().
 */
@SuppressLint("ClickableViewAccessibility")
internal fun FloatingButtonService.showSavePresetPopup() {
    if (savePresetPopupRoot != null) {
        closeSavePresetPopup()
        return
    }
    if (AutoClickService.instance?.getActiveConfig() == null) {
        Toast.makeText(this, "No running session to save.", Toast.LENGTH_SHORT).show()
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
    val mutedColor =
        if (dark) OverlayPalette.PANEL_MUTED_DARK.toInt()
        else OverlayPalette.PANEL_MUTED_LIGHT.toInt()
    val accentColor =
        if (dark) OverlayPalette.PANEL_RESUME_TEXT_DARK.toInt()
        else OverlayPalette.PANEL_RESUME_TEXT_LIGHT.toInt()
    val divider =
        if (dark) OverlayPalette.PANEL_DIVIDER_DARK.toInt()
        else OverlayPalette.PANEL_DIVIDER_LIGHT.toInt()
    val popupWidth = dp(200)

    val nameInput =
        EditText(this).apply {
            hint = "Preset name"
            setTextColor(textColor)
            setHintTextColor(mutedColor)
            textSize = 14f
            isSingleLine = true
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }

    val saveBtn =
        TextView(this).apply {
            text = "SAVE"
            setTextColor(accentColor)
            textSize = 13f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnClickListener {
                val service = AutoClickService.instance
                val config = service?.getActiveConfig()
                if (service == null || config == null) {
                    closeSavePresetPopup()
                    Toast.makeText(
                            this@showSavePresetPopup,
                            "No running session to save.",
                            Toast.LENGTH_SHORT,
                        )
                        .show()
                    return@setOnClickListener
                }
                val currentGestures = service.getGestures()
                if (currentGestures.isEmpty()) {
                    Toast.makeText(
                            this@showSavePresetPopup,
                            "No gesture added yet — nothing to save.",
                            Toast.LENGTH_SHORT,
                        )
                        .show()
                    return@setOnClickListener
                }
                val trimmed = nameInput.text?.toString()?.trim().orEmpty()
                val preset =
                    try {
                        presetSnapshot(
                            trimmed,
                            config,
                            currentGestures,
                            GestureOverlayManager.isVisible(),
                        )
                    } catch (_: IllegalArgumentException) {
                        Toast.makeText(
                                this@showSavePresetPopup,
                                "Enter a preset name first.",
                                Toast.LENGTH_SHORT,
                            )
                            .show()
                        return@setOnClickListener
                    }
                try {
                    // Same overwrite-by-name semantics as MainActivity's Save button.
                    PresetStore.save(this@showSavePresetPopup, preset)
                } catch (_: IllegalArgumentException) {
                    Toast.makeText(
                            this@showSavePresetPopup,
                            "Save failed — check the preset values.",
                            Toast.LENGTH_SHORT,
                        )
                        .show()
                    return@setOnClickListener
                }
                closeSavePresetPopup()
                // The saved snapshot IS the running session, so mark it active in the
                // switcher's ✓ row — the next switch is then a real change, not a
                // re-apply of what's already live.
                activePresetName = preset.name
                Toast.makeText(
                        this@showSavePresetPopup,
                        "Saved \"${preset.name}\".",
                        Toast.LENGTH_SHORT,
                    )
                    .show()
            }
        }

    val cancelBtn =
        TextView(this).apply {
            text = "CANCEL"
            setTextColor(mutedColor)
            textSize = 13f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnClickListener { closeSavePresetPopup() }
        }

    val buttonRow =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
    buttonRow.addView(cancelBtn)
    buttonRow.addView(saveBtn)

    val root =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBg(bg, border)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            addView(
                TextView(this@showSavePresetPopup).apply {
                    text = "Save current setup"
                    setTextColor(textColor)
                    textSize = 15f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    setPadding(dp(14), dp(10), dp(14), dp(6))
                },
                LinearLayout.LayoutParams(popupWidth, LinearLayout.LayoutParams.WRAP_CONTENT),
            )
            addView(
                nameInput,
                LinearLayout.LayoutParams(popupWidth, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply {
                        marginStart = dp(4)
                        marginEnd = dp(4)
                    },
            )
            addView(makeDivider(divider))
            addView(
                buttonRow,
                LinearLayout.LayoutParams(popupWidth, LinearLayout.LayoutParams.WRAP_CONTENT),
            )
        }

    val params =
        WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            )
            .apply {
                gravity = Gravity.TOP or Gravity.START
                // Anchor beside the panel's current position, not a fixed spot —
                // the panel can be dragged anywhere before this is opened.
                x = layoutParams.x + dp(56)
                y = layoutParams.y
                alpha = OverlaySettings.getPanelAlpha(this@showSavePresetPopup)
                // This popup intentionally accepts keyboard input for its name
                // field — ADJUST_PAN keeps the compact popup visible above the IME.
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
            }

    // Gate on confirmed attach — same open/close-guard rule as AppPickerOverlay
    // (threat_model.md "Resolved gaps"): never flip the state flag before
    // addOverlayView() confirms success, so a failed attach leaves the next 💾
    // press able to retry instead of toggling a popup that was never shown.
    if (AutoClickService.instance?.addOverlayView(root, params) != true) {
        Log.w("SavePresetPopup", "addOverlayView failed — save popup not shown")
        return
    }
    savePresetPopupRoot = root
}

internal fun FloatingButtonService.closeSavePresetPopup() {
    savePresetPopupRoot?.let { AutoClickService.instance?.removeOverlayView(it) }
    savePresetPopupRoot = null
}
