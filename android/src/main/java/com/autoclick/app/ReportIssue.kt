package com.autoclick.app

import java.net.URLEncoder

/**
 * Builds the prefilled GitHub bug-report form URL for the "Report Issues" action.
 * The `environment` query parameter matches the field id in
 * `.github/ISSUE_TEMPLATE/bug_report.yml`; keep both in sync.
 */
internal object ReportIssue {
    const val label = "Report Issues"

    fun url(versionName: String, device: String, androidVersion: String): String {
        val environment = "Auto Click $versionName\nDevice: $device\nAndroid: $androidVersion"
        return "https://github.com/xi-mobiles/auto-click/issues/new" +
            "?template=bug_report.yml&environment=${encode(environment)}"
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")
}
