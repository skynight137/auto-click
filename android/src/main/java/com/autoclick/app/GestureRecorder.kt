package com.autoclick.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.hypot

/**
 * Records a single freehand-drawn gesture: a full-screen touchable overlay captures the user's
 * finger stroke, previews it live, then hands the sampled path back to the caller (see [start]) so
 * it can be turned into a "freehand" [ClickGesture] (via [GestureOverlayManager.addFreehand]
 * + [AutoClickService.addGesture]).
 *
 * A singleton (like [GestureOverlayManager]) since only one recording can ever be in progress at a
 * time, and [FloatingButtonService] needs a stable handle to force-cancel it in `onDestroy()`
 * without holding a reference.
 *
 * Rendered as TYPE_ACCESSIBILITY_OVERLAY windows — same permission-exempt type used everywhere else
 * in this app — so recording never requires "Display over other apps".
 */
object GestureRecorder {

    /**
     * Minimum on-screen distance (dp) between recorded samples — keeps the path compact without
     * losing its shape.
     */
    private const val SAMPLE_MIN_DP = 4f
    /**
     * A stroke shorter than this (dp, straight-line start-to-end span) is treated as an accidental
     * tap, not a gesture.
     */
    private const val MIN_PATH_DP = 24f

    private var drawSurface: DrawSurface? = null
    private var drawParams: WindowManager.LayoutParams? = null
    private var bannerRoot: View? = null
    private var bannerParams: WindowManager.LayoutParams? = null

    private var onRecorded: ((path: List<Pair<Float, Float>>, durationMs: Long) -> Unit)? = null
    private var onCancelled: (() -> Unit)? = null

    /**
     * Set instead of [drawSurface] while recording a two-finger "pinch" gesture — see [startPinch].
     */
    private var pinchSurface: PinchDrawSurface? = null
    private var onPinchRecorded:
        ((
            path1: List<Pair<Float, Float>>,
            path2: List<Pair<Float, Float>>,
            durationMs: Long,
        ) -> Unit)? =
        null

    fun isActive(): Boolean = drawSurface != null || pinchSurface != null

