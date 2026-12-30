package com.autoclick.app

import android.content.Context
import android.view.WindowManager
import android.widget.TextView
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

    @Test
    fun loadedGestureIsEligibleForResumeWithoutAnOverlayMarker() {
        val savedTap = ClickGesture(id = "saved-tap", x = 10f, y = 20f, type = "tap")
        val config =
            ClickConfig(
                gestures = listOf(savedTap),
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
                onStop = {},
            )

        assertTrue(service.start(config))
        assertTrue(service.isPaused())
        assertEquals(listOf(savedTap), service.getGestures())
        assertTrue(service.hasGestures())
    }

    @Test
    fun successfulOverlayAttachTracksTheView() {
        val view = TextView(context)
        val params = overlayParams()

        val attached = runOnMainThread {
            service.addOverlayView(view, params)
        }

        assertTrue(attached)
        assertTrue(windowManager.addedViews.contains(view))
        assertTrue(service.overlayViews.contains(view))

        runOnMainThread { service.removeOverlayView(view) }

        assertFalse(windowManager.addedViews.contains(view))
        assertFalse(service.overlayViews.contains(view))
        assertTrue(windowManager.removedViews.contains(view))
    }

    @Test
    fun failedOverlayAttachDoesNotTrackTheView() {
        windowManager.failOnAddCall = 1
        val view = TextView(context)

        val attached = runOnMainThread {
            service.addOverlayView(view, overlayParams())
        }

        assertFalse(attached)
        assertTrue(windowManager.addedViews.isEmpty())
        assertFalse(service.overlayViews.contains(view))
    }

    @Test
    fun serviceDestroyRemovesEveryTrackedOverlayView() {
        val views = listOf(TextView(context), TextView(context))

        runOnMainThread {
            views.forEach { assertTrue(service.addOverlayView(it, overlayParams())) }
            service.onDestroy()
        }

        assertTrue(windowManager.removedViews.containsAll(views))
        assertTrue(service.overlayViews.isEmpty())
        assertTrue(AutoClickService.instance == null)
    }

    @Test
    fun unchangedMarkerSyncDoesNotReattachExistingMarkers() {
        val gesture = tapGesture("tap")

        assertTrue(runOnMainThread { GestureOverlayManager.sync(context, listOf(gesture)) })
        val addCalls = windowManager.addCallCount

        assertTrue(runOnMainThread { GestureOverlayManager.sync(context, listOf(gesture.copy())) })
        assertEquals(addCalls, windowManager.addCallCount)
        assertEquals(1, GestureOverlayManager.count())
    }

    @Test
    fun changingTheFullGesturePathRebuildsTheMarker() {
        val initialPath =
            listOf(PathPoint(100f, 100f), PathPoint(120f, 120f), PathPoint(140f, 140f))
        val changedPath = initialPath.dropLast(1) + PathPoint(160f, 160f)

        assertTrue(
            runOnMainThread {
                GestureOverlayManager.sync(
                    context,
                    listOf(freehandGesture("freehand", initialPath)),
                )
            },
        )
        val addCalls = windowManager.addCallCount
        val removeCalls = windowManager.removedViews.size

        assertTrue(
            runOnMainThread {
                GestureOverlayManager.sync(
                    context,
                    listOf(freehandGesture("freehand", changedPath)),
                )
            },
        )

        assertTrue(windowManager.addCallCount > addCalls)
        assertTrue(windowManager.removedViews.size > removeCalls)
    }

    @Test
    fun changingTheSecondPinchPathRebuildsTheMarker() {
        val path1 = listOf(PathPoint(100f, 100f), PathPoint(120f, 120f), PathPoint(140f, 140f))
        val initialPath2 =
            listOf(PathPoint(200f, 200f), PathPoint(220f, 220f), PathPoint(240f, 240f))
        val changedPath2 = initialPath2.dropLast(1) + PathPoint(260f, 260f)

        assertTrue(
            runOnMainThread {
                GestureOverlayManager.sync(
                    context,
                    listOf(pinchGesture("pinch", path1, initialPath2)),
                )
            },
        )
        val addCalls = windowManager.addCallCount
        val removeCalls = windowManager.removedViews.size

        assertTrue(
            runOnMainThread {
                GestureOverlayManager.sync(
                    context,
                    listOf(pinchGesture("pinch", path1, changedPath2)),
                )
            },
        )

        assertTrue(windowManager.addCallCount > addCalls)
        assertTrue(windowManager.removedViews.size > removeCalls)
    }

    @Test
    fun failedMarkerAttachClearsPartialOverlayState() {
        windowManager.failOnAddCall = 2

        val result = runOnMainThread {
            GestureOverlayManager.sync(
                context,
                listOf(
                    freehandGesture(
                        "freehand",
                        listOf(PathPoint(100f, 100f), PathPoint(140f, 140f)),
                    ),
                ),
            )
        }

        assertFalse(result)
        assertEquals(0, GestureOverlayManager.count())
        assertTrue(windowManager.addedViews.isEmpty())
        assertEquals(1, windowManager.removedViews.size)
        assertTrue(service.overlayViews.isEmpty())
    }

    private fun overlayParams() =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            android.graphics.PixelFormat.TRANSLUCENT,
        )

    private fun tapGesture(id: String, x: Float = 100f, y: Float = 100f) =
        ClickGesture(id = id, x = x, y = y)

    private fun freehandGesture(id: String, path: List<PathPoint>) =
        ClickGesture(
            id = id,
            x = path.first().x,
            y = path.first().y,
            type = "freehand",
            path = path,
        )

    private fun pinchGesture(id: String, path1: List<PathPoint>, path2: List<PathPoint>) =
        ClickGesture(
            id = id,
            x = path1.first().x,
            y = path1.first().y,
            type = "pinch",
            path = path1,
            path2 = path2,
        )

    private fun <T> runOnMainThread(block: () -> T): T {
        var result: T? = null
        var failure: Throwable? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            try {
                result = block()
            } catch (throwable: Throwable) {
                failure = throwable
            }
        }
        failure?.let { throw it }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }
}
