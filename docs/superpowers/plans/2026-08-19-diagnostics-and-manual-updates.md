# Diagnostics Export and Manual Updates Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add an explicit, privacy-bounded app log export with device/APK metadata and a button that opens the configured GitHub Releases page for manual updates.

**Architecture:** Keep diagnostics collection in a small app-owned recorder with an injectable metadata value object and a bounded in-memory event buffer. Keep Android-specific metadata and Storage Access Framework wiring at the Android boundary, and continue using `BuildConfig.RELEASE_PAGE_URL` for manual update navigation without fetching release metadata.

**Tech Stack:** Kotlin, Android SDK 37, Jetpack Compose Material 3, JVM JUnit 4 tests, Gradle Kotlin DSL.

**Spec:** `docs/superpowers/specs/2026-08-19-diagnostics-and-manual-updates-design.md`

## Global Constraints

- Export is explicit and user initiated; diagnostics are not persisted between launches.
- Exported metadata must be single-line and bounded; unknown Android platform values become `unknown`.
- Release URLs in free-form events keep only scheme, host, port, and path; query parameters and fragments are never exported.
- The app must not request Internet permission, read system-wide logcat, fetch `app-release.json`, or install APKs automatically.
- The existing main screen status area reports export and update failures without crashing.
- Use the existing Storage Access Framework pattern and configured `BuildConfig.RELEASE_PAGE_URL`.
- Run Gradle commands after sourcing `.bin/env.sh`; keep every increment compiling and tested before committing.

---

### Task 1: Define the diagnostics contract with failing JVM tests

**Files:**
- Create: `app/src/test/java/com/autoclick/app/DiagnosticsTest.kt`
- Create: `app/src/main/java/com/autoclick/app/Diagnostics.kt` only after the tests fail

**Interfaces:**
- Produce `DiagnosticsMetadata`, `DiagnosticSeverity`, `DiagnosticEvent`, and
  `AppDiagnostics` for later Android and Compose wiring.
- `AppDiagnostics(metadata: DiagnosticsMetadata, clock: () -> String, maxEvents: Int = 100)`
  exposes `record(severity: DiagnosticSeverity, message: String)` and
  `render(): String`.

- [x] **Step 1: Write the failing tests**

Cover these observable behaviors with literal expected values:

```kotlin
@Test
fun renderIncludesApkAndDeviceMetadataAndEvents() {
    val diagnostics = AppDiagnostics(
        metadata = DiagnosticsMetadata(
            applicationId = "com.autoclick.app.debug",
            versionName = "1.0.0",
            versionCode = 1L,
            releaseChannel = "development",
            androidRelease = "16",
            sdkInt = 37,
            manufacturer = "Example",
            model = "Phone",
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
        ),
        clock = { "2026-08-19T12:00:00Z" },
    )

    diagnostics.record(DiagnosticSeverity.ERROR, "Could not open release page")

    assertEquals(
        """
        Auto Click diagnostic export
        Exported at: 2026-08-19T12:00:00Z
        Application ID: com.autoclick.app.debug
        Version name: 1.0.0
        Version code: 1
        Release channel: development
        Android release: 16
        Android SDK: 37
        Manufacturer: Example
        Model: Phone
        Supported ABIs: arm64-v8a, armeabi-v7a

        Recent app events:
        2026-08-19T12:00:00Z ERROR Could not open release page
        """.trimIndent(),
        diagnostics.render(),
    )
}
```

Also add focused tests for:

- a message with newlines, a long payload, and a URL query/fragment becoming one
  bounded line with only `https://github.com/example/app/releases`;
- the oldest event being evicted when the configured maximum is exceeded;
- blank metadata and a null-like ABI fixture being rendered as `unknown`;
- an empty event buffer still rendering the metadata section.

- [x] **Step 2: Run the focused test and verify a correct failure**

Run:

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest --tests com.autoclick.app.DiagnosticsTest
```

Expected: compilation/test failure because `Diagnostics.kt` and its contract do
not exist yet. Fix only test syntax or setup errors if needed; do not add
production behavior before the intended failure.

- [x] **Step 3: Commit the red tests**

```bash
git add app/src/test/java/com/autoclick/app/DiagnosticsTest.kt
git commit -m "test: define diagnostics export contract"
```

### Task 2: Implement the bounded diagnostics recorder

**Files:**
- Create: `app/src/main/java/com/autoclick/app/Diagnostics.kt`
- Test: `app/src/test/java/com/autoclick/app/DiagnosticsTest.kt`

**Interfaces:**
- `DiagnosticsMetadata` is immutable and contains the labeled APK/device fields.
- `DiagnosticSeverity` has `INFO`, `WARNING`, and `ERROR`.
- `AppDiagnostics.record` normalizes messages, redacts URLs, bounds event
  length, and evicts oldest events under a synchronized lock.
- `AppDiagnostics.render` produces the plain-text export format from the spec.

- [x] **Step 1: Implement only the behavior required by the red tests**

Use a synchronized mutable list internally. Normalize metadata and messages
with one shared bounded single-line helper. Redact `http` and `https` URLs by
parsing each URL and rebuilding only scheme, authority, and path; if parsing
fails, replace the URL with `[redacted-url]`. Do not include preset data.

- [x] **Step 2: Run the focused tests and verify they pass**

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest --tests com.autoclick.app.DiagnosticsTest
```

- [x] **Step 3: Run the complete JVM test suite**

```bash
./gradlew :app:testDebugUnitTest
```

