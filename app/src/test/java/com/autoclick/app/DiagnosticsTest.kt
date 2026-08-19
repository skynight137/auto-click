package com.autoclick.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsTest {
    @Test
    fun renderIncludesApkAndDeviceMetadataAndEvents() {
        val diagnostics =
            AppDiagnostics(
                metadata =
                    DiagnosticsMetadata(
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

        val rendered = diagnostics.render()

        assertTrue(rendered.contains("Auto Click diagnostic export"))
        assertTrue(rendered.contains("Application ID: com.autoclick.app.debug"))
        assertTrue(rendered.contains("Version name: 1.0.0"))
        assertTrue(rendered.contains("Version code: 1"))
        assertTrue(rendered.contains("Release channel: development"))
        assertTrue(rendered.contains("Android release: 16"))
        assertTrue(rendered.contains("Android SDK: 37"))
        assertTrue(rendered.contains("Manufacturer: Example"))
        assertTrue(rendered.contains("Model: Phone"))
        assertTrue(rendered.contains("Supported ABIs: arm64-v8a, armeabi-v7a"))
        assertTrue(rendered.contains("2026-08-19T12:00:00Z ERROR Could not open release page"))
    }

    @Test
    fun recordNormalizesLongMultilineMessageAndRedactsUrlQueryAndFragment() {
        val diagnostics =
            AppDiagnostics(
                metadata = testMetadata(),
                clock = { "2026-08-19T12:00:00Z" },
            )

        diagnostics.record(
            DiagnosticSeverity.INFO,
            "first line\nsecond line https://github.com/example/app/releases?token=secret#details " +
                "x".repeat(500),
        )

        val eventLine = diagnostics.render().substringAfter("INFO ")

        assertFalse(eventLine.contains('\n'))
        assertTrue(eventLine.contains("https://github.com/example/app/releases"))
        assertFalse(eventLine.contains("token=secret"))
        assertFalse(eventLine.contains("#details"))
        assertTrue(eventLine.length <= AppDiagnostics.MAX_EVENT_LINE_LENGTH)
    }

    @Test
    fun recordEvictsOldestEventWhenMaximumIsExceeded() {
        val diagnostics =
            AppDiagnostics(
                metadata = testMetadata(),
                clock = { "2026-08-19T12:00:00Z" },
                maxEvents = 2,
            )

        diagnostics.record(DiagnosticSeverity.INFO, "first")
        diagnostics.record(DiagnosticSeverity.INFO, "second")
        diagnostics.record(DiagnosticSeverity.INFO, "third")

        val rendered = diagnostics.render()

        assertFalse(rendered.contains("INFO first"))
        assertTrue(rendered.contains("INFO second"))
        assertTrue(rendered.contains("INFO third"))
    }

    @Test
    fun renderUsesUnknownForBlankMetadataAndMissingAbis() {
        val diagnostics =
            AppDiagnostics(
                metadata =
                    DiagnosticsMetadata(
                        applicationId = "",
                        versionName = " ",
                        versionCode = 0L,
                        releaseChannel = "",
                        androidRelease = null,
                        sdkInt = 0,
                        manufacturer = "",
                        model = " ",
                        supportedAbis = emptyList(),
                    ),
                clock = { "2026-08-19T12:00:00Z" },
            )

        val rendered = diagnostics.render()

        assertTrue(rendered.contains("Application ID: unknown"))
        assertTrue(rendered.contains("Version name: unknown"))
        assertTrue(rendered.contains("Version code: unknown"))
        assertTrue(rendered.contains("Release channel: unknown"))
        assertTrue(rendered.contains("Android release: unknown"))
        assertTrue(rendered.contains("Android SDK: unknown"))
        assertTrue(rendered.contains("Manufacturer: unknown"))
        assertTrue(rendered.contains("Model: unknown"))
        assertTrue(rendered.contains("Supported ABIs: unknown"))
    }

    @Test
    fun renderIncludesMetadataWhenNoEventsHaveBeenRecorded() {
        val diagnostics =
            AppDiagnostics(
                metadata = testMetadata(),
                clock = { "2026-08-19T12:00:00Z" },
            )

        val rendered = diagnostics.render()

        assertTrue(rendered.contains("Recent app events:"))
        assertFalse(rendered.contains("INFO"))
        assertFalse(rendered.contains("ERROR"))
    }

    private fun testMetadata() =
        DiagnosticsMetadata(
            applicationId = "com.autoclick.app.debug",
            versionName = "1.0.0",
            versionCode = 1L,
            releaseChannel = "development",
            androidRelease = "16",
            sdkInt = 37,
            manufacturer = "Example",
            model = "Phone",
            supportedAbis = listOf("arm64-v8a"),
        )
}
