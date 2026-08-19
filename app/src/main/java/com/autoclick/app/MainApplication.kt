package com.autoclick.app

import android.app.Application
import java.time.Instant

class MainApplication : Application() {
    lateinit var diagnostics: AppDiagnostics
        private set

    override fun onCreate() {
        super.onCreate()
        diagnostics =
            AppDiagnostics(
                metadata = AndroidDiagnosticsMetadata.collect(this),
                clock = { Instant.now().toString() },
            )
        diagnostics.record(DiagnosticSeverity.INFO, "Application started")
    }
}
