package com.autoclick.app

import android.content.Context

/**
 * Persisted appearance settings for the two things the floating overlay draws — the Floating
 * Control + Monitor panels, and the Gesture Marker dots — plus the display order of the control
 * panel's buttons.
 *
 * Distinct from [ThemePreferences]: this is the *overlay's* own look, which draws on top of
 * whatever app the user is currently in, independent of the Auto Click app screen's own
 * [ThemeMode].
 *
 * All change setters fire the matching `onXChanged` callback so a running [FloatingButtonService] /
 * [GestureOverlayManager] can apply changes live while the Personalization screen is open.
 */
object OverlaySettings {

    enum class PanelButton {
        PAUSE,
        ADD,
        FREEHAND,
        PINCH,
        REMOVE,
        EYE,
        PRESETS,
        BACK,
        HOME,
        NOTIFICATIONS,
        RECENTS,
        OPEN_APP,
        SAVE_PRESET,
        STOP,
        COLLAPSE,
    }

    private const val PREFS = "autoclick_overlay_settings"
    private const val KEY_PANEL_SIZE = "panel_size_scale"
    private const val KEY_PANEL_TRANS = "panel_transparency"
    private const val KEY_PANEL_DARK = "panel_dark_mode"
    private const val KEY_MARKER_SIZE = "marker_size_scale"
    private const val KEY_MARKER_TRANS = "marker_transparency"
    private const val KEY_MARKER_DARK = "marker_dark_mode"
    private const val KEY_BUTTON_ORDER = "button_order"

    const val PANEL_SIZE_MIN = 0.75f
    const val PANEL_SIZE_MAX = 1.5f
    const val MARKER_SIZE_MIN = 0.75f
    const val MARKER_SIZE_MAX = 1.75f

    /**
     * Marker alpha ceiling. Android 12+ silently blocks synthetic taps (dispatchGesture) from
     * passing through a more-opaque FLAG_NOT_TOUCHABLE overlay window — 0.6 is the value this app
     * has always shipped with and is proven safe (see
     * .agents/memory/android-autoclick-eye-vs-pause.md). NEVER raise this ceiling; a "Transparency"
     * slider's most-opaque end must still resolve to at most this alpha.
     */
    const val MARKER_ALPHA_MAX = 0.6f
    const val MARKER_ALPHA_MIN = 0.2f

    /** The panel itself is a normal (touchable) view, so it's safe to let it go fully opaque. */
    const val PANEL_ALPHA_MAX = 1.0f
    const val PANEL_ALPHA_MIN = 0.35f

    // BACK/HOME/NOTIFICATIONS/RECENTS/OPEN_APP sit next to ADD/FREEHAND/PINCH
    // — all eight insert a new step into the gesture sequence, so they're
    // grouped together ahead of REMOVE (which removes the sequence's last
    // step, of any type).
    val DEFAULT_BUTTON_ORDER =
        listOf(
            PanelButton.PAUSE,
            PanelButton.ADD,
            PanelButton.FREEHAND,
            PanelButton.PINCH,
            PanelButton.BACK,
            PanelButton.HOME,
            PanelButton.NOTIFICATIONS,
            PanelButton.RECENTS,
            PanelButton.OPEN_APP,
            PanelButton.SAVE_PRESET,
            PanelButton.REMOVE,
            PanelButton.EYE,
            PanelButton.PRESETS,
            PanelButton.STOP,
            PanelButton.COLLAPSE,
        )

    /** Fired after any panel/monitor style value changes. */
    var onPanelStyleChanged: (() -> Unit)? = null

    /** Fired after any marker style value changes. */
    var onMarkerStyleChanged: (() -> Unit)? = null

    /** Fired after the button display order changes. */
    var onButtonOrderChanged: (() -> Unit)? = null

    // ── Panel + Monitor style ────────────────────────────────────────────────

    fun getPanelSizeScale(context: Context): Float =
        prefs(context).getFloat(KEY_PANEL_SIZE, 1.0f).coerceIn(PANEL_SIZE_MIN, PANEL_SIZE_MAX)

    fun setPanelSizeScale(context: Context, scale: Float) {
        prefs(context)
            .edit()
            .putFloat(KEY_PANEL_SIZE, scale.coerceIn(PANEL_SIZE_MIN, PANEL_SIZE_MAX))
            .apply()
        onPanelStyleChanged?.invoke()
    }

    /** 0f = fully opaque, 1f = most transparent this panel is allowed to go. */
    fun getPanelTransparency(context: Context): Float =
        prefs(context).getFloat(KEY_PANEL_TRANS, 0f).coerceIn(0f, 1f)

    fun setPanelTransparency(context: Context, fraction: Float) {
        prefs(context).edit().putFloat(KEY_PANEL_TRANS, fraction.coerceIn(0f, 1f)).apply()
        onPanelStyleChanged?.invoke()
    }

