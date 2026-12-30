package com.autoclick.app

import android.os.SystemClock

// ── Navigation actions (Back / Home / Notification shade / Recents) ───────
// Thin wrappers around AccessibilityService.performGlobalAction() — a
// fixed-action sibling of dispatchGesture() that can only trigger these
// specific system actions (no arbitrary coordinates, no reading screen
// content). "back"/"home"/"notifications"/"recents" are ClickGesture.type
// values (see AutoClickService.NAV_ACTION_TYPES) that the click loop
// dispatches through these wrappers as ordinary steps in the sequence —
// e.g. Tap, Tap, Freehand, Back, Home, Recents — letting a session drive
// system navigation without the user touching their phone's own
// navigation bar.
//
// Extracted out of AutoClickService.kt as extension functions (rather than
// inlined class members) — see the multi-axis code review's "large,
// multi-responsibility files" finding (docs/superpowers/specs/
// 2026-07-30-multi-axis-code-review.md, finding #10). They still read/
// mutate AutoClickService's own state (lastRecentsActionAtMs) and call its
// internal notifyActionFailed helper, both exposed as `internal` for
// exactly this purpose — behavior is unchanged, only the file/call
// convention (extension fn instead of member fn) differs.

/** Simulates the system Back action. Returns false if the OS couldn't perform it. */
fun AutoClickService.navigateBack(): Boolean =
    performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK).also {
        if (!it) notifyActionFailed("performGlobalAction(BACK) failed")
    }

/** Simulates the system Home action. Returns false if the OS couldn't perform it. */
fun AutoClickService.navigateHome(): Boolean =
    performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME).also {
        if (!it) notifyActionFailed("performGlobalAction(HOME) failed")
    }

/** Expands the notification shade. Returns false if the OS couldn't perform it. */
fun AutoClickService.openNotifications(): Boolean =
    performGlobalAction(
            android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS,
        )
        .also { if (!it) notifyActionFailed("performGlobalAction(NOTIFICATIONS) failed") }

/**
 * Opens the system Recents / task-switcher overview screen — the same screen the phone's own
 * on-screen "recent apps" (☰) button shows — and stops there. It never selects or switches into any
 * app itself; the user still has to tap a card in the overview to actually switch.
 *
 * This is intentionally NOT repeatable like a tap: `GLOBAL_ACTION_RECENTS` behaves like physically
 * tapping the Recents button, and Android treats two such taps in quick succession (or one arriving
 * while the overview is already showing) as "quick switch" — it jumps straight into the
 * previously-used app instead of (re)opening the overview, the exact same behavior as
 * double-tapping the on-screen Recents button by hand. The click loop enforces this by always
 * executing a "recents" step exactly once per visit regardless of its configured repetitions (see
 * the click loop's repetitions comment) — this method only guards against the loop revisiting the
 * step again too soon (e.g. a short loop delay with "recents" as the only/next step), which would
 * reproduce the same quick-switch effect one call later.
 *
 * Returns false if the OS couldn't perform the action.
 *
 * Deliberately still uses [System.currentTimeMillis] rather than [SystemClock.elapsedRealtime],
 * unlike the session's pause-aware elapsed-time tracking in AutoClickService: this is a single
 * short (≤[AutoClickService.RECENTS_MIN_GAP_MS]) rate-limit gap between two calls, not accumulated
 * over a long session, so a mid-session wall-clock jump has negligible practical impact here (worst
 * case: one skipped or one extra short wait), unlike `accumulatedActiveMs`, which is summed across
 * an entire potentially hours-long "timed" session.
 */
fun AutoClickService.openRecents(): Boolean {
    val now = System.currentTimeMillis()
    val sinceLast = now - lastRecentsActionAtMs
    if (lastRecentsActionAtMs != 0L && sinceLast in 0 until AutoClickService.RECENTS_MIN_GAP_MS) {
        Thread.sleep(AutoClickService.RECENTS_MIN_GAP_MS - sinceLast)
    }
    lastRecentsActionAtMs = System.currentTimeMillis()
    return performGlobalAction(
            android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS,
        )
        .also { if (!it) notifyActionFailed("performGlobalAction(RECENTS) failed") }
}

// ── "Open App" step ─────────────────────────────────────────────────────────
// A "cycle" sequence like "Tap, Tap, Select App (Chrome), Home, Select App
// (Gallery)" needs a step that switches the FOREGROUND app, which
// performGlobalAction() can't do (its fixed action set has no "launch this
// package" action) — so this one step type goes through
// PackageManager.getLaunchIntentForPackage() + startActivity() instead, the
// same mechanism a home-screen launcher icon uses. It's still coordinate-
// free and fixed per step (the target [packageName] is chosen once, when the
// step is added via the floating panel's app-picker overlay — see
// AppPickerOverlay.kt/GestureOverlayWiring.addOpenAppStepFromOverlay), so it
// slots into AutoClickService.NAV_ACTION_TYPES alongside the
// performGlobalAction()-based steps rather than needing its own separate
// click-loop branch, marker style, or settings-dialog treatment.

/**
 * Launches the app identified by [packageName] into the foreground, as a new task (this call comes
 * from a background service context, which requires `FLAG_ACTIVITY_NEW_TASK` to start any
 * activity). Returns false — and reports through [notifyActionFailed] — if the package has no
 * launchable activity (most commonly: the app was uninstalled after this step was configured) or
 * the OS otherwise refuses to start it; the click loop continues to its next step in either case,
 * exactly like a rejected dispatchGesture().
 */
fun AutoClickService.openApp(packageName: String): Boolean {
    if (packageName.isBlank()) {
        notifyActionFailed("open_app step has no target app")
        return false
    }
    val launchIntent =
        try {
            packageManager.getLaunchIntentForPackage(packageName)
        } catch (e: Exception) {
            null
        }
    if (launchIntent == null) {
        notifyActionFailed("open_app: \"$packageName\" is not installed or not launchable")
        return false
    }
    return try {
        launchIntent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(launchIntent)
        true
    } catch (e: Exception) {
        notifyActionFailed(
            "open_app: failed to launch \"$packageName\" (${e.javaClass.simpleName})",
        )
        false
    }
}
