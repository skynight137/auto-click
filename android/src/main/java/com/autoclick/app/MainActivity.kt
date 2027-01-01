package com.autoclick.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant

// ─────────────────────────────────────────────────────────────────────────────
// Activity
//
// Visual language: iOS / Cupertino. Grouped-list sections, a segmented control,
// pill-shaped filled buttons, and Apple's system color palette (see Theme.kt /
// CupertinoType). See .agents/memory/android-cupertino-design-system.md.
// ─────────────────────────────────────────────────────────────────────────────

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.AppTheme)
        super.onCreate(savedInstanceState)
        setContent { AutoClickRoot(activity = this) }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Root
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun AutoClickRoot(activity: ComponentActivity) {
    var themeMode by remember { mutableStateOf(ThemePreferences.get(activity)) }
    var showPersonalization by remember { mutableStateOf(false) }

    BackHandler(enabled = showPersonalization) { showPersonalization = false }

    AutoClickTheme(themeMode) {
        if (showPersonalization) {
            PersonalizationScreen(
                activity = activity,
                onBack = { showPersonalization = false },
            )
        } else {
            AutoClickScreen(
                activity = activity,
                themeMode = themeMode,
                onThemeModeChange = {
                    themeMode = it
                    ThemePreferences.set(activity, it)
                },
                onOpenPersonalization = { showPersonalization = true },
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Root screen
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun AutoClickScreen(
    activity: ComponentActivity,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    onOpenPersonalization: () -> Unit,
) {
    val colors = LocalAppColors.current

    // ── Permission state ──────────────────────────────────────────────────────
    var accessibilityOk by remember { mutableStateOf(false) }
    var serviceConnected by remember { mutableStateOf(false) }
    var batteryOptOk by remember { mutableStateOf(false) }

    fun refreshPermissions() {
        accessibilityOk = AutoClickController.isAccessibilityEnabled(activity)
        serviceConnected = AutoClickController.isServiceConnected()
        batteryOptOk = AutoClickController.isBatteryOptimizationIgnored(activity)
    }

    LaunchedEffect(Unit) { refreshPermissions() }
    DisposableEffect(activity) {
        val obs =
            object : androidx.lifecycle.DefaultLifecycleObserver {
                override fun onResume(owner: androidx.lifecycle.LifecycleOwner) {
                    refreshPermissions()
                }
            }
        activity.lifecycle.addObserver(obs)
        onDispose { activity.lifecycle.removeObserver(obs) }
    }

    // ── Config state ──────────────────────────────────────────────────────────
    val defaultGestures = remember { mutableStateListOf<ClickGesture>() }

    var holdDurationMs by remember { mutableStateOf("50") }
    var actionDelayMs by remember { mutableStateOf("100") }
    var repeatCount by remember { mutableStateOf("1") }
    var executionMode by remember { mutableStateOf("forever") }
    var loopCount by remember { mutableStateOf("0") }
    var stopAfterMs by remember { mutableStateOf("10000") }
    var antiDetection by remember { mutableStateOf(false) }
    var jitterInterval by remember { mutableStateOf("50") }
    var jitterDuration by remember { mutableStateOf("10") }
    var jitterRadius by remember { mutableStateOf("5") }
    var gesturesVisible by remember { mutableStateOf(true) }

    // ── Session state ─────────────────────────────────────────────────────────
    var running by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("") }

    // ── Presets ───────────────────────────────────────────────────────────────
    var presetName by remember { mutableStateOf("") }
    var presets by remember { mutableStateOf(PresetStore.loadAll(activity)) }
    var menuForPreset by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<ClickPreset?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<ClickPreset?>(null) }
    var pendingExportJson by remember { mutableStateOf<String?>(null) }
    var pendingDiagnosticsExport by remember { mutableStateOf<String?>(null) }
    val diagnostics = (activity.application as? MainApplication)?.diagnostics

    val exportLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json"),
        ) { uri ->
            val json = pendingExportJson
            pendingExportJson = null
            if (uri == null || json == null) return@rememberLauncherForActivityResult
            try {
                activity.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
                statusMsg = "Exported."
            } catch (e: Exception) {
                statusMsg = "Export failed: ${e.message}"
            }
        }

    fun exportPreset(preset: ClickPreset) {
        pendingExportJson = PresetStore.toJsonString(listOf(preset))
        exportLauncher.launch("${sanitizeFileName(preset.name)}.json")
    }

    fun exportAllPresets() {
        if (presets.isEmpty()) {
            statusMsg = "No presets to export."
            return
        }
        pendingExportJson = PresetStore.toJsonString(presets)
        exportLauncher.launch("autoclick-presets.json")
    }

    val diagnosticsExportLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) {
            uri ->
            val text = pendingDiagnosticsExport
            pendingDiagnosticsExport = null
            if (uri == null || text == null) return@rememberLauncherForActivityResult
            try {
                activity.contentResolver.openOutputStream(uri)?.use {
                    it.write(text.toByteArray(Charsets.UTF_8))
                } ?: throw IllegalStateException("No output stream")
                statusMsg = "App log exported."
            } catch (_: Exception) {
                diagnostics?.record(
                    DiagnosticSeverity.ERROR,
                    "Could not write diagnostic export",
                )
                statusMsg = "Export failed — the app log could not be saved."
            }
        }

    fun exportDiagnostics() {
        diagnostics?.record(DiagnosticSeverity.INFO, "Diagnostic export requested")
        val rendered =
            diagnostics?.render() ?: "Auto Click diagnostic export\nDiagnostics unavailable."
        pendingDiagnosticsExport = rendered
        val timestamp = Instant.now().toString().replace(Regex("[^0-9A-Za-z]"), "").take(15)
        diagnosticsExportLauncher.launch("autoclick-log-${timestamp}Z.txt")
    }

    fun openReleasePage() {
        diagnostics?.record(DiagnosticSeverity.INFO, "Update check requested")
        try {
            activity.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.RELEASE_PAGE_URL)),
            )
        } catch (_: ActivityNotFoundException) {
            diagnostics?.record(DiagnosticSeverity.ERROR, "Could not open release page")
            statusMsg = "Update check failed — the release page could not be opened."
        } catch (_: RuntimeException) {
            diagnostics?.record(DiagnosticSeverity.ERROR, "Could not open release page")
            statusMsg = "Update check failed — the release page could not be opened."
        }
    }

    fun openReportIssue() {
        diagnostics?.record(DiagnosticSeverity.INFO, "Report issue requested")
        try {
            activity.startActivity(
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse(
                        ReportIssue.url(
                            versionName = BuildConfig.VERSION_NAME,
                            device = "${Build.MANUFACTURER} ${Build.MODEL}",
                            androidVersion =
                                "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
                        ),
                    ),
                ),
            )
        } catch (_: ActivityNotFoundException) {
            diagnostics?.record(DiagnosticSeverity.ERROR, "Could not open issue form")
            statusMsg = "Could not open the issue form."
        } catch (_: RuntimeException) {
            diagnostics?.record(DiagnosticSeverity.ERROR, "Could not open issue form")
            statusMsg = "Could not open the issue form."
        }
    }

    val importLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            try {
                val text =
                    activity.contentResolver.openInputStream(uri)?.use {
                        PresetStore.readImportText(it)
                    } ?: throw IllegalArgumentException("The selected file could not be opened.")
                val imported = PresetStore.parseJsonString(text)
                if (imported.isEmpty()) {
                    statusMsg = "No presets found in that file."
                } else {
                    val names = PresetStore.importMerge(activity, imported)
                    presets = PresetStore.loadAll(activity)
                    statusMsg =
                        if (names.size == 1) "Imported \"${names[0]}\"."
                        else "Imported ${names.size} presets."
                }
            } catch (e: Exception) {
                statusMsg = "Import failed — that file isn't a valid preset export."
            }
        }

    // ── Collapsible section state ────────────────────────────────────────────
    // Everyday sections start open; technical/optional ones start closed so a
    // first-time user sees a short, uncluttered screen and can dig in later.
    var guideExpanded by remember { mutableStateOf(true) }
    var permissionsExpanded by remember { mutableStateOf(true) }
    var presetsExpanded by remember { mutableStateOf(false) }
    var executionExpanded by remember { mutableStateOf(true) }
    var timingExpanded by remember { mutableStateOf(false) }
    var antiDetectionExpanded by remember { mutableStateOf(false) }
    var developerToolsExpanded by remember { mutableStateOf(false) }

    fun applyPreset(preset: ClickPreset) {
        defaultGestures.clear()
        defaultGestures.addAll(
            preset.gestures.map {
                ClickGesture(
                    id = it.id,
                    x = it.x,
                    y = it.y,
                    name = it.name,
                    holdDurationMs = it.holdDurationMs,
                    actionDelayMs = it.actionDelayMs,
                    repetitions = it.repetitions,
                    type = it.type,
                    path = it.path.map { pp -> PathPoint(pp.x, pp.y) },
                    path2 = it.path2.map { pp -> PathPoint(pp.x, pp.y) },
                    packageName = it.packageName,
                )
            },
        )
        holdDurationMs = preset.holdDurationMs
        actionDelayMs = preset.actionDelayMs
        repeatCount = preset.repeatCount
        executionMode = preset.executionMode
        loopCount = preset.loopCount
        stopAfterMs = preset.stopAfterMs
        antiDetection = preset.antiDetection
        jitterInterval = preset.jitterInterval
        jitterDuration = preset.jitterDuration
        jitterRadius = preset.jitterRadius
        gesturesVisible = preset.gesturesVisible
        GestureOverlayManager.setVisible(gesturesVisible)
        presetName = preset.name
        statusMsg =
            if (running) "Loaded \"${preset.name}\" — stop and restart to apply."
            else "Loaded \"${preset.name}\""
    }

    // ── Layout: outer Column = scrollable content + pinned bottom bar ─────────
    Column(modifier = Modifier.fillMaxSize().background(colors.bg)) {

        // ── Scrollable area ───────────────────────────────────────────────────
        Column(
            modifier =
                Modifier.weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {

            // ── Nav bar — iOS large title with trailing toolbar buttons ─────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Column {
                    Text(
                        "Auto Click",
                        style = CupertinoType.largeTitle,
                        color = colors.textPrimary,
                    )
                    Text(
                        "Tap automator",
                        style = CupertinoType.subhead,
                        color = colors.textSecondary,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Theme toggle: cycles SYSTEM → LIGHT → DARK → SYSTEM
                    HeaderIconButton(
                        glyph = glyphForThemeMode(themeMode),
                        contentDescription = "Toggle theme",
                        onClick = { onThemeModeChange(nextThemeMode(themeMode)) },
                        colors = colors,
                    )
                    HeaderIconButton(
                        glyph = "⚙",
                        contentDescription = "Personalization",
                        onClick = onOpenPersonalization,
                        colors = colors,
                    )
                }
            }

            // ── Getting started guide — plain-language onboarding for new users ──
            CollapsibleSection(
                title = "How This App Works",
                subtitle = "3 quick steps to get started",
                icon = "?",
                iconBubble = colors.iconBubbleBlue,
                expanded = guideExpanded,
                onToggle = { guideExpanded = !guideExpanded },
                colors = colors,
            ) {
                GuideStep(
                    number = 1,
                    text = "Turn on the permissions below so the app is allowed to tap for you.",
                    colors = colors,
                )
                GuideStep(
                    number = 2,
                    text =
                        "Tap the floating icon that appears on your screen to mark where you want it to tap.",
                    colors = colors,
                )
                GuideStep(
                    number = 3,
                    text = "Come back here and press Start at the bottom of the screen.",
                    colors = colors,
                )
            }

            // ── Permissions ───────────────────────────────────────────────────
            val openAccessibilitySettings = {
                activity.startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    },
                )
            }
            CollapsibleSection(
                title = "Permissions",
                subtitle = "Turn these on so the app is allowed to tap for you",
                icon = "◈",
                iconBubble = colors.iconBubbleBlue,
                badge = "Required",
                expanded = permissionsExpanded,
                onToggle = { permissionsExpanded = !permissionsExpanded },
                colors = colors,
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.cardElevated,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        PermissionRow(
                            icon = "◈",
                            iconBubble = colors.iconBubbleBlue,
                            label = "Accessibility Service",
                            granted = serviceConnected,
                            warning = accessibilityOk && !serviceConnected,
                            explainer =
                                when {
                                    serviceConnected -> "Turned on and ready to tap for you."
                                    accessibilityOk ->
                                        "Turned on in Settings but not active yet. Turn it off, then back on."
                                    else -> "Lets the app tap the screen on your behalf."
                                },
                            actionLabel =
                                when {
                                    serviceConnected -> null
                                    accessibilityOk -> "Toggle"
                                    else -> "Enable"
                                },
                            onOpenSettings = openAccessibilitySettings,
                            colors = colors,
                        )
                        RowDivider(colors)
                        PermissionRow(
                            icon = "⚡",
                            iconBubble = colors.iconBubbleGreen,
                            label = "Unrestricted Battery",
                            granted = batteryOptOk,
                            explainer =
                                "Stops your phone from pausing taps when you switch to another app.",
                            actionLabel = if (batteryOptOk) null else "Allow",
                            onOpenSettings = {
                                AutoClickController.requestIgnoreBatteryOptimizations(activity)
                            },
                            colors = colors,
                        )
                    }
                }
                val oemLabel = remember { AutoClickController.knownOemLabel() }
                if (oemLabel != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.accentAmber.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("⚠", color = colors.accentAmber, fontSize = 14.sp)
                                Text(
                                    "$oemLabel phones pause background apps on their own, separately from Android's battery settings above. If auto-tap stops the moment you switch apps, allow autostart / background activity for Auto Click too.",
                                    color = colors.textSecondary,
                                    style = CupertinoType.footnote,
                                    lineHeight = 15.sp,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            TextButton(
                                onClick = { AutoClickController.openAutostartSettings(activity) },
                                modifier = Modifier.align(Alignment.End),
                            ) {
                                Text(
                                    "Open $oemLabel Settings",
                                    color = colors.accentBlue,
                                    style = CupertinoType.footnote,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        "Using a Xiaomi, Oppo, Vivo, Realme, OnePlus, or Huawei phone? Also go to Settings → Apps → Auto Click → Battery and allow autostart / background activity.",
                        color = colors.textMuted,
                        style = CupertinoType.footnote,
                        lineHeight = 15.sp,
                    )
                }
            }

            // ── Developer tools ───────────────────────────────────────────────
            CollapsibleSection(
                title = "Developer tools",
                subtitle = "Export app-owned diagnostics or open the release page",
                icon = "⚙",
                iconBubble = colors.iconBubbleBlue,
                badge = "Optional",
                expanded = developerToolsExpanded,
                onToggle = { developerToolsExpanded = !developerToolsExpanded },
                colors = colors,
            ) {
                Text(
                    "Logs include bounded app events and device/APK details only. They do not include preset contents or system-wide logcat.",
                    color = colors.textSecondary,
                    style = CupertinoType.footnote,
                    lineHeight = 15.sp,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TextButton(
                        onClick = { exportDiagnostics() },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            "Export app log…",
                            color = colors.accentBlue,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    TextButton(
                        onClick = { openReleasePage() },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            "Check for updates",
                            color = colors.accentBlue,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TextButton(
                        onClick = { openReportIssue() },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            ReportIssue.label,
                            color = colors.accentBlue,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                }
                Text(
                    "The release page is where you manually choose and install an APK.",
                    color = colors.textMuted,
                    style = CupertinoType.footnote,
                    lineHeight = 15.sp,
                )
            }

            // ── Presets ───────────────────────────────────────────────────────
            CollapsibleSection(
                title = "Saved Setups",
                subtitle = "Save your settings now to reuse them later",
                icon = "★",
                iconBubble = colors.iconBubbleAmber,
                badge = "Optional",
                expanded = presetsExpanded,
                onToggle = { presetsExpanded = !presetsExpanded },
                colors = colors,
            ) {
                CupertinoTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    placeholder = "Preset name",
                    colors = colors,
                )
                Spacer(Modifier.height(2.dp))
                PillButton(
                    label = "Save These Settings",
                    color = colors.accentBlue,
                    onClick = {
                        val trimmed = presetName.trim()
                        if (trimmed.isEmpty()) {
                            statusMsg = "Enter a preset name first."
                            return@PillButton
                        }
                        val currentGestures =
                            if (running) {
                                AutoClickService.instance?.getGestures() ?: defaultGestures.toList()
                            } else defaultGestures.toList()
                        if (currentGestures.isEmpty()) {
                            statusMsg =
                                "No gesture added yet — add a tap or freehand gesture via the floating panel first."
                            return@PillButton
                        }
                        val currentGesturesVisible =
                            if (running) GestureOverlayManager.isVisible() else gesturesVisible
                        gesturesVisible = currentGesturesVisible
                        try {
                            PresetStore.save(
                                activity,
                                ClickPreset(
                                    name = trimmed,
                                    gestures =
                                        currentGestures.map {
                                            PresetGesture(
                                                id = it.id,
                                                x = it.x,
                                                y = it.y,
                                                name = it.name,
                                                holdDurationMs = it.holdDurationMs,
                                                actionDelayMs = it.actionDelayMs,
                                                repetitions = it.repetitions,
                                                type = it.type,
                                                path =
                                                    it.path.map { pp ->
                                                        PresetPathPoint(pp.x, pp.y)
                                                    },
                                                path2 =
                                                    it.path2.map { pp ->
                                                        PresetPathPoint(pp.x, pp.y)
                                                    },
                                                packageName = it.packageName,
                                            )
                                        },
                                    holdDurationMs = holdDurationMs,
                                    actionDelayMs = actionDelayMs,
                                    repeatCount = repeatCount,
                                    executionMode = executionMode,
                                    loopCount = loopCount,
                                    stopAfterMs = stopAfterMs,
                                    antiDetection = antiDetection,
                                    jitterInterval = jitterInterval,
                                    jitterDuration = jitterDuration,
                                    jitterRadius = jitterRadius,
                                    gesturesVisible = currentGesturesVisible,
                                ),
                            )
                            presets = PresetStore.loadAll(activity)
                            statusMsg = "Saved \"$trimmed\"."
                        } catch (_: IllegalArgumentException) {
                            statusMsg = "Save failed — check the preset values."
                        }
                    },
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TextButton(
                        onClick = { importLauncher.launch(arrayOf("application/json")) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            "Import…",
                            color = colors.accentBlue,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    TextButton(
                        onClick = { exportAllPresets() },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            "Export All…",
                            color = colors.accentBlue,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                if (presets.isEmpty()) {
                    Text(
                        "No saved presets yet.",
                        color = colors.textMuted,
                        style = CupertinoType.footnote,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                } else {
                    Column(
                        modifier =
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.cardElevated),
                    ) {
                        presets.forEachIndexed { index, preset ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier =
                                    Modifier.fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text("★", color = colors.accentAmber, fontSize = 13.sp)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    preset.name,
                                    color = colors.textPrimary,
                                    style = CupertinoType.callout,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { applyPreset(preset) }) {
                                    Text(
                                        "Load",
                                        color = colors.accentBlue,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                                Box {
                                    TextButton(onClick = { menuForPreset = preset.name }) {
                                        Text(
                                            "⋯",
                                            color = colors.textSecondary,
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = menuForPreset == preset.name,
                                        onDismissRequest = { menuForPreset = null },
                                        containerColor = colors.card,
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Rename", color = colors.textPrimary) },
                                            onClick = {
                                                menuForPreset = null
                                                renameTarget = preset
                                                renameText = preset.name
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Export…", color = colors.textPrimary) },
                                            onClick = {
                                                menuForPreset = null
                                                exportPreset(preset)
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Delete", color = colors.accentRed) },
                                            onClick = {
                                                menuForPreset = null
                                                deleteTarget = preset
                                            },
                                        )
                                    }
                                }
                            }
                            if (index != presets.lastIndex) RowDivider(colors, inset = 12.dp)
                        }
                    }
                }
            }

            // ── Execution mode ────────────────────────────────────────────────
            CollapsibleSection(
                title = "How It Runs",
                subtitle = "Choose when the tapping should stop",
                icon = "↻",
                iconBubble = colors.iconBubbleGreen,
                expanded = executionExpanded,
                onToggle = { executionExpanded = !executionExpanded },
                colors = colors,
            ) {
                SegmentedControl(
                    segments =
                        listOf(
                            "forever" to "Run Forever",
                            "count" to "Repeat X Times",
                            "timed" to "Run For a While",
                        ),
                    selected = executionMode,
                    onSelect = { executionMode = it },
                    colors = colors,
                )
                when (executionMode) {
                    "forever" ->
                        Text(
                            "Keeps tapping until you press Stop.",
                            color = colors.textSecondary,
                            style = CupertinoType.footnote,
                        )
                    "count" ->
                        LabeledField("How many times to repeat", loopCount, colors) {
                            loopCount = it
                        }
                    "timed" ->
                        DurationField(
                            label = "Stop after",
                            msValue = stopAfterMs,
                            colors = colors,
                            defaultUnit = DurationUnit.SEC,
                        ) {
                            stopAfterMs = it
                        }
                }
            }

            // ── Timing ────────────────────────────────────────────────────────
            CollapsibleSection(
                title = "Speed Settings",
                subtitle = "Optional — the defaults already work well",
                icon = "⏱",
                iconBubble = colors.iconBubbleBlue,
                badge = "Advanced",
                expanded = timingExpanded,
                onToggle = { timingExpanded = !timingExpanded },
                colors = colors,
            ) {
                Text(
                    "Tap ms / sec / min next to a field to enter the value in whichever unit is easiest.",
                    color = colors.textMuted,
                    style = CupertinoType.footnote,
                )
                DurationField(
                    label = "How long to hold each tap",
                    msValue = holdDurationMs,
                    colors = colors,
                    maxMs = AutoClickService.MAX_HOLD_DURATION_MS,
                ) {
                    holdDurationMs = it
                }
                DurationField("Wait time before each tap", actionDelayMs, colors) {
                    actionDelayMs = it
                }
                LabeledField("How many times to tap each gesture", repeatCount, colors) {
                    repeatCount = it
                }
            }

            // ── Anti-detection ────────────────────────────────────────────────
            CollapsibleSection(
                title = "Randomize Taps",
                subtitle = "Optional — makes taps look more human",
                icon = "≈",
                iconBubble = colors.iconBubbleRed,
                badge = "Advanced",
                expanded = antiDetectionExpanded,
                onToggle = { antiDetectionExpanded = !antiDetectionExpanded },
                colors = colors,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Turn on randomizing",
                            color = colors.textPrimary,
                            style = CupertinoType.body,
                        )
                        Text(
                            "Slightly varies timing and position so taps don't look robotic.",
                            color = colors.textSecondary,
                            style = CupertinoType.footnote,
                        )
                    }
                    Switch(
                        checked = antiDetection,
                        onCheckedChange = { antiDetection = it },
                        colors =
                            SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = colors.accentGreen,
                            ),
                    )
                }
                if (antiDetection) {
                    DurationField("Vary the wait time by ±", jitterInterval, colors) {
                        jitterInterval = it
                    }
                    DurationField("Vary the hold time by ±", jitterDuration, colors) {
                        jitterDuration = it
                    }
                    LabeledField("Move the tap position by up to (pixels)", jitterRadius, colors) {
                        jitterRadius = it
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
        }

        // ── Pinned bottom bar — Start / Stop + status ─────────────────────────
        Surface(
            color = colors.bg,
            shadowElevation = 12.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Status feedback (shown when non-empty)
                if (statusMsg.isNotEmpty()) {
                    Row(
                        modifier =
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.accentRed.copy(alpha = 0.12f))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("ⓘ", color = colors.accentRed, fontSize = 14.sp)
                        Text(
                            statusMsg,
                            color = colors.accentRed,
                            style = CupertinoType.footnote,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (!running) {
                    PillButton(
                        label = "Start Service",
                        color = colors.accentGreen,
                        height = 52.dp,
                        fontSize = 17.sp,
                        onClick = {
                            statusMsg = ""
                            if (!accessibilityOk) {
                                statusMsg = "Enable the Accessibility service first."
                                return@PillButton
                            }
                            if (AutoClickService.instance == null) {
                                activity.startActivity(
                                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                    },
                                )
                                statusMsg =
                                    "Toggle the Accessibility service off and back on, then return here."
                                return@PillButton
                            }
                            val reps = repeatCount.toIntOrNull()?.coerceAtLeast(1) ?: 1
                            // Starting is allowed even with zero gestures — the
                            // floating panel opens (paused) either way, and is
                            // the only place gestures can be added for a
                            // first-time user with no saved preset yet. The
                            // panel's own ▶ (resume) button is what refuses to
                            // run the job while the gesture list is empty.
                            val started =
                                AutoClickController.start(
                                    context = activity,
                                    // Gestures loaded from a preset keep their own saved
                                    // name/hold/delay/repeat overrides (set via each
                                    // gesture's settings dialog) — "reps" below only
                                    // seeds gestures added later from the floating panel.
                                    gestures = defaultGestures.toList(),
                                    actionDelayMs = actionDelayMs.toLongOrNull() ?: 100L,
                                    holdDurationMs = holdDurationMs.toLongOrNull() ?: 50L,
                                    executionMode = executionMode,
                                    loopCount = loopCount.toIntOrNull() ?: 0,
                                    loopDelayMs = 0L,
                                    stopAfterMs = stopAfterMs.toLongOrNull() ?: 0L,
                                    antiDetection = antiDetection,
                                    jitterIntervalMs = jitterInterval.toLongOrNull() ?: 0L,
                                    jitterDurationMs = jitterDuration.toLongOrNull() ?: 0L,
                                    jitterRadiusPx = jitterRadius.toFloatOrNull() ?: 0f,
                                    gesturesVisible = gesturesVisible,
                                    defaultRepetitions = reps,
                                    onStop = { running = false },
                                )
                            if (started) running = true
                            else
                                statusMsg =
                                    "Failed to start. Check that the Accessibility service is active."
                        },
                    )
                } else {
                    PillButton(
                        label = "Stop",
                        color = colors.accentRed,
                        height = 52.dp,
                        fontSize = 17.sp,
                        onClick = {
                            // AutoClickController.stop() -> AutoClickService.stop()
                            // deterministically invokes this session's onStop
                            // (set to `running = false` when it was started
                            // above), so no need to also set it here.
                            AutoClickController.stop()
                        },
                    )
                }
            }
        }
    }

    renameTarget?.let { target ->
        RenamePresetDialog(
            value = renameText,
            onValueChange = { renameText = it },
            onCancel = { renameTarget = null },
            onConfirm = {
                val trimmed = renameText.trim()
                when {
                    trimmed.isEmpty() -> statusMsg = "Enter a preset name first."
                    trimmed != target.name && presets.any { it.name == trimmed } ->
                        statusMsg = "A preset named \"$trimmed\" already exists."
                    else -> {
                        if (PresetStore.rename(activity, target.name, trimmed)) {
                            presets = PresetStore.loadAll(activity)
                            if (presetName == target.name) presetName = trimmed
                            statusMsg = "Renamed to \"$trimmed\"."
                        }
                    }
                }
                renameTarget = null
            },
            colors = colors,
        )
    }

    deleteTarget?.let { target ->
        DeletePresetDialog(
            presetName = target.name,
            onCancel = { deleteTarget = null },
            onConfirm = {
                PresetStore.delete(activity, target.name)
                presets = PresetStore.loadAll(activity)
                statusMsg = "Deleted \"${target.name}\"."
                deleteTarget = null
            },
            colors = colors,
        )
    }
}
