# Auto Click - Project Context

Short, implementation-focused context for working in this repository. Keep
product behavior, requirements, release instructions, and contribution policy
in their canonical documents instead of duplicating them here.

## Canonical references

- Product scope, permissions, requirements, build, and verification:
  [[README]]
- Documentation index: [[docs/README]]
- Release automation and signing: [[docs/releasing]]
- Contribution workflow: [[CONTRIBUTING]]
- Replit environment and workflows: [[.replit]]

## Stack

- **Platform:** Android application, module [[app]]
- **Language:** Kotlin; Gradle Kotlin DSL
- **UI:** Jetpack Compose with Material 3
- **Application ID:** `com.autoclick.app`; debug ID is
  `com.autoclick.app.debug`
- **UI state:** Compose state with AndroidX lifecycle APIs where needed
- **Automation:** Android `AccessibilityService` with
  `dispatchGesture()`
- **Overlay control:** foreground `FloatingButtonService` using the accessibility
  overlay window token
- **Preset storage:** local Android preferences with JSON import/export through
  the Storage Access Framework
- **Updates:** manual APK installation from GitHub Releases
- **Testing:** JVM tests under
  [[android/src/test/java/com/autoclick/app]], plus Android instrumentation tests
  under [[android/src/androidTest/java/com/autoclick/app]]
- **Dependency and plugin source of truth:** [[gradle/libs.versions.toml]]
- **Module/build configuration:** [[settings.gradle.kts]] and
  [[android/build.gradle.kts]]

