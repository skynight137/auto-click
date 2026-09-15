package com.autoclick.app

import org.junit.Assert.assertEquals
import org.junit.Test

class FloatingPanelLabelsTest {

    @Test
    fun pausedPauseControlIsLabeledAsStart() {
        assertEquals(
            "Start automatic clicking",
            panelButtonDescription(OverlaySettings.PanelButton.PAUSE, isPaused = true),
        )
    }

    @Test
    fun activePauseControlIsLabeledAsPause() {
        assertEquals(
            "Pause automatic clicking",
            panelButtonDescription(OverlaySettings.PanelButton.PAUSE, isPaused = false),
        )
    }

    @Test
    fun setupControlsExplainThatTheyBuildSteps() {
        assertEquals(
            "Add tap step (does not run yet)",
            panelButtonDescription(OverlaySettings.PanelButton.ADD, isPaused = true),
        )
        assertEquals(
            "Record freehand step",
            panelButtonDescription(OverlaySettings.PanelButton.FREEHAND, isPaused = true),
        )
        assertEquals(
            "Record pinch step",
            panelButtonDescription(OverlaySettings.PanelButton.PINCH, isPaused = true),
        )
    }

    @Test
    fun stopControlIsLabeledAsStop() {
        assertEquals(
            "Stop automatic clicking",
            panelButtonDescription(OverlaySettings.PanelButton.STOP, isPaused = false),
        )
    }
}
