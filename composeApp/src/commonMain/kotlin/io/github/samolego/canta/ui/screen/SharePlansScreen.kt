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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import io.github.samolego.canta.data.community.SharedPlanComment
import io.github.samolego.canta.data.community.SHARED_PLAN_ICON_SIDE
import io.github.samolego.canta.data.community.SharedPlanApp
import io.github.samolego.canta.data.community.SharedPlanStore
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.share_app_installed
import io.github.samolego.canta.generated.resources.share_apps_n
import io.github.samolego.canta.generated.resources.share_comment_failed
import io.github.samolego.canta.generated.resources.share_comment_hint
import io.github.samolego.canta.generated.resources.share_comment_send
import io.github.samolego.canta.generated.resources.share_comments_empty
import io.github.samolego.canta.generated.resources.share_created_at
import io.github.samolego.canta.generated.resources.share_created_by
import io.github.samolego.canta.generated.resources.share_detail_title
import io.github.samolego.canta.generated.resources.share_download
import io.github.samolego.canta.generated.resources.share_liked_mine
import io.github.samolego.canta.generated.resources.share_liked_n
import io.github.samolego.canta.generated.resources.share_likes_empty
import io.github.samolego.canta.generated.resources.share_tab_apps
import io.github.samolego.canta.generated.resources.share_tab_comments
import io.github.samolego.canta.generated.resources.share_tab_likes
import io.github.samolego.canta.generated.resources.share_tab_all_sets
import io.github.samolego.canta.generated.resources.share_tab_my_sets
import io.github.samolego.canta.generated.resources.share_manage_deleted
import io.github.samolego.canta.generated.resources.share_manage_delete
import io.github.samolego.canta.generated.resources.share_delete_confirm
import io.github.samolego.canta.generated.resources.share_manage_edit
import io.github.samolego.canta.generated.resources.share_manage_share
import io.github.samolego.canta.generated.resources.share_visibility
import io.github.samolego.canta.generated.resources.share_cover_choose
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.share_manage_failed
import io.github.samolego.canta.generated.resources.share_apps_n
import io.github.samolego.canta.generated.resources.share_empty
import io.github.samolego.canta.generated.resources.share_mine_empty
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    canManagePlan: (Long) -> Boolean = { false },
    onManagePlan: (Long) -> Unit = {},
    onDeletePlan: suspend (Long) -> Boolean = { false },
    uploadCover: suspend (String, ByteArray) -> String? = { _, _ -> null },
    pickImage: suspend () -> ByteArray? = { null },
    mineOnly: Boolean = false,
    onMineOnlyChange: (Boolean) -> Unit = {},
    onSharePlan: (SharedPlan) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val txtSent = stringResource(Res.string.share_sent)
    val txtNeedApps = stringResource(Res.string.share_need_apps)
    val txtFailed = stringResource(Res.string.share_send_failed)
    val txtDeleted = stringResource(Res.string.share_manage_deleted)

    var plans by remember { mutableStateOf<List<SharedPlan>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloads by remember { mutableIntStateOf(0) }
    var sheetOpen by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var sendError by remember { mutableStateOf<String?>(null) }
    var votingId by remember { mutableStateOf(0L) }
    var query by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf<SharedPlan?>(null) }

    val voter = authorId.ifEmpty { author }

    LaunchedEffect(reloads, voter, mineOnly) {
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
    val ownPlans = remember(plans, voter, author, mineOnly) {
        if (!mineOnly) {
            plans
        } else {
            plans.filter { plan ->
                // 新数据带 author_id；极老的行没写 id 时，才退回显示名，避免把同名的人误认成自己。
                (voter.isNotBlank() && plan.authorId == voter) ||
                    (plan.authorId.isBlank() && author.isNotBlank() && plan.author == author)
            }
        }
    }
    val shownPlans = remember(ownPlans, query) {
        val needle = query.trim()
        if (needle.isEmpty()) {
            ownPlans
        } else {
            ownPlans.filter { plan ->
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
        item(key = "share-set-tabs") {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ShareSetTab(
                    label = stringResource(Res.string.share_tab_all_sets),
                    selected = !mineOnly,
                    onClick = { onMineOnlyChange(false) },
                    modifier = Modifier.weight(1f),
                )
                ShareSetTab(
                    label = stringResource(Res.string.share_tab_my_sets),
                    selected = mineOnly,
                    onClick = { onMineOnlyChange(true) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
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
                        when {
                            mineOnly && ownPlans.isEmpty() -> Res.string.share_mine_empty
                            plans.isEmpty() -> Res.string.share_empty
                            else -> Res.string.share_search_empty
                        },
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
                canManage = canManagePlan(plan.id) || plan.isOwner,
                onManage = { onManagePlan(plan.id) },
                onDelete = { confirmation = plan },
                onShare = { onSharePlan(plan) },
                onOpen = { onOpenPlan(plan.id) },
                onVote = {
                    if (votingId == 0L) {
                        votingId = plan.id
                        scope.launch {
                            val fresh = store.vote(plan.id, voter)
                            votingId = 0L
                            if (fresh == null) platform.showMessage(txtFailed.replace("%1\$s", store.lastError.orEmpty()))
                            else reloads++
                        }
                    }
                },
            )
        }
    }

    confirmation?.let { plan ->
        AlertDialog(
            onDismissRequest = { confirmation = null },
            title = { Text(stringResource(Res.string.share_manage_delete)) },
            text = { Text(stringResource(Res.string.share_delete_confirm, plan.title)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmation = null
                    scope.launch {
                        val ok = onDeletePlan(plan.id)
                        if (ok) {
                            plans = plans.filterNot { it.id == plan.id }
                            reloads++
                            platform.showMessage(txtDeleted)
                        } else {
                            platform.showMessage(txtFailed.replace("%1\$s", store.lastError ?: ""))
                        }
                    }
                }) { Text(stringResource(Res.string.share_manage_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmation = null }) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }

    if (sheetOpen) {
        SharePlanSheet(
            sending = sending,
            error = sendError,
            model = model,
            rom = rom,
            onDismiss = { if (!sending) sheetOpen = false },
            onSubmit = { title, summary, picked, visibility, cover ->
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
                        visibility = visibility,
                        coverImage = cover,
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
            uploadCover = uploadCover,
            platform = platform,
            authorId = authorId,
            pickImage = pickImage,
        )
    }
}

/**
 * 方案卡按参考图做成「左侧应用拼图 + 右侧标题 / 数量，下一行分享者，底行时间和推荐数」。
 * 拼图里的 icon 是分享时存入 `shared_plans.apps[].icon` 的 `icon64:` 数据。
 */
@Composable
private fun ShareSetTab(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier.clickable(onClick = onClick).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = if (selected) scheme.primary else scheme.onSurface,
        )
        Spacer(Modifier.height(5.dp))
        Box(
            Modifier.width(72.dp).height(3.dp).clip(RoundedCornerShape(2.dp))
                .background(if (selected) scheme.primary else Color.Transparent),
        )
    }
}

@Composable
private fun SharedPlanCard(
    plan: SharedPlan,
    viewerId: String,
    fallback: String,
    myPlanLabel: String,
    voting: Boolean,
    canVote: Boolean,
    canManage: Boolean,
    onManage: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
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
        color = if (canManage) scheme.primaryContainer.copy(alpha = 0.35f) else scheme.surfaceContainerLow,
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
                        if (canManage) {
                            var menuOpen by remember(plan.id) { mutableStateOf(false) }
                            Box {
                                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Filled.MoreVert, contentDescription = null)
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(Res.string.share_manage_edit)) },
                                        leadingIcon = { Icon(Icons.Filled.Edit, null) },
                                        onClick = { menuOpen = false; onManage() },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(Res.string.share_manage_share)) },
                                        leadingIcon = { Icon(Icons.Filled.Share, null) },
                                        onClick = {
                                            menuOpen = false
                                            onShare()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(Res.string.share_manage_delete)) },
                                        leadingIcon = { Icon(Icons.Filled.Delete, null, tint = scheme.error) },
                                        onClick = { menuOpen = false; onDelete() },
                                    )
                                }
                            }
                        }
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

