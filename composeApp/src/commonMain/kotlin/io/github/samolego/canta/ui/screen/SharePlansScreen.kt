package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.community.SharedPlan
import io.github.samolego.canta.data.community.SHARED_PLAN_ICON_SIDE
import io.github.samolego.canta.data.community.SharedPlanApp
import io.github.samolego.canta.data.community.SharedPlanStore
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.share_apps_n
import io.github.samolego.canta.generated.resources.share_empty
import io.github.samolego.canta.generated.resources.share_field_summary
import io.github.samolego.canta.generated.resources.share_field_title
import io.github.samolego.canta.generated.resources.share_action
import io.github.samolego.canta.generated.resources.share_search_empty
import io.github.samolego.canta.generated.resources.share_search_hint
import io.github.samolego.canta.generated.resources.share_icon_fallback
import io.github.samolego.canta.generated.resources.share_load_error
import io.github.samolego.canta.generated.resources.share_my_plan
import io.github.samolego.canta.generated.resources.share_need_apps
import io.github.samolego.canta.generated.resources.share_pick_apps
import io.github.samolego.canta.generated.resources.share_pick_search
import io.github.samolego.canta.generated.resources.share_picked_n
import io.github.samolego.canta.generated.resources.share_recommend
import io.github.samolego.canta.generated.resources.share_recommended_n
import io.github.samolego.canta.generated.resources.share_send
import io.github.samolego.canta.generated.resources.share_sender_none
import io.github.samolego.canta.generated.resources.share_send_failed
import io.github.samolego.canta.generated.resources.share_title
import io.github.samolego.canta.generated.resources.share_sent
import io.github.samolego.canta.generated.resources.share_share_mine
import io.github.samolego.canta.ui.component.shortStamp
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlSearchField
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.FlText
import io.github.samolego.canta.ui.fl.FlTopBar
import io.github.samolego.canta.ui.fl.colorOf
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * 推荐页的第三格：**分享方案**——别人把这台手机留着用的软件列出来，看的人照着装、点一下推荐。
 *
 * 为什么在这条底栏上而不是主底栏：这一格和「目录」「投票」读的是同一件事——哪些应用值得装。
 * 目录是"值得装什么"，投票是"还有谁想加"，分享是"别人一整套是怎么配的"。放到主底栏会变成
 * 一个和推荐页平行的独立页，三件事被拆到两个地方。
 *
 * 与「方案」那一页不是一回事：那边是**要卸掉什么**（`plans`），这边是**留着用什么**
 * （`shared_plans`，见 `20261215160000_shared_plans.sql`）。
 */