    /**
     * Shows the full-screen recording surface. [onRecorded] fires with the sampled
     * absolute-screen-coordinate path and the real elapsed draw time once the user lifts their
     * finger after a long-enough stroke; [onCancelled] fires instead for a too-short stroke or an
     * explicit Cancel tap. No-ops (does not replace the active recording) if a recording is already
     * in progress.
     */
    fun start(
        context: Context,
        onRecorded: (path: List<Pair<Float, Float>>, durationMs: Long) -> Unit,
        onCancelled: () -> Unit,
    ) {
        if (isActive()) return
        this.onRecorded = onRecorded
        this.onCancelled = onCancelled

        val minDistPx = dp(context, SAMPLE_MIN_DP)
        val minPathPx = dp(context, MIN_PATH_DP)

        val surface =
            DrawSurface(
                context = context,
                minSampleDistPx = minDistPx,
                onFinish = { path, durationMs ->
                    val spanPx = pathSpanPx(path)
                    if (path.size >= 2 && spanPx >= minPathPx) {
                        teardown()
                        onRecorded(path, durationMs)
                    } else {
                        teardown()
                        onCancelled()
                    }
                },
                onCancel = {
                    teardown()
                    onCancelled()
                },
            )

        val params =
            WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    // Deliberately touchable (no FLAG_NOT_TOUCHABLE) and focusable —
                    // this window's entire purpose is to capture the drawing finger
                    // stroke. It's shown only while actively recording, so briefly
                    // owning full-screen touch input is expected and transient.
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT,
                )
                .apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = 0
                    y = 0
                }
        // Only mark this recorder "active" (drawSurface != null) once the surface has
        // actually attached. If the service is null (not connected) or addOverlayView
        // fails, isActive() must stay false, or a failed start would permanently block
        // every future recording attempt until the app restarts — nothing else ever
        // clears drawSurface in that case, since teardown() is otherwise only reached
        // from this surface's own onFinish/onCancel callbacks, which can't fire for a
        // view that was never attached to receive touch events.
        val attached = AutoClickService.instance?.addOverlayView(surface, params) ?: false
        if (!attached) {
            this.onRecorded = null
            this.onCancelled = null
            onCancelled()
            return
        }
        drawSurface = surface
        drawParams = params

        showBanner(context)
    }

    /**
     * Shows the full-screen recording surface for a "pinch" (two simultaneous fingers).
     * [onRecorded] fires with both fingers' sampled absolute-screen-coordinate paths and the real
     * elapsed draw time once BOTH fingers have lifted after each moved a long-enough distance;
     * [onCancelled] fires instead for a single-finger attempt, a too-short stroke, or an explicit
     * Cancel tap. No-ops if a recording is already in progress.
     */
    fun startPinch(
        context: Context,
        onRecorded:
            (
                path1: List<Pair<Float, Float>>,
                path2: List<Pair<Float, Float>>,
                durationMs: Long,
            ) -> Unit,
        onCancelled: () -> Unit,
    ) {
        if (isActive()) return
        this.onPinchRecorded = onRecorded
        this.onCancelled = onCancelled

        val minDistPx = dp(context, SAMPLE_MIN_DP)
        val minPathPx = dp(context, MIN_PATH_DP)

        val surface =
            PinchDrawSurface(
                context = context,
                minSampleDistPx = minDistPx,
                minPathPx = minPathPx,
                onFinish = { path1, path2, durationMs ->
                    teardown()
                    onRecorded(path1, path2, durationMs)
                },
                onCancel = {
                    teardown()
                    onCancelled()
                },
            )

        val params =
            WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT,
                )
                .apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = 0
                    y = 0
                }
        // See the matching comment in start() — only mark this recorder "active"
        // (pinchSurface != null) once the surface has actually attached, or a failed
        // attach (null/disconnected service) would permanently block every future
        // pinch recording until the app restarts.
        val attached = AutoClickService.instance?.addOverlayView(surface, params) ?: false
        if (!attached) {
            this.onPinchRecorded = null
            this.onCancelled = null
            onCancelled()
            return
        }
        pinchSurface = surface
        drawParams = params

        showBanner(context, "Touch and drag with two fingers — lift both to finish")
    }

    /**
     * Force-tears-down an in-progress recording WITHOUT firing [onCancelled] — for use from a
     * hosting service's onDestroy().
     */
    fun cancel() {
        if (!isActive()) return
        teardown()
    }

    private fun teardown() {
        drawSurface?.let { AutoClickService.instance?.removeOverlayView(it) }
        drawSurface = null
        pinchSurface?.let { AutoClickService.instance?.removeOverlayView(it) }
        pinchSurface = null
        drawParams = null
        bannerRoot?.let { AutoClickService.instance?.removeOverlayView(it) }
        bannerRoot = null
        bannerParams = null
        onRecorded = null
        onPinchRecorded = null
        onCancelled = null
    }

    /**
     * Small dark instruction strip pinned near the top of the screen, with a tap-to-cancel
     * affordance.
     */
    private fun showBanner(
        context: Context,
        message: String = "Draw your gesture — lift your finger to finish",
    ) {
        val bg = OverlayPalette.PANEL_BG_DARK.toInt()
        val border = OverlayPalette.PANEL_BORDER_DARK.toInt()
        val text = OverlayPalette.PANEL_ICON_DARK.toInt()
        val muted = OverlayPalette.PANEL_STOP_TEXT_DARK.toInt()

        val label =
            TextView(context).apply {
                this.text = message
                setTextColor(text)
                textSize = 13f
            }
        val cancel =
            TextView(context).apply {
                this.text = "CANCEL"
                setTextColor(muted)
                textSize = 13f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setPadding(dp(context, 12).toInt(), 0, 0, 0)
            }
        val root =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background =
                    GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(context, 12f)
                        setColor(bg)
                        setStroke(dp(context, 1f).toInt(), border)
                    }
                setPadding(
                    dp(context, 16).toInt(),
                    dp(context, 10).toInt(),
                    dp(context, 16).toInt(),
                    dp(context, 10).toInt(),
                )
                addView(label)
                addView(cancel)
            }

        val params =
            WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT,
                )
                .apply {
                    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    y = dp(context, 64).toInt()
                }
        // Added AFTER the draw surface so it renders on top and its own
        // Cancel tap is handled here rather than being swallowed as a stroke
        // sample by the full-screen surface beneath it.
        if (AutoClickService.instance?.addOverlayView(root, params) != true) {
            // Banner failed — recording still proceeds but without the on-screen
            // Cancel button. bannerRoot stays null so teardownBanner() is a no-op
            // and doesn't try to remove a view that was never added.
            Log.w(
                "GestureRecorder",
                "addOverlayView failed for banner — recording without cancel button",
            )
            return
        }
        bannerRoot = root
        bannerParams = params

        cancel.setOnClickListener {
            drawSurface?.cancelFromOutside()
            pinchSurface?.cancelFromOutside()
        }
    }

    private fun dp(context: Context, value: Number): Float =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics,
        )
}

