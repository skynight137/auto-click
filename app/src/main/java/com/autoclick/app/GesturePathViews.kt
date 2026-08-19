package com.autoclick.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.util.TypedValue
import android.view.View

/**
 * Draws the connecting curve for a recorded freehand gesture marker. [localPoints] are already
 * translated relative to this view's own top-left corner (see
 * [GestureOverlayManager.addFreehand]/addFreehandInternal) so onDraw never needs to know this
 * window's absolute screen position.
 *
 * Split out of GestureOverlayManager.kt (which owns/positions these windows) purely to keep that
 * file's marker-lifecycle logic from being interleaved with custom canvas-drawing code — no
 * behavior change.
 */
internal class GesturePathView(
    context: Context,
    private val localPoints: List<PointF>,
) : View(context) {
    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = OverlayPalette.MARKER_PATH_STROKE.toInt()
        }

    /** Scales the stroke width to match the marker size scale (see OverlaySettings). */
    fun setScale(scale: Float) {
        paint.strokeWidth =
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                5f * scale,
                resources.displayMetrics,
            )
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (localPoints.size < 2) return
        val path =
            Path().apply {
                moveTo(localPoints[0].x, localPoints[0].y)
                for (i in 1 until localPoints.size) lineTo(localPoints[i].x, localPoints[i].y)
            }
        canvas.drawPath(path, paint)
    }
}

/**
 * Draws a recorded "pinch" gesture marker: both fingers' full curves (each in the same accent
 * stroke used everywhere else so it reads as one gesture) plus a thin dashed line joining their
 * starting points — the "pinch axis" — so the two-finger shape is visually distinct from a single
 * "freehand" curve. [localA]/[localB] are already translated relative to this view's own top-left
 * corner (see [GestureOverlayManager.addPinch]/addPinchInternal).
 */
internal class PinchPathView(
    context: Context,
    private val localA: List<PointF>,
    private val localB: List<PointF>,
) : View(context) {
    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = OverlayPalette.MARKER_PATH_STROKE.toInt()
        }
    private val axisPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            color = OverlayPalette.MARKER_PATH_STROKE.toInt()
            alpha = 140
        }

    /** Scales the stroke widths to match the marker size scale (see OverlaySettings). */
    fun setScale(scale: Float) {
        paint.strokeWidth =
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                5f * scale,
                resources.displayMetrics,
            )
        axisPaint.strokeWidth =
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                2f * scale,
                resources.displayMetrics,
            )
        axisPaint.pathEffect =
            DashPathEffect(
                floatArrayOf(
                    TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP,
                        6f * scale,
                        resources.displayMetrics,
                    ),
                    TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP,
                        6f * scale,
                        resources.displayMetrics,
                    ),
                ),
                0f,
            )
        invalidate()
    }

    private fun curveOf(points: List<PointF>) =
        Path().apply {
            if (points.size < 2) return@apply
            moveTo(points[0].x, points[0].y)
            for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
        }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (localA.isNotEmpty() && localB.isNotEmpty()) {
            canvas.drawLine(localA[0].x, localA[0].y, localB[0].x, localB[0].y, axisPaint)
        }
        canvas.drawPath(curveOf(localA), paint)
        canvas.drawPath(curveOf(localB), paint)
    }
}
