package com.autoclick.app

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// ─────────────────────────────────────────────────────────────────────────────
// App-wide theme (Light / Dark / System) for the Auto Click screen itself.
//
// Visual language: iOS / Cupertino — Apple's Human Interface Guidelines system
// colors, grouped-table-view surfaces, and San-Francisco-style type scale.
// See .agents/memory/android-cupertino-design-system.md for the full rationale.
//
// This is DISTINCT from OverlaySettings' panel/marker "Dark mode" toggles —
// those style the floating overlay that draws on top of other apps, and are
// intentionally independent so a user can e.g. run a light-themed app screen
// with dark floating controls, or vice versa.
// ─────────────────────────────────────────────────────────────────────────────

enum class ThemeMode {
    LIGHT,
    DARK,
    SYSTEM,
}

/** Persists the user's chosen app theme (separate prefs file from overlay/preset settings). */
object ThemePreferences {
    private const val PREFS = "autoclick_app_settings"
    private const val KEY_THEME = "theme_mode"

    fun get(context: Context): ThemeMode {
        val raw = prefs(context).getString(KEY_THEME, ThemeMode.SYSTEM.name)
        return try {
            ThemeMode.valueOf(raw ?: ThemeMode.SYSTEM.name)
        } catch (_: Exception) {
            ThemeMode.SYSTEM
        }
    }

    fun set(context: Context, mode: ThemeMode) {
        prefs(context).edit().putString(KEY_THEME, mode.name).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/**
 * Semantic colours used throughout MainActivity's UI — swapped as a whole when the theme changes.
 * Values are Apple's iOS system colors (Human Interface Guidelines), mapped onto this app's
 * existing field names so call sites didn't need to change.
 */
data class AppColors(
    val bg: Color, // systemGroupedBackground
    val card: Color, // secondarySystemGroupedBackground (grouped card / list surface)
    val cardElevated: Color, // tertiarySystemGroupedBackground (nested row inside a card)
    val accentBlue: Color, // systemBlue — primary actions, links, selection
    val accentGreen: Color, // systemGreen — success / "on" state
    val accentRed: Color, // systemRed — destructive actions
    val accentAmber: Color, // systemOrange
    val warning: Color, // systemYellow-ish warning tone
    val textPrimary: Color, // label
    val textSecondary: Color, // secondaryLabel
    val textMuted: Color, // tertiaryLabel
    val border: Color, // separator (hairline dividers)
    val modeInactiveBg: Color, // systemGray5 — segmented control track
    val iconBubbleBlue: Color,
    val iconBubbleGreen: Color,
    val iconBubbleRed: Color,
    val iconBubbleAmber: Color,
)

val DarkAppColors =
    AppColors(
        bg = Color(0xFF000000),
        card = Color(0xFF1C1C1E),
        cardElevated = Color(0xFF2C2C2E),
        accentBlue = Color(0xFF0A84FF),
        accentGreen = Color(0xFF30D158),
        accentRed = Color(0xFFFF453A),
        accentAmber = Color(0xFFFF9F0A),
        warning = Color(0xFFFFD60A),
        textPrimary = Color(0xFFFFFFFF),
        textSecondary = Color(0xFFEBEBF5).copy(alpha = 0.65f),
        textMuted = Color(0xFFEBEBF5).copy(alpha = 0.38f),
        border = Color(0xFF38383A),
        modeInactiveBg = Color(0xFF2C2C2E),
        iconBubbleBlue = Color(0xFF0A84FF),
        iconBubbleGreen = Color(0xFF30D158),
        iconBubbleRed = Color(0xFFFF453A),
        iconBubbleAmber = Color(0xFFFF9F0A),
    )

val LightAppColors =
    AppColors(
        bg = Color(0xFFF2F2F7),
        card = Color(0xFFFFFFFF),
        cardElevated = Color(0xFFF2F2F7),
        accentBlue = Color(0xFF007AFF),
        accentGreen = Color(0xFF34C759),
        accentRed = Color(0xFFFF3B30),
        accentAmber = Color(0xFFFF9500),
        warning = Color(0xFFB25000),
        textPrimary = Color(0xFF000000),
        textSecondary = Color(0xFF3C3C43).copy(alpha = 0.6f),
        textMuted = Color(0xFF3C3C43).copy(alpha = 0.32f),
        border = Color(0xFF3C3C43).copy(alpha = 0.29f),
        modeInactiveBg = Color(0xFFE5E5EA),
        iconBubbleBlue = Color(0xFF007AFF),
        iconBubbleGreen = Color(0xFF34C759),
        iconBubbleRed = Color(0xFFFF3B30),
        iconBubbleAmber = Color(0xFFFF9500),
    )

val LocalAppColors = staticCompositionLocalOf { DarkAppColors }

/**
 * SF-Pro-inspired type scale (San Francisco isn't licensed for redistribution off Apple platforms,
 * so this approximates its proportions/weights on the default platform font). Named after Apple's
 * Text Styles for easy reuse.
 */
object CupertinoType {
    val largeTitle =
        TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
    val title2 =
        TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp)
    val headline =
        TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
    val body =
        TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Normal, letterSpacing = (-0.2).sp)
    val callout =
        TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Normal, letterSpacing = (-0.1).sp)
    val subhead = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal)
    val footnote = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal)
    val caption = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal)
    val caption2Emphasized =
        TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp)
}

@Composable
fun AutoClickTheme(themeMode: ThemeMode, content: @Composable () -> Unit) {
    val useDark =
        when (themeMode) {
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
        }
    val colors = if (useDark) DarkAppColors else LightAppColors

    CompositionLocalProvider(LocalAppColors provides colors) {
        MaterialTheme(
            colorScheme =
                if (useDark) {
                    darkColorScheme(
                        background = colors.bg,
                        surface = colors.card,
                        primary = colors.accentBlue,
                        onPrimary = Color.White,
                        onBackground = colors.textPrimary,
                        onSurface = colors.textPrimary,
                    )
                } else {
                    lightColorScheme(
                        background = colors.bg,
                        surface = colors.card,
                        primary = colors.accentBlue,
                        onPrimary = Color.White,
                        onBackground = colors.textPrimary,
                        onSurface = colors.textPrimary,
                    )
                },
            typography = Typography(),
            content = content,
        )
    }
}
