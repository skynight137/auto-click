# Android Service and Overlay Instrumentation Tests Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add Android instrumentation coverage for `AutoClickService` lifecycle behavior, overlay view hosting, and gesture-marker synchronization without changing production behavior.

**Architecture:** Use the existing `internal` test seams on `AutoClickService` to inject a recording `WindowManager`. Run view and overlay operations on the instrumentation main thread, reset the singleton/object state after every test, and keep the fake host entirely inside `androidTest`. Exercise service lifecycle with paused sessions so tests never dispatch real accessibility gestures.

**Tech Stack:** Kotlin, AndroidX Test Runner, AndroidX Test Core, JUnit 4, Android instrumentation tests, Android `WindowManager` and `View` APIs.

**Spec:** Chat-approved bounded design for service lifecycle, overlay hosting, and marker synchronization tests in this conversation; no separate specification document is required.

## Global Constraints

- Preserve the existing production accessibility-service boundary; tests must not enable or replace the service at the system level.
- Do not add network, persistence, or UI dependencies.
- Keep all Android-only tests under `app/src/androidTest/java/com/autoclick/app/`.
- Use the existing AndroidX test dependencies in `app/build.gradle.kts` unless compilation proves a missing dependency is required.
- Run view creation, `GestureOverlayManager.sync`, cleanup, and fake `WindowManager` assertions on the instrumentation main thread.
- Always clear `GestureOverlayManager`, `AutoClickService.instance`, tracked overlay views, and fake host state between tests.
- Leave production code unchanged unless a test exposes a genuinely missing test seam; any such seam must be `internal`, behavior-preserving, and separately verified.

---

## File Map

- Create: `app/src/androidTest/java/com/autoclick/app/RecordingWindowManager.kt`
  - Minimal fake `WindowManager` that records add/update/remove calls and can fail a configured add call.
- Create: `app/src/androidTest/java/com/autoclick/app/AutoClickServiceOverlayTest.kt`
  - AndroidJUnit4 tests for service lifecycle, overlay hosting, marker synchronization, full-path changes, and partial-attach cleanup.
- Modify only if required: `app/build.gradle.kts`
  - Add an AndroidX test dependency only if the existing `core`, `ext:junit`, and `runner` dependencies do not provide the APIs used by the tests.

## Test Interfaces

- `RecordingWindowManager`
  - `var failOnAddCall: Int?`
  - `val addedViews: MutableList<View>`
  - `val removedViews: MutableList<View>`
  - `val updatedViews: MutableList<View>`
  - `override fun addView(view: View, params: WindowManager.LayoutParams)`
  - `override fun updateViewLayout(view: View, params: WindowManager.LayoutParams)`
  - `override fun removeView(view: View)`
  - `override fun removeViewImmediate(view: View)`
- Test fixture helpers
  - `newService(windowManager: RecordingWindowManager): AutoClickService`
  - `runOnMain(block: () -> Unit)`
  - `tapGesture(id: String, x: Float = 100f, y: Float = 100f): ClickGesture`
  - `freehandGesture(id: String, path: List<PathPoint>): ClickGesture`
  - `pinchGesture(id: String, path1: List<PathPoint>, path2: List<PathPoint>): ClickGesture`
  - `config(gestures: List<ClickGesture>, onStop: () -> Unit): ClickConfig`

## Implementation Tasks

### Task 1: Add the recording overlay host

**Files:**
- Create: `app/src/androidTest/java/com/autoclick/app/RecordingWindowManager.kt`

**Interfaces:**
- Consumes the Android `WindowManager` interface.
- Produces deterministic add, update, remove, and forced-failure observations for the test class.

- [ ] **Step 1: Implement the fake `WindowManager`**

Implement `addView` so it increments an add-call counter, throws `IllegalStateException("synthetic add failure")` when the call number matches `failOnAddCall`, and otherwise appends the view to `addedViews`.

Implement `updateViewLayout` by recording the view in `updatedViews`.

Implement `removeView` and `removeViewImmediate` by recording the view in `removedViews` and removing it from `addedViews` if present. Return a neutral `Display` from `defaultDisplay` using the test context, and implement only the remaining interface members required by the Android SDK version.

- [ ] **Step 2: Run formatting checks**

Run:

```bash
source .bin/env.sh
./gradlew :app:spotlessKotlinCheck --no-daemon
```

Expected: the new helper file passes Spotless. The instrumentation tests are not run yet because the test class has not been added.

### Task 2: Add service lifecycle instrumentation tests

**Files:**
- Create: `app/src/androidTest/java/com/autoclick/app/AutoClickServiceOverlayTest.kt`

**Interfaces:**
- Consumes `AutoClickService.start`, `stop`, `switchConfig`, `onServiceConnected`, `isPaused`, `getGestures`, and `getDefaultRepetitions`.
- Produces regression coverage for session ownership, callback cleanup, paused startup, and config switching.

- [ ] **Step 1: Create the AndroidJUnit4 fixture**

Use `@RunWith(AndroidJUnit4::class)` and `ApplicationProvider.getApplicationContext<Context>()`.

In `@Before`, create a fresh `AutoClickService`, inject a fresh `RecordingWindowManager` into `service.overlayWindowManager`, call `service.onServiceConnected()`, assign the service as `AutoClickService.instance`, and clear `GestureOverlayManager`.

In `@After`, run `GestureOverlayManager.clear()` on the main thread, call `service.stop()`, clear `service.overlayViews`, set `service.overlayWindowManager = null`, and set `AutoClickService.instance = null`.

