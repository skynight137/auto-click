---
name: Overlay state boundary
description: The floating panel must decide whether a session can resume from service state, not marker rendering state.
---

The accessibility service's live gesture list is the source of truth for whether a session has work ready to dispatch. Overlay marker count is only presentation state and can be zero when a loaded setup is hidden or its markers are unavailable.

**Why:** A saved tap can be present in the running service while the floating panel's marker-count guard rejects Resume, making manually added taps work while loaded presets appear inert.

**How to apply:** Use service-owned gesture/session state for execution guards. Treat marker visibility, touchability, and count as UI concerns only.

The one exception is at the transform boundary: `presetSnapshot()` (Presets.kt, the ClickConfig→ClickPreset inverse of `toClickConfig()`) takes `gesturesVisible` as a parameter and never reads `GestureOverlayManager` inside, keeping it a pure, JVM-testable function. Follow that shape for any new session-capture code: inject overlay state as a parameter, never read the manager. Unit-test by round-tripping through `PresetStore.parseJsonString(PresetStore.toJsonString(...))` — ClickPreset's String-typed numbers are where format drift silently corrupts saved data.