package com.autoclick.app

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

// ── Floating panel UI helpers ──────────────────────────────────────────────
// Small, low-state-coupling view builders and the minimal foreground
// notification shown while a click session is active. The lowest-risk slice
// of FloatingButtonService to extract: none of these read the panel's
// button/popup fields, only `resources`/`getSystemService` (inherited
// Context/Service members) and their own parameters.
//
// Extracted out of FloatingButtonService.kt as extension functions — see the
// multi-axis code review's "large, multi-responsibility files" finding
// (docs/superpowers/specs/2026-07-30-multi-axis-code-review.md, finding
// #10). Behavior is unchanged, only the file/call convention (extension fn
// instead of member fn) differs.

// ── Drag ────────────────────────────────────────────────────────────────

/** Builds a per-view drag handler with its own private touch/position state. */
@SuppressLint("ClickableViewAccessibility")
internal fun FloatingButtonService.makeDragHandler(
    view: View,
    params: WindowManager.LayoutParams,
): View.OnTouchListener {
    var initX = 0
    var initY = 0
    var touchX = 0f
    var touchY = 0f
    return View.OnTouchListener { _, event ->
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                initX = params.x
                initY = params.y
                touchX = event.rawX
                touchY = event.rawY
                true
            }
            MotionEvent.ACTION_MOVE -> {
                params.x = (initX + (event.rawX - touchX)).toInt()
                params.y = (initY + (event.rawY - touchY)).toInt()
                AutoClickService.instance?.updateOverlayView(view, params)
                true
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> true
            else -> false
        }
    }
}

internal fun FloatingButtonService.removeFloatingView() {
    panelContainer?.let { AutoClickService.instance?.removeOverlayView(it) }
    panelContainer = null
}

// ── UI helpers ─────────────────────────────────────────────────────────────

/**
 * Drag grip: three short horizontal lines, centred in the panel. Kept a fixed size regardless of
 * the panel's "Size" setting — it's a drag target, not one of the reorderable buttons — but its dot
 * colour still follows light/dark style, see [applyPanelStyle].
 */
internal fun FloatingButtonService.makeDragGrip(): LinearLayout {
    val grip =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(32))
            (layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL
        }
    repeat(3) { i ->
        grip.addView(
            View(this).apply {
                background =
                    GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(2).toFloat()
                        setColor(OverlayPalette.PANEL_GRIP_LIGHT.toInt())
                    }
                layoutParams =
                    LinearLayout.LayoutParams(dp(18), dp(2)).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        if (i > 0) topMargin = dp(3)
                    }
            },
        )
    }
    return grip
}

/**
 * A square icon button. Colour and final size are applied afterwards by [applyPanelStyle] (called
 * once both panels exist) so every button's styling logic lives in one place.
 */
internal fun FloatingButtonService.makeIconBtn(label: String): TextView {
    val size = dp(44)
    return TextView(this).apply {
        text = label
        textSize = if (label.length == 1 && label[0].code > 127) 18f else 20f
        gravity = Gravity.CENTER
        background = GradientDrawable().apply { shape = GradientDrawable.RECTANGLE }
        layoutParams =
            LinearLayout.LayoutParams(size, size).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
    }
}

/**
 * Human-readable action text for the compact icon buttons. The panel remains visually compact, but
 * long-press tooltips and accessibility services can now distinguish setup actions from playback
 * controls.
 */
internal fun panelButtonDescription(
    button: OverlaySettings.PanelButton,
    isPaused: Boolean,
): String =
    when (button) {
        OverlaySettings.PanelButton.PAUSE ->
            if (isPaused) "Start automatic clicking" else "Pause automatic clicking"
        OverlaySettings.PanelButton.ADD -> "Add tap step (does not run yet)"
        OverlaySettings.PanelButton.FREEHAND -> "Record freehand step"
        OverlaySettings.PanelButton.PINCH -> "Record pinch step"
        OverlaySettings.PanelButton.REMOVE -> "Remove last step"
        OverlaySettings.PanelButton.EYE -> "Show or hide gesture markers"
        OverlaySettings.PanelButton.PRESETS -> "Switch setup"
        OverlaySettings.PanelButton.BACK -> "Add Back step"
        OverlaySettings.PanelButton.HOME -> "Add Home step"
        OverlaySettings.PanelButton.NOTIFICATIONS -> "Add Notifications step"
        OverlaySettings.PanelButton.RECENTS -> "Add Recents step"
        OverlaySettings.PanelButton.OPEN_APP -> "Add Open App step"
        OverlaySettings.PanelButton.SAVE_PRESET -> "Save current setup as preset"
        OverlaySettings.PanelButton.STOP -> "Stop automatic clicking"
        OverlaySettings.PanelButton.COLLAPSE -> "Collapse or expand controls"
    }

internal fun TextView.applyPanelButtonDescription(
    button: OverlaySettings.PanelButton,
    isPaused: Boolean,
) {
    val description = panelButtonDescription(button, isPaused)
    contentDescription = description
    tooltipText = description
}

internal fun FloatingButtonService.makeDivider(
    color: Int = OverlayPalette.PANEL_DIVIDER_LIGHT.toInt(),
): View =
    View(this).apply {
        background = GradientDrawable().apply { setColor(color) }
        layoutParams =
            LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(1),
                )
                .apply {
                    leftMargin = dp(8)
                    rightMargin = dp(8)
                }
    }

/** Panel/monitor background: rounded rect with a subtle border, coloured per the active style. */
internal fun FloatingButtonService.panelBg(bgColor: Int, borderColor: Int): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(12).toFloat()
        setColor(bgColor)
        setStroke(dp(1), borderColor)
    }

internal fun FloatingButtonService.dp(value: Int): Int =
    TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics,
        )
        .toInt()

// ── Minimal foreground notification ────────────────────────────────────────

internal fun FloatingButtonService.createNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val ch =
            NotificationChannel(
                    FloatingButtonService.CHANNEL_ID,
                    "Auto Click Controls",
                    NotificationManager.IMPORTANCE_MIN,
                )
                .apply {
                    description = "Shown while Auto Click is running"
                    setShowBadge(false)
                }
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(ch)
    }
}

internal fun FloatingButtonService.buildMinimalNotification(): Notification =
    Notification.Builder(
            this,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) FloatingButtonService.CHANNEL_ID
            else "",
        )
        .apply {
            setContentTitle("Auto Click running")
            setContentText("Use the floating panel to stop or adjust gestures")
            setSmallIcon(android.R.drawable.ic_media_play)
            setOngoing(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            }
        }
        .build()
