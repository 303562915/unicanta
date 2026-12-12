package io.github.samolego.canta.ui.screen

import androidx.compose.runtime.Composable
import io.github.samolego.canta.data.app.AppInfo

@Composable
internal actual fun rememberTelemetryPermissionProbe(userId: Int?): (AppInfo) -> List<String> = { emptyList() }
