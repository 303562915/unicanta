package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.LauncherEntry
import io.github.samolego.canta.core.TweakFailure
import io.github.samolego.canta.core.openLauncherEntry
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.launcher_apps_component_unavailable
import io.github.samolego.canta.generated.resources.launcher_apps_empty
import io.github.samolego.canta.generated.resources.launcher_apps_empty_search
import io.github.samolego.canta.generated.resources.launcher_apps_icon_shown
import io.github.samolego.canta.generated.resources.launcher_apps_loading
import io.github.samolego.canta.generated.resources.launcher_apps_open_failed
import io.github.samolego.canta.generated.resources.launcher_apps_open_shown
import io.github.samolego.canta.generated.resources.launcher_apps_open_shown_failed
import io.github.samolego.canta.generated.resources.launcher_apps_permission
import io.github.samolego.canta.generated.resources.launcher_apps_permission_hint
import io.github.samolego.canta.generated.resources.launcher_apps_search
import io.github.samolego.canta.generated.resources.launcher_apps_show_and_open
import io.github.samolego.canta.generated.resources.launcher_apps_title
import io.github.samolego.canta.generated.resources.launcher_apps_unavailable
import io.github.samolego.canta.generated.resources.launcher_apps_updated
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.AppIconImage
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Lists only launcher entries; the toggle touches only the selected package's launcher activity. */
@Composable
fun LauncherAppsScreen(
    handler: CantaHandler,
    onNavigateBack: () -> Unit,
    onMessage: (String) -> Unit,
) {
    var entries by remember { mutableStateOf<List<LauncherEntry>?>(null) }
    var loading by remember { mutableStateOf(true) }
    var accessAvailable by remember { mutableStateOf(false) }
    var busyPackage by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val failed = stringResource(Res.string.launcher_apps_unavailable)
    val updated = stringResource(Res.string.launcher_apps_updated)
    val permission = stringResource(Res.string.launcher_apps_permission)
    val openFailed = stringResource(Res.string.launcher_apps_open_failed)
    val iconShown = stringResource(Res.string.launcher_apps_icon_shown)
    val openedWithIcon = stringResource(Res.string.launcher_apps_open_shown)
    val shownButOpenFailed = stringResource(Res.string.launcher_apps_open_shown_failed)

    fun notify(value: String) {
        message = value
        onMessage(value)
    }

    suspend fun refresh(requestRoot: Boolean = false) {
        loading = true
        try {
            if (requestRoot) handler.authorize(io.github.samolego.canta.core.PrivilegeKind.ROOT)
            accessAvailable = handler.supportsLauncherIconControl && handler.isAuthorized
            entries = if (accessAvailable) handler.launcherEntries() else emptyList()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            entries = null
        } finally {
            loading = false
        }
    }

    LaunchedEffect(handler) { refresh() }

    val filtered = entries.orEmpty().filter { entry ->
        query.isBlank() || entry.appName.contains(query.trim(), ignoreCase = true) ||
            entry.packageName.contains(query.trim(), ignoreCase = true)
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        ScreenTopBar(
            onNavigateBack = onNavigateBack,
            title = stringResource(Res.string.launcher_apps_title),
            actions = {
                androidx.compose.material3.IconButton(onClick = {
                    if (!searchOpen) {
                        searchOpen = true
                    } else {
                        searchOpen = false
                        query = ""
                        keyboard?.hide()
                    }
                }) {
                    Icon(Icons.Default.Search, contentDescription = stringResource(Res.string.launcher_apps_search))
                }
            },
        )
        if (searchOpen) {
            LaunchedEffect(Unit) {
                focus.requestFocus()
                keyboard?.show()
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(focus),
                singleLine = true,
                label = { Text(stringResource(Res.string.launcher_apps_search)) },
            )
        }
        val content = Modifier.fillMaxWidth().weight(1f)
        when {
            loading -> Box(content, contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(10.dp))
                    Text(stringResource(Res.string.launcher_apps_loading), style = MaterialTheme.typography.bodySmall)
                }
            }
            !accessAvailable -> Box(content, contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Text(stringResource(Res.string.launcher_apps_unavailable))
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(Res.string.launcher_apps_permission_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (handler.canRequestLauncherIconControl) {
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = {
                            scope.launch { refresh(requestRoot = true) }
                        }) { Text(stringResource(Res.string.launcher_apps_permission)) }
                    }
                }
            }
            entries == null -> Box(content, contentAlignment = Alignment.Center) {
                Text(stringResource(Res.string.launcher_apps_unavailable), modifier = Modifier.padding(24.dp))
            }
            entries!!.isEmpty() -> Box(content, contentAlignment = Alignment.Center) {
                Text(stringResource(Res.string.launcher_apps_empty), modifier = Modifier.padding(24.dp))
            }
            filtered.isEmpty() -> Box(content, contentAlignment = Alignment.Center) {
                Text(stringResource(Res.string.launcher_apps_empty_search), modifier = Modifier.padding(24.dp))
            }
            else -> LazyColumn(
                modifier = content,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(filtered, key = { it.packageName }) { entry ->
                    LauncherAppRow(
                        entry = entry,
                        enabled = busyPackage == null,
                        busy = busyPackage == entry.packageName,
                        supporting = when {
                            entry.requiresIconRestore -> stringResource(Res.string.launcher_apps_show_and_open)
                            !entry.supported -> stringResource(Res.string.launcher_apps_component_unavailable)
                            else -> null
                        },
                        onOpen = {
                            if (busyPackage == null) {
                                busyPackage = entry.packageName
                                scope.launch {
                                    var restoredForOpen = false
                                    try {
                                        val result = openLauncherEntry(
                                            requiresIconRestore = entry.requiresIconRestore,
                                            restoreIcon = { handler.setLauncherIconHidden(entry.packageName, false) },
                                            refreshVisibleState = {
                                                refresh()
                                                entries?.firstOrNull { it.packageName == entry.packageName }
                                                    ?.let { !it.hidden && !it.requiresIconRestore } == true
                                            },
                                            onIconShown = {
                                                restoredForOpen = true
                                                notify(iconShown)
                                            },
                                            launch = { handler.launchLauncherApp(entry.packageName) },
                                        )
                                        if (!result.ok) {
                                            notify(when {
                                                result.failure == TweakFailure.NoPrivilege -> permission
                                                restoredForOpen -> shownButOpenFailed
                                                else -> openFailed
                                            })
                                        } else if (restoredForOpen) {
                                            notify(openedWithIcon)
                                        }
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        notify(if (restoredForOpen) shownButOpenFailed else openFailed)
                                    } finally {
                                        busyPackage = null
                                    }
                                }
                            }
                        },
                        onToggle = { hidden ->
                            if (busyPackage == null && entry.supported) {
                                busyPackage = entry.packageName
                                scope.launch {
                                    try {
                                        val result = handler.setLauncherIconHidden(entry.packageName, hidden)
                                        if (result.ok) {
                                            refresh()
                                            message = updated
                                        } else {
                                            message = if (result.failure == TweakFailure.NoPrivilege) permission
                                            else result.output.ifBlank { failed }
                                            refresh()
                                        }
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        message = failed
                                        refresh()
                                    } finally {
                                        busyPackage = null
                                    }
                                }
                            }
                        },
                    )
                }
            }
        }
        message?.let { value ->
            Text(
                value,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun LauncherAppRow(
    entry: LauncherEntry,
    enabled: Boolean,
    busy: Boolean,
    supporting: String?,
    onOpen: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f).clickable(
                    enabled = enabled,
                    onClickLabel = supporting.takeIf { entry.requiresIconRestore },
                    onClick = onOpen,
                )
                    .heightIn(min = 64.dp).padding(start = 10.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AppIconImage(appIconImage = entry.icon, contentDescription = entry.appName, size = 36.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                    Text(entry.appName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        entry.packageName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    supporting?.let {
                        Text(
                            it, style = MaterialTheme.typography.labelSmall, maxLines = 2,
                            color = if (entry.supported) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            Switch(
                checked = entry.hidden,
                enabled = enabled && entry.supported,
                onCheckedChange = onToggle,
            )
        }
    }
}
