package com.eynnzerr.telemetrycleaner

import android.content.Context
import android.content.Intent

/** Opens the unmodified upstream experience as an in-app destination. */
object TelemetryCleanerLauncher {
    fun open(context: Context) {
        initializeTelemetryCleaner(context)
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
