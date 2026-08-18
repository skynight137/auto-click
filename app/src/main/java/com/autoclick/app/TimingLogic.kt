package com.autoclick.app

// ── Pure timing/deadline logic ──────────────────────────────────────────────
// Extracted out of AutoClickService's click loop so the deadline math, the
// "recents" repetition clamp, and the hold-duration ceiling can be unit
// tested on the JVM without Android's SystemClock/Thread/AccessibilityService
// — none of those are available in a plain `./gradlew test` run. Every
// function here is pure (no I/O, no Android imports) and every call site in
// AutoClickService now routes through these instead of duplicating the
// logic inline, so the tested behavior and the running behavior can never
// drift apart.
//
// See docs/superpowers/plans/2026-07-31-test-coverage-for-preset-and-timing-logic.md
// and app/src/test/java/dev/skynight/autoclick/TimingLogicTest.kt.

/**
 * True once a "timed" session's active (pause-aware) elapsed time has reached its configured
 * [stopAfterMs]. Mirrors the exact condition AutoClickService's click loop checks at every deadline
 * checkpoint (top of the outer loop, before each dispatch, and inside
 * [sleepRespectingDeadlineImpl]'s chunked sleeps) — a stopAfterMs of 0 or an [executionMode] other
 * than "timed" never triggers a stop from this check.
 */
internal fun isTimedDeadlineExceeded(
    activeElapsedMs: Long,
    executionMode: String,
    stopAfterMs: Long,
): Boolean = executionMode == "timed" && stopAfterMs > 0 && activeElapsedMs >= stopAfterMs

/**
 * "recents" always executes exactly once per visit regardless of its configured/stored repetitions
 * — see the comment on `openRecents()` in AutoClickNavigationActions.kt for why repeating it is
 * unsafe (a second quick invocation toggles into the last app instead of re-opening the overview).
 * Every other gesture type's repetitions is clamped to at least 1 so a corrupt/legacy preset with
 * `repetitions = 0` (or negative) can't silently skip its gesture entirely.
 */
internal fun clampRepetitions(type: String, repetitions: Int): Int =
    if (type == "recents") 1 else repetitions.coerceAtLeast(1)

/**
 * Ceilings/floors a tap's hold/traversal duration to
 * [AutoClickService.MIN_HOLD_DURATION_MS]..[AutoClickService.MAX_HOLD_DURATION_MS], matching the
 * click loop's `holdMs` computation for both the jittered and non-jittered branches — see
 * [AutoClickService.MAX_HOLD_DURATION_MS]'s doc comment for why the ceiling exists (an in-flight
 * `dispatchGesture()` can't be cancelled, so this bounds Stop's worst-case latency).
 */
internal fun clampHoldDuration(
    ms: Long,
    min: Long = AutoClickService.MIN_HOLD_DURATION_MS,
    max: Long = AutoClickService.MAX_HOLD_DURATION_MS,
): Long = ms.coerceIn(min, max)

/**
 * Sleeps up to [totalMs] via [sleepChunk], but in chunks of at most [chunkMs] so
 * [isDeadlineExceeded] (and [isRunning]) is re-checked throughout instead of only before/after the
 * whole sleep — otherwise a single long wait could let a "timed" session's `stopAfterMs` overrun by
 * that wait's full length. Every dependency is injected so this can be driven by a fake clock/sleep
 * in tests instead of real `Thread.sleep` — AutoClickService's `sleepRespectingDeadline` is a thin
 * wrapper that supplies the real ones.
 *
 * Returns false if the sleep was cut short (deadline reached, or [isRunning] became false) — the
 * caller should treat that as "stop the session" — true if the full [totalMs] elapsed normally.
 */
internal fun sleepRespectingDeadlineImpl(
    totalMs: Long,
    chunkMs: Long,
    isRunning: () -> Boolean,
    isDeadlineExceeded: () -> Boolean,
    sleepChunk: (Long) -> Unit,
): Boolean {
    var remaining = totalMs
    while (remaining > 0) {
        if (!isRunning()) return false
        if (isDeadlineExceeded()) return false
        val chunk = minOf(chunkMs, remaining)
        sleepChunk(chunk)
        remaining -= chunk
    }
    return true
}
