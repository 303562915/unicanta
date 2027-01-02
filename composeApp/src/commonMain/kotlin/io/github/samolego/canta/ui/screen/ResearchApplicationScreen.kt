package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.community.ResearchApp
import io.github.samolego.canta.data.community.ResearchStatus
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.app_community_retry
import io.github.samolego.canta.generated.resources.app_list_restricted_open_settings
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.mine_airport_pending
import io.github.samolego.canta.generated.resources.research_airport_title
import io.github.samolego.canta.generated.resources.research_apply_title
import io.github.samolego.canta.generated.resources.research_approved
import io.github.samolego.canta.generated.resources.research_consent
import io.github.samolego.canta.generated.resources.research_empty
import io.github.samolego.canta.generated.resources.research_email_action
import io.github.samolego.canta.generated.resources.research_email_loading
import io.github.samolego.canta.generated.resources.research_email_notice
import io.github.samolego.canta.generated.resources.research_email_title
import io.github.samolego.canta.generated.resources.research_entry_options
import io.github.samolego.canta.generated.resources.research_invitation_open
import io.github.samolego.canta.generated.resources.research_locked
import io.github.samolego.canta.generated.resources.research_pending
import io.github.samolego.canta.generated.resources.research_pending_title
import io.github.samolego.canta.generated.resources.research_preview
import io.github.samolego.canta.generated.resources.research_preview_clear
import io.github.samolego.canta.generated.resources.research_preview_count
import io.github.samolego.canta.generated.resources.research_preview_local
import io.github.samolego.canta.generated.resources.research_rejected
import io.github.samolego.canta.generated.resources.research_review_alternative
import io.github.samolego.canta.generated.resources.research_review_notice_title
import io.github.samolego.canta.generated.resources.research_review_purpose
import io.github.samolego.canta.generated.resources.research_review_retention
import io.github.samolego.canta.generated.resources.research_status_unavailable
import io.github.samolego.canta.generated.resources.research_submit
import io.github.samolego.canta.generated.resources.research_submit_failed
import io.github.samolego.canta.generated.resources.research_unavailable
import io.github.samolego.canta.ui.component.CheckboxRow
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.permission.needsRequest
import io.github.samolego.canta.ui.permission.rememberAppListAccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal fun researchEntryTitle(
    status: ResearchStatus?,
    hasAccess: Boolean = status == ResearchStatus.APPROVED,
): StringResource = when {
    hasAccess -> Res.string.research_airport_title
    status == ResearchStatus.PENDING -> Res.string.research_pending_title
    else -> Res.string.mine_airport_pending
}

@Composable
internal fun ResearchApplicationScreen(
    platform: CantaPlatform,
    status: ResearchStatus?,
    onSubmit: suspend (List<ResearchApp>) -> Boolean,
    onBack: () -> Unit,
    onRetry: (() -> Unit)? = null,
    onOpenInvitation: () -> Unit = {},
    emailBound: Boolean? = null,
    onOpenEmail: () -> Unit = {},
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            ScreenTopBar(
                title = stringResource(Res.string.research_apply_title),
                onNavigateBack = onBack,
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            when (status) {
                null, ResearchStatus.APPROVED, ResearchStatus.PENDING -> {
                    LazyColumn(
                        contentPadding = PaddingValues(vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        item { ResearchAccessOverview(onOpenInvitation = onOpenInvitation) }
                        item {
                            when (status) {
                                ResearchStatus.APPROVED -> ResearchStatusMessage(Res.string.research_approved)
                                ResearchStatus.PENDING -> ResearchStatusMessage(Res.string.research_pending)
                                else -> if (onRetry == null) {
                                    LinearProgressIndicator(Modifier.fillMaxWidth())
                                } else {
                                    ResearchStatusMessage(Res.string.research_status_unavailable)
                                    Button(onClick = onRetry) { Text(stringResource(Res.string.app_community_retry)) }
                                }
                            }
                        }
                    }
                }
                ResearchStatus.LOCKED, ResearchStatus.ELIGIBLE, ResearchStatus.REJECTED -> key(status, emailBound) {
                    if (emailBound == true) {
                        ResearchApplicationForm(
                            platform = platform,
                            rejected = status == ResearchStatus.REJECTED,
                            onSubmit = onSubmit,
                            onBack = onBack,
                            onOpenInvitation = onOpenInvitation,
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            item { ResearchAccessOverview(onOpenInvitation = onOpenInvitation) }
                            item {
                                ResearchEmailNotice(
                                    emailBound = emailBound,
                                    onOpenEmail = onOpenEmail,
                                    onRetry = onRetry,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResearchEmailNotice(
    emailBound: Boolean?,
    onOpenEmail: () -> Unit,
    onRetry: (() -> Unit)?,
) {
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(Res.string.research_email_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(Res.string.research_email_notice),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (emailBound == null) {
                if (onRetry == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(
                        stringResource(Res.string.research_email_loading),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        stringResource(Res.string.research_status_unavailable),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Button(onClick = onRetry, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(Res.string.app_community_retry))
                    }
                }
            } else {
                Button(onClick = onOpenEmail, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(Res.string.research_email_action))
                }
            }
        }
    }
}

@Composable
private fun ResearchStatusMessage(message: StringResource) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Text(text = stringResource(message), modifier = Modifier.fillMaxWidth().padding(20.dp))
    }
}

@Composable
private fun ResearchAccessOverview(onOpenInvitation: () -> Unit, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(24.dp), color = colors.primaryContainer) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = stringResource(Res.string.research_entry_options),
                style = MaterialTheme.typography.titleLarge,
                color = colors.onPrimaryContainer,
            )
            Text(
                text = stringResource(Res.string.research_locked),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onPrimaryContainer,
            )
            OutlinedButton(onClick = onOpenInvitation, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(Res.string.research_invitation_open))
            }
        }
    }
}