/**
 * Largest distance from a path's first point to any of its sampled points (falling back to the
 * straight first-to-last distance) — a shape-agnostic measure of how far a recorded stroke actually
 * travelled, used by both freehand and pinch recording to reject an accidental stationary touch.
 */
private fun pathSpanPx(path: List<Pair<Float, Float>>): Float {
    if (path.size < 2) return 0f
    val (fx, fy) = path.first()
    val (lx, ly) = path.last()
    return path
        .maxOf { (px, py) -> hypot((px - fx).toDouble(), (py - fy).toDouble()) }
        .toFloat()
        .coerceAtLeast(hypot((lx - fx).toDouble(), (ly - fy).toDouble()).toFloat())
}

/**
 * Full-screen touchable view that captures a single finger stroke, live previews it, and reports
 * the sampled absolute-screen-coordinate path plus real elapsed draw time once the finger lifts.
 */
private class DrawSurface(
    context: Context,
    private val minSampleDistPx: Float,
    private val onFinish: (path: List<Pair<Float, Float>>, durationMs: Long) -> Unit,
    private val onCancel: () -> Unit,
) : View(context) {

    private val livePoints = mutableListOf<Pair<Float, Float>>()
    private var startTime = 0L
    private var cancelled = false

    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth =
                TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 5f, resources.displayMetrics)
            color =
                Color.parseColor(
                    "#FFF59E0B",
                ) // amber-500 — live preview only, distinct from any final marker colour
        }
    private val dimPaint =
        Paint().apply {
            color =
                Color.parseColor("#33000000") // faint scrim so the draw surface reads as "active"
        }

    /**
     * Lets the banner's Cancel button end this recording without needing a synthetic touch event.
     */
    fun cancelFromOutside() {
        if (cancelled) return
        cancelled = true
        onCancel()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (cancelled) return true
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                livePoints.clear()
                livePoints.add(event.rawX to event.rawY)
                startTime = System.currentTimeMillis()
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val (lx, ly) = livePoints.last()
                if (
                    hypot((event.rawX - lx).toDouble(), (event.rawY - ly).toDouble()) >=
                        minSampleDistPx
                ) {
                    livePoints.add(event.rawX to event.rawY)
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                livePoints.add(event.rawX to event.rawY)
                val duration = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
                onFinish(livePoints.toList(), duration)
            }
            MotionEvent.ACTION_CANCEL -> {
                onCancel()
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
        if (livePoints.size < 2) return
        val path =
            Path().apply {
                val (fx, fy) = livePoints[0]
                moveTo(fx, fy)
                for (i in 1 until livePoints.size) {
                    val (px, py) = livePoints[i]
                    lineTo(px, py)
                }
            }
        canvas.drawPath(path, paint)
    }
}

/**
 * Full-screen touchable view that captures TWO simultaneous finger strokes (a pinch/zoom gesture),
 * live-previews both, and reports the sampled absolute-screen-coordinate paths plus real elapsed
 * draw time once both fingers have lifted.
 *
 * Since this view is a MATCH_PARENT window pinned at screen origin (0,0) — same as [DrawSurface] —
 * a pointer's local [MotionEvent.getX]/[getY] already equals its absolute screen coordinate, so no
 * [MotionEvent.getRawX] (which only gained a per-pointer-index overload on API 29+) is needed here.
 * Only the first two fingers placed on screen are tracked; any further pointers are ignored so an
 * accidental third touch can't corrupt the recording.
 */
