---
name: Overlay popup pattern
description: Plumbing, focus flags, and Kotlin receiver pitfalls for floating-panel overlay popups.
---

Clone the AppPickerOverlay.kt / PresetPopup.kt plumbing for a new floating-panel
popup (the 💾/📱/⇄ style):

- Build the root, add it via `AutoClickService.instance?.addOverlayView(root,
  params)`, and set the root field ONLY on confirmed attach — a failed attach
  must leave the next press retryable. Close via `removeOverlayView` + null the
  field, and register the close in `FloatingButtonService.onDestroy`.
- A popup with a text input (name/search fields) must omit `FLAG_NOT_FOCUSABLE`
  and set `SOFT_INPUT_ADJUST_PAN` — see AppPickerOverlay's search field and
  SavePresetPopup.kt. The `FLAG_NOT_FOCUSABLE` recipe is only for row-list
  popups like the preset switcher.
- Inside `TextView.setOnClickListener { }` (and chained `.apply {}` builders),
  `this` is the View, not the service/Context. Toasts, `PresetStore.save(...)`,
  `dp()`, and sibling extension-function calls need the outer label
  (`this@<label>`).

**Why:** Some `setOnClickListener` overloads compile fine with the View receiver
and silently pick the wrong Context, misbehaving only at runtime.

**How to apply:** Write `this@<label>` qualifiers in from the start in popup
listeners, pick the focus-flag recipe based on whether the popup takes text
input, and never set the root field before `addOverlayView` confirms attach.
