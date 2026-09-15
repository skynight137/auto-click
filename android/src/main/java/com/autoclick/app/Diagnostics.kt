package com.autoclick.app

import java.net.URI

data class DiagnosticsMetadata(
    val applicationId: String?,
    val versionName: String?,
    val versionCode: Long?,
    val releaseChannel: String?,
    val androidRelease: String?,
    val sdkInt: Int?,
    val manufacturer: String?,
    val model: String?,
    val supportedAbis: List<String>?,
)

enum class DiagnosticSeverity {
    INFO,
    WARNING,
    ERROR,
}

data class DiagnosticEvent(
    val timestamp: String,
    val severity: DiagnosticSeverity,
    val message: String,
)

class AppDiagnostics(
    private val metadata: DiagnosticsMetadata,
    private val clock: () -> String,
    maxEvents: Int = DEFAULT_MAX_EVENTS,
) {
    private val maxEvents = maxEvents.coerceAtLeast(1)
    private val events = ArrayDeque<DiagnosticEvent>()

    fun record(severity: DiagnosticSeverity, message: String) {
        synchronized(events) {
            events.addLast(
                DiagnosticEvent(
                    timestamp = normalize(clock()),
                    severity = severity,
                    message = normalize(message),
                )
            )
            while (events.size > maxEvents) {
                events.removeFirst()
            }
        }
    }

    fun render(): String =
        synchronized(events) {
            buildString {
                    appendLine("Auto Click diagnostic export")
                    appendLine("Exported at: ${normalize(clock())}")
                    appendLine("Application ID: ${metadata.applicationId.displayValue()}")
                    appendLine("Version name: ${metadata.versionName.displayValue()}")
                    appendLine("Version code: ${metadata.versionCode.displayValue()}")
                    appendLine("Release channel: ${metadata.releaseChannel.displayValue()}")
                    appendLine("Android release: ${metadata.androidRelease.displayValue()}")
                    appendLine("Android SDK: ${metadata.sdkInt.displayValue()}")
                    appendLine("Manufacturer: ${metadata.manufacturer.displayValue()}")
                    appendLine("Model: ${metadata.model.displayValue()}")
                    appendLine("Supported ABIs: ${metadata.supportedAbis.displayValue()}")
                    appendLine()
                    appendLine("Recent app events:")
                    events.forEach { event ->
                        appendLine("${event.timestamp} ${event.severity} ${event.message}")
                    }
                }
                .trimEnd()
        }

    private fun String?.displayValue(): String = normalize(this)

    private fun Long?.displayValue(): String =
        if (this == null || this <= 0L) "unknown" else toString()

    private fun Int?.displayValue(): String =
        if (this == null || this <= 0) "unknown" else toString()

    private fun List<String>?.displayValue(): String =
        this.orEmpty()
            .mapNotNull { normalize(it).takeUnless { value -> value == "unknown" } }
            .joinToString(", ")
            .ifBlank { "unknown" }

    private fun normalize(value: String?): String {
        val singleLine =
            value
                ?.replace(URL_PATTERN) { match -> sanitizeUrl(match.value) }
                ?.replace(Regex("\\s+"), " ")
                ?.trim()
                .orEmpty()
        return singleLine.ifBlank { "unknown" }.take(MAX_MESSAGE_LENGTH)
    }

    private fun sanitizeUrl(value: String): String {
        return try {
            val uri = URI(value)
            val scheme = uri.scheme?.lowercase()
            val host = uri.host
            if (scheme == null || host.isNullOrBlank()) {
                "[redacted-url]"
            } else {
                buildString {
                    append(scheme)
                    append("://")
                    if (host.contains(':')) append("[$host]") else append(host)
                    if (uri.port != -1) append(":${uri.port}")
                    append(uri.rawPath.orEmpty())
                }
            }
        } catch (_: Exception) {
            "[redacted-url]"
        }
    }

    companion object {
        const val MAX_EVENT_LINE_LENGTH = 320
        private const val DEFAULT_MAX_EVENTS = 100
        private const val MAX_MESSAGE_LENGTH = 240
        private val URL_PATTERN = Regex("https?://[^\\s]+", RegexOption.IGNORE_CASE)
    }
}
