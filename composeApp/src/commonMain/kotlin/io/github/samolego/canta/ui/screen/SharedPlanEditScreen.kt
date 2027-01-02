package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Button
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.community.SharedPlan
import io.github.samolego.canta.data.community.SharedPlanApp
import io.github.samolego.canta.data.community.SharedPlanStore
import io.github.samolego.canta.data.community.findApprovedSuggestion
import io.github.samolego.canta.data.community.findRecommendedApp
import io.github.samolego.canta.data.recommend.Recommendations
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.share_add_app
import io.github.samolego.canta.generated.resources.share_add_link
import io.github.samolego.canta.generated.resources.share_app_note
import io.github.samolego.canta.generated.resources.share_cover
import io.github.samolego.canta.generated.resources.share_cover_choose
import io.github.samolego.canta.generated.resources.share_cover_generate
import io.github.samolego.canta.generated.resources.share_cover_generate_error
import io.github.samolego.canta.generated.resources.share_generated_cover
import io.github.samolego.canta.generated.resources.share_create_title
import io.github.samolego.canta.generated.resources.share_manage_created
import io.github.samolego.canta.generated.resources.share_field_summary
import io.github.samolego.canta.generated.resources.share_field_title
import io.github.samolego.canta.generated.resources.share_manage_failed
import io.github.samolego.canta.generated.resources.share_manage_saved
import io.github.samolego.canta.generated.resources.share_save_collection
import io.github.samolego.canta.generated.resources.share_visibility
import io.github.samolego.canta.generated.resources.share_apps_count
import io.github.samolego.canta.generated.resources.share_manage_edit
import io.github.samolego.canta.generated.resources.share_manage_create
import io.github.samolego.canta.generated.resources.share_picker_search
import io.github.samolego.canta.generated.resources.share_pick_apps
import io.github.samolego.canta.generated.resources.share_status_pending
import io.github.samolego.canta.generated.resources.share_status_unlisted
import io.github.samolego.canta.generated.resources.share_upload_failed
import io.github.samolego.canta.generated.resources.share_upload_link_hint
import io.github.samolego.canta.generated.resources.share_upload_success
import io.github.samolego.canta.generated.resources.share_upload_to_catalog
import io.github.samolego.canta.ui.component.PostImageCache
import io.github.samolego.canta.ui.component.ScreenTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource

