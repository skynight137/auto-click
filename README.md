# Auto Click

Auto Click is an Android tap-automation app. It uses Android's
`AccessibilityService` to perform user-configured taps, gesture paths, and
system-navigation actions while another app is in the foreground.

The app does not read on-screen content or provide an online account service.
Tap coordinates, timing, and preset configuration stay on the device unless
the user explicitly exports a preset file.

## Features

- Record tap points and gesture paths with the floating accessibility overlay.
- Configure hold duration, action delay, repetitions, loop count, or a
  stop-after duration.
- Run a click sequence forever or for a bounded number of loops.
- Add optional timing jitter for interval, duration, and radius.
- Use a draggable floating control button while an automation session runs.
- Open another installed launcher app from the overlay app picker.
- Add system-navigation actions such as Back, Home, Notifications, and Recents.
- Save, rename, delete, import, and export JSON presets.
- Choose system, light, or dark appearance and personalize the interface.
- Detect common OEM background-start settings and provide battery/autostart
  guidance.
- Export a bounded app-owned diagnostic log and open the GitHub Releases page for
  manual updates.

## Permissions and privacy

Auto Click requires the Android Accessibility Service permission so it can call
`dispatchGesture()`. It also uses vibration, notifications, foreground-service,
and battery-optimization permissions for the floating control and reliable
background execution.

The accessibility-service configuration explicitly disables window-content
retrieval and only subscribes to window-state changes. Auto Click does not read
screen text or collect personal data. The manifest does not request Internet
access; OEM settings and launcher-app discovery are handled on-device.

Preset JSON files exported through Android's file picker can contain tap
coordinates, timing values, action types, and selected package names. Protect
exported files if they contain sensitive workflow information.

The optional app log export contains bounded app-owned events plus device and APK
metadata. It does not include preset contents, tap coordinates, credentials, or
system-wide logcat. Export is explicit and stays in memory until the user saves
the text file through Android's file picker.

## Requirements

For users:

- Android 8.0 or newer (API 26+).
- Accessibility Service enabled for Auto Click.
- Battery optimization exemption recommended for long-running automation.

For development:

- JDK 24.
- Android SDK platform 37.
- Android SDK Build Tools installed and available to Gradle.
- Node.js and npm for release tooling.

## Build and run

Clone the repository and build the debug APK:

```bash
./gradlew :android:assembleDebug
```

The debug APK is written to:

```text
android/build/outputs/apk/debug/AutoClick-debug.apk
```

The debug application ID is `com.autoclick.app.debug`. Install it from Android
Studio or with a connected device:

```bash
./gradlew :android:installDebug
```

Development Gradle commands use the persistent daemon for faster repeat runs.

## Verification

For Kotlin/source-only changes, run the focused JVM test task:

```bash
./gradlew :android:testDebugUnitTest
```

The JVM tests cover diagnostics, preset validation, UI helpers, and other pure
application logic. Android instrumentation tests cover accessibility-service
overlay behavior and require an available device or emulator. When a change
affects Android resources, dependency resolution, or packaging, also run the
relevant build task:

```bash
./gradlew :android:assembleDebug
```

Add or update tests alongside behavior changes.

## Releases

Releases use Conventional Commits and semantic-release:

```text
dev  ──> prerelease
main ──> stable release
```

The release pipeline:

1. Calculates the next version from commit messages.
2. Updates `android/gradle.properties` and the changelog.
3. Builds and signs `AutoClick-<version>.apk`.
4. Publishes the APK, detached signature, and release metadata to GitHub.

The app does not contain an automatic updater. The **Check for updates** action
opens the Auto Click GitHub Releases page, where users choose an APK and install
it manually. The **Report Issues** action in Developer tools opens the GitHub
bug form with the app version and device prefilled. `app-release.json` is published metadata for release tooling and
distribution records; the app does not fetch or parse it.

Release builds require the configured Android signing keystore and release
secrets. See [docs/releasing.md](docs/releasing.md) for the complete release
process and local verification commands.

The release repository is declared by `release.repository` in
`gradle.properties`.

## Contributing

Development happens on the `dev` branch. For substantial changes, open an issue
before implementation, keep commits focused, use Conventional Commit messages,
and include tests and verification details in the pull request.

See [CONTRIBUTING.md](CONTRIBUTING.md) for the contribution guidelines.

## License

See [LICENSE](LICENSE).