    fun getPanelAlpha(context: Context): Float {
        val t = getPanelTransparency(context)
        return PANEL_ALPHA_MAX - t * (PANEL_ALPHA_MAX - PANEL_ALPHA_MIN)
    }

    fun getPanelDarkMode(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PANEL_DARK, false)

    fun setPanelDarkMode(context: Context, dark: Boolean) {
        prefs(context).edit().putBoolean(KEY_PANEL_DARK, dark).apply()
        onPanelStyleChanged?.invoke()
    }

    // ── Marker style ─────────────────────────────────────────────────────────

    fun getMarkerSizeScale(context: Context): Float =
        prefs(context).getFloat(KEY_MARKER_SIZE, 1.0f).coerceIn(MARKER_SIZE_MIN, MARKER_SIZE_MAX)

    fun setMarkerSizeScale(context: Context, scale: Float) {
        prefs(context)
            .edit()
            .putFloat(KEY_MARKER_SIZE, scale.coerceIn(MARKER_SIZE_MIN, MARKER_SIZE_MAX))
            .apply()
        onMarkerStyleChanged?.invoke()
    }

    /** 0f = fully opaque (MARKER_ALPHA_MAX), 1f = most transparent allowed (MARKER_ALPHA_MIN). */
    fun getMarkerTransparency(context: Context): Float =
        prefs(context).getFloat(KEY_MARKER_TRANS, 0f).coerceIn(0f, 1f)

    fun setMarkerTransparency(context: Context, fraction: Float) {
        prefs(context).edit().putFloat(KEY_MARKER_TRANS, fraction.coerceIn(0f, 1f)).apply()
        onMarkerStyleChanged?.invoke()
    }

    fun getMarkerAlpha(context: Context): Float {
        val t = getMarkerTransparency(context)
        return MARKER_ALPHA_MAX - t * (MARKER_ALPHA_MAX - MARKER_ALPHA_MIN)
    }

    fun getMarkerDarkMode(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MARKER_DARK, false)

    fun setMarkerDarkMode(context: Context, dark: Boolean) {
        prefs(context).edit().putBoolean(KEY_MARKER_DARK, dark).apply()
        onMarkerStyleChanged?.invoke()
    }

    // ── Button order ─────────────────────────────────────────────────────────

    fun getButtonOrder(context: Context): List<PanelButton> {
        val raw = prefs(context).getString(KEY_BUTTON_ORDER, null) ?: return DEFAULT_BUTTON_ORDER
        val parsed =
            raw.split(",").mapNotNull { name ->
                try {
                    PanelButton.valueOf(name)
                } catch (_: Exception) {
                    null
                }
            }
        if (parsed.isEmpty()) return DEFAULT_BUTTON_ORDER
        // Guard against a corrupted/partial saved order silently dropping a real button.
        val missing = PanelButton.values().filter { it !in parsed }
        return parsed + missing
    }

