package com.autoclick.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.PointF
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.abs

/**
 * Renders gestures as small draggable overlay markers so they stay visible over any app while the
 * floating control panel is active.
 *
 * Marker kinds, all driven by [ClickGesture.type]: • "tap" — a single numbered circle (drag to
 * reposition, long-press to remove, tap to open its settings dialog — unchanged from the original
 * design). • "freehand" — a freehand-drawn gesture: a start circle and an end circle (same number,
 * end circle in the accent colour) joined by the recorded curve. Dragging the START circle
 * translates the whole shape as one rigid unit; the END circle only opens the settings dialog /
 * long-press-deletes, matching the "one drag handle per gesture" model used elsewhere. • "back" /
 * "home" / "notifications" / "recents" — a fixed system-action step (see
 * [AutoClickService.NAV_ACTION_TYPES]): a single circle like "tap", drag/long-press/tap-to-edit the
 * same way, but with a distinct fill colour and its glyph (←/⌂/🔔/☰) instead of a sequence number,
 * since it has no meaningful screen position of its own — placement only decides where the marker
 * sits on screen for editing, never where the action fires.
 *
 * All coordinates are screen-absolute, matching ClickGesture.
 *
 * === Marker design === Each circle is a three-layer "bullseye" [LayerDrawable]: Layer 0 — dark
 * semi-transparent halo (full size) → always readable on white/light-coloured backgrounds Layer 1 —
 * white ring (inset RING_INSET_DP) → always readable on black/dark-coloured backgrounds Layer 2 —
 * coloured fill (inset FILL_INSET_DP) → blue (tap / gesture start) or orange (gesture end)
 *
 * The combination guarantees at least one ring contrasts with ANY background colour, solving the
 * "circle invisible on same-colour screen" problem.
 *
 * Marker size, transparency and fill colour are driven by [OverlaySettings] and update live via
 * [applyStyleToAllMarkers], registered as [OverlaySettings.onMarkerStyleChanged] from [sync].
 */
object GestureOverlayManager {

    private class Marker(
        val id: String,
        var cx: Float,
        var cy: Float,
        val view: TextView,
        val params: WindowManager.LayoutParams,
        val type: String = "tap",
        /** Gesture-only: the accent-coloured circle at the recorded path's last point. */
        val endView: TextView? = null,
        val endParams: WindowManager.LayoutParams? = null,
        /** Gesture-only: the non-touchable view drawing the curve between start and end. */
        val pathView: View? = null,
        val pathParams: WindowManager.LayoutParams? = null,
        val path: List<Pair<Float, Float>> = emptyList(),
        val path2: List<Pair<Float, Float>> = emptyList(),
    )

    /** Fired when a marker (or a gesture's start circle) is dragged to a new position. */
    var onMoved: ((id: String, x: Float, y: Float) -> Unit)? = null

    /** Fired when a marker is long-pressed and removed directly from the overlay. */
    var onRemoved: ((id: String) -> Unit)? = null

    private val markers = mutableListOf<Marker>()
    /**
     * Root view of the open gesture-settings dialog, or null when it's closed. Only one may be open
     * at a time.
     */
    private var visible = true
    /**
     * Whether markers currently accept touch input. Markers sit exactly on top of the coordinates
     * the accessibility service dispatches synthetic taps at — if they were touchable while the
     * click loop is actively running, they'd intercept those injected taps themselves (the window
     * on top always wins hit-testing) and the underlying app would never see them. So markers are
     * non-touchable (pass-through) by default and are only made touchable while the session is
     * paused, so the user can drag or long-press-remove them without swallowing live auto-taps.
     */
    private var touchable = false
    private val handler = Handler(Looper.getMainLooper())

    /**
     * Gesture types that are a fixed system action rather than a coordinate-based gesture — see
     * [AutoClickService.NAV_ACTION_TYPES].
     */
    private val NAV_TYPES = AutoClickService.NAV_ACTION_TYPES

    /** The glyph shown on a nav-action marker in place of a sequence number. */
    private fun navGlyph(type: String): String =
        when (type) {
            "back" -> "←"
            "home" -> "⌂"
            "notifications" -> "🔔"
            "recents" -> "☰"
            "open_app" -> "📱"
            else -> "?"
        }

