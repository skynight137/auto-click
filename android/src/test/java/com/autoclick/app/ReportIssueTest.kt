package com.autoclick.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ReportIssueTest {
    @Test
    fun reportIssueUrlOpensBugFormWithEnvironmentPrefilled() {
        assertEquals(
            "https://github.com/xi-mobiles/auto-click/issues/new" +
                "?template=bug_report.yml" +
                "&environment=Auto%20Click%201.2.2%0ADevice%3A%20Redmi%20Note%209%0AAndroid%3A%2012",
            ReportIssue.url(
                versionName = "1.2.2",
                device = "Redmi Note 9",
                androidVersion = "12",
            ),
        )
    }

    @Test
    fun reportIssueActionHasVisibleLabel() {
        assertEquals("Report Issues", ReportIssue.label)
    }
}