Use [[README#Requirements|development requirements]] for supported JDK, Android
SDK, and tooling versions. Do not maintain a second version list here.

## Project structure

```text
AutoClick/
├── android/
│   ├── src/main/
│   │   ├── AndroidManifest.xml
│   │   ├── java/com/autoclick/app/
│   │   │   ├── MainActivity.kt
│   │   │   ├── MainApplication.kt
│   │   │   ├── AutoClickService.kt
│   │   │   ├── FloatingButtonService.kt
│   │   │   ├── gesture and overlay helpers
│   │   │   └── Compose screens and preset models
│   │   └── res/
│   │       ├── drawable*/
│   │       ├── mipmap*/
│   │       ├── values/
│   │       └── xml/accessibility_service_config.xml
│   ├── src/test/java/com/autoclick/app/
│   │   └── JVM tests for diagnostics, presets, and UI helpers
│   ├── src/androidTest/java/com/autoclick/app/
│   │   └── instrumentation tests for accessibility-service overlays
│   ├── gradle.properties
│   ├── build.gradle.kts
│   └── proguard-rules.pro
├── .github/
│   ├── scripts/
│   └── workflows/
├── docs/
├── gradle/libs.versions.toml
├── scripts/
├── build.gradle.kts
├── settings.gradle.kts
├── package.json
└── README.md
```

### Where changes belong

- **Main UI and entry point:** [[android/src/main/java/com/autoclick/app/MainActivity.kt]]
- **Application setup:** [[android/src/main/java/com/autoclick/app/MainApplication.kt]]
- **Accessibility automation:** [[android/src/main/java/com/autoclick/app/AutoClickService.kt]]
- **Floating controls:** [[android/src/main/java/com/autoclick/app/FloatingButtonService.kt]]
- **Gesture models and timing:** [[android/src/main/java/com/autoclick/app/ClickModels.kt]],
  [[android/src/main/java/com/autoclick/app/GestureRecorder.kt]], and
  [[android/src/main/java/com/autoclick/app/TimingLogic.kt]]
- **Preset persistence and JSON:** [[android/src/main/java/com/autoclick/app/Presets.kt]]
- **Diagnostics and metadata:** [[android/src/main/java/com/autoclick/app/Diagnostics.kt]]
  and [[android/src/main/java/com/autoclick/app/AndroidDiagnosticsMetadata.kt]]
- **Theme and personalization:** [[android/src/main/java/com/autoclick/app/Theme.kt]] and
  [[android/src/main/java/com/autoclick/app/PersonalizationScreen.kt]]
- **Accessibility configuration:** [[android/src/main/res/xml/accessibility_service_config.xml]]
- **Release automation:** [[.releaserc.cjs]], [[.github/workflows/release.yml]],
  and [[.github/release-tooling/prepare-release.sh]]

## Architecture decisions

### 1. Accessibility-driven automation

`AutoClickService` is the only component that dispatches gestures. The Compose
UI records and configures actions, while the service executes them after the
user enables the Android accessibility setting.

**Why:** Android restricts programmatic touch dispatch to accessibility services
and keeps the permission visible and user-controlled.

### 2. Accessibility overlay for floating controls

`FloatingButtonService` hosts the draggable button and control panel through the
accessibility overlay window token. The app does not request
`SYSTEM_ALERT_WINDOW`.

**Why:** the active accessibility service already owns the appropriate overlay
token, avoiding a separate draw-over-other-apps permission.

### 3. Keep screen-content access disabled

The accessibility XML sets `canRetrieveWindowContent` to `false` and narrows
event subscriptions because Auto Click only needs gesture dispatch and
window-state awareness.

**Why:** the app's automation capability does not require reading screen text or
view contents.

### 4. Keep preset data local and user-controlled

Presets are stored locally and can be explicitly exported or imported as JSON
through Android's file picker. The app does not add a server, account, or sync
layer.

**Why:** automation configuration is useful offline and should not leave the
device without an explicit user export.

### 5. Keep build and release policy declarative

Gradle configuration and dependency versions are Kotlin DSL plus the version
catalog. Formatting, lint, packaging, semantic-release, signing, and release
metadata are configured in the existing build/release files.

**Why:** one executable source of truth prevents project context from drifting
away from the build.

## Agents Vault

Agent-owned knowledge base at `.agents/memory/`: consolidated **codebase**
knowledge by topic, indexed in `.agents/memory/MEMORY.md`. Policy: memory holds
codebase facts only; workflow/tooling rules live here in `AGENTS.md`.

## Workflow rules (agent sandbox)

- **Delivery pipeline:** the user installs from their own builds of the
  **pushed** branch — commit to `dev`, CI opens/updates the draft dev→main PR,
  merging cuts a release (semantic-release versions off `feat:` commits).
  Uncommitted working-tree changes are invisible to them no matter what local
  APKs prove. "It's built" ≠ "they have it".
- `git push` fails with "Password authentication is not supported" until
  `gh auth setup-git` has been run once in the session (gh is already
  `gh auth status`-logged-in as the repo owner).
- **Never run `adb`** from this sandbox: `adb devices` auto-starts an adb
  daemon the user keeps dead, and no device is connected here. Delivery to the
  phone is always via git push → their build path.
- Always `./gradlew --no-daemon` (the daemon OOMs this box).
- On a "feature missing from the installed app" report: FIRST check commit
  state (`git ls-files <new files>`, `git log --all -S <symbol>`) — uncommitted
  work cannot be in their build, and APK hash checks prove nothing about
  feature presence. Then rebuild with `./gradlew --no-daemon clean
  :android:assembleDebug` (incremental APKs after enum changes shipped suspect
  sizes: 20.8 MB vs a 13.5 MB clean rebuild) and hand over sha256 + size +
  timestamp to match. Feature presence *inside* an APK is verifiable by
  dex-scanning: `python3 -c "import zipfile; ..."` counting symbol strings
  across `classes*.dex` (`unzip -p | strings` misses symbols living in another
  dex). The user knows their install flow — never lecture it.
- Repo naming note: the Gradle module directory is `android/` (renamed from
  `app/` in 09d5b1f); old docs/commits may still say `app/`. minSdk 26.

## Working rule for future changes

1. Read the relevant canonical reference above before changing documented
   behavior.
2. Keep gesture execution inside the accessibility-service boundary.
3. Preserve the separation between Compose configuration UI, preset storage,
   overlay controls, and gesture execution.
4. For source-only changes, run `:android:testDebugUnitTest`; use broader build
   tasks when resources, dependencies, or packaging are affected.
5. Update this file only when stack, structure, or an architectural decision
   changes; link to other Markdown documents instead of copying their content.

## User preferences

- Feasibility answers: one-word verdict (yes/no/not-without-X) → which
  file:line decides it → smallest change sketch → rough effort. Short bullets,
  no process narration. Capability limits to answer from: see
  `.agents/memory/accessibility-capability-limits.md`.
- Never lecture the user about their own install flow.