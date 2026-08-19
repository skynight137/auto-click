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

