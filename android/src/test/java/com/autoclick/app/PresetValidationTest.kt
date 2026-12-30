package com.autoclick.app

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
            ),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsNonNumericGestureOverrideInsteadOfUsingDefault() {
        PresetStore.parseJsonString(
            validPresetJson()
                .replace(
                    "\"path\": []",
                    "\"holdDurationMs\": \"not-a-duration\", \"path\": []",
                ),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsNonNumericGestureRepetitionsInsteadOfUsingDefault() {
        PresetStore.parseJsonString(
            validPresetJson()
                .replace(
                    "\"type\": \"tap\",",
                    "\"type\": \"tap\", \"repetitions\": \"not-a-count\",",
                ),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsPresentPathWithTheWrongJsonType() {
        PresetStore.parseJsonString(validPresetJson().replace("\"path\": []", "\"path\": {}"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsPresentSecondPathWithTheWrongJsonType() {
        PresetStore.parseJsonString(validPresetJson().replace("\"path2\": []", "\"path2\": {}"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsRepetitionsThatOverflowTheGestureModel() {
        PresetStore.parseJsonString(
            validPresetJson()
                .replace(
                    "\"type\": \"tap\",",
                    "\"type\": \"tap\", \"repetitions\": 4294967297,",
                ),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun importReaderRejectsInputOverTheConfiguredByteLimit() {
        val oversized =
            ByteArrayInputStream(ByteArray(PresetStore.MAX_IMPORT_BYTES + 1) { 'x'.code.toByte() })

        PresetStore.readImportText(oversized)
    }

    @Test
    fun validPresetKeepsExplicitlyHiddenGestureMarkers() {
        val parsed = PresetStore.parseJsonString(validPresetJson(gesturesVisible = false)).single()

        assertFalse(parsed.gesturesVisible)
        assertEquals("tap", parsed.gestures.single().type)
    }

    @Test(expected = IllegalArgumentException::class)
    fun configConversionRejectsNegativeLoopCountInsteadOfClampingIt() {
        val invalid = PresetStore.parseJsonString(validPresetJson()).single().copy(loopCount = "-1")

        invalid.toClickConfig()
    }

    @Test
    fun overlayGestureRollsBackMarkerWhenServiceRegistrationFails() {
        var removedId: String? = null

        val result =
            addOverlayGesture(
                addMarker = { "marker-1" },
                buildGesture = { id -> ClickGesture(id = id, x = 10f, y = 10f) },
                addGesture = { false },
                removeMarker = { removedId = it },
            )

        assertNull(result)
        assertEquals("marker-1", removedId)
    }

    @Test
    fun overlayGestureKeepsMarkerWhenServiceRegistrationSucceeds() {
        var removedId: String? = null

        val result =
            addOverlayGesture(
                addMarker = { "marker-1" },
                buildGesture = { id -> ClickGesture(id = id, x = 10f, y = 10f) },
                addGesture = { true },
                removeMarker = { removedId = it },
            )

        assertEquals("marker-1", result)
        assertNull(removedId)
    }

    @Test
    fun presetSwitchRestoresOldMarkersWhenServiceSwitchIsRejected() {
        val synchronizedGestures = mutableListOf<List<String>>()
        var serviceSwitchAttempts = 0

        val switched =
            switchPresetOverlayTransaction(
                currentGestures = listOf("old"),
                nextGestures = listOf("new"),
                syncOverlay = { gestures ->
                    synchronizedGestures += gestures
                    true
                },
                switchService = {
                    serviceSwitchAttempts++
                    false
                },
            )

        assertEquals(PresetSwitchResult.SERVICE_SWITCH_FAILED, switched)
        assertEquals(listOf(listOf("new"), listOf("old")), synchronizedGestures)
        assertEquals(1, serviceSwitchAttempts)
    }

    @Test
    fun presetSwitchDoesNotTouchServiceWhenMarkerSyncFails() {
        var serviceSwitchAttempts = 0

        val switched =
            switchPresetOverlayTransaction(
                currentGestures = listOf("old"),
                nextGestures = listOf("new"),
                syncOverlay = { false },
                switchService = {
                    serviceSwitchAttempts++
                    true
                },
            )

        assertEquals(PresetSwitchResult.MARKER_SYNC_FAILED, switched)
        assertEquals(0, serviceSwitchAttempts)
    }

    @Test
    fun initialOverlayFailureStopsTheSession() {
        var stopAttempts = 0

        val ready =
            ensureOverlayReady(
                syncOverlay = { false },
                stopSession = { stopAttempts++ },
            )

        assertFalse(ready)
        assertEquals(1, stopAttempts)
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
        """
            .trimIndent()
}
