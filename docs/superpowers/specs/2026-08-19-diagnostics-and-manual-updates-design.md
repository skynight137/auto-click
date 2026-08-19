# Diagnostics Export and Manual Update Check

## Scope

Add two developer-facing actions to the main Auto Click screen:

1. Export an app-owned diagnostic log containing recent app events, device
   information, and installed APK information.
2. Check for updates by opening the configured GitHub Releases page, where the
   user can choose and manually install an APK.

This change does not add an automatic updater, network client, release-manifest
parser, background polling, or privileged system-log access.

## User experience

The existing main screen gains a compact **Developer tools** section:

- **Export app log…** opens Android's Storage Access Framework save dialog with a
  `.txt` filename. A successful save reports completion in the existing status
  area; cancellation is silent; storage failures report a user-readable error.
- **Check for updates** opens `BuildConfig.RELEASE_PAGE_URL` with
  `Intent.ACTION_VIEW`. If no handler can open the URL, the status area reports
  that the release page could not be opened.

The actions are available without an account, network permission, or additional
runtime permission.

## Diagnostics contract

The diagnostics component owns a bounded in-memory event buffer. Events contain
an ISO-8601 timestamp, severity, and sanitized message. The buffer is
thread-safe and drops the oldest entries when its maximum size is reached.
Messages are single-line and bounded so an accidental long exception or user
value cannot make the exported file unbounded.

The export contains:

- export timestamp;
- application ID;
- version name and version code;
- release channel;
- Android release and SDK level;
- manufacturer and model;
- supported ABI list;
- recent app-owned events.

Device and APK values are represented by an injectable value object so JVM
tests do not depend on Android platform stubs. Null or blank platform values
become `unknown`; free-form values are normalized to one line and bounded.
The export format is plain text with labeled fields and no user preset
contents, tap coordinates, credentials, or system-wide logcat output.

## Data flow and boundaries

`MainApplication` creates the diagnostics recorder for the process. App
components record only meaningful lifecycle and action failures through a small
logger API. The Compose screen requests a snapshot at export time, adds the
current device/APK metadata, and writes the resulting text through the existing
SAF pattern.

The recorder does not persist logs between launches. Export is explicit and
user initiated. The implementation must never log the complete release URL;
when a URL is included in an event, only scheme, host, port, and path are kept.

## Failure handling

- A null or unavailable Android metadata field is rendered as `unknown`.
- An oversized event message is truncated rather than rejected.
- A null SAF URI or missing output stream is treated as a canceled/failed
  export without a crash.
- URI-handler failures for the update button are shown through the existing
  status feedback.
- Diagnostics failures must not prevent ordinary screen construction or app
  startup.

## Testing

JVM unit tests will cover:

- bounded, single-line event messages;
- oldest-event eviction;
- null-safe metadata formatting;
- release URL redaction;
- exported text labels and inclusion of recent events.

The debug build and existing checks remain the release gate. No network or
device-only test is required because update checking intentionally delegates
to Android's URL handler.

## Documentation

Update `README.md` and `docs/releasing.md` to describe the explicit diagnostic
export, its privacy boundary, and the manual release-page update flow. Keep the
existing statement that release metadata is not fetched by the app.