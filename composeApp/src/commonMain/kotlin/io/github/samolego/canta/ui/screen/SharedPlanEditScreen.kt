package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.community.SharedPlan
import io.github.samolego.canta.data.community.SharedPlanApp
import io.github.samolego.canta.data.community.SharedPlanStore
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.share_add_app
import io.github.samolego.canta.generated.resources.share_add_link
import io.github.samolego.canta.generated.resources.share_cover
import io.github.samolego.canta.generated.resources.share_cover_choose
import io.github.samolego.canta.generated.resources.share_field_summary
import io.github.samolego.canta.generated.resources.share_field_title
import io.github.samolego.canta.generated.resources.share_manage_failed
import io.github.samolego.canta.generated.resources.share_manage_saved
import io.github.samolego.canta.generated.resources.share_save_collection
import io.github.samolego.canta.generated.resources.share_visibility
import io.github.samolego.canta.ui.component.PostImageCache
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.generated.resources.share_manage_edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

/** 编辑器仅由分享者打开；应用顺序即列表顺序，外链作为一个清单条目保存。 */
@Composable
fun SharedPlanEditScreen(
    plan: SharedPlan,
    store: SharedPlanStore,
    platform: CantaPlatform,
    loadApps: suspend () -> List<AppInfo>,
    loadIcons: suspend () -> Map<String, ImageBitmap>,
    pickImage: suspend () -> ByteArray?,
    uploadCover: suspend (ByteArray) -> String?,
    onBack: () -> Unit,
    onSavePlan: suspend (SharedPlan, String, String, String, String, List<SharedPlanApp>) -> Boolean,
) {
    val scope = rememberCoroutineScope()
    var title by remember(plan.id) { mutableStateOf(plan.title) }
    var summary by remember(plan.id) { mutableStateOf(plan.summary) }
    var visible by remember(plan.id) { mutableStateOf(plan.visibility != "private") }
    var cover by remember(plan.id) { mutableStateOf(plan.coverImage) }
    var apps by remember(plan.id) { mutableStateOf(plan.apps) }
    var deviceApps by remember { mutableStateOf<List<AppInfo>>(emptyList()) }
    var icons by remember { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }
    var adding by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var link by remember { mutableStateOf("") }
    var coverBytes by remember(plan.id) { mutableStateOf<ByteArray?>(null) }
    var uploadedCover by remember(plan.id) { mutableStateOf(false) }
    var uploadingCover by remember { mutableStateOf(false) }
    var coverBitmap by remember(plan.id) { mutableStateOf<ImageBitmap?>(null) }
    val failedText = stringResource(Res.string.share_manage_failed)
    val savedText = stringResource(Res.string.share_manage_saved)

    androidx.compose.runtime.LaunchedEffect(cover) {
        coverBitmap = if (cover.startsWith("http://") || cover.startsWith("https://")) PostImageCache.load(cover) else null
    }

    fun move(index: Int, delta: Int) {
        val next = index + delta
        if (next !in apps.indices) return
        apps = apps.toMutableList().also { list ->
            val current = list[index]
            list[index] = list[next]
            list[next] = current
        }
    }

    Scaffold(topBar = {
        ScreenTopBar(title = stringResource(Res.string.share_manage_edit), onNavigateBack = onBack)
    }, bottomBar = {
        Button(
            onClick = {
                if (title.isBlank()) return@Button
                saving = true
                error = null
                scope.launch {
                    if (coverBytes != null && !uploadedCover) {
                        uploadingCover = true
                        val uploaded = uploadCover(coverBytes!!)
                        uploadingCover = false
                        if (uploaded == null) {
                            saving = false
                            error = failedText.replace("%1\$s", store.lastError.orEmpty())
                            return@launch
                        }
                        cover = uploaded
                        uploadedCover = true
                    }
                    val ok = onSavePlan(plan, title.trim(), summary.trim(), if (visible) "public" else "private", cover, apps)
                    saving = false
                    if (ok) {
                        platform.showMessage(savedText)
                        onBack()
                    } else error = failedText.replace("%1\$s", store.lastError.orEmpty())
                }
            },
            enabled = !saving && !uploadingCover && title.isNotBlank() && apps.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        ) { if (saving) CircularProgressIndicator() else Text(stringResource(Res.string.share_save_collection)) }
    }) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                OutlinedTextField(value = title, onValueChange = { title = it.take(60) }, label = { Text(stringResource(Res.string.share_field_title)) }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = summary, onValueChange = { summary = it.take(300) }, label = { Text(stringResource(Res.string.share_field_summary)) }, modifier = Modifier.fillMaxWidth(), minLines = 2)
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.share_visibility), modifier = Modifier.weight(1f))
                    Switch(checked = visible, onCheckedChange = { visible = it })
                }
            }
            item {
                Text(stringResource(Res.string.share_cover), style = MaterialTheme.typography.titleSmall)
                coverBitmap?.let { bitmap ->
                    Image(bitmap, contentDescription = null, modifier = Modifier.fillMaxWidth().height(180.dp), contentScale = ContentScale.Crop)
                }
                TextButton(onClick = {
                    scope.launch {
                        val bytes = pickImage() ?: return@launch
                        val compressed = withContext(Dispatchers.Default) { platform.compressImage(bytes, 2 * 1024 * 1024) }
                        if (compressed == null) error = failedText.replace("%1\$s", "image compression failed")
                        else {
                            coverBytes = compressed
                            uploadedCover = false
                            error = null
                        }
                    }
                }) { Text(stringResource(Res.string.share_cover_choose)) }
                if (cover.isNotBlank()) Text(cover, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(value = link, onValueChange = { link = it }, modifier = Modifier.weight(1f), label = { Text(stringResource(Res.string.share_add_link)) })
                    TextButton(onClick = {
                        val url = link.trim()
                        if (url.startsWith("https://") || url.startsWith("http://")) {
                            apps = apps + SharedPlanApp(packageName = url, name = url.substringAfterLast('/').ifBlank { url }, version = "link", url = url)
                            link = ""
                        }
                    }) { Text("+") }
                }
            }
            item {
                TextButton(onClick = {
                    if (!loading) scope.launch {
                        loading = true
                        deviceApps = runCatching { loadApps() }.getOrDefault(emptyList()).filter { !it.isUninstalled }
                        icons = runCatching { loadIcons() }.getOrDefault(emptyMap())
                        loading = false
                        adding = true
                    }
                }) { Text(stringResource(Res.string.share_add_app)) }
            }
            if (adding) {
                itemsIndexed(
                    deviceApps.filter { candidate -> apps.none { it.packageName == candidate.packageName } },
                    key = { _, app -> "available-${app.packageName}" },
                ) { _, app ->
                    TextButton(onClick = {
                        apps = apps + SharedPlanApp(
                            packageName = app.packageName,
                            name = app.name,
                            version = app.versionName + " (" + app.versionCode + ")",
                            source = app.installerPackage,
                            icon = icons[app.packageName]?.let { store.iconPayloadForEditor(it) }.orEmpty(),
                        )
                    }) { Text(app.name + "  +") }
                }
            }
            itemsIndexed(apps, key = { index, app -> "edit-${app.packageName}-$index" }) { index, app ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(app.label, modifier = Modifier.weight(1f))
                    IconButton(onClick = { move(index, -1) }, enabled = index > 0) { Icon(Icons.Default.ArrowUpward, null) }
                    IconButton(onClick = { move(index, 1) }, enabled = index < apps.lastIndex) { Icon(Icons.Default.ArrowDownward, null) }
                    IconButton(onClick = { apps = apps.filterIndexed { i, _ -> i != index } }) { Icon(Icons.Default.Delete, null) }
                }
            }
            error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        }
    }
}
