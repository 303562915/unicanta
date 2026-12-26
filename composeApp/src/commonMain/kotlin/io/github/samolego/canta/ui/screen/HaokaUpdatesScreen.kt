package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.haoka.HaokaRecentProduct
import io.github.samolego.canta.data.haoka.HaokaUpdateEvent
import io.github.samolego.canta.data.haoka.HaokaWatchStore
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.haoka_updates_added
import io.github.samolego.canta.generated.resources.haoka_updates_broadband
import io.github.samolego.canta.generated.resources.haoka_updates_checked
import io.github.samolego.canta.generated.resources.haoka_updates_empty
import io.github.samolego.canta.generated.resources.haoka_updates_failed
import io.github.samolego.canta.generated.resources.haoka_updates_history_title
import io.github.samolego.canta.generated.resources.haoka_updates_latest_title
import io.github.samolego.canta.generated.resources.haoka_updates_loading
import io.github.samolego.canta.generated.resources.haoka_updates_mobile
import io.github.samolego.canta.generated.resources.haoka_updates_note
import io.github.samolego.canta.generated.resources.haoka_updates_removed
import io.github.samolego.canta.generated.resources.haoka_updates_title
import io.github.samolego.canta.generated.resources.refresh
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun HaokaUpdatesScreen(
    store: HaokaWatchStore?,
    onNavigateBack: () -> Unit,
) {
    var updates by remember { mutableStateOf(emptyList<HaokaUpdateEvent>()) }
    var recentNew by remember { mutableStateOf(emptyList<HaokaRecentProduct>()) }
    var recentUpdatedAt by remember { mutableStateOf("") }
    var checkedAt by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    val scheme = MaterialTheme.colorScheme
    val failedTemplate = stringResource(Res.string.haoka_updates_failed)

    LaunchedEffect(store, refresh) {
        loading = true
        error = ""
        val result = store?.loadUpdates()
        if (result != null) {
            updates = result.events
            recentNew = result.recentNew
            recentUpdatedAt = result.recentUpdatedAt
            checkedAt = result.checkedAt
        } else {
            error = if (store == null) "unavailable" else "network"
        }
        loading = false
    }

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = stringResource(Res.string.haoka_updates_title),
                onNavigateBack = onNavigateBack,
                actions = {
                    IconButton(onClick = { refresh++ }) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(Res.string.refresh),
                        )
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(FlSurfaceLevel.Page.colorOf(scheme))
                .padding(padding),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(Res.string.haoka_updates_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                    val shownCheckedAt = checkedAt.ifBlank { recentUpdatedAt }
                    if (shownCheckedAt.isNotBlank()) {
                        Text(
                            text = stringResource(
                                Res.string.haoka_updates_checked,
                                shownCheckedAt.replace('T', ' ').take(16),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (recentNew.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(Res.string.haoka_updates_latest_title) + " · ${recentNew.size}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                    )
                }
                items(recentNew, key = { "recent-${it.id}" }) { item ->
                    HaokaUpdateRow(
                        HaokaUpdateEvent(
                            category = item.category,
                            kind = "added",
                            productId = item.id,
                            name = item.name,
                            createdAt = item.createdAt,
                        ),
                    )
                }
                item {
                    Text(
                        text = stringResource(Res.string.haoka_updates_history_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                    )
                }
            }
            when {
                loading -> item {
                    Box(modifier = Modifier.fillMaxWidth().padding(top = 36.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                            Text(
                                text = stringResource(Res.string.haoka_updates_loading),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                error.isNotBlank() -> item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = failedTemplate.replace("%1\$s", error),
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.error,
                        )
                        TextButton(onClick = { refresh++ }) {
                            Text(stringResource(Res.string.refresh))
                        }
                    }
                }
                updates.isEmpty() -> item {
                    Text(
                        text = stringResource(Res.string.haoka_updates_empty),
                        modifier = Modifier.fillMaxWidth().padding(top = 36.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                    )
                }
                else -> items(updates, key = { it.id }) { event ->
                    HaokaUpdateRow(event)
                }
            }
        }
    }
}

@Composable
private fun HaokaUpdateRow(event: HaokaUpdateEvent) {
    val scheme = MaterialTheme.colorScheme
    val added = event.kind == "added"
    val badgeColor = if (added) Color(0xFF16A34A) else scheme.error
    val category = when (event.category) {
        "broadband" -> stringResource(Res.string.haoka_updates_broadband)
        else -> stringResource(Res.string.haoka_updates_mobile)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(FlSurfaceLevel.Card.colorOf(scheme), RoundedCornerShape(14.dp))
            .border(0.5.dp, scheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (added) stringResource(Res.string.haoka_updates_added) else stringResource(Res.string.haoka_updates_removed),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = badgeColor,
            )
            Text(
                text = category,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
            if (event.createdAt.isNotBlank()) {
                Spacer(Modifier.weight(1f))
                Text(
                    text = event.createdAt.replace('T', ' ').take(16),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        Text(
            text = event.name.ifBlank { event.productId },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = scheme.onSurface,
        )
    }
}