@Composable
private fun ResearchApplicationForm(
    platform: CantaPlatform,
    rejected: Boolean,
    onSubmit: suspend (List<ResearchApp>) -> Boolean,
    onBack: () -> Unit,
    onOpenInvitation: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    // Keep the preview and consent only while this form is open. Submit exactly what was shown.
    var apps by remember { mutableStateOf(emptyList<ResearchApp>()) }
    var agreed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<StringResource?>(null) }

    fun proceed() {
        if (busy || (apps.isNotEmpty() && !agreed)) return
        busy = true
        error = null
        scope.launch {
            try {
                if (apps.isEmpty()) {
                    val preview = platform.loadResearchApps()
                    when {
                        preview == null -> error = Res.string.research_unavailable
                        preview.isEmpty() -> error = Res.string.research_empty
                        else -> apps = preview
                    }
                } else if (onSubmit(apps)) {
                    agreed = false
                    apps = emptyList()
                } else {
                    error = Res.string.research_submit_failed
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = if (apps.isEmpty()) Res.string.research_unavailable else Res.string.research_submit_failed
            } finally {
                busy = false
            }
        }
    }

    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { ResearchAccessOverview(onOpenInvitation = onOpenInvitation, enabled = !busy) }
            if (rejected) {
                item { Text(stringResource(Res.string.research_rejected), color = colors.error) }
            }
            item {
                Surface(shape = RoundedCornerShape(24.dp), color = colors.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(Res.string.research_review_notice_title), style = typography.titleMedium)
                        Text(
                            text = stringResource(Res.string.research_review_alternative),
                            style = typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                        Text(stringResource(Res.string.research_review_purpose), style = typography.bodyLarge)
                        Text(
                            text = stringResource(Res.string.research_review_retention),
                            style = typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
            if (apps.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(Res.string.research_preview_count, apps.size), style = typography.titleMedium)
                        Text(
                            stringResource(Res.string.research_preview_local),
                            style = typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = { apps = emptyList(); agreed = false; error = null },
                            enabled = !busy,
                        ) { Text(stringResource(Res.string.research_preview_clear)) }
                    }
                }
                items(apps, key = { it.packageName }) { app ->
                    Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceContainerLow) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(app.name, style = typography.bodyLarge)
                            Text(app.packageName, style = typography.bodyMedium, color = colors.onSurfaceVariant)
                        }
                    }
                }
                item {
                    CheckboxRow(
                        checked = agreed,
                        onCheckedChange = { agreed = it },
                        label = stringResource(Res.string.research_consent),
                        enabled = !busy,
                    )
                }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(stringResource(it), color = colors.error, style = typography.bodyMedium) }
        if (error == Res.string.research_unavailable) {
            val access = rememberAppListAccess()
            if (access.needsRequest) {
                TextButton(onClick = access.openSettings) {
                    Text(stringResource(Res.string.app_list_restricted_open_settings))
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack, enabled = !busy) { Text(stringResource(Res.string.cancel)) }
            Button(
                onClick = ::proceed,
                enabled = !busy && (apps.isEmpty() || agreed),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) {
                Text(stringResource(if (apps.isEmpty()) Res.string.research_preview else Res.string.research_submit))
            }
        }
    }
}
