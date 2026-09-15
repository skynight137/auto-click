package com.autoclick.app

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToLong

// ─────────────────────────────────────────────────────────────────────────────
// Reusable Cupertino-style building blocks used by MainActivity.kt's
// AutoClickScreen/AutoClickRoot. Split out of MainActivity.kt as a pure
// code-organization refactor (2026-07-30 multi-axis code review, finding #10)
// — no behavior change: every declaration below is unchanged from its
// original form, just moved to its own file and (where called across files)
// widened from `private` to `internal`. See CONTRIBUTING.md's review step
// for how changes here are reviewed before merge.
// ─────────────────────────────────────────────────────────────────────────────

// ── Theme mode helpers ──────────────────────────────────────────────────────

internal fun nextThemeMode(current: ThemeMode): ThemeMode =
    when (current) {
        ThemeMode.LIGHT -> ThemeMode.DARK
        ThemeMode.DARK -> ThemeMode.SYSTEM
        ThemeMode.SYSTEM -> ThemeMode.LIGHT
    }

// ☀ light  ☾ dark  ◐ system (follows OS setting)
internal fun glyphForThemeMode(mode: ThemeMode): String =
    when (mode) {
        ThemeMode.LIGHT -> "☀"
        ThemeMode.DARK -> "☾"
        ThemeMode.SYSTEM -> "◐"
    }

/** Strips characters that are unsafe in a filename, for suggested preset-export filenames. */
internal fun sanitizeFileName(name: String): String {
    val cleaned = name.trim().replace(Regex("[^A-Za-z0-9 _-]"), "_")
    return cleaned.ifEmpty { "preset" }
}