- [ ] **Step 2: Add the service connection test**

Add `onServiceConnectedPublishesTheLiveServiceInstance`:

```kotlin
service.onServiceConnected()
assertSame(service, AutoClickService.instance)
```

The test must also clear the singleton in teardown so it cannot affect later tests.

- [ ] **Step 3: Add paused start/stop coverage**

Add `pausedSessionStopsOnceAndClearsLiveState`:

1. Build a `ClickConfig` with one tap gesture, `executionMode = "forever"`, zero loop delay/jitter, and an `onStop` callback that increments an `AtomicInteger`.
2. Call `assertTrue(service.start(config))`.
3. Assert `service.isPaused()` and that `service.getGestures()` contains the configured gesture.
4. Call `service.stop()`.
5. Assert the callback count is `1`, `service.getGestures()` is empty, and a second `service.stop()` does not increment the callback.

The session must remain paused throughout this test so no real accessibility dispatch is attempted.

- [ ] **Step 4: Add config-switch coverage**

Add `switchConfigReplacesGesturesAndReturnsToPausedState`:

1. Start a paused session with gesture `old`.
2. Call `service.switchConfig` with a config containing gesture `new`.
3. Assert it returns `true`, `service.isPaused()` is `true`, and `service.getGestures()` contains only `new`.
4. Stop the session and assert the original session callback runs once.
5. Add a second assertion that `switchConfig` returns `false` after the session has stopped.

### Task 3: Add overlay-hosting and synchronization tests

**Files:**
- Modify: `app/src/androidTest/java/com/autoclick/app/AutoClickServiceOverlayTest.kt`

**Interfaces:**
- Consumes `addOverlayView`, `removeOverlayView`, `AutoClickService.onDestroy`, and `GestureOverlayManager.sync`.
- Produces coverage for tracked-window ownership, attach failure cleanup, unchanged sync reuse, and full path/path2 diffs.

- [ ] **Step 1: Add successful and failed overlay attach tests**

Add `successfulOverlayAttachTracksTheView`:

1. Create a `TextView` and valid `WindowManager.LayoutParams` on the instrumentation main thread.
2. Call `service.addOverlayView`.
3. Assert it returns `true`, the fake host recorded the view, and `service.overlayViews` contains it.
4. Call `service.removeOverlayView` and assert both host and service tracking are cleared.

Add `failedOverlayAttachDoesNotTrackTheView`:

1. Set `failOnAddCall = 1`.
2. Call `service.addOverlayView`.
3. Assert it returns `false`, the host recorded no successful add, and `service.overlayViews` does not contain the view.

- [ ] **Step 2: Add service teardown cleanup coverage**

Add `serviceDestroyRemovesEveryTrackedOverlayView`:

1. Attach two views successfully through `service.addOverlayView`.
2. Call `service.onDestroy()` on the main thread.
3. Assert both views were passed to the fake host’s remove path and `service.overlayViews` is empty.
4. Clear the singleton after the assertion because `onDestroy` itself clears service ownership.

- [ ] **Step 3: Add unchanged marker sync reuse coverage**

Add `unchangedMarkerSyncDoesNotReattachExistingMarkers`:

1. Call `GestureOverlayManager.sync` with one tap gesture and assert success.
2. Record the fake host’s add-call count.
3. Call `sync` again with an equal gesture object.
4. Assert success, unchanged add-call count, and `GestureOverlayManager.count() == 1`.

- [ ] **Step 4: Add full path and second-path replacement coverage**

Add `changingTheFullGesturePathRebuildsTheMarker` using a freehand gesture:

1. Sync a path with at least three points.
2. Record add/remove counts.
3. Sync the same gesture ID with only its final path point changed.
4. Assert one or more removals and new additions occurred, proving comparison is not limited to the first point.

Add `changingTheSecondPinchPathRebuildsTheMarker` using a pinch gesture with two paths:

1. Sync a pinch whose `path2` has at least three points.
2. Change only the final point of `path2`.
3. Assert the marker was removed and rebuilt.

- [ ] **Step 5: Add partial attach rollback coverage**

Add `failedMarkerAttachClearsPartialOverlayState`:

1. Configure the fake host to fail during a multi-view freehand or pinch marker attach.
2. Call `GestureOverlayManager.sync` with that gesture.
3. Assert `sync` returns `false`, `GestureOverlayManager.count() == 0`, and every view successfully added before the failure was removed.

### Task 4: Verify instrumentation and existing checks

**Files:**
- Test: `app/src/androidTest/java/com/autoclick/app/AutoClickServiceOverlayTest.kt`
- Test helper: `app/src/androidTest/java/com/autoclick/app/RecordingWindowManager.kt`
- Modify only if required: `app/build.gradle.kts`

- [ ] **Step 1: Run the JVM regression suite and static checks**

Run:

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest :app:check --no-daemon
```

Expected: existing JVM tests, Spotless, lint, and `:app:check` pass.

- [ ] **Step 2: Run connected instrumentation tests**

Run:

```bash
source .bin/env.sh
./gradlew :app:connectedDebugAndroidTest --no-daemon
```

Expected: all new Android instrumentation tests pass on an available API 26+ emulator or connected device. If no device is available, record that limitation separately and still retain the JVM/static verification result; do not weaken or skip assertions in the test code.

- [ ] **Step 3: Check the final diff**

Run:

```bash
git diff --check
git status --short
```

Expected: only the planned Android test files and any explicitly required test dependency change are modified. No production behavior changes are introduced.

