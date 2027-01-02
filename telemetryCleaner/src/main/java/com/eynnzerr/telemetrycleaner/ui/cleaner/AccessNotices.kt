package com.eynnzerr.telemetrycleaner.ui.cleaner

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.eynnzerr.telemetrycleaner.R
import com.eynnzerr.telemetrycleaner.data.ChangeTarget
import com.eynnzerr.telemetrycleaner.data.DhizukuStatus
import com.eynnzerr.telemetrycleaner.data.PackageAction
import com.eynnzerr.telemetrycleaner.data.PackageDirectory
import com.eynnzerr.telemetrycleaner.ui.components.PackageInfoCard

/** Makes the startup walkthrough available before the first successful scan. */
@Composable
internal fun SetupLink(onOpen: () -> Unit) {
    TextButton(onClick = onOpen) { Text(stringResource(R.string.guide_title)) }
}

/** Explains the scope and limits of the optional bridge for the exact protected targets in a batch. */
@Composable
internal fun ProtectedNotice(
    targets: List<ChangeTarget>,
    currentUser: Int?,
    action: PackageAction,
    enhanced: Boolean,
    status: DhizukuStatus,
    onOpen: () -> Unit,
) {
    val restricted = targets.filter { it.packageName in PackageDirectory.protectedByRom }
    if (restricted.isEmpty() || action == PackageAction.RESTORE) return
    val main = currentUser != null && restricted.any { it.userId == currentUser }
    val clone = currentUser != null && restricted.any { it.userId != currentUser }
    val freeze = action == PackageAction.DISABLE
    val ready = enhanced && status == DhizukuStatus.READY
    PackageInfoCard(color = MaterialTheme.colorScheme.secondaryContainer) {
        val names = restricted.map { PackageDirectory.variants.getValue(it.packageName).displayName }.distinct()
        Text(
            stringResource(R.string.guide_protected) + " · " + names.joinToString(" / "),
            style = MaterialTheme.typography.titleSmall,
        )
        if (freeze) {
            Text(stringResource(R.string.guide_no_freeze), style = MaterialTheme.typography.bodyMedium)
            return@PackageInfoCard
        }
        if (main) {
            val message = if (ready) R.string.guide_active else R.string.guide_rom
            Text(stringResource(message), style = MaterialTheme.typography.bodyMedium)
        }
        if (clone) {
            Text(stringResource(R.string.guide_clone_body), style = MaterialTheme.typography.bodyMedium)
        }
        if (main && !ready) {
            TextButton(onClick = onOpen) { Text(stringResource(R.string.guide_open_d)) }
        }
    }
}