    fun setButtonOrder(context: Context, order: List<PanelButton>) {
        prefs(context)
            .edit()
            .putString(KEY_BUTTON_ORDER, order.joinToString(",") { it.name })
            .apply()
        onButtonOrderChanged?.invoke()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/**
 * Shared ARGB colour constants for the overlay's panel/monitor and markers, in both light and dark
 * variants. Used by BOTH the real Android-View overlay code (FloatingButtonService,
 * GestureOverlayManager — via `.toInt()`) and the Personalization screen's Compose preview (via
 * `Color(Long)`), so the live preview can never visually drift from the real overlay.
 */
object OverlayPalette {
    // Panel / monitor — light (today's existing look)
    const val PANEL_BG_LIGHT = 0xFFFAFAFAL
    const val PANEL_BORDER_LIGHT = 0xFFCBD5E0L
    const val PANEL_ICON_LIGHT = 0xFF2D3748L
    const val PANEL_MUTED_LIGHT = 0xFF718096L
    const val PANEL_GRIP_LIGHT = 0xFFCBD5E0L
    const val PANEL_DIVIDER_LIGHT = 0xFFE2E8F0L
    const val PANEL_PAUSE_BG_LIGHT = 0xFFFFFBEBL
    const val PANEL_PAUSE_TEXT_LIGHT = 0xFF92400EL
    const val PANEL_RESUME_BG_LIGHT = 0xFFF0FFF4L
    const val PANEL_RESUME_TEXT_LIGHT = 0xFF276749L
    const val PANEL_STOP_BG_LIGHT = 0xFFFFF5F5L
    const val PANEL_STOP_TEXT_LIGHT = 0xFFE53E3EL

    // Panel / monitor — dark
    const val PANEL_BG_DARK = 0xFF1A202CL
    const val PANEL_BORDER_DARK = 0xFF2D3748L
    const val PANEL_ICON_DARK = 0xFFE2E8F0L
    const val PANEL_MUTED_DARK = 0xFFA0AEC0L
    const val PANEL_GRIP_DARK = 0xFF4A5568L
    const val PANEL_DIVIDER_DARK = 0xFF2D3748L
    const val PANEL_PAUSE_BG_DARK = 0xFF3F2D12L
    const val PANEL_PAUSE_TEXT_DARK = 0xFFF6AD55L
    const val PANEL_RESUME_BG_DARK = 0xFF1C4532L
    const val PANEL_RESUME_TEXT_DARK = 0xFF68D391L
    const val PANEL_STOP_BG_DARK = 0xFF3F1212L
    const val PANEL_STOP_TEXT_DARK = 0xFFFC8181L

    // ── Marker — redesigned three-layer "bullseye" for guaranteed visibility ──
    //
    // GestureOverlayManager.markerBg() uses a LayerDrawable with:
    //   Layer 0 (halo)  : MARKER_HALO       — dark semi-transparent outer ring
    //                     → visible on any light/white background
    //   Layer 1 (ring)  : MARKER_RING       — white middle ring (inset 2 dp)
    //                     → visible on any dark/black background
    //   Layer 2 (fill)  : MARKER_FILL_IDLE_LIGHT / _DARK (inset 5 dp)
    //                     → always behind both halo+ring, so color is secondary
    //
    // Together the triple ring means at least one layer contrasts with ANY
    // background color, solving the "invisible on same-color screen" problem.

    /** Dark outer shadow ring — provides contrast on white/light screens. */
    const val MARKER_HALO = 0x80000000L // 50 % black

    /** White middle ring — provides contrast on dark/black screens. */
    const val MARKER_RING = 0xFFFFFFFFL // pure white

    /** Inner fill — light mode: vivid blue. */
    const val MARKER_FILL_IDLE_LIGHT = 0xFF1D4ED8L // blue-700

    /** Inner fill — dark mode: brighter blue that pops on dark app surfaces. */
    const val MARKER_FILL_IDLE_DARK = 0xFF3B82F6L // blue-500

    /** Number label colour — white on any fill. */
    const val MARKER_TEXT_LIGHT = 0xFFFFFFFFL
    const val MARKER_TEXT_DARK = 0xFFFFFFFFL

    // Kept for backward-compat reference (no longer used for setStroke calls).
    const val MARKER_STROKE_LIGHT = 0xFFFFFFFFL // unused — ring layer handles contrast
    const val MARKER_STROKE_DARK = 0xFF1A202CL // unused

    // Active / pressed state — orange fill so it's clearly distinct from idle.
    const val MARKER_FILL_ACTIVE = 0xFFEA580CL // orange-600
    const val MARKER_HALO_ACTIVE = 0x80000000L
    const val MARKER_RING_ACTIVE = 0xFFFFFFFFL
    const val MARKER_STROKE_ACTIVE = 0xFFFFFFFFL // kept for compat

    // ── Freehand gesture markers (start + end circles, joined by a curve) ───
    // The start circle reuses MARKER_FILL_IDLE_* (same blue as a tap gesture);
    // the end circle uses this warm accent so the two ends of a drawn path
    // are instantly distinguishable regardless of light/dark marker mode.
    const val MARKER_FILL_FREEHAND_END = 0xFFEA580CL // orange-600
    /**
     * Connecting curve between a gesture's start/end markers — dark & mostly opaque so it reads on
     * any app background.
     */
    const val MARKER_PATH_STROKE = 0xB2374151L // gray-700 @ ~70% alpha

    // ── Navigation-action markers ("back"/"home"/"notifications"/"recents" steps) ─
    // A distinct violet fill (vs. blue for tap/freehand-start) so a fixed
    // system-action step in the sequence reads as visually different from a
    // coordinate-based one at a glance.
    const val MARKER_FILL_NAV_LIGHT = 0xFF7C3AEDL // violet-600
    const val MARKER_FILL_NAV_DARK = 0xFFA78BFAL // violet-400

    // ── "Open App" step markers ────────────────────────────────────────────
    // A distinct teal fill — separate from the nav-action violet — so an
    // "Open App" step (which switches the foreground app, not a fixed system
    // action) is instantly distinguishable from Back/Home/Notifications/
    // Recents at a glance, despite sharing their marker/dialog plumbing.
    const val MARKER_FILL_APP_LIGHT = 0xFF0D9488L // teal-600
    const val MARKER_FILL_APP_DARK = 0xFF2DD4BFL // teal-400

    // ── Gesture settings dialog (tap a marker to open) ────────────────────────
    // Reuses the panel's light/dark surface language so the dialog reads as
    // part of the same overlay system rather than a foreign popup.
    const val DIALOG_ACCENT_LIGHT = 0xFF1D4ED8L // blue-700 — matches marker fill
    const val DIALOG_ACCENT_DARK = 0xFF3B82F6L // blue-500
    const val DIALOG_INPUT_BG_LIGHT = 0xFFF1F5F9L // slate-100
    const val DIALOG_INPUT_BG_DARK = 0xFF2D3748L // matches PANEL_BORDER_DARK
}