    /** Base marker diameter at size scale 1.0 — see OverlaySettings.getMarkerSizeScale. */
    private const val SIZE_DP = 44
    private const val LONG_PRESS_MS = 450L
    private const val DRAG_SLOP_PX = 10f
    /**
     * Padding around a gesture's bounding box so the drawn curve's stroke never clips against its
     * window edge.
     */
    private const val PATH_MARGIN_DP = 24

    fun isVisible(): Boolean = visible

    fun count(): Int = markers.size

    /**
     * Replaces the marker set with [gestures] — called when the floating panel starts and whenever
     * its "switch saved setup" flow hot-swaps a running session's config.
     *
     * Diffs against the CURRENT markers instead of always tearing every window down and rebuilding
     * from scratch: a gesture whose id is still present and whose type/anchor position are
     * unchanged (the common case when re-opening the panel on the same preset, or switching back to
     * a preset that was already active) is left exactly as-is — no window teardown, no re-add. Only
     * gestures that were removed, added, or moved/ retyped since the last sync incur any window
     * churn. A full rebuild unconditionally tore down and recreated every marker's window(s) —
     * every added/updated view is a real WindowManager call — so its cost scaled with total gesture
     * count on EVERY sync, even when nothing about most gestures changed; diffing makes the cost
     * scale with the number of actual changes instead.
     */
    fun sync(context: Context, gestures: List<ClickGesture>): Boolean {
        // A gesture's settings dialog refers to one marker's state by id;
        // rather than reason about which specific ids survive the diff
        // below, always close it up front — same as the old full-clear did.
        closeGestureDialog()
        // Apply live style changes made from the Personalization screen while
        // markers are on screen.
        OverlaySettings.onMarkerStyleChanged = { applyStyleToAllMarkers() }

        val newById = gestures.associateBy { it.id }

        // Drop markers that no longer exist, or whose visual identity
        // changed enough that only a fresh rebuild can represent it
        // correctly (different type, or moved — for a "freehand"/"pinch"
        // gesture, [x]/[y] always mirrors path.first(), so a position change
        // here also means its recorded path changed; see ClickGesture.path).
        val stale = markers.filter { m ->
            val g = newById[m.id]
            g == null ||
                g.type != m.type ||
                g.x != m.cx ||
                g.y != m.cy ||
                g.path.map { it.x to it.y } != m.path ||
                g.path2.map { it.x to it.y } != m.path2
        }
        if (stale.isNotEmpty()) {
            stale.forEach { removeView(it) }
            val staleIds = stale.map { it.id }.toSet()
            markers.removeAll { it.id in staleIds }
        }

        // Add markers for every gesture that isn't already represented.
        val keptIds = markers.map { it.id }.toSet()
        var failed = false
        gestures.forEach { g ->
            if (g.id !in keptIds) {
                if (
                    !addInternal(
                        context,
                        g.id,
                        g.type,
                        g.x,
                        g.y,
                        g.path.map { it.x to it.y },
                        g.path2.map { it.x to it.y },
                    )
                ) {
                    failed = true
                }
            }
        }
        if (failed) {
            clear()
            return false
        }

        // Reorder the in-memory list to match [gestures]' order (a kept
        // marker's position in the sequence may have shifted since the last
        // sync) and refresh every label — cheap (TextView.text only), unlike
        // the window add/remove work above.
        val byId = markers.associateBy { it.id }
        markers.clear()
        gestures.forEach { g -> byId[g.id]?.let { markers.add(it) } }
        renumber()

        // A fresh sync always starts unpaused — markers must pass taps
        // through — regardless of whether the previous session left them
        // touchable (e.g. was paused when switched away from). setTouchable
        // re-applies the flag to every marker still standing, not just new
        // ones, so a kept marker can't be left touchable from a stale state.
        setTouchable(false)
        return true
    }

    /** Toggle whether markers accept touch — call with `true` only while the loop is paused. */
    fun setTouchable(v: Boolean) {
        touchable = v
        markers.forEach { applyTouchable(it) }
    }

    /** Adds a single new tap marker (e.g. from the floating "+" button). Returns its id. */
    fun addTap(context: Context, x: Float, y: Float): String? {
        val id = "native-${System.currentTimeMillis()}-${(0..9999).random()}"
        return if (addInternal(context, id, "tap", x, y, emptyList())) id else null
    }

