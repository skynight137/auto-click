Task 1 report

Implemented:
- Added `app/src/androidTest/java/com/autoclick/app/RecordingWindowManager.kt` as a deterministic `WindowManager` fake for instrumentation tests.
- Behavior included: add-call counting, synthetic add failure on configured call number, recording updated/removed views, removing added views on removal, and returning the test context's default display via `getDefaultDisplay()`.

Files changed:
- `app/src/androidTest/java/com/autoclick/app/RecordingWindowManager.kt`

Commands run and results:
- `source .bin/env.sh && ./gradlew :app:spotlessKotlinCheck --no-daemon`
  - PASS before implementation check: task was already up-to-date.
  - PASS after implementation: `BUILD SUCCESSFUL in 11s`
- `source .bin/env.sh && ./gradlew :app:compileDebugAndroidTestKotlin --no-daemon`
  - First run failed with expected compile errors against the initial draft (`Display` constructor / obsolete overrides / `WindowMetrics` constructor mismatch).
  - After fixing the file, reran and got `BUILD SUCCESSFUL in 18s`.

Self-review:
- The helper is isolated under `androidTest` only.
- The fake records exactly the observations needed by later instrumentation tests and does not touch production code.
- I verified the file compiles and passes Spotless.

Concerns:
- `getDefaultDisplay()` uses `context.display` and falls back to a non-null assertion; this matches the brief's “neutral Display from the test context” requirement, but Android's API surface for `Display`/`WindowManager` is limited and version-sensitive.