private class PinchDrawSurface(
    context: Context,
    private val minSampleDistPx: Float,
    private val minPathPx: Float,
    private val onFinish:
        (
            path1: List<Pair<Float, Float>>,
            path2: List<Pair<Float, Float>>,
            durationMs: Long,
        ) -> Unit,
    private val onCancel: () -> Unit,
) : View(context) {

    /** Keyed by MotionEvent pointer id, in the order each finger first touched down. */
    private val pointerPaths = LinkedHashMap<Int, MutableList<Pair<Float, Float>>>()
    private var startTime = 0L
    private var cancelled = false
    private var finished = false

    private val paintA =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth =
                TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 5f, resources.displayMetrics)
            color =
                Color.parseColor(
                    "#FFF59E0B",
                ) // amber-500 — finger A, matches DrawSurface's live-preview colour
        }
    private val paintB =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth =
                TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 5f, resources.displayMetrics)
            color =
                Color.parseColor("#FF38BDF8") // sky-400 — finger B, visually distinct from finger A
        }
    private val dimPaint =
        Paint().apply {
            color = Color.parseColor("#33000000")
        }

    /**
     * Lets the banner's Cancel button end this recording without needing a synthetic touch event.
     */
    fun cancelFromOutside() {
        if (cancelled) return
        cancelled = true
        onCancel()
    }

    private fun sample(pointerId: Int, x: Float, y: Float) {
        val list = pointerPaths[pointerId] ?: return
        val (lx, ly) = list.last()
        if (hypot((x - lx).toDouble(), (y - ly).toDouble()) >= minSampleDistPx) {
            list.add(x to y)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (cancelled || finished) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pointerPaths.clear()
                startTime = System.currentTimeMillis()
                val pid = event.getPointerId(0)
                pointerPaths[pid] = mutableListOf(event.getX(0) to event.getY(0))
                invalidate()
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Only the first two fingers are tracked — a third touch is ignored.
                if (pointerPaths.size < 2) {
                    val idx = event.actionIndex
                    val pid = event.getPointerId(idx)
                    pointerPaths[pid] = mutableListOf(event.getX(idx) to event.getY(idx))
                    invalidate()
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    sample(event.getPointerId(i), event.getX(i), event.getY(i))
                }
                invalidate()
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                val pid = event.getPointerId(idx)
                pointerPaths[pid]?.add(event.getX(idx) to event.getY(idx))
            }
            MotionEvent.ACTION_UP -> {
                val pid = event.getPointerId(event.actionIndex)
                pointerPaths[pid]?.add(
                    event.getX(event.actionIndex) to event.getY(event.actionIndex),
                )
                finished = true
                val duration = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
                val paths = pointerPaths.values.toList()
                if (
                    paths.size == 2 &&
                        paths[0].size >= 2 &&
                        paths[1].size >= 2 &&
                        pathSpanPx(paths[0]) >= minPathPx &&
                        pathSpanPx(paths[1]) >= minPathPx
                ) {
                    onFinish(paths[0].toList(), paths[1].toList(), duration)
                } else {
                    // Only one finger was ever placed, or a finger barely moved (accidental
                    // stationary two-finger tap) — not a real pinch/zoom motion.
                    onCancel()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                finished = true
                onCancel()
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
        fun drawFinger(points: List<Pair<Float, Float>>, paint: Paint) {
            if (points.size < 2) return
            val path =
                Path().apply {
                    val (fx, fy) = points[0]
                    moveTo(fx, fy)
                    for (i in 1 until points.size) {
                        val (px, py) = points[i]
                        lineTo(px, py)
                    }
                }
            canvas.drawPath(path, paint)
        }
        val paths = pointerPaths.values.toList()
        paths.getOrNull(0)?.let { drawFinger(it, paintA) }
        paths.getOrNull(1)?.let { drawFinger(it, paintB) }
    }
}
