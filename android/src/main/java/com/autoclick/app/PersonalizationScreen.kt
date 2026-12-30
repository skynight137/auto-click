package com.autoclick.app

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

/**
 * "Personalization" screen — reached from the ⚙ icon in [AutoClickScreen]'s header.
 *
 * Three tabs, presented as an iOS segmented control under a nav bar with a leading back chevron
 * ("‹") — matching the app's Cupertino visual language (see Theme.kt):
 * 1. Panel — size / transparency / dark-mode for the floating control panel.
 * 2. Markers — size / transparency / dark-mode for the gesture marker dots.
 * 3. Reorder — drag to change the display order of the control panel's buttons.
 *
 * Every control writes through to [OverlaySettings], whose setters fire live-update callbacks in
 * [FloatingButtonService] and [GestureOverlayManager], so changes apply immediately without needing
 * to stop/restart the session.
 */
@Composable
fun PersonalizationScreen(activity: ComponentActivity, onBack: () -> Unit) {
    val colors = LocalAppColors.current
    var selectedTab by remember { mutableStateOf(0) }

    Column(
        modifier =
            Modifier.fillMaxSize()
                .background(colors.bg)
                .padding(horizontal = 16.dp, vertical = 20.dp),
    ) {
        // ── Nav bar ───────────────────────────────────────────────────────────
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "‹",
                fontSize = 30.sp,
                fontWeight = FontWeight.Medium,
                color = colors.accentBlue,
                modifier = Modifier.clickable(onClick = onBack).padding(end = 4.dp),
            )
            Spacer(Modifier.width(4.dp))
            Column {
                Text(
                    "Personalization",
                    style = CupertinoType.title2,
                    color = colors.textPrimary,
                )
                Text(
                    "Customize how it looks on screen",
                    style = CupertinoType.footnote,
                    color = colors.textSecondary,
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        // ── Tab bar — iOS segmented control ──────────────────────────────────
        val tabs =
            listOf(
                Triple("⧉", "Panel", 0),
                Triple("◎", "Markers", 1),
                Triple("☰", "Reorder", 2),
            )
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(colors.modeInactiveBg)
                    .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            tabs.forEach { (glyph, label, index) ->
                val selected = selectedTab == index
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = if (selected) colors.card else Color.Transparent,
                    shadowElevation = if (selected) 2.dp else 0.dp,
                    modifier = Modifier.weight(1f).clickable { selectedTab = index },
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 9.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            glyph,
                            fontSize = 17.sp,
                            color = if (selected) colors.accentBlue else colors.textSecondary,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            label,
                            fontSize = 10.sp,
                            color = if (selected) colors.textPrimary else colors.textSecondary,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        // ── Tab content ───────────────────────────────────────────────────────
        Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            when (selectedTab) {
                0 -> PanelStyleTab(activity, colors)
                1 -> MarkerStyleTab(activity, colors)
                else -> ReorderTab(activity, colors)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Shared grouped-card wrapper (matches MainActivity's GroupedSection look)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun SettingsCard(colors: AppColors, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.card,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Tab 1 — Floating Control + Monitor style
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun PanelStyleTab(context: Context, colors: AppColors) {
    var size by remember { mutableStateOf(OverlaySettings.getPanelSizeScale(context)) }
    var transparency by remember { mutableStateOf(OverlaySettings.getPanelTransparency(context)) }
    var dark by remember { mutableStateOf(OverlaySettings.getPanelDarkMode(context)) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SettingsCard(colors) {
            StyleSlider(
                label = "Size",
                value = size,
                valueRange = OverlaySettings.PANEL_SIZE_MIN..OverlaySettings.PANEL_SIZE_MAX,
                onValueChange = {
                    size = it
                    OverlaySettings.setPanelSizeScale(context, it)
                },
                colors = colors,
            )
            RowDividerFull(colors)
            StyleSlider(
                label = "Transparency",
                value = transparency,
                valueRange = 0f..1f,
                onValueChange = {
                    transparency = it
                    OverlaySettings.setPanelTransparency(context, it)
                },
                colors = colors,
            )
            RowDividerFull(colors)
            StyleSwitchRow(
                label = "Dark mode",
                checked = dark,
                onCheckedChange = {
                    dark = it
                    OverlaySettings.setPanelDarkMode(context, it)
                },
                colors = colors,
            )
        }
        InfoNote("Changes apply instantly, even during a running session.", colors)
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Tab 2 — Gesture Marker style
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun MarkerStyleTab(context: Context, colors: AppColors) {
    var size by remember { mutableStateOf(OverlaySettings.getMarkerSizeScale(context)) }
    var transparency by remember { mutableStateOf(OverlaySettings.getMarkerTransparency(context)) }
    var dark by remember { mutableStateOf(OverlaySettings.getMarkerDarkMode(context)) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SettingsCard(colors) {
            StyleSlider(
                label = "Size",
                value = size,
                valueRange = OverlaySettings.MARKER_SIZE_MIN..OverlaySettings.MARKER_SIZE_MAX,
                onValueChange = {
                    size = it
                    OverlaySettings.setMarkerSizeScale(context, it)
                },
                colors = colors,
            )
            RowDividerFull(colors)
            StyleSlider(
                label = "Transparency",
                value = transparency,
                valueRange = 0f..1f,
                onValueChange = {
                    transparency = it
                    OverlaySettings.setMarkerTransparency(context, it)
                },
                colors = colors,
            )
            RowDividerFull(colors)
            StyleSwitchRow(
                label = "Dark fill style",
                checked = dark,
                onCheckedChange = {
                    dark = it
                    OverlaySettings.setMarkerDarkMode(context, it)
                },
                colors = colors,
            )
        }
        InfoNote(
            "Markers use a 3-layer ring (dark halo → white ring → blue fill) so they're always visible on any background. Transparency is capped so taps still pass through.",
            colors,
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Shared style controls
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun RowDividerFull(colors: AppColors) {
    HorizontalDivider(color = colors.border, thickness = 0.6.dp)
}

@Composable
private fun StyleSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    colors: AppColors,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = colors.textPrimary, style = CupertinoType.body)
            val pct =
                (((value - valueRange.start) / (valueRange.endInclusive - valueRange.start)) * 100)
                    .roundToInt()
            Text("$pct%", color = colors.textSecondary, style = CupertinoType.footnote)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors =
                SliderDefaults.colors(
                    thumbColor = colors.accentBlue,
                    activeTrackColor = colors.accentBlue,
                    inactiveTrackColor = colors.modeInactiveBg,
                ),
        )
    }
}

@Composable
private fun StyleSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    colors: AppColors,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = colors.textPrimary, style = CupertinoType.body)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors =
                SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = colors.accentGreen,
                ),
        )
    }
}

@Composable
private fun InfoNote(text: String, colors: AppColors) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.cardElevated)
                .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("ⓘ", color = colors.textSecondary, fontSize = 13.sp)
        Text(text, color = colors.textSecondary, style = CupertinoType.footnote, lineHeight = 16.sp)
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Tab 3 — Reorder the control panel's buttons
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun ReorderTab(context: Context, colors: AppColors) {
    val order = remember {
        mutableStateListOf<OverlaySettings.PanelButton>().apply {
            addAll(OverlaySettings.getButtonOrder(context))
        }
    }
    var draggingButton by remember { mutableStateOf<OverlaySettings.PanelButton?>(null) }
    var dragOffsetPx by remember { mutableStateOf(0f) }
    val density = LocalDensity.current
    val rowHeightDp = 58.dp
    val rowHeightPx = with(density) { rowHeightDp.toPx() }

    Column {
        InfoNote("Drag ☰ to rearrange the floating panel's buttons.", colors)
        Spacer(Modifier.height(12.dp))
        Column(
            modifier =
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.card),
        ) {
            order.forEachIndexed { index, button ->
                key(button) {
                    val isDragging = draggingButton == button
                    Surface(
                        color =
                            if (isDragging) colors.accentBlue.copy(alpha = 0.10f)
                            else Color.Transparent,
                        shadowElevation = if (isDragging) 4.dp else 0.dp,
                        modifier =
                            Modifier.fillMaxWidth()
                                .height(rowHeightDp)
                                .zIndex(if (isDragging) 1f else 0f)
                                .graphicsLayer {
                                    translationY = if (isDragging) dragOffsetPx else 0f
                                },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier =
                                    Modifier.size(30.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(colors.iconBubbleBlue),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(glyphForButton(button), fontSize = 14.sp, color = Color.White)
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(
                                labelForButton(button),
                                style = CupertinoType.body,
                                color = colors.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "☰",
                                fontSize = 18.sp,
                                color = colors.textMuted,
                                textAlign = TextAlign.Center,
                                modifier =
                                    Modifier.size(36.dp).wrapContentHeight().pointerInput(button) {
                                        detectDragGestures(
                                            onDragStart = {
                                                draggingButton = button
                                                dragOffsetPx = 0f
                                            },
                                            onDragEnd = {
                                                draggingButton = null
                                                dragOffsetPx = 0f
                                                OverlaySettings.setButtonOrder(
                                                    context,
                                                    order.toList(),
                                                )
                                            },
                                            onDragCancel = {
                                                draggingButton = null
                                                dragOffsetPx = 0f
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                dragOffsetPx += dragAmount.y
                                                val steps =
                                                    (dragOffsetPx / rowHeightPx).roundToInt()
                                                if (steps != 0) {
                                                    val from = order.indexOf(button)
                                                    val to =
                                                        (from + steps).coerceIn(0, order.lastIndex)
                                                    if (to != from) {
                                                        order.add(to, order.removeAt(from))
                                                        dragOffsetPx -= steps * rowHeightPx
                                                    }
                                                }
                                            },
                                        )
                                    },
                            )
                        }
                    }
                    if (index != order.lastIndex) RowDividerFull(colors)
                }
            }
        }
    }
}

