@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.eynnzerr.telemetrycleaner.ui.settings

import android.content.ActivityNotFoundException
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TonalToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.eynnzerr.telemetrycleaner.R
import com.eynnzerr.telemetrycleaner.data.DhizukuStatus
import com.eynnzerr.telemetrycleaner.data.PrivilegeBackend
import com.eynnzerr.telemetrycleaner.data.PrivilegeConnection
import com.eynnzerr.telemetrycleaner.data.PrivilegeStatus
import com.eynnzerr.telemetrycleaner.ui.components.PackageInfoCard
import com.eynnzerr.telemetrycleaner.ui.components.SecondaryListHeading
import com.eynnzerr.telemetrycleaner.ui.components.SecondaryListScreen
import com.eynnzerr.telemetrycleaner.ui.components.actionLabel
import com.eynnzerr.telemetrycleaner.ui.components.performDhizukuStatusAction
import com.eynnzerr.telemetrycleaner.ui.components.segmentedItemShape

/** Reactive setup checklist. All external authorization actions require a button press. */
@Composable
internal fun AccessGuideScreen(
    startWithDhizuku: Boolean,
    connection: PrivilegeConnection,
    dhizuku: DhizukuStatus,
    enhanced: Boolean,
    extraSpaceCount: Int = 0,
    onAuthorize: () -> Unit,
    onAuthorizeDhizuku: () -> Unit,
    onEnable: () -> Unit,
    onRefresh: () -> Unit,
    onOpenLink: (String) -> Unit,
    onBack: () -> Unit,
) {
    var showDhizuku by rememberSaveable { mutableStateOf(startWithDhizuku) }
    val context = LocalContext.current
    val shizukuBackend = connection.backend == PrivilegeBackend.SHIZUKU
    val status = connection.status
    val running = shizukuBackend && (status == PrivilegeStatus.PERMISSION_REQUIRED || status == PrivilegeStatus.READY)
    val authorized = shizukuBackend && status == PrivilegeStatus.READY
    val installed = shizukuBackend && (running || status == PrivilegeStatus.STOPPED)
    val activated = dhizuku == DhizukuStatus.PERMISSION_REQUIRED || dhizuku == DhizukuStatus.READY
    val steps = if (showDhizuku) {
        listOf(
            GuideStep(R.string.guide_install_d, R.string.guide_install_d_body, dhizuku != DhizukuStatus.MISSING),
            GuideStep(R.string.guide_activate, R.string.guide_activate_body, activated),
            GuideStep(R.string.guide_allow_d, R.string.guide_allow_d_body, dhizuku == DhizukuStatus.READY),
            GuideStep(R.string.guide_enable, R.string.guide_enable_body, enhanced && dhizuku == DhizukuStatus.READY),
        )
    } else {
        val start = if (Build.VERSION.SDK_INT >= 30) R.string.guide_start_modern else R.string.guide_start_legacy
        listOf(
            GuideStep(R.string.guide_install_s, R.string.guide_install_s_body, installed),
            GuideStep(R.string.guide_start_s, start, running),
            GuideStep(R.string.guide_allow_s, R.string.guide_allow_s_body, authorized),
        )
    }
    val help = if (showDhizuku) {
        listOf(
            R.string.guide_users to R.string.guide_users_body,
            R.string.guide_accounts to R.string.guide_accounts_body,
            R.string.guide_clone to R.string.guide_clone_body,
        )
    } else {
        listOf(R.string.guide_sync to R.string.guide_sync_body, R.string.guide_denied to R.string.guide_denied_body)
    }
    val guideUrl = if (showDhizuku) "https://github.com/iamr0s/Dhizuku/discussions/16"
    else "https://shizuku.rikka.app/guide/setup/"
    SecondaryListScreen(R.string.guide_title, onBack) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                for (isDhizuku in listOf(false, true)) {
                    TonalToggleButton(
                        checked = showDhizuku == isDhizuku,
                        onCheckedChange = { showDhizuku = isDhizuku },
                        modifier = Modifier.weight(1f),
                        shapes = if (isDhizuku) ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else ButtonGroupDefaults.connectedLeadingButtonShapes(),
                    ) { Text(if (isDhizuku) "Dhizuku" else "Shizuku") }
                }
            }
            GuideProgress(showDhizuku, steps.count { it.complete }, steps.size)
            if (showDhizuku && !activated && extraSpaceCount > 0) {
                PackageInfoCard(
                    modifier = Modifier.padding(bottom = 12.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                ) {
                    Text(stringResource(R.string.guide_users), style = MaterialTheme.typography.titleSmall)
                    Text(
                        pluralStringResource(R.plurals.guide_multi_user_warning, extraSpaceCount, extraSpaceCount),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        items(steps.size) { i ->
            val step = steps[i]
            GuideStepCard(step, i, steps.size) {
                if (steps.indexOfFirst { !it.complete } == i) {
                    when {
                        showDhizuku && !authorized -> GuideAction(R.string.guide_service_needed) { showDhizuku = false }
                        showDhizuku && dhizuku == DhizukuStatus.READY -> GuideAction(R.string.guide_enable, onEnable)
                        showDhizuku -> GuideAction(dhizuku.actionLabel()) {
                            performDhizukuStatusAction(context, dhizuku, onAuthorizeDhizuku, onRefresh)
                        }
                        shizukuBackend && status == PrivilegeStatus.MISSING -> GuideAction(R.string.get_shizuku) {
                            onOpenLink("https://github.com/RikkaApps/Shizuku/releases/latest")
                        }
                        shizukuBackend && status == PrivilegeStatus.STOPPED -> GuideAction(R.string.open_shizuku) {
                            val launch = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                                ?: context.packageManager.getLaunchIntentForPackage("af.shizuku.plus.api")
                            if (launch != null) {
                                try {
                                    context.startActivity(launch)
                                } catch (_: ActivityNotFoundException) {
                                    onOpenLink(guideUrl)
                                } catch (_: SecurityException) {
                                    onOpenLink(guideUrl)
                                }
                            } else {
                                onOpenLink(guideUrl)
                            }
                        }
                        shizukuBackend && status == PrivilegeStatus.PERMISSION_REQUIRED -> GuideAction(R.string.authorize, onAuthorize)
                        else -> GuideAction(R.string.guide_retry, onRefresh)
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { onOpenLink(guideUrl) }) { Text(stringResource(R.string.guide_official)) }
                TextButton(onClick = onRefresh) { Text(stringResource(R.string.guide_retry)) }
            }
            SecondaryListHeading(R.string.guide_help)
        }
        items(help.size) { i ->
            val (title, body) = help[i]
            PackageInfoCard(shape = segmentedItemShape(i, help.size)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(body), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