/** A small circular toolbar button used in screen headers (theme toggle, settings, back). */
@Composable
fun HeaderIconButton(
    glyph: String,
    onClick: () -> Unit,
    colors: AppColors,
    contentDescription: String = "",
) {
    Surface(
        shape = CircleShape,
        color = colors.modeInactiveBg,
        modifier = Modifier.size(38.dp).clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Text(
                glyph,
                fontSize = 16.sp,
                color = colors.accentBlue,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * A tappable card section that expands/collapses its content — keeps the screen short and
 * unintimidating for first-time users while still letting anyone dig into every option. Tap the
 * header (or the chevron) to toggle.
 */
@Composable
internal fun CollapsibleSection(
    title: String,
    subtitle: String,
    icon: String,
    iconBubble: Color,
    expanded: Boolean,
    onToggle: () -> Unit,
    colors: AppColors,
    badge: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val chevronRotation by animateFloatAsState(if (expanded) 90f else 0f, label = "chevronRotation")

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.card,
        modifier = Modifier.fillMaxWidth().animateContentSize(),
    ) {
        Column {
            Row(
                modifier =
                    Modifier.fillMaxWidth()
                        .clickable(onClick = onToggle)
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier =
                        Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(iconBubble),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(icon, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(12.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, color = colors.textPrimary, style = CupertinoType.headline)
                        if (badge != null) {
                            Spacer(Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = colors.modeInactiveBg,
                            ) {
                                Text(
                                    badge.uppercase(),
                                    color = colors.textSecondary,
                                    style = CupertinoType.caption2Emphasized,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                    Text(subtitle, color = colors.textSecondary, style = CupertinoType.footnote)
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    "›",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textMuted,
                    modifier = Modifier.graphicsLayer { rotationZ = chevronRotation },
                )
            }
            if (expanded) {
                Column(
                    modifier =
                        Modifier.padding(horizontal = 14.dp, vertical = 0.dp)
                            .padding(bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = content,
                )
            }
        }
    }
}

/** A single numbered step in the plain-language "How This App Works" guide. */
@Composable
internal fun GuideStep(number: Int, text: String, colors: AppColors) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier.size(22.dp).clip(CircleShape).background(colors.modeInactiveBg),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "$number",
                color = colors.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text,
            color = colors.textPrimary,
            style = CupertinoType.callout,
            lineHeight = 20.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

/** Hairline divider matching iOS list rows — inset from the leading edge, not full-bleed. */
@Composable
internal fun RowDivider(colors: AppColors, inset: androidx.compose.ui.unit.Dp = 56.dp) {
    HorizontalDivider(
        color = colors.border,
        thickness = 0.6.dp,
        modifier = Modifier.padding(start = inset),
    )
}

@Composable
internal fun PermissionRow(
    icon: String,
    iconBubble: Color,
    label: String,
    granted: Boolean,
    explainer: String,
    onOpenSettings: () -> Unit,
    warning: Boolean = false,
    actionLabel: String? = if (!granted) "Enable" else null,
    colors: AppColors,
) {
    val statusColor =
        when {
            granted -> colors.accentGreen
            warning -> colors.warning
            else -> colors.textMuted
        }
    val statusGlyph =
        when {
            granted -> "✓"
            warning -> "!"
            else -> null
        }

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(iconBubble),
            contentAlignment = Alignment.Center,
        ) {
            Text(icon, color = Color.White, fontSize = 15.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, color = colors.textPrimary, style = CupertinoType.body)
            Text(
                explainer,
                color = if (warning) colors.warning else colors.textSecondary,
                style = CupertinoType.footnote,
                lineHeight = 16.sp,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (actionLabel != null) {
            TextButton(onClick = onOpenSettings) {
                Text(
                    actionLabel,
                    color = colors.accentBlue,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        } else if (statusGlyph != null) {
            Text(statusGlyph, color = statusColor, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** Filled, no-border text field on a slightly recessed surface — matches iOS form fields. */
@Composable
internal fun CupertinoTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    colors: AppColors,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        placeholder = { Text(placeholder, color = colors.textMuted, style = CupertinoType.body) },
        textStyle = CupertinoType.body.copy(color = colors.textPrimary),
        keyboardOptions =
            androidx.compose.foundation.text.KeyboardOptions(keyboardType = keyboardType),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)),
        colors =
            TextFieldDefaults.colors(
                focusedContainerColor = colors.cardElevated,
                unfocusedContainerColor = colors.cardElevated,
                disabledContainerColor = colors.cardElevated,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                cursorColor = colors.accentBlue,
                focusedTextColor = colors.textPrimary,
                unfocusedTextColor = colors.textPrimary,
            ),
    )
}

/** Small confirmation dialog for renaming a saved preset in place. */
@Composable
internal fun RenamePresetDialog(
    value: String,
    onValueChange: (String) -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    colors: AppColors,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = colors.card,
        title = {
            Text("Rename Preset", color = colors.textPrimary, style = CupertinoType.headline)
        },
        text = {
            CupertinoTextField(
                value = value,
                onValueChange = onValueChange,
                placeholder = "Preset name",
                colors = colors,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Save", color = colors.accentBlue, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text("Cancel", color = colors.textSecondary)
            }
        },
    )
}

/** Confirmation dialog shown before a saved preset is permanently deleted. */
@Composable
internal fun DeletePresetDialog(
    presetName: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    colors: AppColors,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = colors.card,
        title = {
            Text(
                "Delete \"$presetName\"?",
                color = colors.textPrimary,
                style = CupertinoType.headline,
            )
        },
        text = {
            Text(
                "This can't be undone. All gestures and timing saved in this preset will be lost.",
                color = colors.textSecondary,
                style = CupertinoType.body,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Delete", color = colors.accentRed, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text("Cancel", color = colors.textSecondary)
            }
        },
    )
}

/** Capsule-shaped filled button — iOS's default prominent button style. */
@Composable
fun PillButton(
    label: String,
    color: Color,
    onClick: () -> Unit,
    height: androidx.compose.ui.unit.Dp = 46.dp,
    fontSize: androidx.compose.ui.unit.TextUnit = 16.sp,
) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(height),
        shape = RoundedCornerShape(height / 2),
        colors = ButtonDefaults.buttonColors(containerColor = color),
    ) {
        Text(label, fontSize = fontSize, fontWeight = FontWeight.SemiBold, color = Color.White)
    }
}

@Composable
internal fun LabeledField(
    label: String,
    value: String,
    colors: AppColors,
    onValueChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = colors.textSecondary, style = CupertinoType.footnote)
        CupertinoTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = "",
            colors = colors,
            keyboardType = KeyboardType.Number,
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Unit-converting duration field — lets an amateur user type "10" and pick
// "sec" instead of doing the ms math themselves. The underlying value passed
// to/from the caller (and saved in presets) is always plain milliseconds as a
// string; only the on-screen text is shown/edited in the chosen unit.
// ─────────────────────────────────────────────────────────────────────────────

internal enum class DurationUnit(val label: String, val multiplierMs: Long) {
    MS("ms", 1L),
    SEC("sec", 1_000L),
    MIN("min", 60_000L),
}

/** Formats a plain-ms value string into the given unit, trimmed to at most 3 decimals. */
private fun formatMsForUnit(msValue: String, unit: DurationUnit): String {
    val ms = msValue.toLongOrNull() ?: return msValue
    if (unit == DurationUnit.MS) return ms.toString()
    val scaled =
        (ms * 1000) / unit.multiplierMs // value * 1000, integer math — no locale/rounding surprises
    val whole = scaled / 1000
    val frac = scaled % 1000
    if (frac == 0L) return whole.toString()
    val fracDigits = frac.toString().padStart(3, '0').trimEnd('0')
    return "$whole.$fracDigits"
}

/**
 * A numeric field with an inline ms/sec/min switcher. The label row shows the unit picker; the
 * field below always edits the amount in the current unit.
 */
@Composable
internal fun DurationField(
    label: String,
    msValue: String,
    colors: AppColors,
    defaultUnit: DurationUnit = DurationUnit.MS,
    /**
     * If set, values above this (in ms) get silently clamped down when the gesture actually runs
     * (see [AutoClickService.MAX_HOLD_DURATION_MS]). Shows an inline warning instead of letting
     * that happen invisibly.
     */
    maxMs: Long? = null,
    onMsValueChange: (String) -> Unit,
) {
    var unit by remember { mutableStateOf(defaultUnit) }
    var text by remember { mutableStateOf(formatMsForUnit(msValue, unit)) }
    var lastMs by remember { mutableStateOf(msValue) }

    // Resync the displayed text only when the ms value changed for a reason
    // other than this field's own edit (e.g. a preset was just loaded).
    if (msValue != lastMs) {
        lastMs = msValue
        text = formatMsForUnit(msValue, unit)
    }

    val exceedsMax = maxMs != null && (lastMs.toLongOrNull() ?: 0L) > maxMs

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                color = colors.textSecondary,
                style = CupertinoType.footnote,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            CompactUnitPicker(
                selected = unit,
                onSelect = { newUnit ->
                    text = formatMsForUnit(lastMs, newUnit)
                    unit = newUnit
                },
                colors = colors,
            )
        }
        CupertinoTextField(
            value = text,
            onValueChange = { newText ->
                text = newText
                val amount = newText.toDoubleOrNull()
                if (amount != null && amount >= 0) {
                    val msStr = (amount * unit.multiplierMs).roundToLong().toString()
                    lastMs = msStr
                    onMsValueChange(msStr)
                }
            },
            placeholder = "",
            colors = colors,
            keyboardType = KeyboardType.Decimal,
        )
        if (exceedsMax) {
            Text(
                "Capped at ${formatMsForUnit(maxMs.toString(), unit)}${unit.label} while running",
                color = colors.warning,
                style = CupertinoType.caption,
            )
        }
    }
}

/** Compact 3-way ms/sec/min switcher, sized to sit inline next to a field's label. */
@Composable
private fun CompactUnitPicker(
    selected: DurationUnit,
    onSelect: (DurationUnit) -> Unit,
    colors: AppColors,
) {
    Row(
        modifier =
            Modifier.clip(RoundedCornerShape(8.dp)).background(colors.modeInactiveBg).padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        DurationUnit.values().forEach { candidate ->
            val isSelected = candidate == selected
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = if (isSelected) colors.card else Color.Transparent,
                shadowElevation = if (isSelected) 1.dp else 0.dp,
                modifier = Modifier.clickable { onSelect(candidate) },
            ) {
                Text(
                    candidate.label,
                    color = if (isSelected) colors.accentBlue else colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
    }
}

/** Native iOS segmented control — gray track, elevated selected pill, no color fill. */
@Composable
internal fun SegmentedControl(
    segments: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    colors: AppColors,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier =
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(9.dp))
                .background(colors.modeInactiveBg)
                .padding(2.dp),
    ) {
        segments.forEach { (key, label) ->
            val isSelected = selected == key
            Surface(
                shape = RoundedCornerShape(7.dp),
                color = if (isSelected) colors.card else Color.Transparent,
                shadowElevation = if (isSelected) 2.dp else 0.dp,
                modifier = Modifier.weight(1f).clickable { onSelect(key) },
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(vertical = 8.dp),
                ) {
                    Text(
                        label,
                        color = colors.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
