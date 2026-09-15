package com.autoclick.app

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

// ── "Open App" picker overlay ───────────────────────────────────────────────
// The full-screen-anchored popup opened by the floating panel's 📱 button:
// lists every launchable app on the device (icon + label) so the user can
// pick one to insert as an "open_app" step in the gesture sequence — the
// building block for a cycle like "Tap, Tap, Select App (Chrome), Home,
// Select App (Gallery)". Selecting a row hands off to
// GestureOverlayWiring.addOpenAppStepFromOverlay(), mirroring how
// PresetPopup.kt's row taps hand off to selectPreset().
//
// Package visibility: relies on the <queries><intent action=MAIN
// category=LAUNCHER> declaration in AndroidManifest.xml (Android 11+
// package-visibility rules) — without it, queryIntentActivities() would
// silently return only a small OS-allow-listed subset of installed apps
// instead of everything the user can actually launch.
//
// Extracted as its own file (not folded into PresetPopup.kt) — it lists
// PackageManager data rather than saved presets, and building each row's
// icon+label is enough its own concern to warrant separating from the
// preset-switcher's plain-text rows, matching this codebase's one-concern-
// per-file convention (see the multi-axis code review's "large,
// multi-responsibility files" finding).

/** True while the app picker is showing. */
internal fun FloatingButtonService.isAppPickerOpen(): Boolean = appPickerRoot != null

/**
 * Builds and shows the app-picker popup beside the panel. The overlay appears immediately with a
 * "Loading apps…" placeholder; PackageManager I/O (queryIntentActivities + loadLabel + loadIcon)
 * runs on a background thread to avoid blocking the main thread for 200–500 ms+ on devices with
 * many installed apps.
 */
