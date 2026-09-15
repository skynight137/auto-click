package com.autoclick.app

import android.view.View
import android.widget.Toast

// ── Gesture overlay wiring ───────────────────────────────────────────────
// Wires FloatingButtonService's floating panel to GestureOverlayManager
// (the draggable marker overlay) and AutoClickService (the click loop):
// adding/removing gesture markers and their underlying ClickGesture, and
// surfacing AutoClickService.onActionFailed as a brief warning badge.
//
// Extracted out of FloatingButtonService.kt as extension functions — see
// the multi-axis code review's "large, multi-responsibility files" finding
// (docs/superpowers/specs/2026-07-30-multi-axis-code-review.md, finding
// #10). They still read/mutate FloatingButtonService's own fields
// (warnBadge, hideWarnBadgeRunnable, areGesturesVisible), all exposed as
// `internal` for exactly this purpose — behavior is unchanged, only the
// file/call convention (extension fn instead of member fn) differs.

internal fun FloatingButtonService.setupGestureOverlay() {
    GestureOverlayManager.onMoved = { id, x, y ->
        AutoClickService.instance?.updateGesturePosition(id, x, y)
    }
    GestureOverlayManager.onRemoved = { id ->
        AutoClickService.instance?.removeGesture(id)
    }
    val seed = AutoClickService.instance?.getGestures().orEmpty()
    if (
        !ensureOverlayReady(
            syncOverlay = { GestureOverlayManager.sync(this, seed) },
            stopSession = { AutoClickService.instance?.stop() },
        )
    ) {
        Toast.makeText(
                this,
                "Gesture markers couldn't be displayed. Session stopped.",
                Toast.LENGTH_LONG,
            )
            .show()
        showFailureBadge()
        return
    }
    GestureOverlayManager.setVisible(areGesturesVisible)
    // Sessions start paused (see AutoClickService.start()) — markers must
    // be touchable right away so the user can drag/remove them before
    // ever pressing ▶, without needing an extra tap on the pause button.
    GestureOverlayManager.setTouchable(true)
    // Surfaces silent dispatch/nav/gesture failures (see
    // AutoClickService.notifyActionFailed) as a brief warning badge on
    // the panel — otherwise a failed tap in the field looks identical to
    // "nothing needed to happen."
    AutoClickService.instance?.onActionFailed = { showFailureBadge() }
}

/**
 * Flashes [FloatingButtonService.warnBadge] for a few seconds. Always called via
 * [AutoClickService.onActionFailed], which already posts to the main thread — safe to touch the
 * View directly here.
 */
internal fun FloatingButtonService.showFailureBadge() {
    val badge = warnBadge ?: return
    hideWarnBadgeRunnable?.let { badge.removeCallbacks(it) }
    badge.visibility = View.VISIBLE
    val hide = Runnable { badge.visibility = View.GONE }
    hideWarnBadgeRunnable = hide
    badge.postDelayed(hide, 4000L)
}

/**
 * True while the loop is actively dispatching gestures (not paused). Adding/removing a gesture
 * while the job is running is disallowed — the user must pause (or stop) first so the whole gesture
 * set is finalized before it's used, rather than being edited mid-run.
 */
internal fun FloatingButtonService.isJobRunning(): Boolean =
    AutoClickService.instance?.isPaused() == false

/**
 * Adds the visual marker and its live gesture as one operation.
 *
 * The marker manager must attach views before the service can expose the gesture to the click loop,
 * but a service disconnect can happen between those operations. If registration is rejected or
 * throws, remove the marker again so the UI cannot advertise a gesture the service will never run.
 */
internal fun addOverlayGesture(
    addMarker: () -> String?,
    buildGesture: (String) -> ClickGesture,
    addGesture: (ClickGesture) -> Boolean,
    removeMarker: (String) -> Unit,
): String? {
    val id = addMarker() ?: return null
    return try {
        if (addGesture(buildGesture(id))) {
            id
        } else {
            removeMarker(id)
            null
        }
    } catch (_: Exception) {
        removeMarker(id)
        null
    }
}

internal fun FloatingButtonService.warnMustPauseToEdit() {
    Toast.makeText(this, "Pause the job first to add or remove gestures", Toast.LENGTH_SHORT).show()
}