    /**
     * Adds a freehand-drawn gesture marker — a start/end circle pair joined by the recorded curve —
     * from [GestureRecorder]'s output. [path] must have at least 2 absolute-screen-coordinate
     * samples. Returns its id.
     */
    fun addFreehand(context: Context, path: List<Pair<Float, Float>>): String? {
        if (path.size < 2) return null
        val id = "native-${System.currentTimeMillis()}-${(0..9999).random()}"
        return if (
            addInternal(context, id, "freehand", path.first().first, path.first().second, path)
        )
            id
        else null
    }

    /**
     * Adds a pinch/zoom gesture marker — a circle at each finger's starting position, joined by a
     * line, with both fingers' full recorded curves drawn underneath — from
     * [GestureRecorder.startPinch]'s output. [path1]/ [path2] must each have at least 2
     * absolute-screen-coordinate samples. Returns its id.
     */
    fun addPinch(
        context: Context,
        path1: List<Pair<Float, Float>>,
        path2: List<Pair<Float, Float>>,
    ): String? {
        if (path1.size < 2 || path2.size < 2) return null
        val id = "native-${System.currentTimeMillis()}-${(0..9999).random()}"
        return if (
            addInternal(
                context,
                id,
                "pinch",
                path1.first().first,
                path1.first().second,
                path1,
                path2,
            )
        )
            id
        else null
    }

    /**
     * Adds a "back"/"home"/"notifications"/"recents" navigation-step marker (e.g. from the floating
     * panel's own Back/Home/Notifications/Recents buttons) — a single circle at [x]/[y], same as a
     * tap marker, but styled/labelled as a nav action (see [navGlyph]). Its position only decides
     * where the marker sits for editing; the action itself has no target coordinates. Returns its
     * id.
     */
    fun addNavAction(context: Context, type: String, x: Float, y: Float): String? {
        val id = "native-${System.currentTimeMillis()}-${(0..9999).random()}"
        return if (addInternal(context, id, type, x, y, emptyList())) id else null
    }

    /** Removes the most recently added marker. Returns its id, or null if none. */
    fun removeLast(): String? {
        if (markers.isEmpty()) return null
        val marker = markers.removeAt(markers.size - 1)
        removeView(marker)
        renumber()
        return marker.id
    }

    fun setVisible(v: Boolean) {
        visible = v
        markers.forEach {
            val vis = if (v) View.VISIBLE else View.GONE
            it.view.visibility = vis
            it.endView?.visibility = vis
            it.pathView?.visibility = vis
        }
    }

    fun clear() {
        closeGestureDialog()
        markers.forEach { removeView(it) }
        markers.clear()
        // Null the style callback so the singleton doesn't hold a stale closure
        // after all markers have been removed.
        OverlaySettings.onMarkerStyleChanged = null
    }

    /** Re-applies current size/transparency/dark-mode settings to every live marker. */
    fun applyStyleToAllMarkers() {
        val context = markers.firstOrNull()?.view?.context ?: return
        markers.forEach { restyleMarker(it, context) }
    }

    // ── internal ──────────────────────────────────────────────────────────────

    private fun addInternal(
        context: Context,
        id: String,
        type: String,
        x: Float,
        y: Float,
        path: List<Pair<Float, Float>>,
        path2: List<Pair<Float, Float>> = emptyList(),
    ): Boolean {
        return when {
            type == "pinch" && path.size >= 2 && path2.size >= 2 ->
                addPinchInternal(context, id, path, path2)
            type == "freehand" && path.size >= 2 -> addFreehandInternal(context, id, path)
            type in NAV_TYPES -> addNavInternal(context, id, type, x, y)
            type == "tap" && path.isEmpty() && path2.isEmpty() -> addTapInternal(context, id, x, y)
            else -> false
        }
    }

    private fun addTapInternal(context: Context, id: String, x: Float, y: Float): Boolean {
        val (view, params) = buildCircle(context, x, y, freehandEnd = false)
        val marker = Marker(id, x, y, view, params)
        attachTouchHandling(marker)
        if (!attachViews(listOf(view to params))) return false
        markers.add(marker)
        renumber()
        return true
    }

    /**
     * Adds a single "back"/"home"/"notifications"/"recents" marker — same shape/interactions as a
     * tap marker, distinct fill + glyph.
     */
    private fun addNavInternal(
        context: Context,
        id: String,
        type: String,
        x: Float,
        y: Float,
    ): Boolean {
        val (view, params) = buildCircle(context, x, y, freehandEnd = false, navType = type)
        val marker = Marker(id, x, y, view, params, type = type)
        attachTouchHandling(marker)
        if (!attachViews(listOf(view to params))) return false
        markers.add(marker)
        renumber()
        return true
    }