@Composable
fun SharePlanSection(
    store: SharedPlanStore,
    platform: CantaPlatform,
    /** 这台手机的显示名（分享时记在作者那一栏）。 */
    author: String,
    /** 这台手机的身份号：「我投过没有」按它算。 */
    authorId: String,
    /** 机型与 ROM：分享时一起写进去，读的人好判断能不能照抄。 */
    model: String = "",
    rom: String = "",
    /** 本机已装应用：分享时从这里挑。 */
    loadApps: suspend () -> List<AppInfo>,
    /** 对应 [loadApps] 那一批应用图标（同一个 CantaHandler.loadIcons 流），按包名补回 AppInfo.icon。 */
    loadIcons: suspend () -> Map<String, ImageBitmap> = { emptyMap() },
    /** 点开一份方案：整页看清单与投票（见 [Screen.SharedPlan]）。 */
    onOpenPlan: (Long) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val txtSent = stringResource(Res.string.share_sent)
    val txtNeedApps = stringResource(Res.string.share_need_apps)
    val txtFailed = stringResource(Res.string.share_send_failed)

    var plans by remember { mutableStateOf<List<SharedPlan>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloads by remember { mutableIntStateOf(0) }
    var sheetOpen by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var sendError by remember { mutableStateOf<String?>(null) }
    var votingId by remember { mutableStateOf(0L) }
    var query by remember { mutableStateOf("") }

    val voter = authorId.ifEmpty { author }

    LaunchedEffect(reloads, voter) {
        loading = true
        val fresh = store.list(voter)
        if (fresh != null) {
            plans = fresh
            loadError = null
        } else {
            loadError = store.lastError
        }
        loading = false
    }

    // 搜索：标题、分享者、一句话、清单里的软件名，任一命中就算。这一页一屏往往只有几条，
    // 但清单本身可能有上百个软件，「我想找有没有人分享某个软件」是这里唯一的检索路径。
    val shownPlans = remember(plans, query) {
        val needle = query.trim()
        if (needle.isEmpty()) {
            plans
        } else {
            plans.filter { plan ->
                plan.title.contains(needle, true) ||
                    plan.author.contains(needle, true) ||
                    plan.summary.contains(needle, true) ||
                    plan.apps.any { it.label.contains(needle, true) }
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 顶部一行：搜索框在左，占满；「分享方案」在右，是这一页唯一的写入口。
        item(key = "share-search") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlSearchField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f),
                    placeholder = stringResource(Res.string.share_search_hint),
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable {
                            sendError = null
                            sheetOpen = true
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FlGlyphIcon(
                        glyph = FlGlyphs.add,
                        size = 15.dp,
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                    Text(
                        text = stringResource(Res.string.share_action),
                        style = FlText.footnote,
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        if (loading && plans.isEmpty()) {
            item(key = "share-loading") {
                Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            }
        }

        val error = loadError
        if (error != null && plans.isEmpty()) {
            item(key = "share-error") {
                Text(
                    text = stringResource(Res.string.share_load_error, error),
                    style = FlText.footnote,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        if (!loading && shownPlans.isEmpty() && error == null) {
            item(key = "share-empty") {
                Text(
                    text = stringResource(
                        if (plans.isEmpty()) Res.string.share_empty else Res.string.share_search_empty,
                    ),
                    style = FlText.footnote,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        items(shownPlans, key = { "share-${it.id}" }) { plan ->
            SharedPlanCard(
                plan = plan,
                viewerId = voter,
                fallback = stringResource(Res.string.share_icon_fallback),
                myPlanLabel = stringResource(Res.string.share_my_plan),
                voting = votingId == plan.id,
                canVote = voter.isNotEmpty(),
                onOpen = { onOpenPlan(plan.id) },
                onVote = {
                    if (votingId == 0L) {
                        votingId = plan.id
                        scope.launch {
                            val fresh = store.vote(plan.id, voter)
                            votingId = 0L
                            if (fresh == null) {
                                platform.showMessage(txtFailed.replace("%1\$s", store.lastError ?: ""))
                            } else {
                                reloads++
                            }
                        }
                    }
                },
            )
        }
    }

    if (sheetOpen) {
        SharePlanSheet(
            sending = sending,
            error = sendError,
            model = model,
            rom = rom,
            onDismiss = { if (!sending) sheetOpen = false },
            onSubmit = { title, summary, picked ->
                if (picked.isEmpty()) {
                    sendError = txtNeedApps
                    return@SharePlanSheet
                }
                scope.launch {
                    sending = true
                    sendError = null
                    val id = store.add(
                        title = title,
                        summary = summary,
                        apps = picked,
                        author = author,
                        authorId = authorId,
                        model = model,
                        rom = rom,
                    )
                    sending = false
                    if (id != null) {
                        sheetOpen = false
                        reloads++
                        platform.showMessage(txtSent)
                    } else {
                        sendError = txtFailed.replace("%1\$s", store.lastError ?: "")
                    }
                }
            },
            loadApps = loadApps,
            loadIcons = loadIcons,
        )
    }
}

/**
 * 方案卡按参考图做成「左侧应用拼图 + 右侧标题 / 数量，下一行分享者，底行时间和推荐数」。
 * 拼图里的 icon 是分享时存入 `shared_plans.apps[].icon` 的 `icon64:` 数据。
 */
@Composable
private fun SharedPlanCard(
    plan: SharedPlan,
    viewerId: String,
    fallback: String,
    myPlanLabel: String,
    voting: Boolean,
    canVote: Boolean,
    onOpen: () -> Unit,
    onVote: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            // 整张卡可点：进整页看这份清单（与机场榜单同一套——列表只负责"有哪几份"，
            // 内容与投票都在详情页）。
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onOpen),
        shape = RoundedCornerShape(24.dp),
        color = scheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SharePlanIconCollage(plan.apps.take(4), fallback)
                Spacer(Modifier.size(12.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = plan.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = plan.appCount.toString(),
                            style = MaterialTheme.typography.labelLarge,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(scheme.surface)
                                .padding(horizontal = 18.dp, vertical = 7.dp),
                        )
                    }
                    if (plan.summary.isNotBlank()) {
                        Text(
                            text = plan.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (plan.authorId.isNotBlank() && plan.authorId == viewerId) myPlanLabel
                    else plan.author.ifBlank { stringResource(Res.string.share_sender_none) },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = listOf(plan.model, plan.rom).filter { it.isNotBlank() }.joinToString(" · ")
                        .ifBlank { if (plan.createdAt.isBlank()) "" else shortStamp(plan.createdAt) },
                    style = FlText.footnote,
                    color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                // 推荐：与机场榜单那一颗同一个形态——拇指图标 + 数字装在胶囊里，整颗可点。
                // 投过之后底色变主色、图标实心，再点不会变成第二票（后端主键管住）。
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(
                            if (plan.mine) scheme.primary.copy(alpha = 0.16f) else scheme.surface,
                        )
                        .clickable(enabled = canVote && !plan.mine && !voting, onClick = onVote)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (voting) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            imageVector = Icons.Filled.ThumbUp,
                            contentDescription = stringResource(Res.string.share_recommend),
                            modifier = Modifier.size(14.dp),
                            tint = if (plan.mine) scheme.primary else scheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = plan.recommends.toString(),
                        style = FlText.footnote,
                        color = if (plan.mine) scheme.primary else scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 2×2 应用图标拼图：每格圆角，方案只有一两个应用时自动居中在左上。 */
@Composable
private fun SharePlanIconCollage(apps: List<SharedPlanApp>, fallback: String) {
    val imageSize = 30.dp
    val gap = 2.dp
    val all = apps.take(4)
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        for (row in 0 until 2) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (column in 0 until 2) {
                    val index = row * 2 + column
                    val app = all.getOrNull(index)
                    if (app == null) {
                        Box(
                            modifier = Modifier
                                .size(imageSize)
                                .clip(RoundedCornerShape(7.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer),
                        )
                    } else {
                        SharedPlanAppIcon(app = app, fallback = fallback, size = imageSize)
                    }
                }
            }
        }
    }
}

/**
 * 把 [SharedPlanApp.iconPixels] 的 ARGB 像素画进一张 64×64 的 [ImageBitmap]。
 *
 * common 的 `ImageBitmap` 只有 `readPixels` / `toPixelMap`，**没有** `writePixels`（那是 Android 侧
 * 扩展，desktop 编译直接 Unresolved reference），所以走 `Canvas(bitmap)` 逐像素 `drawRect`。
 *
 * 4096 次绘制只发生在 `remember(app.icon)` 的首次计算里，不在每帧路径上；同一行相邻且同色的像素
 * 合并成一个 run 再画——应用图标底色大片相同，实际调用数能砍掉一大半。
 */
private fun pixelsToIconBitmap(pixels: IntArray): ImageBitmap {
    val side = SHARED_PLAN_ICON_SIDE
    val bitmap = ImageBitmap(side, side)
    val canvas = Canvas(bitmap)
    val paint = Paint()
    for (y in 0 until side) {
        var x = 0
        while (x < side) {
            val color = pixels[y * side + x]
            var end = x + 1
            while (end < side && pixels[y * side + end] == color) end++
            paint.color = Color(color)
            canvas.drawRect(x.toFloat(), y.toFloat(), end.toFloat(), y + 1f, paint)
            x = end
        }
    }
    return bitmap
}

@Composable
private fun SharedPlanAppIcon(app: SharedPlanApp, fallback: String, size: Dp) {
    val bitmap = remember(app.icon) {
        runCatching { app.iconPixels?.let { pixelsToIconBitmap(it) } }.getOrNull()
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(7.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = app.label,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text(
                text = app.label.take(1).ifBlank { fallback.take(1) },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 紧凑输入框：一行标签 + 一块圆角底色，不用 `OutlinedTextField`。
 *
 * 那个组件的浮动 label、描边和内建的 56dp 高度是给"一屏一两个表单"设计的；这张表里三四个框
 * 叠在一起就成了大方块堆，用户原话「太大了，太丑了」。这里高度由内容决定（一行字 + 18dp 内边距）。
 */
@Composable
private fun CompactField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(text = label, style = FlText.footnote, color = scheme.onSurfaceVariant)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(FlSurfaceLevel.Page.raised.colorOf(scheme))
                // 一圈淡描边：只靠底色时，浅色主题下这块与页面几乎同色，看起来"根本没有框"。
                .border(1.dp, scheme.outlineVariant.copy(alpha = 0.7f), shape)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth(),
                textStyle = FlText.subheadline.copy(color = scheme.onSurface),
                singleLine = true,
                cursorBrush = SolidColor(scheme.primary),
            )
        }
    }
}

/**
 * 分享表单：**从下面滑上来**（同页其它表单也是这么开的），名字 + 一句话 + 从本机已装应用里勾清单.
 *
 * 清单是这一页的主体，所以它不是"再点一层"：搜索框 + 一列勾选框就在这张表里，勾了几个一直写在
 * 提交键旁边。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SharePlanSheet(
    sending: Boolean,
    error: String?,
    model: String,
    rom: String,
    onDismiss: () -> Unit,
    onSubmit: (String, String, List<AppInfo>) -> Unit,
    loadApps: suspend () -> List<AppInfo>,
    loadIcons: suspend () -> Map<String, ImageBitmap>,
) {
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<AppInfo>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var picked by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(Unit) {
        // 两拍：清单先出来（几十毫秒），图标随后一次性补上（渲染几十上百张图要一两秒）。
        // 合成一拍的话，表单打开后是转圈等到图标画完才见到列表——用户会以为卡住了。
        apps = runCatching { loadApps() }
            .getOrDefault(emptyList())
            .filter { !it.isUninstalled }
            .sortedBy { it.name.lowercase() }
        loading = false
        // 图标必须排在 loadApps 之后：Android 侧 loadIcons() 读的是上一次 loadApps 落下的包表。
        val icons = runCatching { loadIcons() }.getOrDefault(emptyMap())
        if (icons.isNotEmpty()) {
            apps = apps.map { app -> app.copy(icon = icons[app.packageName] ?: app.icon) }
        }
    }

    val shown = remember(apps, query) {
        val needle = query.trim()
        if (needle.isEmpty()) {
            apps
        } else {
            apps.filter { it.name.contains(needle, true) || it.packageName.contains(needle, true) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(Res.string.share_share_mine),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            // 两个输入框都用紧凑自绘，不用 `OutlinedTextField`：那个的浮动 label + 描边 + 内建
            // 56dp 高度在这张表里太占地方，一行字配一个大方框就是"太丑"的来源。
            CompactField(
                value = title,
                onValueChange = { title = it.take(40) },
                label = stringResource(Res.string.share_field_title),
            )
            CompactField(
                value = summary,
                onValueChange = { summary = it.take(120) },
                label = stringResource(Res.string.share_field_summary),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(Res.string.share_pick_apps),
                    style = MaterialTheme.typography.labelLarge,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = stringResource(Res.string.share_picked_n, picked.size),
                    style = FlText.footnote,
                    color = scheme.primary,
                )
            }
            CompactField(
                value = query,
                onValueChange = { query = it },
                label = stringResource(Res.string.share_pick_search),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(scheme.surfaceContainer)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (loading) {
                    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                } else {
                    shown.forEachIndexed { index, app ->
                        if (index > 0) HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.3f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    picked = if (app.packageName in picked) {
                                        picked - app.packageName
                                    } else {
                                        picked + app.packageName
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // 图标 + 名字在左、选择框在右：整行都可点，框只表达"选没选"。
                            // 框放最左边的话每一行都从方框开始，读起来像一张表格而不是一份清单。
                            val icon = app.icon
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(scheme.surfaceVariant),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (icon != null) {
                                    Image(
                                        bitmap = icon,
                                        contentDescription = null,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop,
                                    )
                                } else {
                                    Text(
                                        text = app.name.take(1),
                                        fontSize = 10.sp,
                                        color = scheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Spacer(Modifier.size(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = app.packageName,
                                    fontSize = 10.sp,
                                    color = scheme.outline,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Checkbox(
                                checked = app.packageName in picked,
                                onCheckedChange = { on ->
                                    picked = if (on) picked + app.packageName else picked - app.packageName
                                },
                            )
                        }
                    }
                }
            }
            if (model.isNotBlank() || rom.isNotBlank()) {
                Text(
                    text = listOf(model, rom).filter { it.isNotBlank() }.joinToString(" · "),
                    style = FlText.footnote,
                    color = scheme.outline,
                )
            }
            if (error != null) {
                Text(text = error, style = MaterialTheme.typography.labelSmall, color = scheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onDismiss, enabled = !sending, modifier = Modifier.weight(1f)) {
                    Text(stringResource(Res.string.cancel))
                }
                Button(
                    onClick = { onSubmit(title.trim(), summary.trim(), apps.filter { it.packageName in picked }) },
                    enabled = !sending && title.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(Res.string.share_send))
                }
            }
        }
    }
}

/**
 * 一份分享方案的整页：清单里的每个软件（带图标）、分享者与机型、以及推荐。
 *
 * 为什么有这一页：列表卡上塞不下一百多个软件，而每行都摆一排按钮又没人看得懂点哪个。
 * 与机场那一格同一个规矩——列表只说"有哪几份"，点进去才是这份的全部内容与投票。
 */
@Composable
fun SharedPlanDetailScreen(
    planId: Long,
    store: SharedPlanStore,
    platform: CantaPlatform,
    /** 这台手机的显示名（没有身份号时用它投票）。 */
    author: String,
    /** 这台手机的身份号：「我投过没有」按它算。 */
    authorId: String,
    onNavigateBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val voter = authorId.ifEmpty { author }
    val txtFailed = stringResource(Res.string.share_send_failed)
    var plan by remember(planId) { mutableStateOf<SharedPlan?>(null) }
    var loading by remember(planId) { mutableStateOf(true) }
    var loadError by remember(planId) { mutableStateOf<String?>(null) }
    var voting by remember(planId) { mutableStateOf(false) }
    var reloads by remember(planId) { mutableIntStateOf(0) }

    LaunchedEffect(planId, voter, reloads) {
        loading = true
        val rows = store.list(voter)
        plan = rows?.firstOrNull { it.id == planId }
        loadError = if (rows == null) store.lastError else null
        loading = false
    }

    Scaffold(
        topBar = {
            FlTopBar(
                title = plan?.title?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.share_title),
                centered = true,
                onBack = onNavigateBack,
            )
        },
    ) { padding ->
        val current = plan
        when {
            current == null && loading -> Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            current == null -> Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = loadError ?: stringResource(Res.string.share_empty),
                    style = FlText.footnote,
                    color = scheme.onSurfaceVariant,
                )
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = "detail-head") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(scheme.surfaceContainerLow)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SharePlanIconCollage(current.apps.take(4), stringResource(Res.string.share_icon_fallback))
                            Spacer(Modifier.size(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = current.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = listOf(
                                        current.author.ifBlank { stringResource(Res.string.share_sender_none) },
                                        current.model,
                                        current.rom,
                                    ).filter { it.isNotBlank() }.joinToString(" · "),
                                    style = FlText.footnote,
                                    color = scheme.onSurfaceVariant,
                                )
                                if (current.createdAt.isNotBlank()) {
                                    Text(
                                        text = shortStamp(current.createdAt),
                                        style = FlText.footnote,
                                        color = scheme.outline,
                                    )
                                }
                            }
                        }
                        if (current.summary.isNotBlank()) {
                            Text(
                                text = current.summary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurface,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(Res.string.share_apps_n, current.appCount),
                                style = FlText.footnote,
                                color = scheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.weight(1f))
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(percent = 50))
                                    .background(
                                        if (current.mine) scheme.primary.copy(alpha = 0.16f) else scheme.surfaceContainerLow,
                                    )
                                    .clickable(enabled = voter.isNotEmpty() && !current.mine && !voting) {
                                        voting = true
                                        scope.launch {
                                            val fresh = store.vote(current.id, voter)
                                            voting = false
                                            if (fresh == null) {
                                                platform.showMessage(txtFailed.replace("%1\$s", store.lastError ?: ""))
                                            } else {
                                                reloads++
                                            }
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (voting) {
                                    CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.ThumbUp,
                                        contentDescription = stringResource(Res.string.share_recommend),
                                        modifier = Modifier.size(15.dp),
                                        tint = if (current.mine) scheme.primary else scheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = current.recommends.toString(),
                                    style = FlText.subheadline,
                                    color = if (current.mine) scheme.primary else scheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                item(key = "detail-divider") {
                    HorizontalDivider(
                        color = scheme.outlineVariant.copy(alpha = 0.4f),
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                }
                items(current.apps, key = { "detail-${it.packageName}" }) { app ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SharedPlanAppIcon(
                            app = app,
                            fallback = app.label,
                            size = 32.dp,
                        )
                        Spacer(Modifier.size(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.label,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = app.packageName,
                                style = FlText.footnote,
                                color = scheme.outline,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
