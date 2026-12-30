package com.autoclick.app

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.util.TypedValue

/**
 * Builds the three-layer "bullseye" marker backgrounds ([GestureOverlayManager]'s
 * idle/nav/freehand-end/active circle fills). Split out of GestureOverlayManager.kt purely to
 * separate drawable construction from marker lifecycle/touch logic — no behavior change; every
 * function here is a straight move with only the `dp()`/inset math kept local to this file.
 */
internal object MarkerDrawables {

    private const val RING_INSET_DP = 3 // white ring inset from halo edge
    private const val FILL_INSET_DP = 6 // fill inset from halo edge

    /**
     * Picks the correct idle background for a circle: "open_app" fill, nav-action fill,
     * freehand/pinch end-accent fill, or plain tap fill.
     */
    fun idleBackgroundFor(context: Context, navType: String?, freehandEnd: Boolean): Drawable =
        when {
            navType == "open_app" -> app(context)
            navType != null -> nav(context)
            freehandEnd -> freehandEnd(context)
            else -> idle(context)
        }

    /**
     * Idle marker: three-layer bullseye.
     *
     * Layer 0 — dark halo (full size, 50 % black) Layer 1 — white ring (inset [RING_INSET_DP] dp)
     * Layer 2 — blue fill (inset [FILL_INSET_DP] dp; blue-700 light / blue-500 dark)
     *
     * This guarantees the marker is always visible regardless of the background colour of the app
     * underneath.
     */
    fun idle(context: Context): Drawable {
        val dark = OverlaySettings.getMarkerDarkMode(context)
        val ringInset = dp(context, RING_INSET_DP)
        val fillInset = dp(context, FILL_INSET_DP)

        val halo =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(OverlayPalette.MARKER_HALO.toInt()) // dark outer shadow
            }
        val ring =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(OverlayPalette.MARKER_RING.toInt()) // white middle ring
            }
        val fill =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(
                    (if (dark) OverlayPalette.MARKER_FILL_IDLE_DARK
                        else OverlayPalette.MARKER_FILL_IDLE_LIGHT)
                        .toInt(),
                )
            }

        return LayerDrawable(arrayOf(halo, ring, fill)).apply {
            setLayerInset(1, ringInset, ringInset, ringInset, ringInset)
            setLayerInset(2, fillInset, fillInset, fillInset, fillInset)
        }
    }

    /**
     * Nav-action marker ("back"/"home"/"notifications"/"recents"): same three-layer bullseye as
     * [idle] but with a violet fill, so a system-action step reads as visually distinct from a
     * coordinate-based tap/freehand/pinch step at a glance.
     */
    fun nav(context: Context): Drawable {
        val dark = OverlaySettings.getMarkerDarkMode(context)
        val ringInset = dp(context, RING_INSET_DP)
        val fillInset = dp(context, FILL_INSET_DP)

        val halo =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(OverlayPalette.MARKER_HALO.toInt())
            }
        val ring =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(OverlayPalette.MARKER_RING.toInt())
            }
        val fill =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(
                    (if (dark) OverlayPalette.MARKER_FILL_NAV_DARK
                        else OverlayPalette.MARKER_FILL_NAV_LIGHT)
                        .toInt(),
                )
            }

        return LayerDrawable(arrayOf(halo, ring, fill)).apply {
            setLayerInset(1, ringInset, ringInset, ringInset, ringInset)
            setLayerInset(2, fillInset, fillInset, fillInset, fillInset)
        }
    }

    /**
     * "Open App" step marker: same three-layer bullseye as [nav] but with a teal fill, so it reads
     * as visually distinct from a fixed system-nav step (Back/Home/Notifications/Recents) despite
     * sharing all the same marker/dialog plumbing — see OverlaySettings.MARKER_FILL_APP_*.
     */
    fun app(context: Context): Drawable {
        val dark = OverlaySettings.getMarkerDarkMode(context)
        val ringInset = dp(context, RING_INSET_DP)
        val fillInset = dp(context, FILL_INSET_DP)

        val halo =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(OverlayPalette.MARKER_HALO.toInt())
            }
        val ring =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(OverlayPalette.MARKER_RING.toInt())
            }
        val fill =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(
                    (if (dark) OverlayPalette.MARKER_FILL_APP_DARK
                        else OverlayPalette.MARKER_FILL_APP_LIGHT)
                        .toInt(),
                )
            }

        return LayerDrawable(arrayOf(halo, ring, fill)).apply {
            setLayerInset(1, ringInset, ringInset, ringInset, ringInset)
            setLayerInset(2, fillInset, fillInset, fillInset, fillInset)
        }
    }

    /**
     * End-of-gesture marker: same three-layer bullseye as [idle] but with a warm accent fill, so
     * the two ends of a drawn path are instantly distinguishable regardless of light/dark marker
     * mode.
     */
    fun freehandEnd(context: Context): Drawable {
        val ringInset = dp(context, RING_INSET_DP)
        val fillInset = dp(context, FILL_INSET_DP)

        val halo =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(OverlayPalette.MARKER_HALO.toInt())
            }
        val ring =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(OverlayPalette.MARKER_RING.toInt())
            }
        val fill =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(OverlayPalette.MARKER_FILL_FREEHAND_END.toInt())
            }

        return LayerDrawable(arrayOf(halo, ring, fill)).apply {
            setLayerInset(1, ringInset, ringInset, ringInset, ringInset)
            setLayerInset(2, fillInset, fillInset, fillInset, fillInset)
        }
    }

    /**
     * Active / pressed marker — same three-layer structure but with an orange fill so the pressed
     * state is instantly distinguishable from idle blue.
     */
    fun active(context: Context): Drawable {
        val ringInset = dp(context, RING_INSET_DP)
        val fillInset = dp(context, FILL_INSET_DP)

        val halo =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(OverlayPalette.MARKER_HALO_ACTIVE.toInt())
            }
        val ring =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(OverlayPalette.MARKER_RING_ACTIVE.toInt())
            }
        val fill =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(OverlayPalette.MARKER_FILL_ACTIVE.toInt())
            }

        return LayerDrawable(arrayOf(halo, ring, fill)).apply {
            setLayerInset(1, ringInset, ringInset, ringInset, ringInset)
            setLayerInset(2, fillInset, fillInset, fillInset, fillInset)
        }
    }

    private fun dp(context: Context, value: Int): Int =
        TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value.toFloat(),
                context.resources.displayMetrics,
            )
            .toInt()
}
