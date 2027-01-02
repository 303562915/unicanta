package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FloatingActionButton
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import io.github.samolego.canta.ui.component.GlassDropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.community.SharedPlan
import io.github.samolego.canta.data.community.SharedPlanApp
import io.github.samolego.canta.data.community.SharedPlanStore
import io.github.samolego.canta.data.community.findApprovedSuggestion
import io.github.samolego.canta.data.community.findRecommendedApp
import io.github.samolego.canta.data.recommend.Recommendations
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.share_apps_count
import io.github.samolego.canta.generated.resources.share_comment_failed
import io.github.samolego.canta.generated.resources.share_tab_all_sets
import io.github.samolego.canta.generated.resources.share_tab_my_sets
import io.github.samolego.canta.generated.resources.share_manage_deleted
import io.github.samolego.canta.generated.resources.share_manage_delete
import io.github.samolego.canta.generated.resources.share_delete_confirm
import io.github.samolego.canta.generated.resources.share_manage_edit
import io.github.samolego.canta.generated.resources.share_manage_share
import io.github.samolego.canta.generated.resources.share_empty
import io.github.samolego.canta.generated.resources.share_mine_empty
import io.github.samolego.canta.generated.resources.share_action
import io.github.samolego.canta.generated.resources.share_search_empty
import io.github.samolego.canta.generated.resources.share_icon_fallback
import io.github.samolego.canta.generated.resources.share_load_error
import io.github.samolego.canta.generated.resources.share_my_plan
import io.github.samolego.canta.generated.resources.share_recommend
import io.github.samolego.canta.generated.resources.share_sender_none
import io.github.samolego.canta.generated.resources.share_send_failed
import io.github.samolego.canta.ui.component.shortStamp
import io.github.samolego.canta.ui.component.PostImageCache
import io.github.samolego.canta.ui.component.UserAvatar
import io.github.samolego.canta.ui.component.personAvatarUrl
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlText
import io.github.samolego.canta.util.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource

@Serializable
internal data class SharedPlanListSnapshot(
    val plans: List<SharedPlan> = emptyList(),
    val at: Long = 0L,
)

internal fun sharedPlanListCacheKey(voter: String): String? =
    pageCacheOwner(voter)?.let { "screen:shared_plans:list:$it" }

