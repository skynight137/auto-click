---
name: Android accessibility capability limits
description: Hard framework limits on what the AccessibilityService can inject or enumerate — the basis for feasibility answers.
---

- An AccessibilityService can inject **touch gestures + fixed global actions
  only**. There is NO public key-event injection: `dispatchKeyEvent` is
  inbound-only and sending requires system-level `INJECT_EVENTS`. "F5/refresh",
  volume, Tab, and text-key events are **not possible** as steps. Workarounds:
  a freehand pull-to-refresh gesture, or a Home + open_app relaunch step.
- The service cannot enumerate other apps' `ShortcutManager` long-press
  shortcuts — `LauncherApps` is launcher-role-restricted on Android 8+.
- Launcher *activity aliases* (Chrome "New Incognito Tab" etc.) ARE visible via
  `queryIntentActivities(MAIN/LAUNCHER)`. AppPickerOverlay.kt currently
  discards them with `.distinctBy { it.first }` (package dedupe, ~line 317).
  Supporting multi-entry apps = dedupe by component, add an optional
  `component` field on the step (follow the Presets trio), and an
  `Intent().setComponent()` branch in `openApp()`.
- The manifest `<queries>` block governs package visibility (Android 11+); the
  MAIN/LAUNCHER intent query is already declared, plus OEM settings packages.

**Why:** These are framework boundaries, not project choices; they decide
feasibility so answers don't come from guesses.

**How to apply:** Answer "can X be a step?" from this list first — anything
needing key injection or other apps' shortcuts is a no unless a listed
workaround is acceptable.