- [x] **Step 4: Commit the working diagnostics slice**

```bash
git add app/src/main/java/com/autoclick/app/Diagnostics.kt \
  app/src/test/java/com/autoclick/app/DiagnosticsTest.kt
git commit -m "feat: add bounded app diagnostics recorder"
```

### Task 3: Add Android metadata and process-level event ownership

**Files:**
- Modify: `app/src/main/java/com/autoclick/app/Diagnostics.kt`
- Modify: `app/src/main/java/com/autoclick/app/MainApplication.kt`
- Create: `app/src/test/java/com/autoclick/app/AndroidDiagnosticsMetadataTest.kt` only if
  the pure metadata adapter exposes additional normalizing behavior

**Interfaces:**
- Add `AndroidDiagnosticsMetadata.collect(context: Context): DiagnosticsMetadata`
  as the Android boundary.
- `MainApplication` owns one `val diagnostics` instance for the process and
  records a bounded startup event.

- [x] **Step 1: Add null-safe Android metadata collection**

Read package version information from `PackageManager`, use `Build.VERSION`,
`Build.MANUFACTURER`, `Build.MODEL`, and `Build.SUPPORTED_ABIS`, and convert
unavailable/blank values to `unknown`. Use the generated `BuildConfig` fields
for application ID, version name, and release channel where appropriate.

- [x] **Step 2: Wire `MainApplication.diagnostics`**

Create the recorder in `onCreate` after `super.onCreate()`. Keep collection
failures isolated so application startup and ordinary Compose construction do
not depend on optional diagnostic data.

- [x] **Step 3: Run tests and compile the Android source**

```bash
./gradlew :app:testDebugUnitTest :app:compileDebugKotlin
```

- [x] **Step 4: Review the diff and commit**

```bash
git diff --check
git diff --stat
git add app/src/main/java/com/autoclick/app/Diagnostics.kt \
  app/src/main/java/com/autoclick/app/MainApplication.kt
git commit -m "feat: collect device and APK diagnostics"
```

### Task 4: Wire export and manual update actions into the main screen

**Files:**
- Modify: `app/src/main/java/com/autoclick/app/MainActivity.kt`
- Modify: `app/src/main/java/com/autoclick/app/MainScreenComponents.kt` only if a
  reusable developer action row is needed
- Test: existing JVM suite; add Compose tests only if the current test harness
  can exercise `AutoClickScreen` without introducing test-only Android coupling

**Interfaces:**
- Use the existing `CreateDocument` launcher pattern with MIME type `text/plain`.
- Export filename is a sanitized timestamp-based name such as
  `autoclick-log-2026-08-19T120000Z.txt`.
- The update button launches `Intent.ACTION_VIEW` for
  `Uri.parse(BuildConfig.RELEASE_PAGE_URL)`.

- [x] **Step 1: Add a collapsed Developer tools section**

Place it after the permissions section and before presets. Add accessible
`TextButton` actions labeled `Export app log…` and `Check for updates`, plus
short explanatory text that the release page is where the user manually
chooses an APK.

- [x] **Step 2: Connect export state to SAF**

Hold the rendered diagnostics text while the picker is open. On a non-null URI,
write UTF-8 text and report success through `statusMsg`; on a null URI do
nothing; on write failure report a bounded user-readable error and record the
failure event.

- [x] **Step 3: Connect update navigation**

Record the attempted update check and call `startActivity` with the configured
release-page URI. Catch `ActivityNotFoundException` (and the narrow runtime
failure needed for malformed handlers) and report the failure without crashing.

- [x] **Step 4: Run JVM tests and Android compile**

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

- [x] **Step 5: Commit the end-to-end UI slice**

```bash
git diff --check
git add app/src/main/java/com/autoclick/app/MainActivity.kt \
  app/src/main/java/com/autoclick/app/MainScreenComponents.kt
git commit -m "feat: add diagnostics export and update check actions"
```

### Task 5: Update product and release documentation

**Files:**
- Modify: `README.md`
- Modify: `docs/releasing.md`
- Modify: `replit.md` only if the stack, structure, or architecture references
  materially changed

- [x] **Step 1: Document user-visible behavior**

Add the two actions to the feature list and explain that exported logs contain
bounded app-owned events plus device/APK metadata, not preset contents or
system-wide logcat. Explain that update checking opens GitHub Releases and
manual APK installation remains the user's action.

- [x] **Step 2: Reconcile all release statements**

Replace only statements that say the app has no update action; keep statements
that say it does not fetch or parse `app-release.json`. Ensure release-page URL
derivation remains documented as the existing `BuildConfig` source.

- [x] **Step 3: Run formatting and repository checks**

```bash
source .bin/env.sh
./gradlew check :app:assembleDebug
git diff --check
```

- [x] **Step 4: Commit documentation**

```bash
git add README.md docs/releasing.md replit.md
git commit -m "docs: describe diagnostics export and update checks"
```

### Task 6: Final verification and handoff

- [x] **Step 1: Run the complete local verification gate**

```bash
source .bin/env.sh
./gradlew check :app:assembleDebug
```

- [x] **Step 2: Inspect final status and commit history**

```bash
git diff --check
git status --short
git log --oneline -6
```

Expected: no uncommitted changes, all requested slices committed, and no
secret-bearing or ignored build output staged.

- [x] **Step 3: Restart the configured workflow if the project exposes one**

Use the existing workflow only; do not create a duplicate service. Refresh
workflow logs and confirm there are no new startup errors.