/**
 * 推荐页的第三格「推荐分享集」：用户把手机上已安装并留下的软件整理为集合，其他人查看、评论和推荐。
 *
 * 为什么在这条底栏上而不是主底栏：这一格和「目录」「投票」读的是同一件事——哪些应用值得装。
 * 目录是"值得装什么"，投票是"还有谁想加"，分享是"别人一整套是怎么配的"。放到主底栏会变成
 * 一个和推荐页平行的独立页，三件事被拆到两个地方。
 *
 * 与「方案」那一页不是一回事：那边是**要卸掉什么**（`plans`），这边是**留着用什么**
 * （`shared_plans`，见 `20261215160000_shared_plans.sql`）。
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    pickImage: suspend () -> ByteArray? = { null },
    uploadCover: suspend (String, ByteArray) -> String? = { _, _ -> null },
    /** 对应 [loadApps] 那一批应用图标（同一个 CantaHandler.loadIcons 流），按包名补回 AppInfo.icon。 */
    loadIcons: suspend () -> Map<String, ImageBitmap> = { emptyMap() },
    /** 点开一份方案：整页看清单与投票（见 [Screen.SharedPlan]）。 */
    onOpenPlan: (Long) -> Unit = {},
    canManagePlan: (Long) -> Boolean = { false },
    onManagePlan: (Long) -> Unit = {},
    onDeletePlan: suspend (Long) -> Boolean = { false },
    onCreatePlan: () -> Unit = {},
    mineOnly: Boolean = false,
    onMineOnlyChange: (Boolean) -> Unit = {},
    onSharePlan: (SharedPlan) -> Unit = {},
    /** 推荐页把「全部 / 我的」拆成了两个独立底栏页面后，内嵌切换条不再重复显示。 */
    showModeTabs: Boolean = true,
    /** 推荐页把新建按钮放到顶栏右上角后，底部浮动加号不再重复显示。 */
    showAddButton: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val txtFailed = stringResource(Res.string.share_send_failed)
    val txtDeleted = stringResource(Res.string.share_manage_deleted)

    val voter = authorId.ifEmpty { author }
    val cacheKey = sharedPlanListCacheKey(authorId)
    val cached = remember(cacheKey, authorId) {
        cacheKey?.let { ScreenCache.get<SharedPlanListSnapshot>(it) }?.takeIf { pageSnapshotFresh(it.at) }
    }
    var plans by remember(cacheKey, authorId) { mutableStateOf(cached?.plans.orEmpty()) }
    var cacheAt by remember(cacheKey, authorId) { mutableLongStateOf(cached?.at ?: 0L) }
    var loadedReload by remember(cacheKey, authorId) { mutableIntStateOf(0) }
    var loading by remember(cacheKey, authorId) { mutableStateOf(cached == null) }
    var refreshing by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloads by remember(cacheKey, authorId) { mutableIntStateOf(0) }
    var votingId by remember { mutableStateOf(0L) }
    var confirmation by remember { mutableStateOf<SharedPlan?>(null) }

    LaunchedEffect(reloads, voter, mineOnly, store) {
        if (reloads == loadedReload && cacheKey != null && pageSnapshotFresh(cacheAt) &&
            ScreenCache.get<SharedPlanListSnapshot>(cacheKey)?.at == cacheAt
        ) {
            loading = false
            refreshing = false
            return@LaunchedEffect
        }
        try {
            loading = plans.isEmpty()
            val fresh = store.list(voter)
            if (fresh != null) {
                plans = fresh
                cacheAt = currentTimeMillis()
                loadedReload = reloads
                cacheKey?.let { ScreenCache.put(it, SharedPlanListSnapshot(fresh, cacheAt)) }
                loadError = null
            } else {
                loadError = store.lastError
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            loadError = store.lastError
        } finally {
            // 刷新失败或请求被切换身份/筛选取消时，也不能让下拉指示器一直转。
            loading = false
            refreshing = false
        }
    }

    val ownPlans = remember(plans, voter, author, mineOnly) {
        if (!mineOnly) plans else plans.filter { plan ->
            (voter.isNotBlank() && plan.authorId == voter) ||
                (plan.authorId.isBlank() && author.isNotBlank() && plan.author == author)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (showModeTabs) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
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
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = {
                    if (!refreshing) {
                        refreshing = true
                        reloads++
                    }
                },
                modifier = Modifier.weight(1f),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 112.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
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
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                        ) {
                            Text(
                                stringResource(Res.string.share_load_error, error),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
                if (!loading && ownPlans.isEmpty() && error == null) {
                    item(key = "share-empty") {
                        Surface(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 22.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                FlGlyphIcon(
                                    glyph = if (mineOnly) FlGlyphs.profiles else FlGlyphs.appsList,
                                    size = 24.dp,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    stringResource(
                                        when {
                                            mineOnly -> Res.string.share_mine_empty
                                            plans.isEmpty() -> Res.string.share_empty
                                            else -> Res.string.share_search_empty
                                        },
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                items(ownPlans, key = { "share-${it.id}" }) { plan ->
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
            }
        }
        if (showAddButton) {
            FloatingActionButton(
                onClick = onCreatePlan,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 22.dp),
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(Res.string.share_action))
            }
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
                            cacheAt = currentTimeMillis()
                            cacheKey?.let { ScreenCache.put(it, SharedPlanListSnapshot(plans, cacheAt)) }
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

}

/**
 * 方案卡按参考图做成「左侧应用拼图 + 右侧标题 / 数量，下一行分享者，底行时间和推荐数」。
 * 拼图里的 icon 是分享时存入 `shared_plans.apps[].icon` 的 `icon64:` 数据。
 */
@Composable
private fun ShareSetTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .height(42.dp)
            .clickable(role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Bottom,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) scheme.primary else scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(7.dp))
        Box(
            modifier = Modifier
                .width(28.dp)
                .height(2.dp)
                .clip(RoundedCornerShape(1.dp))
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
    var menuOpen by remember(plan.id) { mutableStateOf(false) }
    var coverBitmap by remember(plan.id, plan.coverImage) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(plan.id, plan.coverImage) {
        val address = plan.coverImage
        coverBitmap = if (address.startsWith("http://") || address.startsWith("https://")) {
            PostImageCache.load(address)
        } else {
            null
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onOpen),
        shape = RoundedCornerShape(16.dp),
        color = scheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(82.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(scheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    if (coverBitmap != null) {
                        Image(
                            bitmap = coverBitmap!!,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        SharePlanIconCollage(plan.apps.take(4), fallback, cell = 30.dp)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = plan.title,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(Res.string.share_apps_count, plan.appCount),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(scheme.secondaryContainer)
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                            style = FlText.footnote,
                            fontWeight = FontWeight.Medium,
                            color = scheme.onSecondaryContainer,
                            maxLines = 1,
                        )
                        if (canManage) {
                            Box {
                                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Filled.MoreVert, contentDescription = null, tint = scheme.onSurfaceVariant)
                                }
                                GlassDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(text = { Text(stringResource(Res.string.share_manage_edit)) }, leadingIcon = { Icon(Icons.Filled.Edit, null) }, onClick = { menuOpen = false; onManage() })
                                    DropdownMenuItem(text = { Text(stringResource(Res.string.share_manage_share)) }, leadingIcon = { Icon(Icons.Filled.Share, null) }, onClick = { menuOpen = false; onShare() })
                                    DropdownMenuItem(text = { Text(stringResource(Res.string.share_manage_delete)) }, leadingIcon = { Icon(Icons.Filled.Delete, null, tint = scheme.error) }, onClick = { menuOpen = false; onDelete() })
                                }
                            }
                        }
                    }
                    val authorName = if (plan.authorId.isNotBlank() && plan.authorId == viewerId) myPlanLabel
                        else plan.author.ifBlank { stringResource(Res.string.share_sender_none) }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        UserAvatar(
                            name = authorName,
                            url = personAvatarUrl(plan.authorId),
                            size = 20.dp,
                            background = scheme.surfaceContainerHigh,
                            letterColor = scheme.onSurfaceVariant,
                        )
                        Text(
                            text = authorName,
                            style = FlText.footnote,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val description = plan.summary.ifBlank { plan.model.ifBlank { plan.rom } }
                    if (description.isNotBlank()) {
                        Text(
                            text = description,
                            style = FlText.footnote,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (plan.createdAt.isBlank()) "" else shortStamp(plan.createdAt),
                    style = FlText.footnote,
                    color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (plan.mine) scheme.primaryContainer else Color.Transparent)
                        .clickable(enabled = canVote && !plan.mine && !voting, onClick = onVote)
                        .padding(horizontal = 7.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (voting) CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Filled.ThumbUp, contentDescription = stringResource(Res.string.share_recommend), modifier = Modifier.size(14.dp), tint = if (plan.mine) scheme.onPrimaryContainer else scheme.onSurfaceVariant)
                    Text(plan.recommends.toString(), style = FlText.footnote, color = if (plan.mine) scheme.onPrimaryContainer else scheme.onSurface)
                }
                Spacer(Modifier.width(5.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .padding(horizontal = 7.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FlGlyphIcon(glyph = FlGlyphs.reply, size = 14.dp, tint = scheme.onSurfaceVariant)
                    Text(plan.comments.toString(), style = FlText.footnote, color = scheme.onSurface)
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
    catalog: Recommendations? = null,
) {
    val activeCatalog = catalog ?: Recommendations.peek()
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
                        SharedPlanAppIcon(app = app, fallback = fallback, size = cell, catalog = activeCatalog)
                    }
                }
            }
        }
    }
}

@Composable
internal fun SharedPlanAppIcon(
    app: SharedPlanApp,
    fallback: String,
    size: Dp,
    catalog: Recommendations? = null,
    bitmapOverride: ImageBitmap? = null,
) {
    val activeCatalog = catalog ?: Recommendations.peek()
    val catalogApp = remember(app.packageName, app.url, activeCatalog) {
        findRecommendedApp(app, activeCatalog)
    }
    val approved = remember(app.url, app.name) { findApprovedSuggestion(app) }
    val iconSource = catalogApp?.icon?.takeIf { it.isNotBlank() }
        ?: approved?.icon?.takeIf { it.isNotBlank() }
        ?: app.remoteIconUrl
    val loaded = rememberTileIcon(iconSource)
    val bitmap = bitmapOverride ?: loaded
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