internal fun FloatingButtonService.addTapFromOverlay() {
    if (isJobRunning()) {
        warnMustPauseToEdit()
        return
    }
    val metrics = resources.displayMetrics
    val cascade = (GestureOverlayManager.count() % 5) * dp(22)
    val x = metrics.widthPixels / 2f + cascade
    val y = metrics.heightPixels / 2f + cascade
    val service =
        AutoClickService.instance
            ?: run {
                showFailureBadge()
                return
            }
    // Inherit the session's configured "Repeat per gesture" — otherwise a
    // gesture placed here would silently default to a single click,
    // regardless of what was set on the main screen before starting.
    val reps = service.getDefaultRepetitions()
    addOverlayGesture(
        addMarker = { GestureOverlayManager.addTap(this, x, y) },
        buildGesture = { id -> ClickGesture(id = id, x = x, y = y, repetitions = reps) },
        addGesture = service::addGesture,
        removeMarker = GestureOverlayManager::removeMarker,
    )
        ?: run {
            showFailureBadge()
        }
}

/**
 * Adds a "back"/"home"/"notifications"/"recents" step to the gesture sequence — mirroring
 * [addTapFromOverlay]'s pattern (marker first, then the underlying ClickGesture with the same id,
 * stamped with the session's "Repeat per gesture" default). The Back/Home/Notifications/ Recents
 * panel buttons insert one of these steps into the sequence at its current end, exactly like the
 * "+" (tap) button, rather than firing the action immediately — the action only actually runs when
 * the click loop reaches this step during playback.
 */
internal fun FloatingButtonService.addNavStepFromOverlay(type: String) {
    if (isJobRunning()) {
        warnMustPauseToEdit()
        return
    }
    val metrics = resources.displayMetrics
    val cascade = (GestureOverlayManager.count() % 5) * dp(22)
    val x = metrics.widthPixels / 2f + cascade
    val y = metrics.heightPixels / 2f + cascade
    val service =
        AutoClickService.instance
            ?: run {
                showFailureBadge()
                return
            }
    val reps = service.getDefaultRepetitions()
    addOverlayGesture(
        addMarker = { GestureOverlayManager.addNavAction(this, type, x, y) },
        buildGesture = { id ->
            ClickGesture(id = id, x = x, y = y, type = type, repetitions = reps)
        },
        addGesture = service::addGesture,
        removeMarker = GestureOverlayManager::removeMarker,
    )
        ?: run {
            showFailureBadge()
        }
}

/**
 * Adds an "open_app" step to the gesture sequence — mirroring [addNavStepFromOverlay]'s pattern
 * (marker first, then the underlying ClickGesture with the same id, stamped with the session's
 * "Repeat per gesture" default), but for a step that launches [packageName] instead of performing a
 * fixed system action. [appLabel] (the app's display name, from the app-picker overlay — see
 * [showAppPicker]) is stored as the gesture's default name so it immediately reads as e.g. "Chrome"
 * rather than a bare "Open App #N" until the user renames it. Called after the user picks an app
 * from [AppPickerOverlay.showAppPicker]'s list.
 */
internal fun FloatingButtonService.addOpenAppStepFromOverlay(
    packageName: String,
    appLabel: String,
) {
    if (isJobRunning()) {
        warnMustPauseToEdit()
        return
    }
    val metrics = resources.displayMetrics
    val cascade = (GestureOverlayManager.count() % 5) * dp(22)
    val x = metrics.widthPixels / 2f + cascade
    val y = metrics.heightPixels / 2f + cascade
    val service =
        AutoClickService.instance
            ?: run {
                showFailureBadge()
                return
            }
    val reps = service.getDefaultRepetitions()
    val id =
        addOverlayGesture(
            addMarker = { GestureOverlayManager.addNavAction(this, "open_app", x, y) },
            buildGesture = { markerId ->
                ClickGesture(
                    id = markerId,
                    x = x,
                    y = y,
                    type = "open_app",
                    name = appLabel,
                    packageName = packageName,
                    repetitions = reps,
                )
            },
            addGesture = service::addGesture,
            removeMarker = GestureOverlayManager::removeMarker,
        )
            ?: run {
                showFailureBadge()
                return
            }
    Toast.makeText(this, "Added \"Open $appLabel\" step", Toast.LENGTH_SHORT).show()
}

