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

