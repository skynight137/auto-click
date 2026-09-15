package com.autoclick.app

import android.accessibilityservice.GestureDescription

// ── Data ──────────────────────────────────────────────────────────────────
// Pure data types shared across the click-loop engine (AutoClickService),
// the floating panel (FloatingButtonService), the marker overlay
// (GestureOverlayManager/GestureRecorder), and persistence (Presets.kt).
// Extracted out of AutoClickService.kt (which owns the click loop that
// consumes these) so every consumer can depend on the models without
// pulling in the whole service class — see the multi-axis code review's
// "large, multi-responsibility files" finding (docs/superpowers/specs/
// 2026-07-30-multi-axis-code-review.md, finding #10).

/**
 * A single sampled screen coordinate along a recorded freehand gesture. See [ClickGesture.path].
 */
data class PathPoint(val x: Float, val y: Float)

data class ClickGesture(
    /** Stable identity — lets the floating overlay add/remove/move specific gestures. */
    val id: String,
    val x: Float,
    val y: Float,
    /**
     * User-editable label set from the gesture's settings dialog. Blank = unnamed (shown as
     * "Tap #N"/"Freehand #N").
     */
    val name: String = "",
    /**
     * Per-gesture hold duration. -1 = use global holdDurationMs. For a "freehand" gesture this
     * doubles as the total time to traverse [path] (the "Duration" field in its settings dialog) —
     * the same concept (how long the finger stays in contact / how long the gesture takes)
     * generalizes cleanly from a tap to a drawn path, so no separate field is needed.
     */
    val holdDurationMs: Long = -1L,
    /**
     * Per-gesture delay applied before every tap on this gesture. -1 = use global actionDelayMs.
     */
    val actionDelayMs: Long = -1L,
    /** How many times to click this gesture. Default = 1. */
    val repetitions: Int = 1,
    /**
     * Gesture kind — "tap" (default; a single-point dispatchGesture), "freehand" (a freehand-drawn
     * multi-point path recorded via the floating panel's ✎ button), "pinch" (a simultaneous
     * two-finger path pair recorded via the 🤏 button; see [path]/[path2]), a fixed
     * system-navigation action ("back"/"home"/"notifications"/"recents", see
     * [AutoClickService.NAV_ACTION_TYPES]), or "open_app" (launches [packageName] via an Intent —
     * see AutoClickAppLauncher.kt). Kept as a plain string — matching every other config field's
     * JSON-friendly style used by PresetStore — rather than an enum, so old/new presets round-trip
     * without a migration step.
     */
    val type: String = "tap",
    /**
     * The target app's package name for an "open_app" step — see [AutoClickService.openApp]. Empty
     * for every other gesture type. The step's own [x]/[y] have no bearing on which app opens; they
     * only place the marker on screen for editing/reordering, exactly like a
     * "back"/"home"/"notifications"/"recents" step.
     */
    val packageName: String = "",
    /**
     * Absolute screen coordinates sampled while the user drew the gesture with their finger (see
     * GestureRecorder). Empty for "tap" gestures. For "pinch" this is finger A's recorded path.
     * [x]/[y] above always mirror path.first() for a "freehand" or "pinch" gesture, so every place
     * that already reads a gesture's on-screen anchor (markers, dragging, jitter) keeps working
     * unmodified.
     */
    val path: List<PathPoint> = emptyList(),
    /**
     * Finger B's recorded path for a "pinch" gesture — sampled simultaneously with [path] (finger
     * A) while both fingers were down. Empty for every other gesture type. Dispatched as a second,
     * concurrent [GestureDescription.StrokeDescription] alongside [path]'s stroke, which is what
     * makes a "pinch" a genuine two-finger gesture rather than two sequential taps.
     */
    val path2: List<PathPoint> = emptyList(),
)

data class ClickConfig(
    val gestures: List<ClickGesture>,
    /**
     * Delay applied before every single tap (each gesture, each repetition), unless a gesture
     * overrides it.
     */
    val actionDelayMs: Long,
    val holdDurationMs: Long,
    /** "forever" | "count" | "timed" */
    val executionMode: String,
    /** Number of full loops before stopping (count mode). 0 = infinite. */
    val loopCount: Int,
    /** Delay between full loop cycles (ms). */
    val loopDelayMs: Long,
    /** Stop after this many milliseconds (timed mode). */
    val stopAfterMs: Long,
    val antiDetection: Boolean,
    /** ± randomisation on the action delay (ms). */
    val jitterIntervalMs: Long,
    /** ± randomisation on hold duration (ms). */
    val jitterDurationMs: Long,
    /** Position randomisation radius (px). */
    val jitterRadiusPx: Float,
    /**
     * "Repeat per gesture" value the session was started with. Applied to gestures already in
     * [gestures], and also handed out to any NEW gesture created later from the floating overlay's
     * "+" button — see [AutoClickService.getDefaultRepetitions] — so newly placed gestures don't
     * silently fall back to a single click.
     */
    val defaultRepetitions: Int = 1,
    val onStop: () -> Unit,
)