    private fun addFreehandInternal(
        context: Context,
        id: String,
        path: List<Pair<Float, Float>>,
    ): Boolean {
        val margin = dp(context, PATH_MARGIN_DP)
        val minX = path.minOf { it.first }
        val maxX = path.maxOf { it.first }
        val minY = path.minOf { it.second }
        val maxY = path.maxOf { it.second }
        val originX = (minX - margin)
        val originY = (minY - margin)
        val width = (maxX - minX + margin * 2).toInt().coerceAtLeast(1)
        val height = (maxY - minY + margin * 2).toInt().coerceAtLeast(1)
        val localPoints = path.map { (px, py) -> PointF(px - originX, py - originY) }

        val pathView = GesturePathView(context, localPoints)
        pathView.setScale(OverlaySettings.getMarkerSizeScale(context))
        pathView.visibility = if (visible) View.VISIBLE else View.GONE
        val pathParams =
            WindowManager.LayoutParams(
                    width,
                    height,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    // Always non-touchable and non-focusable — purely decorative;
                    // the start/end circles are the only touch targets.
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT,
                )
                .apply {
                    gravity = Gravity.TOP or Gravity.START
                    this.x = originX.toInt()
                    this.y = originY.toInt()
                    alpha = OverlaySettings.getMarkerAlpha(context)
                }
        val (startX, startY) = path.first()
        val (endX, endY) = path.last()
        val (startView, startParams) = buildCircle(context, startX, startY, freehandEnd = false)
        val (endView, endParams) = buildCircle(context, endX, endY, freehandEnd = true)

        val marker =
            Marker(
                id = id,
                cx = startX,
                cy = startY,
                view = startView,
                params = startParams,
                type = "freehand",
                endView = endView,
                endParams = endParams,
                pathView = pathView,
                pathParams = pathParams,
                path = path,
            )
        attachTouchHandling(marker)
        attachEndTouchHandling(marker)
        if (
            !attachViews(
                listOf(pathView to pathParams, startView to startParams, endView to endParams),
            )
        ) {
            return false
        }
        markers.add(marker)
        renumber()
        return true
    }

    /**
     * Adds a "pinch" marker: a circle at finger A's start position (the draggable primary handle,
     * like a freehand marker's start circle) and a circle at finger B's start position
     * (settings/long-press-delete only, like a freehand marker's end circle), with both fingers'
     * full recorded curves drawn underneath via [PinchPathView].
     */
    private fun addPinchInternal(
        context: Context,
        id: String,
        path1: List<Pair<Float, Float>>,
        path2: List<Pair<Float, Float>>,
    ): Boolean {
        val margin = dp(context, PATH_MARGIN_DP)
        val allPoints = path1 + path2
        val minX = allPoints.minOf { it.first }
        val maxX = allPoints.maxOf { it.first }
        val minY = allPoints.minOf { it.second }
        val maxY = allPoints.maxOf { it.second }
        val originX = (minX - margin)
        val originY = (minY - margin)
        val width = (maxX - minX + margin * 2).toInt().coerceAtLeast(1)
        val height = (maxY - minY + margin * 2).toInt().coerceAtLeast(1)
        val local1 = path1.map { (px, py) -> PointF(px - originX, py - originY) }
        val local2 = path2.map { (px, py) -> PointF(px - originX, py - originY) }

        val pathView = PinchPathView(context, local1, local2)
        pathView.setScale(OverlaySettings.getMarkerSizeScale(context))
        pathView.visibility = if (visible) View.VISIBLE else View.GONE
        val pathParams =
            WindowManager.LayoutParams(
                    width,
                    height,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT,
                )
                .apply {
                    gravity = Gravity.TOP or Gravity.START
                    this.x = originX.toInt()
                    this.y = originY.toInt()
                    alpha = OverlaySettings.getMarkerAlpha(context)
                }
        val (startX, startY) = path1.first()
        val (start2X, start2Y) = path2.first()
        val (startView, startParams) = buildCircle(context, startX, startY, freehandEnd = false)
        val (endView, endParams) = buildCircle(context, start2X, start2Y, freehandEnd = true)

        val marker =
            Marker(
                id = id,
                cx = startX,
                cy = startY,
                view = startView,
                params = startParams,
                type = "pinch",
                endView = endView,
                endParams = endParams,
                pathView = pathView,
                pathParams = pathParams,
                path = path1,
                path2 = path2,
            )
        attachTouchHandling(marker)
        attachEndTouchHandling(marker)
        if (
            !attachViews(
                listOf(pathView to pathParams, startView to startParams, endView to endParams),
            )
        ) {
            return false
        }
        markers.add(marker)
        renumber()
        return true
    }

