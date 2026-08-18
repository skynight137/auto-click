package com.autoclick.app

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PresetValidationTest {
    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsNegativeCountModeLoopCount() {
        PresetStore.parseJsonString(validPresetJson(loopCount = "-1", executionMode = "count"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsUnknownGestureTypeInsteadOfTurningItIntoATap() {
        PresetStore.parseJsonString(validPresetJson(gestureType = "unexpected"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsFreehandPathWithFewerThanTwoPoints() {
        PresetStore.parseJsonString(
            validPresetJson(
                gestureType = "freehand",
                path = "[{\"x\": 10, \"y\": 10}]",
            )
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun importReaderRejectsInputOverTheConfiguredByteLimit() {
        val oversized =
            ByteArrayInputStream(
                ByteArray(PresetStore.MAX_IMPORT_BYTES + 1) { 'x'.code.toByte() }
            )

        PresetStore.readImportText(oversized)
    }

    @Test
    fun validPresetKeepsExplicitlyHiddenGestureMarkers() {
        val parsed =
            PresetStore.parseJsonString(
                validPresetJson(gesturesVisible = false)
            ).single()

        assertFalse(parsed.gesturesVisible)
        assertEquals("tap", parsed.gestures.single().type)
    }

    @Test(expected = IllegalArgumentException::class)
    fun configConversionRejectsNegativeLoopCountInsteadOfClampingIt() {
        val invalid = PresetStore.parseJsonString(validPresetJson()).single().copy(loopCount = "-1")

        invalid.toClickConfig()
    }

    private fun validPresetJson(
        loopCount: String = "0",
        executionMode: String = "forever",
        gestureType: String = "tap",
        path: String = "[]",
        gesturesVisible: Boolean = true,
    ): String =
        """
        [{
          "name": "Smoke",
          "holdDurationMs": "50",
          "actionDelayMs": "100",
          "repeatCount": "1",
          "executionMode": "$executionMode",
          "loopCount": "$loopCount",
          "stopAfterMs": "10000",
          "antiDetection": false,
          "jitterInterval": "50",
          "jitterDuration": "10",
          "jitterRadius": "5",
          "gesturesVisible": $gesturesVisible,
          "gestures": [{
            "id": "g-1",
            "x": 10,
            "y": 10,
            "type": "$gestureType",
            "path": $path,
            "path2": []
          }]
        }]
        """.trimIndent()
}