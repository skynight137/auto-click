package com.autoclick.app

import android.util.Log
import android.view.View
import android.view.WindowManager

// ── Overlay window hosting ────────────────────────────────────────────────
// TYPE_ACCESSIBILITY_OVERLAY windows may only be added through a window
// token owned by a currently-bound AccessibilityService. Routing every
// addView/updateViewLayout/removeView call for the floating control panel
// and gesture markers through AutoClickService (instead of a plain
// Service's own WindowManager) is what lets them draw over other apps
// without the user ever granting "Display over other apps"
// (SYSTEM_ALERT_WINDOW).
//
// Extracted out of AutoClickService.kt as extension functions — see the
// multi-axis code review's "large, multi-responsibility files" finding
// (docs/superpowers/specs/2026-07-30-multi-axis-code-review.md, finding
// #10). They still read/mutate AutoClickService's own
// overlayWindowManager/overlayViews fields, both exposed as `internal` for
// exactly this purpose — behavior is unchanged, only the file/call
// convention (extension fn instead of member fn) differs.

private const val TAG = "AutoClickService"

/**
 * Adds an overlay view using this service's own (accessibility-exempt) window token. Returns `true`
 * iff the view actually attached — callers that need to know whether their overlay is really on
 * screen (e.g. [GestureRecorder], which must not consider itself "active" if its recording surface
 * never attached) MUST check this return value rather than assuming success.
 */
fun AutoClickService.addOverlayView(view: View, params: WindowManager.LayoutParams): Boolean {
    val wm =
        overlayWindowManager
            ?: (getSystemService(android.content.Context.WINDOW_SERVICE) as WindowManager).also {
                overlayWindowManager = it
            }
    return try {
        wm.addView(view, params)
        overlayViews.add(view)
        true
    } catch (e: Exception) {
        // Kept as a catch, not a crash — see the class-level comment on this
        // section — but logged (exception class + call site, never view
        // content) so a stale/invalid window token after a service restart
        // is visible in logcat instead of silently vanishing.
        Log.w(TAG, "addOverlayView failed: ${e.javaClass.simpleName}")
        false
    }
}

/** Applies updated LayoutParams (position, flags, alpha, ...) to an already-added overlay view. */
fun AutoClickService.updateOverlayView(view: View, params: WindowManager.LayoutParams) {
    try {
        overlayWindowManager?.updateViewLayout(view, params)
    } catch (e: Exception) {
        Log.w(TAG, "updateOverlayView failed: ${e.javaClass.simpleName}")
    }
}

/** Removes a previously-added overlay view. Safe to call even if it was never added. */
fun AutoClickService.removeOverlayView(view: View) {
    try {
        overlayWindowManager?.removeView(view)
    } catch (e: Exception) {
        Log.w(TAG, "removeOverlayView failed: ${e.javaClass.simpleName}")
    }
    overlayViews.remove(view)
}
