package com.autoclick.app

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The modal "Tap/Freehand Settings #N" dialog opened by tapping a gesture marker: editable name,
 * per-gesture Touch & hold / Gesture delay overrides, a repetitions count, and Delete — see
 * [GestureOverlayManager.showGestureDialog] (the thin wrapper that still owns marker state and
 * calls into [show] here).
 *
 * Split out of GestureOverlayManager.kt purely to keep that file's marker lifecycle/touch-handling
 * logic from being interleaved with ~200 lines of dialog-building UI code — no behavior change.
 * This object owns only the dialog's own window (`dialogRoot`/`dialogParams`); it never touches
 * marker state directly, instead calling back into [GestureOverlayManager] via the [onDelete]
 * callback passed to [show].
 */
internal object GestureSettingsDialog {

    private var dialogRoot: View? = null
    private var dialogParams: WindowManager.LayoutParams? = null

    /**
     * Opens (replacing any already-open one) the settings dialog for gesture [id]. [index] is the
     * gesture's 1-based position among all markers (used only for the default "$kindLabel #N" title
     * when unnamed). [onDelete] is invoked when DELETE is tapped — the caller is responsible for
     * actually removing the marker/gesture and closing this dialog afterwards.
     *
     * Rendered as its own TYPE_ACCESSIBILITY_OVERLAY window — same permission-exempt type as the
     * markers — so it can appear on top of whatever app the user is in without "Display over other
     * apps". Unlike the markers and the preset popup it is deliberately NOT FLAG_NOT_FOCUSABLE,
     * since it needs to accept keyboard input into its EditTexts; it only ever opens while markers
     * are touchable (session paused), so briefly taking input focus does not swallow live taps.
     */
    fun show(
        context: Context,
        id: String,
        index: Int,
        gesture: ClickGesture,
        onDelete: () -> Unit,
    ) {
        close()
        val isFreehand = gesture.type == "freehand"
        val isPinch = gesture.type == "pinch"
        val isMultiPoint = isFreehand || isPinch
        val isNav = gesture.type in AutoClickService.NAV_ACTION_TYPES
        val isRecents = gesture.type == "recents"
        val isOpenApp = gesture.type == "open_app"
        val kindLabel =
            when (gesture.type) {
                "pinch" -> "Pinch"
                "freehand" -> "Freehand"
                "back" -> "Back"
                "home" -> "Home"
                "notifications" -> "Notification"
                "recents" -> "Recents"
                "open_app" -> "Open App"
                else -> "Tap"
            }
        // Resolved fresh from PackageManager (not read back from gesture.name,
        // which the user is free to rename) so this stays accurate even if
        // the target app's display name changed, or shows the raw package id
        // if the app was uninstalled since this step was configured.
        val resolvedAppLabel =
            if (isOpenApp) {
                try {
                    context.packageManager
                        .getApplicationInfo(gesture.packageName, 0)
                        .loadLabel(context.packageManager)
                        .toString()
                } catch (_: Exception) {
                    gesture.packageName.ifBlank { "(no app selected)" }
                }
            } else null

        val dark = OverlaySettings.getMarkerDarkMode(context)
        val bg = (if (dark) OverlayPalette.PANEL_BG_DARK else OverlayPalette.PANEL_BG_LIGHT).toInt()
        val border =
            (if (dark) OverlayPalette.PANEL_BORDER_DARK else OverlayPalette.PANEL_BORDER_LIGHT)
                .toInt()
        val textColor =
            (if (dark) OverlayPalette.PANEL_ICON_DARK else OverlayPalette.PANEL_ICON_LIGHT).toInt()
        val mutedColor =
            (if (dark) OverlayPalette.PANEL_MUTED_DARK else OverlayPalette.PANEL_MUTED_LIGHT)
                .toInt()
        val inputBg =
            (if (dark) OverlayPalette.DIALOG_INPUT_BG_DARK
                else OverlayPalette.DIALOG_INPUT_BG_LIGHT)
                .toInt()
        val accent =
            (if (dark) OverlayPalette.DIALOG_ACCENT_DARK else OverlayPalette.DIALOG_ACCENT_LIGHT)
                .toInt()
        val danger =
            (if (dark) OverlayPalette.PANEL_STOP_TEXT_DARK
                else OverlayPalette.PANEL_STOP_TEXT_LIGHT)
                .toInt()
        // Reuse the panel's existing Pause amber tone as this dialog's "caution" color.
        val warnColor =
            (if (dark) OverlayPalette.PANEL_PAUSE_TEXT_DARK
                else OverlayPalette.PANEL_PAUSE_TEXT_LIGHT)
                .toInt()
        val fieldWidth = dp(context, 220)

        fun fieldLabel(text: String) =
            TextView(context).apply {
                this.text = text
                setTextColor(mutedColor)
                textSize = 12f
                setPadding(0, dp(context, 10), 0, dp(context, 4))
            }

        fun fieldInput(hint: String, value: String, numeric: Boolean): EditText =
            EditText(context).apply {
                this.hint = hint
                setText(value)
                setTextColor(textColor)
                setHintTextColor(mutedColor)
                setSingleLine(true)
                if (numeric) inputType = InputType.TYPE_CLASS_NUMBER
                background =
                    GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(context, 8).toFloat()
                        setColor(inputBg)
                    }
                setPadding(dp(context, 10), dp(context, 8), dp(context, 10), dp(context, 8))
            }

