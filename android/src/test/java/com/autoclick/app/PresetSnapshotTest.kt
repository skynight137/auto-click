package com.autoclick.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers [presetSnapshot] — the floating panel's "save as preset" capture of a running session. The
 * riskiest part of that flow isn't the overlay plumbing, it's the ClickConfig (typed numbers) ->
 * ClickPreset (String fields) conversion drifting from what PresetStore.validate/parseJsonString
 * accept, so these tests assert the snapshot survives the exact persistence round-trip the SAVE
 * button performs, including the per-type gesture rules (open_app package, freehand anchor).
 */
class PresetSnapshotTest {

    private fun tapGesture(id: String = "g1") =
        ClickGesture(id = id, x = 120f, y = 640f, name = "Shop", repetitions = 3)

    private fun config() =
        ClickConfig(
            gestures = listOf(tapGesture()),
            actionDelayMs = 100L,
            holdDurationMs = 50L,
            executionMode = "count",
            loopCount = 7,
            loopDelayMs = 0L,
            stopAfterMs = 10_000L,
            antiDetection = true,
            jitterIntervalMs = 20L,
            jitterDurationMs = 10L,
            jitterRadiusPx = 5f,
            defaultRepetitions = 2,
            onStop = {},
        )

    @Test
    fun snapshotMapsConfigFieldsToPresetStrings() {
        val preset = presetSnapshot("Farm Run", config(), listOf(tapGesture()), true)

        assertEquals("Farm Run", preset.name)
        assertEquals("100", preset.actionDelayMs)
        assertEquals("50", preset.holdDurationMs)
        assertEquals("count", preset.executionMode)
        assertEquals("7", preset.loopCount)
        // repeatCount mirrors toClickConfig's defaultRepetitions<->repeatCount pairing, not
        // loopCount — the "+ button stamps new gestures with this" value.
        assertEquals("2", preset.repeatCount)
        assertEquals("10000", preset.stopAfterMs)
        assertTrue(preset.antiDetection)
        assertEquals("20", preset.jitterInterval)
        assertEquals("10", preset.jitterDuration)
        assertEquals("5.0", preset.jitterRadius)
        assertTrue(preset.gesturesVisible)
    }

    @Test
    fun snapshotSurvivesPresetStoreRoundTrip() {
        val gestures =
            listOf(
                tapGesture("g1"),
                ClickGesture(
                    id = "g2",
                    x = 10f,
                    y = 20f,
                    type = "freehand",
                    path = listOf(PathPoint(10f, 20f), PathPoint(60f, 90f)),
                ),
                ClickGesture(
                    id = "g3",
                    x = 0f,
                    y = 0f,
                    type = "open_app",
                    packageName = "com.android.chrome",
                ),
            )
        val preset = presetSnapshot("Round trip", config(), gestures, false)

        val reparsed =
            PresetStore.parseJsonString(PresetStore.toJsonString(listOf(preset))).single()

        assertEquals(preset, reparsed)
    }

    @Test
    fun snapshotPresetConvertsBackToRunningConfig() {
        // Guards the number-format round-trip the switch popup would hit after a save:
        // "5.0" radius, "10000" stop time etc. must all re-parse through toClickConfig.
        val preset = presetSnapshot("Switchable", config(), listOf(tapGesture()), true)

        val config = preset.toClickConfig()

        assertEquals(100L, config.actionDelayMs)
        assertEquals("count", config.executionMode)
        assertEquals(7, config.loopCount)
        assertEquals(2, config.defaultRepetitions)
        assertEquals(5f, config.jitterRadiusPx, 0f)
    }

    @Test
    fun snapshotTrimsPresetName() {
        val preset = presetSnapshot("  Padded  ", config(), listOf(tapGesture()), true)

        assertEquals("Padded", preset.name)
    }

    @Test(expected = IllegalArgumentException::class)
    fun snapshotRejectsBlankNameBeforeProducingAnything() {
        presetSnapshot("   ", config(), listOf(tapGesture()), true)
    }

    @Test(expected = IllegalArgumentException::class)
    fun snapshotRejectsOverlongName() {
        presetSnapshot("n".repeat(101), config(), listOf(tapGesture()), true)
    }
}