private fun glyphForButton(button: OverlaySettings.PanelButton): String =
    when (button) {
        OverlaySettings.PanelButton.PAUSE -> "▶"
        OverlaySettings.PanelButton.ADD -> "+"
        OverlaySettings.PanelButton.FREEHAND -> "✎"
        OverlaySettings.PanelButton.PINCH -> "🤏"
        OverlaySettings.PanelButton.REMOVE -> "−"
        OverlaySettings.PanelButton.EYE -> "👁"
        OverlaySettings.PanelButton.PRESETS -> "⇄"
        OverlaySettings.PanelButton.BACK -> "←"
        OverlaySettings.PanelButton.HOME -> "⌂"
        OverlaySettings.PanelButton.NOTIFICATIONS -> "🔔"
        OverlaySettings.PanelButton.RECENTS -> "☰"
        OverlaySettings.PanelButton.OPEN_APP -> "📱"
        OverlaySettings.PanelButton.SAVE_PRESET -> "💾"
        OverlaySettings.PanelButton.STOP -> "✕"
        OverlaySettings.PanelButton.COLLAPSE -> "∧"
    }

private fun labelForButton(button: OverlaySettings.PanelButton): String =
    when (button) {
        OverlaySettings.PanelButton.PAUSE -> "Pause / Resume"
        OverlaySettings.PanelButton.ADD -> "Add tap"
        OverlaySettings.PanelButton.FREEHAND -> "Record freehand gesture"
        OverlaySettings.PanelButton.PINCH -> "Record pinch/zoom gesture"
        OverlaySettings.PanelButton.REMOVE -> "Remove last gesture"
        OverlaySettings.PanelButton.EYE -> "Show / hide gestures"
        OverlaySettings.PanelButton.PRESETS -> "Switch saved setup"
        OverlaySettings.PanelButton.BACK -> "Add Back step"
        OverlaySettings.PanelButton.HOME -> "Add Home step"
        OverlaySettings.PanelButton.NOTIFICATIONS -> "Add notification-shade step"
        OverlaySettings.PanelButton.RECENTS -> "Add Recents (switch apps) step"
        OverlaySettings.PanelButton.OPEN_APP -> "Add Open App step"
        OverlaySettings.PanelButton.SAVE_PRESET -> "Save setup as preset"
        OverlaySettings.PanelButton.STOP -> "Stop"
        OverlaySettings.PanelButton.COLLAPSE -> "Collapse / expand"
    }
