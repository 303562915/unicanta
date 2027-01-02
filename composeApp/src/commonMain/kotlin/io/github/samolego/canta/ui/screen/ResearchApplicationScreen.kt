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
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import io.github.samolego.canta.generated.resources.ah_title
import io.github.samolego.canta.generated.resources.app_community_retry
import io.github.samolego.canta.generated.resources.app_list_restricted_open_settings
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.mine_airport_pending
import io.github.samolego.canta.generated.resources.research_apply_title
import io.github.samolego.canta.generated.resources.research_approved
import io.github.samolego.canta.generated.resources.research_consent
import io.github.samolego.canta.generated.resources.research_empty
import io.github.samolego.canta.generated.resources.research_locked
import io.github.samolego.canta.generated.resources.research_pending
import io.github.samolego.canta.generated.resources.research_preview
import io.github.samolego.canta.generated.resources.research_preview_count
import io.github.samolego.canta.generated.resources.research_rejected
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

internal fun researchEntryTitle(status: ResearchStatus?): StringResource = when (status) {
    null, ResearchStatus.LOCKED -> Res.string.mine_airport_pending
    ResearchStatus.ELIGIBLE, ResearchStatus.REJECTED, ResearchStatus.PENDING -> Res.string.research_apply_title
    ResearchStatus.APPROVED -> Res.string.ah_title
}

@Composable
internal fun ResearchApplicationScreen(
    platform: CantaPlatform,
    status: ResearchStatus?,
    onSubmit: suspend (List<ResearchApp>) -> Boolean,
    onBack: () -> Unit,
    onRetry: (() -> Unit)? = null,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            ScreenTopBar(
                title = stringResource(researchEntryTitle(status)),
                onNavigateBack = onBack,
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            when (status) {
                null -> if (onRetry == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    ResearchStatusMessage(Res.string.research_status_unavailable)
                    Button(onClick = onRetry) { Text(stringResource(Res.string.app_community_retry)) }
                }
                ResearchStatus.LOCKED -> ResearchStatusMessage(Res.string.research_locked)
                ResearchStatus.APPROVED -> ResearchStatusMessage(Res.string.research_approved)
                ResearchStatus.PENDING -> ResearchStatusMessage(Res.string.research_pending)
                ResearchStatus.ELIGIBLE, ResearchStatus.REJECTED -> key(status) {
                    ResearchApplicationForm(platform, status == ResearchStatus.REJECTED, onSubmit, onBack)
                }
            }
        }
    }
}

@Composable
private fun ResearchStatusMessage(message: StringResource) {
    Text(text = stringResource(message), modifier = Modifier.padding(vertical = 16.dp))
}

@Composable
private fun ResearchApplicationForm(
    platform: CantaPlatform,
    rejected: Boolean,
    onSubmit: suspend (List<ResearchApp>) -> Boolean,
    onBack: () -> Unit,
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
            if (rejected) {
                item { Text(stringResource(Res.string.research_rejected), color = colors.error) }
            }
            item {
                Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    Text(stringResource(Res.string.research_preview_count, apps.size), style = typography.titleMedium)
                }
                items(apps, key = { it.packageName }) { app ->
                    Column {
                        Text(app.name, style = typography.bodyLarge)
                        Text(app.packageName, style = typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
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
        if (apps.isNotEmpty()) {
            CheckboxRow(
                checked = agreed,
                onCheckedChange = { agreed = it },
                label = stringResource(Res.string.research_consent),
                enabled = !busy,
            )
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
