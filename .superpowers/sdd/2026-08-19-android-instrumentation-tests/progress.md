# SDD ledger — plan: docs/superpowers/plans/2026-08-19-android-instrumentation-tests.md

## Pre-flight conflict scan

| Item | Shared file/interface | Finding | Ruling |
|---|---|---|---|
| Task 1 → Task 2 | `RecordingWindowManager.kt` → test fixture | Task 2 consumes the fake created by Task 1; the required fields and failure behavior match. | Proceed as written. |
| Task 2 → Task 3 | `AutoClickServiceOverlayTest.kt` and fixture cleanup | Task 3 extends the fixture created by Task 2 and relies on the same main-thread and teardown rules. | Execute sequentially in the same test class. |
| Task 1 → Task 3 | `RecordingWindowManager` add/remove observations | Task 3 uses the add-call count and rollback observations defined by Task 1. | Proceed as written. |
| Task 1 | `RecordingWindowManager.kt` | The file exists and compiled in the prior report; its `defaultDisplay` fallback is version-sensitive but is required by the plan. | Treat Task 1 as complete; retain the existing implementation. |
| Task 2 | `AutoClickServiceOverlayTest.kt` | The requested lifecycle APIs and existing internal seams are present. | Proceed as written. |
| Task 3 | `AutoClickServiceOverlayTest.kt` | Overlay hosting and marker sync expose the required observable behavior; partial attach failure is handled by `sync` cleanup. | Proceed as written. |
| Task 4 | Gradle checks and connected test | Connected instrumentation execution may be unavailable without an emulator; the plan explicitly permits recording that limitation while retaining static verification. | Run the command and report the environment result without weakening tests. |

Task 1: complete (prior report and commit e6f47ab)