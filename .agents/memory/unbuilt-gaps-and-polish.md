---
name: Known gaps and pending polish
description: Verified feature gaps and reviewer-agreed polish items not yet built.
---

- No "save current sequence as preset" from the floating panel — presets are
  only created in MainActivity. Export/import already round-trips `open_app`,
  so a panel SAVE button is mostly UI wiring on the existing preset plumbing.
- Diagnostics feature (commits 90d26e7+cd4cb22, v1.1.0): reviewer-agreed polish
  items — hoist `clock()` out of the `synchronized` block in
  `AppDiagnostics.render()`; `MAX_EVENT_LINE_LENGTH` is test-asserted only.

**Why:** These are known-deferred work, not bugs to rediscover or re-litigate.

**How to apply:** Pick these up opportunistically when touching preset creation
or diagnostics; otherwise don't report the missing panel SAVE as a regression.