/**
 * 应用图标拼图：≤4 个排 2×2，更多排 3×3（最多 9 格）。每格圆角，缺的位置留一块底色占位。
 *
 * 为什么格子数跟着数量走：固定 2×2 时 5 个以上只画得出 4 个，固定 3×3 时 3 个应用会留 6 个空框
 * —— 两种都像是"图标丢了"。这里按数量选列数，格子刚好填满。
 */
@Composable
internal fun SharePlanIconCollage(
    apps: List<SharedPlanApp>,
    fallback: String,
    cell: Dp = 30.dp,
) {
    val gap = 2.dp
    val columns = if (apps.size <= 4) 2 else 3
    val rows = if (apps.isEmpty()) 0 else (apps.size + columns - 1) / columns
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        for (row in 0 until rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (column in 0 until columns) {
                    val app = apps.getOrNull(row * columns + column)
                    if (app == null) {
                        Box(
                            modifier = Modifier
                                .size(cell)
                                .clip(RoundedCornerShape(7.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer),
                        )
                    } else {
                        SharedPlanAppIcon(app = app, fallback = fallback, size = cell)
                    }
                }
            }
        }
    }
}

/**
 * 把 [SharedPlanApp.decodedIcon] 的 ARGB 像素画进一张 `side × side` 的 [ImageBitmap]。
 *
 * common 的 `ImageBitmap` 只有 `readPixels` / `toPixelMap`，**没有** `writePixels`（那是 Android 侧
 * 扩展，desktop 编译直接 Unresolved reference），所以走 `Canvas(bitmap)` 逐像素 `drawRect`。
 *
 * 边长由调用方给（新数据 48×48，旧的 `icon64:` 数据 64×64）：写死常量的话旧数据会被画成
 * 半张图。同一行相邻且同色的像素合并成一个 run 再画——应用图标底色大片相同，实际调用数能砍掉
 * 一大半。
 */
