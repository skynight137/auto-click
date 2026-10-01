---
name: Panel button entry touchpoints
description: Every place to edit when adding an OverlaySettings.PanelButton to the floating panel.
---

Adding an `OverlaySettings.PanelButton` entry touches six places:

1. `OverlaySettings.kt`: the enum + `DEFAULT_BUTTON_ORDER` (choose the insert
   position; prefs store names, so additions must stay backward-compatible).
2. `FloatingButtonService.kt`: a `lateinit var` TextView field — and close its
   popup from `onDestroy`.
3. `FloatingPanelBuilder.kt`: button creation + the `buttonForKey` mapping.
4. `FloatingPanelUiHelpers.kt`: `panelButtonDescription`.
5. `PersonalizationScreen.kt`: the `glyphForButton` `when`.
6. `PersonalizationScreen.kt`: the `labelForButton` `when`.

No prefs migration is needed: `getButtonOrder` appends enum values missing from
a saved custom order.

**Why:** The two `when`s in `PersonalizationScreen.kt` are exhaustive with no
`else`, so the compiler catches a missing branch one at a time — editing them
one after the other turns one compile error into two round-trips.

**How to apply:** Fix both `when` tables (`glyphForButton` AND
`labelForButton`) in one edit, then compile early with
`./gradlew --no-daemon :android:compileDebugKotlin` — the compiler lists every
missed branch.
