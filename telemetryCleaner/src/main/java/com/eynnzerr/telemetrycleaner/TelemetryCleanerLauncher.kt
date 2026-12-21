package com.eynnzerr.telemetrycleaner

import android.content.Context
import android.content.Intent

/** Opens the unmodified upstream experience as an in-app destination. */
object TelemetryCleanerLauncher {
    const val EXTRA_OPEN_DHIZUKU_GUIDE = "com.eynnzerr.telemetrycleaner.OPEN_DHIZUKU_GUIDE"

    fun open(context: Context) {
        launch(context, dhizukuGuide = false)
    }

    fun openDhizukuGuide(context: Context) {
        launch(context, dhizukuGuide = true)
    }

    private fun launch(context: Context, dhizukuGuide: Boolean) {
        initializeTelemetryCleaner(context)
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_OPEN_DHIZUKU_GUIDE, dhizukuGuide)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
    }
}