private fun pixelsToIconBitmap(pixels: IntArray, side: Int): ImageBitmap {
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
internal fun SharedPlanAppIcon(app: SharedPlanApp, fallback: String, size: Dp) {
    val bitmap = remember(app.icon) {
        runCatching { app.decodedIcon }.getOrNull()?.let { icon ->
            runCatching { pixelsToIconBitmap(icon.pixels, icon.side) }.getOrNull()
        }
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
    onSubmit: (String, String, List<AppInfo>, String, String) -> Unit,
    loadApps: suspend () -> List<AppInfo>,
    loadIcons: suspend () -> Map<String, ImageBitmap>,
    uploadCover: suspend (String, ByteArray) -> String?,
    platform: CantaPlatform,
    authorId: String,
    pickImage: suspend () -> ByteArray?,
) {
    val scope = rememberCoroutineScope()
    val txtFailed = stringResource(Res.string.share_send_failed)
    var sendError by remember { mutableStateOf<String?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scheme = MaterialTheme.colorScheme
    var title by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<AppInfo>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var picked by remember { mutableStateOf<Set<String>>(emptySet()) }
    var visibility by remember { mutableStateOf("public") }
    var cover by remember { mutableStateOf("") }
    var uploadingCover by remember { mutableStateOf(false) }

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
                Text(stringResource(Res.string.share_visibility), modifier = Modifier.weight(1f))
                Switch(checked = visibility == "public", onCheckedChange = { visibility = if (it) "public" else "private" })
            }
            TextButton(onClick = {
                if (!uploadingCover) scope.launch {
                    uploadingCover = true
                    val bytes = pickImage()
                    if (bytes != null) {
                        val compressed = withContext(Dispatchers.Default) { platform.compressImage(bytes, 2 * 1024 * 1024) }
                        if (compressed == null) sendError = txtFailed.replace("%1\$s", "image compression failed")
                        else {
                            val url = uploadCover(authorId, compressed)
                            if (url == null) sendError = txtFailed.replace("%1\$s", "cover upload failed") else cover = url
                        }
                    }
                    uploadingCover = false
                }
            }, enabled = !uploadingCover) { Text(stringResource(Res.string.share_cover_choose)) }
            if (cover.isNotBlank()) Text(cover, style = FlText.caption2, maxLines = 1)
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
                    onClick = { onSubmit(title.trim(), summary.trim(), apps.filter { it.packageName in picked }, visibility, cover) },
                    enabled = !sending && title.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(Res.string.share_send))
                }
            }
        }
    }
}