    /** Attaches all windows for one marker or rolls back every window attached in this attempt. */
    private fun attachViews(views: List<Pair<View, WindowManager.LayoutParams>>): Boolean {
        val service = AutoClickService.instance ?: return false
        val attached = mutableListOf<View>()
        for ((view, params) in views) {
            if (service.addOverlayView(view, params)) {
                attached += view
            } else {
                attached.asReversed().forEach(service::removeOverlayView)
                return false
            }
        }
        return true
    }

    /**
     * Builds one numbered circle (tap marker, nav-action marker, or one end of a gesture) and its
     * window params.
     */
    private fun buildCircle(
        context: Context,
        x: Float,
        y: Float,
        freehandEnd: Boolean,
        navType: String? = null,
    ): Pair<TextView, WindowManager.LayoutParams> {
        val scale = OverlaySettings.getMarkerSizeScale(context)
        val size = dp(context, (SIZE_DP * scale).toInt())
        val dark = OverlaySettings.getMarkerDarkMode(context)

        val view =
            TextView(context).apply {
                gravity = Gravity.CENTER
                textSize = 13f * scale
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(
                    (if (dark) OverlayPalette.MARKER_TEXT_DARK
                        else OverlayPalette.MARKER_TEXT_LIGHT)
                        .toInt(),
                )
                background = MarkerDrawables.idleBackgroundFor(context, navType, freehandEnd)
                visibility = if (visible) View.VISIBLE else View.GONE
            }

        // TYPE_ACCESSIBILITY_OVERLAY — added through AutoClickService below — is
        // exempt from the "Display over other apps" permission entirely, and
        // (per OverlaySettings.MARKER_ALPHA_MAX below) also from the Android
        // 12+ untrusted-touch block regardless of window opacity.
        val params =
            WindowManager.LayoutParams(
                    size,
                    size,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    touchFlags(),
                    PixelFormat.TRANSLUCENT,
                )
                .apply {
                    gravity = Gravity.TOP or Gravity.START
                    this.x = (x - size / 2f).toInt()
                    this.y = (y - size / 2f).toInt()
                    alpha = OverlaySettings.getMarkerAlpha(context)
                }
        return view to params
    }

    /**
     * Re-sizes/re-colours/re-positions (keeping the same centre point) an already-visible marker to
     * match the current OverlaySettings. Called for every marker whenever a Personalization screen
     * slider/switch changes.
     */
    private fun restyleMarker(marker: Marker, context: Context) {
        val scale = OverlaySettings.getMarkerSizeScale(context)
        val size = dp(context, (SIZE_DP * scale).toInt())
        val dark = OverlaySettings.getMarkerDarkMode(context)
        val alpha = OverlaySettings.getMarkerAlpha(context)

        fun restyleCircle(
            view: TextView,
            params: WindowManager.LayoutParams,
            freehandEnd: Boolean,
        ) {
            // Derive the CURRENT centre from the live params rather than a
            // size captured at attach-time — a drag or an earlier resize can
            // have moved/resized this circle since it was first built.
            val currentSize = params.width
            val cx = params.x + currentSize / 2f
            val cy = params.y + currentSize / 2f
            params.width = size
            params.height = size
            params.x = (cx - size / 2f).toInt()
            params.y = (cy - size / 2f).toInt()
            params.alpha = alpha
            view.textSize = 13f * scale
            view.setTextColor(
                (if (dark) OverlayPalette.MARKER_TEXT_DARK else OverlayPalette.MARKER_TEXT_LIGHT)
                    .toInt(),
            )
            // Restyling only ever happens while the Personalization screen is
            // open, i.e. not mid-drag — always safe to reset to the idle look.
            // A nav-action marker has no endView, so it's always the "false"
            // (start-circle) call below — reads marker.type to keep its
            // distinct fill instead of falling back to plain tap blue.
            view.background =
                MarkerDrawables.idleBackgroundFor(
                    context,
                    marker.type.takeIf { it in NAV_TYPES },
                    freehandEnd,
                )
            AutoClickService.instance?.updateOverlayView(view, params)
        }

        restyleCircle(marker.view, marker.params, freehandEnd = false)
        val endView = marker.endView
        val endParams = marker.endParams
        if (endView != null && endParams != null) {
            restyleCircle(endView, endParams, freehandEnd = true)
        }
        val pathView = marker.pathView
        val pathParams = marker.pathParams
        if (pathParams != null && (pathView is GesturePathView || pathView is PinchPathView)) {
            if (pathView is GesturePathView) pathView.setScale(scale)
            if (pathView is PinchPathView) pathView.setScale(scale)
            pathParams.alpha = alpha
            AutoClickService.instance?.updateOverlayView(pathView, pathParams)
        }
    }