@SuppressLint("ClickableViewAccessibility")
internal fun FloatingButtonService.showAppPicker() {
    if (isJobRunning()) {
        warnMustPauseToEdit()
        return
    }
    if (appPickerRoot != null) {
        closeAppPicker()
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
    val divider =
        if (dark) OverlayPalette.PANEL_DIVIDER_DARK.toInt()
        else OverlayPalette.PANEL_DIVIDER_LIGHT.toInt()
    val rowWidth = dp(220)

    // Populated once on the main thread after the background load completes.
    // Kotlin wraps captured vars in a Ref object so the TextWatcher lambda
    // always sees the most recent value without any additional synchronisation
    // (both the write and all reads happen on the main thread).
    var apps: List<Triple<String, String, android.graphics.drawable.Drawable?>> = emptyList()

    val title =
        TextView(this).apply {
            text = "Select an app to open"
            setTextColor(textColor)
            textSize = 15f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(dp(14), dp(10), dp(14), dp(6))
        }

    val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val maxVisibleRows = 7
    val approxRowHeight = dp(50)
    val scroll =
        ScrollView(this).apply {
            addView(list)
            isVerticalScrollBarEnabled = false
        }

    fun showApps(matchingApps: List<Triple<String, String, android.graphics.drawable.Drawable?>>) {
        list.removeAllViews()
        if (matchingApps.isEmpty()) {
            list.addView(
                TextView(this).apply {
                    text = "No matching apps"
                    setTextColor(mutedColor)
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setPadding(dp(14), dp(18), dp(14), dp(18))
                },
                LinearLayout.LayoutParams(rowWidth, LinearLayout.LayoutParams.WRAP_CONTENT),
            )
        } else {
            matchingApps.forEachIndexed { index, (pkg, label, icon) ->
                val row =
                    LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(14), dp(10), dp(14), dp(10))
                        setOnClickListener {
                            closeAppPicker()
                            addOpenAppStepFromOverlay(pkg, label)
                        }
                    }
                icon?.let {
                    row.addView(
                        ImageView(this).apply { setImageDrawable(it) },
                        LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(12) },
                    )
                }
                row.addView(
                    TextView(this).apply {
                        text = label
                        setTextColor(textColor)
                        textSize = 15f
                        isSingleLine = true
                        ellipsize = TextUtils.TruncateAt.END
                    },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
                list.addView(
                    row,
                    LinearLayout.LayoutParams(rowWidth, LinearLayout.LayoutParams.WRAP_CONTENT),
                )
                if (index != matchingApps.lastIndex) list.addView(makeDivider(divider))
            }
        }
        scroll.layoutParams?.let {
            it.height =
                if (matchingApps.size > maxVisibleRows) {
                    approxRowHeight * maxVisibleRows
                } else {
                    LinearLayout.LayoutParams.WRAP_CONTENT
                }
            scroll.layoutParams = it
        }
        scroll.scrollTo(0, 0)
    }

    // Show a compact loading placeholder immediately — the overlay appears
    // without any I/O delay; the real list replaces it once loaded.
    list.addView(
        TextView(this).apply {
            text = "Loading apps…"
            setTextColor(mutedColor)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(18), dp(14), dp(18))
        },
        LinearLayout.LayoutParams(rowWidth, LinearLayout.LayoutParams.WRAP_CONTENT),
    )

    val searchInput =
        EditText(this).apply {
            hint = "Search apps"
            setTextColor(textColor)
            setHintTextColor(mutedColor)
            textSize = 14f
            setSingleLine(true)
            setPadding(dp(10), 0, dp(10), 0)
            addTextChangedListener(
                object : TextWatcher {
                    override fun beforeTextChanged(
                        s: CharSequence?,
                        start: Int,
                        count: Int,
                        after: Int,
                    ) {}

                    override fun onTextChanged(
                        s: CharSequence?,
                        start: Int,
                        before: Int,
                        count: Int,
                    ) {}

                    override fun afterTextChanged(s: Editable?) {
                        val query = s?.toString()?.trim()?.lowercase().orEmpty()
                        showApps(
                            if (query.isEmpty()) apps
                            else apps.filter { it.second.lowercase().contains(query) }
                        )
                    }
                }
            )
        }

    val cancelBtn =
        TextView(this).apply {
            text = "CANCEL"
            setTextColor(mutedColor)
            textSize = 13f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnClickListener { closeAppPicker() }
        }

    val root =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBg(bg, border)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            addView(title)
            addView(
                searchInput,
                LinearLayout.LayoutParams(rowWidth, dp(44)).apply {
                    marginStart = dp(4)
                    marginEnd = dp(4)
                },
            )
            addView(
                scroll,
                // apps is empty here (pre-load); WRAP_CONTENT shows just the
                // loading placeholder. showApps() resizes scroll once loaded.
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            addView(makeDivider(divider))
            addView(
                cancelBtn,
                LinearLayout.LayoutParams(rowWidth, LinearLayout.LayoutParams.WRAP_CONTENT),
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
                // This picker intentionally accepts keyboard input for its search
                // field. ADJUST_PAN preserves the compact popup size above the IME.
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
                // Anchor beside the panel's current position, not a fixed spot —
                // the panel can be dragged anywhere before this is opened.
                x = layoutParams.x + dp(56)
                y = layoutParams.y
                alpha = OverlaySettings.getPanelAlpha(this@showAppPicker)
            }

    // Gate on confirmed attach — mirrors the GestureRecorder fix (threat_model.md
    // "Resolved gaps"): an overlay-backed open/close guard MUST NOT flip its state
    // flag before addOverlayView() confirms success. If the service is null or the
    // attach throws, appPickerRoot stays null so the next 📱 press retries instead
    // of calling closeAppPicker() on a picker that was never on screen.
    if (AutoClickService.instance?.addOverlayView(root, params) != true) {
        Log.w("AppPickerOverlay", "addOverlayView failed — picker not shown")
        return
    }
    appPickerRoot = root

    // ── Background load ───────────────────────────────────────────────────
    // queryIntentActivities() + loadLabel() + loadIcon() are Binder IPC +
    // disk I/O. Snapshot pm and ownPackage here (main thread, safe) before
    // crossing the thread boundary — neither needs the Service context after
    // this point. The handler posts back to the main thread; the
    // appPickerRoot == null guard discards results if the picker was closed
    // (Cancel tap, service disconnect via onDestroy → closeAppPicker()) before
    // loading finished.
    val pm = packageManager
    val ownPackage = packageName
    val mainHandler = Handler(Looper.getMainLooper())
    Thread {
            val loaded =
                try {
                        pm.queryIntentActivities(
                            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                            0,
                        )
                    } catch (_: Exception) {
                        emptyList()
                    }
                    .mapNotNull { info ->
                        val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                        // Excludes this app itself — launching Auto Click mid-session
                        // from its own sequence has no sensible use case and would just
                        // bring the main screen to the front over the app being controlled.
                        if (pkg == ownPackage) return@mapNotNull null
                        val label =
                            try {
                                info.loadLabel(pm).toString()
                            } catch (_: Exception) {
                                pkg
                            }
                        val icon =
                            try {
                                info.loadIcon(pm)
                            } catch (_: Exception) {
                                null
                            }
                        Triple(pkg, label, icon)
                    }
                    .distinctBy { it.first }
                    .sortedBy { it.second.lowercase() }

            mainHandler.post {
                // Picker closed before we finished — discard silently.
                if (appPickerRoot == null) return@post
                if (loaded.isEmpty()) {
                    Toast.makeText(
                            this@showAppPicker,
                            "No apps found on this device.",
                            Toast.LENGTH_SHORT,
                        )
                        .show()
                    closeAppPicker()
                    return@post
                }
                apps = loaded
                // Apply any search query the user may have typed during loading.
                val query = searchInput.text?.toString()?.trim()?.lowercase().orEmpty()
                showApps(
                    if (query.isEmpty()) apps
                    else apps.filter { it.second.lowercase().contains(query) }
                )
            }
        }
        .start()
}

internal fun FloatingButtonService.closeAppPicker() {
    appPickerRoot?.let { AutoClickService.instance?.removeOverlayView(it) }
    appPickerRoot = null
}