internal fun FloatingButtonService.removeLastGestureFromOverlay() {
    if (isJobRunning()) {
        warnMustPauseToEdit()
        return
    }
    val id = GestureOverlayManager.removeLast() ?: return
    AutoClickService.instance?.removeGesture(id)
}

/**
 * Starts a freehand gesture recording (see [GestureRecorder]). On a successful draw, registers the
 * recorded path as a new "freehand" gesture — mirroring [addTapFromOverlay]'s pattern of adding the
 * overlay marker first, then the underlying ClickGesture with the same id — and stamps it with the
 * session's "Repeat per gesture" default and the actual time the user took to draw it (so playback
 * speed roughly matches the original gesture instead of using an arbitrary default).
 */
internal fun FloatingButtonService.startGestureRecording() {
    if (isJobRunning()) {
        warnMustPauseToEdit()
        return
    }
    if (GestureRecorder.isActive()) return
    GestureRecorder.start(
        context = this,
        onRecorded = { path, durationMs ->
            val service =
                AutoClickService.instance
                    ?: run {
                        showFailureBadge()
                        return@start
                    }
            val reps = service.getDefaultRepetitions()
            val (startX, startY) = path.first()
            addOverlayGesture(
                addMarker = { GestureOverlayManager.addFreehand(this, path) },
                buildGesture = { id ->
                    ClickGesture(
                        id = id,
                        x = startX,
                        y = startY,
                        holdDurationMs =
                            durationMs.coerceAtLeast(FloatingButtonService.MIN_GESTURE_DURATION_MS),
                        repetitions = reps,
                        type = "freehand",
                        path = path.map { (px, py) -> PathPoint(px, py) },
                    )
                },
                addGesture = service::addGesture,
                removeMarker = GestureOverlayManager::removeMarker,
            )
                ?: run {
                    showFailureBadge()
                    return@start
                }
            Toast.makeText(this, "Gesture recorded", Toast.LENGTH_SHORT).show()
        },
        onCancelled = {
            Toast.makeText(this, "Gesture cancelled", Toast.LENGTH_SHORT).show()
        },
    )
}

/**
 * Starts a two-finger pinch/zoom gesture recording (see [GestureRecorder.startPinch]). Mirrors
 * [startGestureRecording]'s pattern of adding the overlay marker first, then the underlying
 * ClickGesture with the same id, but carries both fingers' recorded paths
 * ([ClickGesture.path]/[ClickGesture.path2]) and stamps the gesture with the session's "Repeat per
 * gesture" default and the actual time the user took to perform the pinch.
 */
internal fun FloatingButtonService.startPinchRecording() {
    if (isJobRunning()) {
        warnMustPauseToEdit()
        return
    }
    if (GestureRecorder.isActive()) return
    GestureRecorder.startPinch(
        context = this,
        onRecorded = { path1, path2, durationMs ->
            val service =
                AutoClickService.instance
                    ?: run {
                        showFailureBadge()
                        return@startPinch
                    }
            val reps = service.getDefaultRepetitions()
            val (startX, startY) = path1.first()
            addOverlayGesture(
                addMarker = { GestureOverlayManager.addPinch(this, path1, path2) },
                buildGesture = { id ->
                    ClickGesture(
                        id = id,
                        x = startX,
                        y = startY,
                        holdDurationMs =
                            durationMs.coerceAtLeast(FloatingButtonService.MIN_GESTURE_DURATION_MS),
                        repetitions = reps,
                        type = "pinch",
                        path = path1.map { (px, py) -> PathPoint(px, py) },
                        path2 = path2.map { (px, py) -> PathPoint(px, py) },
                    )
                },
                addGesture = service::addGesture,
                removeMarker = GestureOverlayManager::removeMarker,
            )
                ?: run {
                    showFailureBadge()
                    return@startPinch
                }
            Toast.makeText(this, "Pinch gesture recorded", Toast.LENGTH_SHORT).show()
        },
        onCancelled = {
            Toast.makeText(this, "Gesture cancelled", Toast.LENGTH_SHORT).show()
        },
    )
}