        val title =
            TextView(context).apply {
                text =
                    when {
                        gesture.name.isNotBlank() -> gesture.name
                        else -> "$kindLabel #$index"
                    }
                setTextColor(textColor)
                textSize = 16f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }

        val nameInput = fieldInput("$kindLabel name", gesture.name, numeric = false)
        val holdInput =
            fieldInput(
                "Default",
                if (gesture.holdDurationMs >= 0) gesture.holdDurationMs.toString() else "",
                numeric = true,
            )
        val holdWarning =
            TextView(context).apply {
                setTextColor(warnColor)
                textSize = 11f
                setPadding(0, dp(context, 4), 0, 0)
                text = "Capped at ${AutoClickService.MAX_HOLD_DURATION_MS}ms while running"
                visibility = View.GONE
            }
        fun refreshHoldWarning() {
            val value = holdInput.text.toString().trim().toLongOrNull()
            holdWarning.visibility =
                if (value != null && value > AutoClickService.MAX_HOLD_DURATION_MS) View.VISIBLE
                else View.GONE
        }
        refreshHoldWarning()
        holdInput.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int,
                ) {}

                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

                override fun afterTextChanged(s: Editable?) = refreshHoldWarning()
            },
        )
        val delayInput =
            fieldInput(
                "Default",
                if (gesture.actionDelayMs >= 0) gesture.actionDelayMs.toString() else "",
                numeric = true,
            )
        val repsInput = fieldInput("1", gesture.repetitions.toString(), numeric = true)

        fun dialogButton(label: String, color: Int, onClick: () -> Unit) =
            TextView(context).apply {
                text = label
                setTextColor(color)
                textSize = 14f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
                setOnClickListener { onClick() }
            }

        val deleteBtn = dialogButton("DELETE", danger) { onDelete() }
        val cancelBtn = dialogButton("CANCEL", mutedColor) { close() }
        val doneBtn =
            dialogButton("DONE", accent) {
                val name = nameInput.text.toString().trim()
                val hold = holdInput.text.toString().trim().toLongOrNull()?.coerceAtLeast(0L) ?: -1L
                val delay =
                    delayInput.text.toString().trim().toLongOrNull()?.coerceAtLeast(0L) ?: -1L
                // "recents" always runs at exactly 1 repetition — see openRecents();
                // the field is hidden below so there's nothing for the user to read here.
                val reps =
                    if (isRecents) 1
                    else repsInput.text.toString().trim().toIntOrNull()?.coerceAtLeast(1) ?: 1
                AutoClickService.instance?.updateGestureConfig(id, name, hold, delay, reps)
                close()
            }

        val buttonRow =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(deleteBtn)
                addView(
                    View(context),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
                addView(cancelBtn)
                addView(doneBtn)
            }

        val root =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background =
                    GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(context, 14).toFloat()
                        setColor(bg)
                        setStroke(dp(context, 1), border)
                    }
                setPadding(dp(context, 18), dp(context, 16), dp(context, 18), dp(context, 12))
                addView(title)
                if (resolvedAppLabel != null) {
                    addView(
                        TextView(context).apply {
                            text = "Opens: $resolvedAppLabel"
                            setTextColor(mutedColor)
                            textSize = 12f
                            setPadding(0, dp(context, 2), 0, 0)
                        },
                    )
                }
                addView(fieldLabel("$kindLabel name"))
                addView(
                    nameInput,
                    LinearLayout.LayoutParams(fieldWidth, LinearLayout.LayoutParams.WRAP_CONTENT),
                )
                addView(
                    fieldLabel(
                        when {
                            isMultiPoint -> "Duration (ms)"
                            isNav -> "Wait after action (ms)"
                            else -> "Touch & hold delay (ms)"
                        },
                    ),
                )
                addView(
                    holdInput,
                    LinearLayout.LayoutParams(fieldWidth, LinearLayout.LayoutParams.WRAP_CONTENT),
                )
                addView(
                    holdWarning,
                    LinearLayout.LayoutParams(fieldWidth, LinearLayout.LayoutParams.WRAP_CONTENT),
                )
                addView(fieldLabel("Gesture delay (ms)"))
                addView(
                    delayInput,
                    LinearLayout.LayoutParams(fieldWidth, LinearLayout.LayoutParams.WRAP_CONTENT),
                )
                // "recents" always runs once per visit (repeating it toggles into the
                // last app instead of reopening the overview — see openRecents()), so
                // the repetitions field is meaningless for it and hidden entirely.
                if (!isRecents) {
                    addView(fieldLabel("Number of repetitions"))
                    addView(
                        repsInput,
                        LinearLayout.LayoutParams(
                            fieldWidth,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        ),
                    )
                }
                addView(
                    buttonRow,
                    LinearLayout.LayoutParams(fieldWidth, LinearLayout.LayoutParams.WRAP_CONTENT)
                        .apply {
                            topMargin = dp(context, 12)
                        },
                )
            }

        val params =
            WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_DIM_BEHIND,
                    PixelFormat.TRANSLUCENT,
                )
                .apply {
                    gravity = Gravity.CENTER
                    dimAmount = 0.45f
                    // Focusable (non-FLAG_NOT_FOCUSABLE) overlay windows added directly
                    // via WindowManager — rather than parented to an Activity — default
                    // their input-method adjust mode to resize-for-keyboard even before
                    // the keyboard shows. On several OEM skins (observed on MIUI) that
                    // makes a WRAP_CONTENT window stretch to fill the remaining screen
                    // height instead of wrapping its content. ADJUST_PAN keeps the
                    // window sized to its content and simply pans it above the
                    // keyboard when an EditText is focused.
                    softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
                }

        if (AutoClickService.instance?.addOverlayView(root, params) != true) {
            Log.w("GestureSettingsDialog", "addOverlayView failed — settings dialog not shown")
            return
        }
        dialogRoot = root
        dialogParams = params

        // Workaround for a real OEM quirk (confirmed on MIUI): a *focusable*
        // TYPE_ACCESSIBILITY_OVERLAY window added with height=WRAP_CONTENT can
        // get laid out at the full available screen height instead of wrapping
        // its content — width wraps correctly, only height is affected. Rather
        // than guess at the exact platform cause, re-measure the actual
        // attached view once its real (already-correct) width is known, using
        // an UNSPECIFIED height spec to get its true desired height, then pin
        // the window to that exact pixel height. This is the standard,
        // OEM-proof fix used by floating-overlay libraries for this class of
        // bug.
        root.viewTreeObserver.addOnGlobalLayoutListener(
            object : ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    root.viewTreeObserver.removeOnGlobalLayoutListener(this)
                    val widthSpec =
                        View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY)
                    val heightSpec =
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                    root.measure(widthSpec, heightSpec)
                    val desiredHeight = root.measuredHeight
                    if (desiredHeight > 0 && root.width > 0 && params.height != desiredHeight) {
                        params.height = desiredHeight
                        AutoClickService.instance?.updateOverlayView(root, params)
                    }
                }
            },
        )
    }

    /** Closes the gesture settings dialog if one is open. Safe to call when none is open. */
    fun close() {
        dialogRoot?.let { AutoClickService.instance?.removeOverlayView(it) }
        dialogRoot = null
        dialogParams = null
    }

    private fun dp(context: Context, value: Int): Int =
        TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value.toFloat(),
                context.resources.displayMetrics,
            )
            .toInt()
}
