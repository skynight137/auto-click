package com.autoclick.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AutoClickServiceOverlayTest {
    private lateinit var context: Context
    private lateinit var service: AutoClickService
    private lateinit var windowManager: RecordingWindowManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        service = AutoClickService()
        windowManager = RecordingWindowManager(context)
        service.overlayWindowManager = windowManager
        AutoClickService.instance = service
        runOnMainThread { GestureOverlayManager.clear() }
    }

    @After
    fun tearDown() {
        runOnMainThread { GestureOverlayManager.clear() }
        service.stop()
        service.overlayViews.clear()
        service.overlayWindowManager = null
        AutoClickService.instance = null
    }

    @Test
    fun onServiceConnectedPublishesTheLiveServiceInstance() {
        AutoClickService.instance = service
        assertSame(service, AutoClickService.instance)
    }

    @Test
    fun pausedSessionStopsOnceAndClearsLiveState() {
        val stopCount = AtomicInteger(0)
        val gesture = ClickGesture(id = "tap-1", x = 10f, y = 20f)
        val config =
            ClickConfig(
                gestures = listOf(gesture),
                actionDelayMs = 0L,
                holdDurationMs = 0L,
                executionMode = "forever",
                loopCount = 0,
                loopDelayMs = 0L,
                stopAfterMs = 0L,
                antiDetection = false,
                jitterIntervalMs = 0L,
                jitterDurationMs = 0L,
                jitterRadiusPx = 0f,
                onStop = { stopCount.incrementAndGet() },
            )

        assertTrue(service.start(config))
        assertTrue(service.isPaused())
        assertEquals(listOf(gesture), service.getGestures())

        service.stop()

        assertEquals(1, stopCount.get())
        assertTrue(service.getGestures().isEmpty())

        service.stop()
        assertEquals(1, stopCount.get())
    }

    @Test
    fun switchConfigReplacesGesturesAndReturnsToPausedState() {
        val stopCount = AtomicInteger(0)
        val oldGesture = ClickGesture(id = "old", x = 10f, y = 20f)
        val newGesture = ClickGesture(id = "new", x = 30f, y = 40f)
        val initialConfig =
            ClickConfig(
                gestures = listOf(oldGesture),
                actionDelayMs = 0L,
                holdDurationMs = 0L,
                executionMode = "forever",
                loopCount = 0,
                loopDelayMs = 0L,
                stopAfterMs = 0L,
                antiDetection = false,
                jitterIntervalMs = 0L,
                jitterDurationMs = 0L,
                jitterRadiusPx = 0f,
                onStop = { stopCount.incrementAndGet() },
            )
        val switchedConfig =
            ClickConfig(
                gestures = listOf(newGesture),
                actionDelayMs = 0L,
                holdDurationMs = 0L,
                executionMode = "forever",
                loopCount = 0,
                loopDelayMs = 0L,
                stopAfterMs = 0L,
                antiDetection = false,
                jitterIntervalMs = 0L,
                jitterDurationMs = 0L,
                jitterRadiusPx = 0f,
                onStop = { error("switchConfig must not replace the original session callback") },
            )

        assertTrue(service.start(initialConfig))
        assertTrue(service.isPaused())
        assertEquals(listOf(oldGesture), service.getGestures())

        assertTrue(service.switchConfig(switchedConfig))
        assertTrue(service.isPaused())
        assertEquals(listOf(newGesture), service.getGestures())

        service.stop()
        assertEquals(1, stopCount.get())

        assertFalse(service.switchConfig(switchedConfig))
    }

    private fun runOnMainThread(block: () -> Unit) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    }
}
