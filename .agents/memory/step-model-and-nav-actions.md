---
name: Step model and navigation actions
description: ClickGesture step types, coordinate-free NAV_ACTION_TYPES dispatch, and open_app playback.
---

Verified 2026-09. All steps are `ClickGesture`
(`android/src/main/java/com/autoclick/app/ClickModels.kt`); `type` is a free
string: click/swipe/pinch/etc. Coordinate-free navigation steps live in
`AutoClickService.NAV_ACTION_TYPES = {back, home, notifications, recents,
open_app}` (AutoClickService.kt:92) and are dispatched in the click loop
(~AutoClickService.kt:438).

`open_app` stores `packageName` on the gesture; playback calls
`AutoClickService.openApp()` (AutoClickNavigationActions.kt) →
`getLaunchIntentForPackage()` + `FLAG_ACTIVITY_NEW_TASK`. Fallback chain: blank
package → fail-notify; package not installed → fail-notify; the loop continues
either way.

**Why:** The step model is one string-typed gesture class, not a class
hierarchy — knowing where `type` and `NAV_ACTION_TYPES` gate behavior prevents
inventing a parallel structure.

**How to apply:** For a new step behavior: extend the string-type vocabulary;
if coordinate-free, add it to `NAV_ACTION_TYPES` and dispatch in the click
loop; if it carries new data, follow the Presets.kt put/optionalString/
validation trio (see strict JSON import fields).