    /** Current window flags for markers, based on [touchable]. */
    private fun touchFlags(): Int {
        val base =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        return if (touchable) base else base or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
    }

    private fun applyTouchable(marker: Marker) {
        marker.params.flags = touchFlags()
        AutoClickService.instance?.updateOverlayView(marker.view, marker.params)
        val endView = marker.endView
        val endParams = marker.endParams
        if (endView != null && endParams != null) {
            endParams.flags = touchFlags()
            AutoClickService.instance?.updateOverlayView(endView, endParams)
        }
    }

    /**
     * Attaches drag / long-press / tap handling to a marker's PRIMARY circle — the only draggable
     * handle. For a "freehand" marker this is the start circle, and dragging it also translates the
     * end circle + connecting curve by the same delta, moving the whole recorded gesture as one
     * rigid shape.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun attachTouchHandling(marker: Marker) {
        var downRawX = 0f
        var downRawY = 0f
        var downParamX = 0
        var downParamY = 0
        var downEndX = 0
        var downEndY = 0
        var downPathX = 0
        var downPathY = 0
        var dragging = false
        var longPressFired = false

        val longPressRunnable = Runnable {
            longPressFired = true
            deleteMarkerAndNotify(marker.id)
        }

        marker.view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    downParamX = marker.params.x
                    downParamY = marker.params.y
                    downEndX = marker.endParams?.x ?: 0
                    downEndY = marker.endParams?.y ?: 0
                    downPathX = marker.pathParams?.x ?: 0
                    downPathY = marker.pathParams?.y ?: 0
                    dragging = false
                    longPressFired = false
                    // Show active/pressed style while finger is down
                    marker.view.background = MarkerDrawables.active(marker.view.context)
                    handler.postDelayed(longPressRunnable, LONG_PRESS_MS)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && (abs(dx) > DRAG_SLOP_PX || abs(dy) > DRAG_SLOP_PX)) {
                        dragging = true
                        handler.removeCallbacks(longPressRunnable)
                    }
                    if (dragging) {
                        marker.params.x = downParamX + dx.toInt()
                        marker.params.y = downParamY + dy.toInt()
                        AutoClickService.instance?.updateOverlayView(marker.view, marker.params)
                        // Translate the gesture's end circle + curve together
                        // so the whole drawn shape moves as one rigid unit.
                        marker.endParams?.let { ep ->
                            ep.x = downEndX + dx.toInt()
                            ep.y = downEndY + dy.toInt()
                            marker.endView?.let {
                                AutoClickService.instance?.updateOverlayView(it, ep)
                            }
                        }
                        marker.pathParams?.let { pp ->
                            pp.x = downPathX + dx.toInt()
                            pp.y = downPathY + dy.toInt()
                            marker.pathView?.let {
                                AutoClickService.instance?.updateOverlayView(it, pp)
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    // Restore idle background on release — the primary/drag
                    // circle is always the blue "start" style, even for a
                    // gesture marker (its end circle keeps the accent style).
                    marker.view.background = MarkerDrawables.idle(marker.view.context)
                    if (dragging && !longPressFired) {
                        // Read the CURRENT size from params rather than a
                        // size captured at attach-time — a live Personalization
                        // resize can change marker.params.width/height while
                        // this listener instance is still attached.
                        val currentSize = marker.params.width
                        marker.cx = marker.params.x + currentSize / 2f
                        marker.cy = marker.params.y + currentSize / 2f
                        onMoved?.invoke(marker.id, marker.cx, marker.cy)
                    } else if (!dragging && !longPressFired) {
                        // Plain tap (no drag, released before the long-press
                        // fired) — open this gesture's settings dialog.
                        showGestureDialog(marker.view.context, marker.id)
                    }
                    true
                }
                else -> false
            }
        }
    }

    /**
     * Touch handling for a gesture's END circle — tap to open the settings dialog, long-press to
     * remove the whole gesture. Deliberately NOT draggable: a gesture's shape is fixed at recording
     * time, and having a single drag handle (the start circle, see [attachTouchHandling]) keeps the
     * interaction unambiguous.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun attachEndTouchHandling(marker: Marker) {
        val endView = marker.endView ?: return
        var longPressFired = false
        val longPressRunnable = Runnable {
            longPressFired = true
            deleteMarkerAndNotify(marker.id)
        }
        endView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    longPressFired = false
                    endView.background = MarkerDrawables.active(endView.context)
                    handler.postDelayed(longPressRunnable, LONG_PRESS_MS)
                    true
                }
                MotionEvent.ACTION_MOVE -> true
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    endView.background = MarkerDrawables.freehandEnd(endView.context)
                    if (event.action == MotionEvent.ACTION_UP && !longPressFired) {
                        showGestureDialog(endView.context, marker.id)
                    }
                    true
                }
                else -> false
            }
        }
    }

    /** Removes a marker without notifying the service — used to roll back a failed registration. */
    internal fun removeMarker(id: String): Boolean = removeById(id)

