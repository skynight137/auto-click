package com.autoclick.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils

/**
 * Stateless helper that centralises permission checks and service start/stop so MainActivity can
 * stay focused on UI.
 */
object AutoClickController {

    // ── Permission checks ──────────────────────────────────────────────────

    fun isAccessibilityEnabled(context: Context): Boolean =
        try {
            val enabled =
                Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                ) ?: ""
            val target = "${context.packageName}/${AutoClickService::class.java.canonicalName}"
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabled)
            splitter.any { it.equals(target, ignoreCase = true) }
        } catch (_: Exception) {
            false
        }

    /** True only when the accessibility service process is actually bound and running. */
    fun isServiceConnected(): Boolean = AutoClickService.instance != null

    /**
     * True when the OS will NOT freeze/kill this app's background work (Doze / App Standby). If
     * false, the click loop and gesture dispatch can be paused by the system the moment another app
     * comes to the foreground — the most common reason auto-tapping "only works inside this app".
     */
    fun isBatteryOptimizationIgnored(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
    }

    /** Opens the system dialog to exempt this app from battery optimization directly. */
    fun requestIgnoreBatteryOptimizations(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            context.startActivity(
                Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:${context.packageName}"),
                    )
                    .apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK },
            )
        }
    }

    // ── OEM autostart / background-lock guidance ───────────────────────────
    //
    // Android's own battery-optimization exemption (above) is not enough on
    // several OEM skins — Xiaomi (MIUI), Oppo/Realme (ColorOS), Vivo
    // (Funtouch/OriginOS), and Huawei (EMUI) all layer an extra, vendor-only
    // "autostart" / "startup manager" toggle on top of stock Android that
    // silently kills background services regardless of that exemption. This
    // is the most common real-world cause of "auto-tap only works inside
    // this app" (see .agents/memory/android-autoclick-cross-app.md). There is
    // no public API for this — component names below are the same
    // well-known, widely-used ones other open-source "autostart permission"
    // helpers target; they intentionally include a stock-Settings fallback
    // as the deprecated fallback, and each entry is checked with
    // resolveActivity() before being offered, so a device build that removes
    // or renames one is silently skipped rather than opening a dead screen.

    /** True when [Build.MANUFACTURER] matches a brand known to need extra autostart setup. */
    fun isKnownAutostartRestrictedOem(): Boolean = knownOemLabel() != null

    /**
     * Human-readable brand name for the manufacturer-specific hint text, or null if not a known
     * case.
     */
    fun knownOemLabel(): String? {
        val manufacturer = Build.MANUFACTURER.lowercase()
        val brand = Build.BRAND.lowercase()
        return when {
            "xiaomi" in manufacturer || "redmi" in brand || "poco" in brand -> "Xiaomi"
            "oppo" in manufacturer -> "Oppo"
            "realme" in manufacturer || "realme" in brand -> "Realme"
            "vivo" in manufacturer -> "Vivo"
            "huawei" in manufacturer || "honor" in manufacturer -> "Huawei"
            "oneplus" in manufacturer -> "OnePlus"
            "asus" in manufacturer -> "Asus"
            else -> null
        }
    }

    /** Candidate autostart/background-lock settings screens per OEM, tried in order. */
    private fun oemAutostartCandidates(): List<Intent> {
        val manufacturer = Build.MANUFACTURER.lowercase()
        val brand = Build.BRAND.lowercase()
        val names: List<Pair<String, String>> =
            when {
                "xiaomi" in manufacturer || "redmi" in brand || "poco" in brand ->
                    listOf(
                        "com.miui.securitycenter" to
                            "com.miui.permcenter.autostart.AutoStartManagementActivity",
                    )
                "oppo" in manufacturer ->
                    listOf(
                        "com.coloros.safecenter" to
                            "com.coloros.safecenter.permission.startup.StartupAppListActivity",
                        "com.coloros.safecenter" to
                            "com.coloros.safecenter.startupapp.StartupAppListActivity",
                        "com.oppo.safe" to
                            "com.oppo.safe.permission.startup.StartupAppListActivity",
                    )
                "realme" in manufacturer || "realme" in brand ->
                    listOf(
                        "com.coloros.safecenter" to
                            "com.coloros.safecenter.permission.startup.StartupAppListActivity",
                        "com.oppo.safe" to
                            "com.oppo.safe.permission.startup.StartupAppListActivity",
                    )
                "vivo" in manufacturer ->
                    listOf(
                        "com.vivo.permissionmanager" to
                            "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
                        "com.iqoo.secure" to
                            "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
                    )
                "huawei" in manufacturer || "honor" in manufacturer ->
                    listOf(
                        "com.huawei.systemmanager" to
                            "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
                        "com.huawei.systemmanager" to
                            "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity",
                    )
                "oneplus" in manufacturer ->
                    listOf(
                        "com.oneplus.security" to
                            "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity",
                    )
                "asus" in manufacturer ->
                    listOf(
                        "com.asus.mobilemanager" to
                            "com.asus.mobilemanager.autostart.AutoStartActivity",
                    )
                else -> emptyList()
            }
        return names.map { (pkg, cls) ->
            Intent().apply {
                component = android.content.ComponentName(pkg, cls)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
        }
    }

    /**
     * Opens this device's OEM-specific autostart/background-lock settings screen when one can be
     * resolved; otherwise falls back to this app's own "App info" settings page (where the user can
     * usually find an equivalent battery/autostart toggle manually). Always succeeds in opening
     * *some* relevant screen.
     */
    fun openAutostartSettings(context: Context) {
        val resolved =
            oemAutostartCandidates().firstOrNull {
                it.resolveActivity(context.packageManager) != null
            }
        val intent =
            resolved
                ?: Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${context.packageName}"),
                    )
                    .apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
        context.startActivity(intent)
    }

    // ── Service control ────────────────────────────────────────────────────

    /**
     * Builds a [ClickConfig] from the supplied parameters and hands it to [AutoClickService]. Also
     * starts [FloatingButtonService].
     *
     * [gestures] may be empty — the floating panel still starts, showing an empty gesture list that
     * the user can populate later via the panel's "+" button or by loading a preset. The job itself
     * refuses to run (see the floating panel's ▶ button) until at least one gesture exists.
     *
     * Returns `false` if the service is not connected or parameters are invalid.
     */
    fun start(
        context: Context,
        gestures: List<ClickGesture>,
        actionDelayMs: Long,
        holdDurationMs: Long,
        executionMode: String,
        loopCount: Int,
        loopDelayMs: Long,
        stopAfterMs: Long,
        antiDetection: Boolean,
        jitterIntervalMs: Long,
        jitterDurationMs: Long,
        jitterRadiusPx: Float,
        gesturesVisible: Boolean,
        /**
         * "Repeat per gesture" — also applied to gestures added later via the floating overlay's
         * "+" button.
         */
        defaultRepetitions: Int = 1,
        onStop: () -> Unit,
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val service = AutoClickService.instance ?: return false
        if (
            executionMode !in setOf("forever", "count", "timed") ||
                loopCount < 0 ||
                stopAfterMs < 0 ||
                actionDelayMs < 0 ||
                holdDurationMs < 0 ||
                jitterIntervalMs < 0 ||
                jitterDurationMs < 0 ||
                !jitterRadiusPx.isFinite() ||
                jitterRadiusPx < 0f ||
                defaultRepetitions < 1
        )
            return false

        val config =
            ClickConfig(
                gestures = gestures,
                // Clamped here — the single choke point every caller (manual
                // start, "load preset then start") goes through — so a 0/blank
                // field or an old preset saved before this floor existed can't
                // make the click loop fire gestures faster than the floor allows.
                actionDelayMs = actionDelayMs.coerceAtLeast(AutoClickService.MIN_ACTION_DELAY_MS),
                holdDurationMs =
                    holdDurationMs.coerceAtLeast(AutoClickService.MIN_HOLD_DURATION_MS),
                executionMode = executionMode,
                loopCount = loopCount,
                loopDelayMs = loopDelayMs,
                stopAfterMs = stopAfterMs,
                antiDetection = antiDetection,
                jitterIntervalMs = jitterIntervalMs,
                jitterDurationMs = jitterDurationMs,
                jitterRadiusPx = jitterRadiusPx,
                defaultRepetitions = defaultRepetitions,
                onStop = {
                    onStop()
                    context.stopService(Intent(context, FloatingButtonService::class.java))
                },
            )

        val started = service.start(config)
        if (started) {
            val intent =
                Intent(context, FloatingButtonService::class.java).apply {
                    putExtra(FloatingButtonService.EXTRA_GESTURES_VISIBLE, gesturesVisible)
                }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
        return started
    }

    /**
     * [AutoClickService.stop] is now the single source of truth for session teardown — it invokes
     * the session's `onStop` (wired up in [start] above to stop [FloatingButtonService] and notify
     * the caller) itself, deterministically, exactly once. Callers don't need to duplicate any part
     * of that cleanup here.
     */
    fun stop() {
        AutoClickService.instance?.stop()
    }
}
