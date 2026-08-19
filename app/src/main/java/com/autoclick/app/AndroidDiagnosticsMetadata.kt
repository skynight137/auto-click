package com.autoclick.app

import android.content.Context
import android.os.Build

object AndroidDiagnosticsMetadata {
    fun collect(context: Context): DiagnosticsMetadata {
        val packageInfo =
            runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0)
                }
                .getOrNull()

        val versionCode =
            packageInfo?.let {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.longVersionCode
                else it.versionCode.toLong()
            }
                ?: BuildConfig.VERSION_CODE.toLong()

        return DiagnosticsMetadata(
            applicationId = BuildConfig.APPLICATION_ID,
            versionName = packageInfo?.versionName ?: BuildConfig.VERSION_NAME,
            versionCode = versionCode,
            releaseChannel = BuildConfig.RELEASE_CHANNEL,
            androidRelease = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            supportedAbis = Build.SUPPORTED_ABIS?.toList(),
        )
    }
}