/** 应用集创建/编辑页：输入标题与描述、设置封面和公开状态，再维护应用清单。 */
@Composable
fun SharedPlanEditScreen(
    plan: SharedPlan?,
    store: SharedPlanStore,
    platform: CantaPlatform,
    loadApps: suspend () -> List<AppInfo>,
    loadIcons: suspend () -> Map<String, ImageBitmap>,
    pickImage: suspend () -> ByteArray?,
    uploadCover: suspend (ByteArray) -> String?,
    onBack: () -> Unit,
    onSavePlan: suspend (SharedPlan?, String, String, String, String, List<SharedPlanApp>) -> Boolean,
    onSubmitRecommendation: suspend (SharedPlanApp) -> Boolean = { false },
) {
    val scope = rememberCoroutineScope()
    val isNew = plan == null
    val key = plan?.id ?: 0L
    var title by remember(key) { mutableStateOf(plan?.title.orEmpty()) }
    var summary by remember(key) { mutableStateOf(plan?.summary.orEmpty()) }
    var visible by remember(key) { mutableStateOf(plan?.visibility != "private") }
    var cover by remember(key) { mutableStateOf(plan?.coverImage.orEmpty()) }
    var apps by remember(key) { mutableStateOf(plan?.apps.orEmpty().map { it.withoutCompressedIcon() }) }
    var catalog by remember { mutableStateOf(Recommendations.peek()) }
    var submittingPackage by remember { mutableStateOf<String?>(null) }
    var deviceApps by remember { mutableStateOf<List<AppInfo>>(emptyList()) }
    var icons by remember { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }
    var adding by remember { mutableStateOf(false) }
    var linkOpen by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var link by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var coverBytes by remember(key) { mutableStateOf<ByteArray?>(null) }
    var coverBitmap by remember(key) { mutableStateOf<ImageBitmap?>(null) }
    var uploadingCover by remember { mutableStateOf(false) }
    val failedText = stringResource(Res.string.share_manage_failed)
    val coverGenerateError = stringResource(Res.string.share_cover_generate_error)
    val coverGeneratedText = stringResource(Res.string.share_generated_cover)
    val savedText = stringResource(if (isNew) Res.string.share_manage_created else Res.string.share_manage_saved)
    val pendingText = stringResource(Res.string.share_status_pending)
    val unlistedText = stringResource(Res.string.share_status_unlisted)
    val uploadText = stringResource(Res.string.share_upload_to_catalog)
    val uploadLinkHint = stringResource(Res.string.share_upload_link_hint)
    val uploadSuccess = stringResource(Res.string.share_upload_success)
    val uploadFailed = stringResource(Res.string.share_upload_failed)

    LaunchedEffect(Unit) {
        catalog = Recommendations.load()
    }

    val pickerApps = remember(deviceApps, query, catalog) {
        deviceApps
            .filter { candidate ->
                query.isBlank() || candidate.name.contains(query, true) ||
                    candidate.packageName.contains(query, true)
            }
            // 优先展示推荐目录里已经收录的第三方应用；未收录的排在后面。
            .sortedByDescending { candidate ->
                findRecommendedApp(
                    SharedPlanApp(packageName = candidate.packageName, name = candidate.name),
                    catalog,
                ) != null
            }
    }
    val pickerRows = remember(pickerApps) { pickerApps.chunked(5) }

    LaunchedEffect(cover) {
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

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = stringResource(if (isNew) Res.string.share_create_title else Res.string.share_manage_edit),
                onNavigateBack = onBack,
            )
        },
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                Button(
                    onClick = {
                        if (title.isBlank()) return@Button
                        saving = true
                        error = null
                        scope.launch {
                            if (coverBytes != null) {
                                uploadingCover = true
                                val uploaded = uploadCover(coverBytes!!)
                                uploadingCover = false
                                if (uploaded == null) {
                                    saving = false
                                    error = failedText.replace("%1\$s", store.lastError.orEmpty())
                                    return@launch
                                }
                                cover = uploaded
                            }
                            val ok = onSavePlan(plan, title.trim(), summary.trim(), if (visible) "public" else "private", cover, apps)
                            saving = false
                            if (ok) {
                                platform.showMessage(savedText)
                                onBack()
                            } else error = failedText.replace("%1\$s", store.lastError.orEmpty())
                        }
                    },
                    enabled = !saving && !uploadingCover && title.isNotBlank() && (apps.isNotEmpty() || !isNew),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    if (saving || uploadingCover) CircularProgressIndicator()
                    else Text(stringResource(Res.string.share_save_collection))
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "collection-fields") {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it.take(60) },
                        placeholder = { Text(stringResource(Res.string.share_field_title)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = summary,
                        onValueChange = { summary = it.take(300) },
                        placeholder = { Text(stringResource(Res.string.share_field_summary)) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                    )
                }
            }
            item(key = "collection-cover") {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(stringResource(Res.string.share_cover), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(112.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                coverBitmap != null -> Image(coverBitmap!!, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                coverBytes != null -> {
                                    val preview = remember(coverBytes) { runCatching { coverBytes!!.decodeToImageBitmap() }.getOrNull() }
                                    if (preview != null) Image(preview, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    else Icon(Icons.Default.PhotoLibrary, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                else -> Icon(Icons.Default.PhotoLibrary, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                scope.launch {
                                    val bytes = pickImage() ?: return@launch
                                    val compressed = withContext(Dispatchers.Default) { platform.compressImage(bytes, 2 * 1024 * 1024) }
                                    if (compressed == null) error = failedText.replace("%1\$s", "image compression failed")
                                    else { coverBytes = compressed; error = null }
                                }
                            }) {
                                Icon(Icons.Default.PhotoLibrary, null)
                                Spacer(Modifier.height(0.dp))
                                Text(stringResource(Res.string.share_cover_choose))
                            }
                            TextButton(onClick = {
                                scope.launch {
                                    var coverApps = deviceApps
                                    var coverIcons = icons
                                    if (coverApps.isEmpty() || coverIcons.isEmpty()) {
                                        coverApps = runCatching { loadApps() }.getOrDefault(emptyList())
                                            .filter { !it.isUninstalled && !it.isSystemApp }
                                        coverIcons = runCatching { loadIcons() }.getOrDefault(emptyMap())
                                        coverApps = coverApps.map { app -> app.copy(icon = coverIcons[app.packageName] ?: app.icon) }
                                        deviceApps = coverApps
                                        icons = coverIcons
                                    }
                                    val generated = generatedCoverBytes(apps, coverApps, coverIcons)
                                    if (generated == null) {
                                        error = coverGenerateError
                                    } else {
                                        val compressed = withContext(Dispatchers.Default) {
                                            platform.compressImage(generated, 2 * 1024 * 1024)
                                        }
                                        if (compressed == null) {
                                            error = failedText.replace("%1\$s", "cover compression failed")
                                        } else {
                                            coverBytes = compressed
                                            error = null
                                            platform.showMessage(coverGeneratedText)
                                        }
                                    }
                                }
                            }, enabled = apps.isNotEmpty()) {
                                Icon(Icons.Default.PhotoCamera, null)
                                Text(stringResource(Res.string.share_cover_generate))
                            }
                        }
                    }
                    if (cover.isNotBlank()) Text(cover, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
            }
            item(key = "collection-visibility") {
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(Res.string.share_visibility), modifier = Modifier.weight(1f))
                    Switch(checked = visible, onCheckedChange = { visible = it })
                }
            }
            item(key = "collection-apps-heading") {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(Res.string.share_pick_apps), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                            Text(stringResource(Res.string.share_apps_count, apps.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = {
                            if (!loading) scope.launch {
                                loading = true
                                deviceApps = runCatching { loadApps() }.getOrDefault(emptyList())
                                    .filter { !it.isUninstalled && !it.isSystemApp }
                                icons = runCatching { loadIcons() }.getOrDefault(emptyMap())
                                deviceApps = deviceApps.map { app -> app.copy(icon = icons[app.packageName] ?: app.icon) }
                                loading = false
                                adding = true
                                query = ""
                            }
                        }) {
                            Icon(Icons.Default.Add, null)
                            Text(stringResource(Res.string.share_add_app))
                        }
                        IconButton(onClick = { linkOpen = !linkOpen }) { Icon(Icons.Default.Link, contentDescription = stringResource(Res.string.share_add_link)) }
                    }
                    if (adding) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            label = { Text(stringResource(Res.string.share_picker_search)) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                    }
                    if (loading) CircularProgressIndicator()
                }
            }
            if (adding) {
                itemsIndexed(
                    pickerRows,
                    key = { index, _ -> "picker-row-$index" },
                ) { _, row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        for (column in 0 until 5) {
                            val app = row.getOrNull(column)
                            if (app == null) {
                                Spacer(Modifier.weight(1f))
                            } else {
                                val selected = apps.any { it.packageName == app.packageName }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (selected) MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.surfaceContainerLow,
                                        )
                                        .clickable {
                                            if (selected) {
                                                apps = apps.filterNot { it.packageName == app.packageName }
                                            } else {
                                                val known = findRecommendedApp(
                                                    SharedPlanApp(packageName = app.packageName, name = app.name),
                                                    catalog,
                                                )
                                                val approved = findApprovedSuggestion(
                                                    SharedPlanApp(packageName = app.packageName, name = app.name),
                                                )
                                                apps = apps + SharedPlanApp(
                                                    packageName = app.packageName,
                                                    name = app.name,
                                                    version = app.versionName + " (" + app.versionCode + ")",
                                                    source = app.installerPackage,
                                                    icon = "",
                                                    url = known?.url ?: approved?.url.orEmpty(),
                                                )
                                            }
                                        }
                                        .padding(vertical = 6.dp, horizontal = 2.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    SharedPlanAppIcon(
                                        SharedPlanApp(packageName = app.packageName, name = app.name),
                                        app.name,
                                        38.dp,
                                        catalog = catalog,
                                        bitmapOverride = icons[app.packageName],
                                    )
                                    Text(
                                        text = app.name,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (linkOpen) item(key = "add-link") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(value = link, onValueChange = { link = it }, modifier = Modifier.weight(1f), placeholder = { Text("https://example.com/app") }, singleLine = true)
                    Button(onClick = {
                        val url = link.trim()
                        if (url.startsWith("https://") || url.startsWith("http://")) {
                            apps = apps + SharedPlanApp(packageName = url, name = url.substringAfterLast('/').ifBlank { url }, version = "link", url = url)
                            link = ""
                            linkOpen = false
                        }
                    }, enabled = link.startsWith("http://") || link.startsWith("https://")) {
                        Icon(Icons.Default.Add, contentDescription = null)
                    }
                }
            }
            itemsIndexed(apps, key = { index, app -> "edit-${app.packageName}-$index" }) { index, app ->
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SharedPlanAppIcon(
                            app,
                            app.label,
                            44.dp,
                            catalog = catalog,
                            bitmapOverride = icons[app.packageName]
                                ?: deviceApps.firstOrNull { it.packageName == app.packageName }?.icon,
                        )
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(app.label, style = MaterialTheme.typography.titleMedium)
                            if (app.version.isNotBlank()) Text(app.version, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    val catalogApp = findRecommendedApp(app, catalog)
                    val approved = findApprovedSuggestion(app)
                    val pending = app.status == "pending"
                    if (catalogApp == null && approved == null) {
                        Text(
                            text = if (pending) pendingText else unlistedText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = app.url,
                            onValueChange = { value ->
                                apps = apps.toMutableList().also {
                                    it[index] = app.copy(
                                        url = value.take(2048),
                                        status = if (value.trim() == app.url.trim()) app.status else "",
                                    )
                                }
                            },
                            label = { Text(uploadLinkHint) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        if (!pending) {
                            TextButton(
                                onClick = {
                                    val target = app.copy(url = app.url.trim())
                                    submittingPackage = app.packageName
                                    scope.launch {
                                        val ok = runCatching { onSubmitRecommendation(target) }.getOrDefault(false)
                                        submittingPackage = null
                                        if (ok) {
                                            apps = apps.toMutableList().also { list ->
                                                val at = list.indexOfFirst {
                                                    it.packageName == app.packageName && it.name == app.name
                                                }
                                                if (at >= 0) {
                                                    list[at] = list[at].copy(url = target.url, status = "pending")
                                                }
                                            }
                                            platform.showMessage(uploadSuccess)
                                        } else {
                                            platform.showMessage(uploadFailed)
                                        }
                                    }
                                },
                                enabled = submittingPackage == null && app.url.trim().startsWith("https://"),
                            ) { Text(uploadText) }
                        }
                    }
                    OutlinedTextField(
                        value = app.note,
                        onValueChange = { note -> apps = apps.toMutableList().also { it[index] = app.copy(note = note.take(500)) } },
                        label = { Text(stringResource(Res.string.share_app_note)) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 4,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${app.note.length}/500", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        IconButton(onClick = { move(index, -1) }, enabled = index > 0) { Icon(Icons.Default.ArrowUpward, null) }
                        IconButton(onClick = { move(index, 1) }, enabled = index < apps.lastIndex) { Icon(Icons.Default.ArrowDownward, null) }
                        IconButton(onClick = { apps = apps.filterIndexed { i, _ -> i != index } }) { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) }
                    }
                }
            }
            error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        }
    }
}

/** 将选中的应用图标拼成封面 PNG；数据仍由现有图床上传流程处理。 */
private fun generatedCoverBytes(
    selected: List<SharedPlanApp>,
    deviceApps: List<AppInfo>,
    icons: Map<String, ImageBitmap>,
): ByteArray? {
    val chosen = selected.take(4)
    if (chosen.isEmpty()) return null
    val width = 512
    val height = 512
    val columns = 2
    val rows = 2
    val cellWidth = width / columns
    val cellHeight = height / rows
    val pixels = IntArray(width * height) { 0xFFF1F2F8.toInt() }
    chosen.forEachIndexed { index, entry ->
        val bitmap = icons[entry.packageName] ?: deviceApps.firstOrNull { it.packageName == entry.packageName }?.icon
        val iconPixels = bitmap?.toPixelMap()
        val left = (index % columns) * cellWidth
        val top = (index / columns) * cellHeight
        for (y in 0 until cellHeight) for (x in 0 until cellWidth) {
            // 编辑页手里有设备原始图标时优先用原始位图；找不到原图就留底色，不再使用旧的压缩像素图。
            val color = when {
                bitmap != null && iconPixels != null -> {
                    val sx = (x * bitmap.width / cellWidth).coerceIn(0, bitmap.width - 1)
                    val sy = (y * bitmap.height / cellHeight).coerceIn(0, bitmap.height - 1)
                    iconPixels[sx, sy]
                }
                else -> Color(0xFFE0E4F0)
            }
            val a = (color.alpha * 255).toInt().coerceIn(0, 255)
            val r = (color.red * 255).toInt().coerceIn(0, 255)
            val g = (color.green * 255).toInt().coerceIn(0, 255)
            val b = (color.blue * 255).toInt().coerceIn(0, 255)
            val bg = 0xFFF1F2F8.toInt()
            val rr = (r * a + ((bg shr 16) and 255) * (255 - a)) / 255
            val gg = (g * a + ((bg shr 8) and 255) * (255 - a)) / 255
            val bb = (b * a + (bg and 255) * (255 - a)) / 255
            pixels[(top + y) * width + left + x] = (0xFF shl 24) or ((rr and 255) shl 16) or ((gg and 255) shl 8) or (bb and 255)
        }
    }
    return encodePngRgba(width, height, pixels)
}

/** PNG encoder for the small generated cover; rows use zlib stored blocks, avoiding another dependency. */
private fun encodePngRgba(width: Int, height: Int, argb: IntArray): ByteArray {
    val raw = ByteArray(height * (1 + width * 4))
    var p = 0
    for (y in 0 until height) {
        raw[p++] = 0
        for (x in 0 until width) {
            val color = argb[y * width + x]
            raw[p++] = (color shr 16).toByte()
            raw[p++] = (color shr 8).toByte()
            raw[p++] = color.toByte()
            raw[p++] = (color ushr 24).toByte()
        }
    }
    val z = ArrayList<Byte>(raw.size + raw.size / 65535 * 5 + 8)
    z.add(0x78.toByte()); z.add(0x01.toByte())
    var offset = 0
    while (offset < raw.size) {
        val count = minOf(65535, raw.size - offset)
        z.add((if (offset + count == raw.size) 1 else 0).toByte())
        z.add(count.toByte()); z.add((count shr 8).toByte())
        val inverse = count.inv() and 0xFFFF
        z.add(inverse.toByte()); z.add((inverse shr 8).toByte())
        repeat(count) { z.add(raw[offset + it]) }
        offset += count
    }
    var a = 1L; var b = 0L
    raw.forEach { byte -> a = (a + (byte.toInt() and 255)) % 65521; b = (b + a) % 65521 }
    val adler = (b shl 16) or a
    for (shift in listOf(24, 16, 8, 0)) z.add((adler shr shift).toByte())
    val output = ArrayList<Byte>()
    fun writeInt(value: Int) { output.add((value ushr 24).toByte()); output.add((value ushr 16).toByte()); output.add((value ushr 8).toByte()); output.add(value.toByte()) }
    fun chunk(type: String, data: List<Byte>) {
        writeInt(data.size)
        val crcData = ArrayList<Byte>(type.length + data.size)
        type.encodeToByteArray().forEach { crcData.add(it) }
        crcData.addAll(data)
        crcData.forEach { output.add(it) }
        var crc = 0xFFFFFFFF.toInt()
        crcData.forEach { byte ->
            crc = crc xor (byte.toInt() and 255)
            repeat(8) { crc = if (crc and 1 != 0) (crc ushr 1) xor 0xEDB88320.toInt() else crc ushr 1 }
        }
        writeInt(crc.inv())
    }
    output.addAll(byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10).map { it })
    val ihdr = ArrayList<Byte>()
    fun appendInt(target: MutableList<Byte>, value: Int) { target.add((value ushr 24).toByte()); target.add((value ushr 16).toByte()); target.add((value ushr 8).toByte()); target.add(value.toByte()) }
    appendInt(ihdr, width); appendInt(ihdr, height)
    ihdr.addAll(listOf(8, 6, 0, 0, 0).map { it.toByte() })
    chunk("IHDR", ihdr); chunk("IDAT", z); chunk("IEND", emptyList())
    return output.toByteArray()
}