    private fun removeById(id: String): Boolean {
        val idx = markers.indexOfFirst { it.id == id }
        if (idx < 0) return false
        val marker = markers.removeAt(idx)
        removeView(marker)
        renumber()
        return true
    }

    /**
     * Removes a marker (long-press shortcut or the dialog's Delete button) and notifies the
     * service.
     */
    private fun deleteMarkerAndNotify(id: String) {
        closeGestureDialog()
        removeById(id)
        onRemoved?.invoke(id)
    }

    /**
     * Refreshes each marker's displayed label after any add/remove: the sequence number (1..N,
     * matching the click loop's execution order) for "tap"/"freehand"/"pinch", or the fixed glyph
     * for a "back"/"home"/ "notifications"/"recents" step — its identity, not its position in the
     * list, is what the user needs to recognise at a glance.
     */
    private fun renumber() {
        markers.forEachIndexed { i, m ->
            val label = if (m.type in NAV_TYPES) navGlyph(m.type) else (i + 1).toString()
            m.view.text = label
            m.endView?.text = label
        }
    }

    // Drawable builders (idle/nav/freehand-end/active bullseye backgrounds)
    // live in MarkerDrawables.kt — see that file for the layered-circle design.

    private fun removeView(marker: Marker) {
        AutoClickService.instance?.removeOverlayView(marker.view)
        marker.endView?.let { AutoClickService.instance?.removeOverlayView(it) }
        marker.pathView?.let { AutoClickService.instance?.removeOverlayView(it) }
    }

    // ── Gesture settings dialog ────────────────────────────────────────────────

    /**
     * Opens (replacing any already-open one) a modal settings dialog for the tapped marker: an
     * editable name, per-gesture Touch & hold / Gesture delay overrides (blank = inherit the
     * session's global value; for a "freehand" gesture the hold field is relabelled "Duration" —
     * see [ClickGesture.holdDurationMs]), a repetitions count, and a Delete button — the
     * "Tap/Freehand Settings #N" pattern used by other tap-automation apps, so a single gesture can
     * be renamed or removed without touching any other gesture.
     *
     * Rendered as its own TYPE_ACCESSIBILITY_OVERLAY window — same permission-exempt type as the
     * markers — so it can appear on top of whatever app the user is in without "Display over other
     * apps". Unlike the markers and the preset popup it is deliberately NOT FLAG_NOT_FOCUSABLE,
     * since it needs to accept keyboard input into its EditTexts; it only ever opens while markers
     * are touchable (session paused), so briefly taking input focus does not swallow live taps.
     */
    private fun showGestureDialog(context: Context, id: String) {
        val gesture = AutoClickService.instance?.getGesture(id) ?: return
        val index = markers.indexOfFirst { it.id == id } + 1
        GestureSettingsDialog.show(context, id, index, gesture) { deleteMarkerAndNotify(id) }
    }

    /** Closes the gesture settings dialog if one is open. Safe to call when none is open. */
    private fun closeGestureDialog() = GestureSettingsDialog.close()

    private fun dp(context: Context, value: Int): Int =
        TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value.toFloat(),
                context.resources.displayMetrics,
            )
            .toInt()
}
