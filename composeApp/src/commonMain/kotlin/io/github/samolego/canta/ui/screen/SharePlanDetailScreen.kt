package io.github.samolego.canta.ui.screen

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
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import io.github.samolego.canta.ui.component.GlassDropdownMenu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.community.SharedPlan
import io.github.samolego.canta.data.community.SharedPlanApp
import io.github.samolego.canta.data.community.SharedPlanComment
import io.github.samolego.canta.data.community.SharedPlanStore
import io.github.samolego.canta.data.community.SharedPlanSavedStore
import io.github.samolego.canta.data.community.SharedPlanVoter
import io.github.samolego.canta.data.community.findApprovedSuggestion
import io.github.samolego.canta.data.community.findRecommendedApp
import io.github.samolego.canta.data.recommend.Recommendations
import io.github.samolego.canta.generated.resources.share_voters_load_error
import io.github.samolego.canta.generated.resources.share_save_a11y
import io.github.samolego.canta.generated.resources.fv_unsave_a11y
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.share_app_installed
import io.github.samolego.canta.generated.resources.share_apps_n
import io.github.samolego.canta.generated.resources.share_comment_failed
import io.github.samolego.canta.generated.resources.share_comment_hint
import io.github.samolego.canta.generated.resources.share_comment_send
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.share_manage_deleted
import io.github.samolego.canta.generated.resources.share_comments_empty
import io.github.samolego.canta.generated.resources.share_comments_load_error
import io.github.samolego.canta.generated.resources.share_created_at
import io.github.samolego.canta.generated.resources.share_created_by
import io.github.samolego.canta.generated.resources.share_detail_title
import io.github.samolego.canta.generated.resources.share_manage_edit
import io.github.samolego.canta.generated.resources.share_manage_share
import io.github.samolego.canta.generated.resources.share_manage_delete
import io.github.samolego.canta.generated.resources.share_delete_confirm
import io.github.samolego.canta.generated.resources.share_source
import io.github.samolego.canta.generated.resources.share_updated_at
import io.github.samolego.canta.generated.resources.share_download
import io.github.samolego.canta.generated.resources.share_empty
import io.github.samolego.canta.generated.resources.share_icon_fallback
import io.github.samolego.canta.generated.resources.share_liked_mine
import io.github.samolego.canta.generated.resources.share_liked_n
import io.github.samolego.canta.generated.resources.share_likes_empty
import io.github.samolego.canta.generated.resources.share_recommend
import io.github.samolego.canta.generated.resources.share_send_failed
import io.github.samolego.canta.generated.resources.share_sender_none
import io.github.samolego.canta.generated.resources.share_tab_apps
import io.github.samolego.canta.generated.resources.share_tab_comments
import io.github.samolego.canta.generated.resources.share_tab_likes
import io.github.samolego.canta.generated.resources.share_status_pending
import io.github.samolego.canta.generated.resources.share_status_unlisted
import io.github.samolego.canta.ui.component.shortStamp
import io.github.samolego.canta.ui.component.PostImageCache
import io.github.samolego.canta.util.currentTimeMillis
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.FlText
import io.github.samolego.canta.ui.fl.FlTopBar
import io.github.samolego.canta.ui.fl.colorOf
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource

/** 详情页三栏的编号：应用 / 评论 / 点赞。 */
private const val TAB_APPS = 0
private const val TAB_COMMENTS = 1
private const val TAB_LIKES = 2

/**
 * 一份分享方案的整页，照「应用集详情」那个形态排：
 *
 * ```
 * ┌───────────────────────────────┐
 * │ [3×3 应用拼图]  我的装机清单 · PKB110 │
 * │                 创建者：掩日         │
 * │                 创建 12-16 10:27    │
 * │                 4 个软件            │
 * │ 👍 2   评论 0                       │
 * ├───────────────────────────────┤
 * │ 应用 (4)   评论 (0)   点赞 (2)       │  ← 选中项下面一条短线
 * ├───────────────────────────────┤
 * │ [图标] Dhizuku  v2.0       [下载]   │
 * │        com.rosan.dhizuku           │
 * └───────────────────────────────┘
 * ```
 *
 * 为什么有这一页：列表卡上塞不下一百多个软件，而每行都摆一排按钮又没人看得懂点哪个。
 * 与机场那一格同一个规矩——列表只说"有哪几份"，点进去才是这份的全部内容与投票。
 */
@Serializable
private data class SharedPlanCommentsSnapshot(
    val comments: List<SharedPlanComment> = emptyList(),
    val at: Long = 0L,
)

@Serializable
private data class SharedPlanVotersSnapshot(
    val voters: List<SharedPlanVoter> = emptyList(),
    val at: Long = 0L,
)

private fun sharedPlanCommentsCacheKey(planId: Long, owner: String): String =
    pageCacheOwner(owner)?.let { "screen:shared_plans:comments:$planId:$it" }.orEmpty()

private fun sharedPlanVotersCacheKey(planId: Long, owner: String): String =
    pageCacheOwner(owner)?.let { "screen:shared_plans:voters:$planId:$it" }.orEmpty()

@Composable
fun SharedPlanDetailScreen(
    planId: Long,
    store: SharedPlanStore,
    platform: CantaPlatform,
    /** 这台手机的显示名（没有身份号时用它投票）。 */
    author: String,
    /** 这台手机的身份号：「我投过没有」按它算，评论也记在它名下。 */
    authorId: String,
    onNavigateBack: () -> Unit,
    onManagePlan: (Long) -> Unit = {},
    onDeletePlan: suspend (Long) -> Boolean = { false },
    onSharePlan: (SharedPlan) -> Unit = {},
    onOpenCatalogApp: (String, String) -> Unit = { _, _ -> },
    savedPlans: SharedPlanSavedStore? = null,
) {
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val voter = authorId.ifEmpty { author }
    val txtFailed = stringResource(Res.string.share_send_failed)
    val txtCommentFailed = stringResource(Res.string.share_comment_failed)
    val txtInstalled = stringResource(Res.string.share_app_installed)
    val txtDeleted = stringResource(Res.string.share_manage_deleted)

    val listCacheKey = sharedPlanListCacheKey(authorId)
    val cachedList = remember(listCacheKey, planId, authorId) {
        listCacheKey?.let { ScreenCache.get<SharedPlanListSnapshot>(it) }
            ?.takeIf { pageSnapshotFresh(it.at) }
    }
    val cachedPlan = cachedList?.plans?.firstOrNull { it.id == planId }
    var plan by remember(listCacheKey, planId, authorId) { mutableStateOf(cachedPlan) }
    var listAt by remember(listCacheKey, planId, authorId) { mutableLongStateOf(cachedList?.at ?: 0L) }
    var listReload by remember(listCacheKey, planId, authorId) { mutableIntStateOf(0) }
    var catalog by remember { mutableStateOf(Recommendations.peek()) }
    var loading by remember(listCacheKey, planId, authorId) { mutableStateOf(cachedPlan == null) }
    var loadError by remember(planId, authorId) { mutableStateOf<String?>(null) }
    var reloads by remember(planId, authorId) { mutableIntStateOf(0) }
    var voting by remember(planId, authorId) { mutableStateOf(false) }
    var tab by remember(planId, authorId) { mutableIntStateOf(TAB_APPS) }
    val commentsKey = sharedPlanCommentsCacheKey(planId, authorId)
    val cachedComments = remember(commentsKey, planId, authorId) {
        ScreenCache.get<SharedPlanCommentsSnapshot>(commentsKey)?.takeIf { pageSnapshotFresh(it.at) }
    }
    var comments by remember(commentsKey, planId, authorId) { mutableStateOf(cachedComments?.comments.orEmpty()) }
    var commentsAt by remember(commentsKey, planId, authorId) { mutableLongStateOf(cachedComments?.at ?: 0L) }
    var commentsReload by remember(commentsKey, planId, authorId) { mutableIntStateOf(0) }
    // 评论成功拉过一次没有：没拉过时 tab 上的数字先用榜单给的计数；拉成功之后以实际列表为准，
    // 两者不一致（榜单计数旧了）也不至于「标签说 1 条、点进去 0 条」。
    var commentsLoaded by remember(commentsKey, planId, authorId) { mutableStateOf(cachedComments != null) }
    // 拉评论失败的原因：失败时不能显示成「还没有评论」，那是把没拿到说成没有。
    var commentsError by remember(planId, authorId) { mutableStateOf<String?>(null) }
    val votersKey = sharedPlanVotersCacheKey(planId, authorId)
    val cachedVoters = remember(votersKey, planId, authorId) {
        ScreenCache.get<SharedPlanVotersSnapshot>(votersKey)?.takeIf { pageSnapshotFresh(it.at) }
    }
    var voters by remember(votersKey, planId, authorId) { mutableStateOf(cachedVoters?.voters.orEmpty()) }
    var votersAt by remember(votersKey, planId, authorId) { mutableLongStateOf(cachedVoters?.at ?: 0L) }
    var votersReload by remember(votersKey, planId, authorId) { mutableIntStateOf(0) }
    var votersLoaded by remember(votersKey, planId, authorId) { mutableStateOf(cachedVoters != null) }
    var votersError by remember(planId, authorId) { mutableStateOf<String?>(null) }
    var draft by remember(planId, authorId) { mutableStateOf("") }
    var sending by remember(planId, authorId) { mutableStateOf(false) }
    // 本机收藏状态：收藏只写入 [SharedPlanSavedStore]，不改分享者关注关系。
    var saved by remember(planId, savedPlans) { mutableStateOf(savedPlans?.isSaved(planId) == true) }
    var saveBusy by remember(planId, authorId) { mutableStateOf(false) }
    var manageMenu by remember(planId, authorId) { mutableStateOf(false) }
    var pendingDelete by remember(planId, authorId) { mutableStateOf(false) }

    LaunchedEffect(planId, voter, reloads, store) {
        if (reloads == listReload && plan != null && listCacheKey != null && pageSnapshotFresh(listAt) &&
            ScreenCache.get<SharedPlanListSnapshot>(listCacheKey)?.at == listAt
        ) {
            loading = false
            return@LaunchedEffect
        }
        loading = plan == null
        try {
            val rows = store.list(voter)
            if (rows != null) {
                plan = rows.firstOrNull { it.id == planId }
                listAt = currentTimeMillis()
                listReload = reloads
                listCacheKey?.let { ScreenCache.put(it, SharedPlanListSnapshot(rows, listAt)) }
                // 有效列表已经没有该清单：旧的私有评论也一并撤下。
                if (plan == null) {
                    comments = emptyList()
                    voters = emptyList()
                    ScreenCache.remove(commentsKey)
                    ScreenCache.remove(votersKey)
                }
                loadError = null
            } else {
                // 离线时保留先前已显示的快照。
                loadError = store.lastError
            }
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        catalog = Recommendations.load()
    }

    // 已上传的封面异步读取；没有封面时详情退回应用图标拼图。
    var coverBitmap by remember(planId, authorId) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(plan?.coverImage) {
        val address = plan?.coverImage.orEmpty()
        coverBitmap = if (address.startsWith("http://") || address.startsWith("https://")) PostImageCache.load(address) else null
    }

    // 评论按需拉：先看「应用」那一栏的人不必多等一次往返；点开「评论」或刚发完一条才读。
    LaunchedEffect(planId, authorId, tab, reloads, store) {
        if (tab != TAB_LIKES) return@LaunchedEffect
        if (reloads == votersReload && votersKey.isNotEmpty() && pageSnapshotFresh(votersAt) &&
            ScreenCache.get<SharedPlanVotersSnapshot>(votersKey)?.at == votersAt
        ) return@LaunchedEffect
        val loaded = store.voters(planId)
        if (loaded != null) {
            voters = loaded
            votersAt = currentTimeMillis()
            votersReload = reloads
            ScreenCache.put(votersKey, SharedPlanVotersSnapshot(loaded, votersAt))
            votersLoaded = true
            votersError = null
        } else {
            if (!votersLoaded) {
                votersError = store.lastError ?: ""
            }
        }
    }

    LaunchedEffect(planId, authorId, tab, reloads, store) {
        if (tab != TAB_COMMENTS) return@LaunchedEffect
        if (reloads == commentsReload && commentsKey.isNotEmpty() && pageSnapshotFresh(commentsAt) &&
            ScreenCache.get<SharedPlanCommentsSnapshot>(commentsKey)?.at == commentsAt
        ) return@LaunchedEffect
        val loaded = store.comments(planId)
        if (loaded != null) {
            comments = loaded
            commentsAt = currentTimeMillis()
            commentsReload = reloads
            ScreenCache.put(commentsKey, SharedPlanCommentsSnapshot(loaded, commentsAt))
            commentsLoaded = true
            commentsError = null
        } else {
            if (!commentsLoaded) {
                // 首次读取失败时说明原因；已经读到的空列表仍然是有效结果，不被失败覆盖。
                commentsError = store.lastError ?: ""
            }
        }
    }

    pendingDelete.let { shouldConfirm ->
        if (shouldConfirm) {
            AlertDialog(
                onDismissRequest = { pendingDelete = false },
                title = { Text(stringResource(Res.string.share_manage_delete)) },
                text = { Text(stringResource(Res.string.share_delete_confirm, plan?.title.orEmpty())) },
                confirmButton = {
                    TextButton(onClick = {
                        pendingDelete = false
                        scope.launch {
                            if (onDeletePlan(planId)) {
                                platform.showMessage(txtDeleted)
                                onNavigateBack()
                            } else platform.showMessage(txtFailed.replace("%1\$s", store.lastError.orEmpty()))
                        }
                    }) { Text(stringResource(Res.string.share_manage_delete)) }
                },
                dismissButton = { TextButton(onClick = { pendingDelete = false }) { Text(stringResource(Res.string.cancel)) } },
            )
        }
    }

    Scaffold(
        topBar = {
            FlTopBar(
                title = stringResource(Res.string.share_detail_title),
                centered = true,
                onBack = onNavigateBack,
                actions = {
                    if (plan?.authorId == voter && voter.isNotBlank()) {
                        Box {
                            IconButton(onClick = { manageMenu = true }) { Icon(Icons.Filled.MoreVert, null) }
                            GlassDropdownMenu(expanded = manageMenu, onDismissRequest = { manageMenu = false }) {
                                DropdownMenuItem(text = { Text(stringResource(Res.string.share_manage_edit)) }, leadingIcon = { Icon(Icons.Filled.Edit, null) }, onClick = { manageMenu = false; onManagePlan(planId) })
                                DropdownMenuItem(text = { Text(stringResource(Res.string.share_manage_share)) }, leadingIcon = { Icon(Icons.Filled.Share, null) }, onClick = { manageMenu = false; plan?.let(onSharePlan) })
                                DropdownMenuItem(text = { Text(stringResource(Res.string.share_manage_delete)) }, leadingIcon = { Icon(Icons.Filled.Delete, null, tint = scheme.error) }, onClick = { manageMenu = false; pendingDelete = true })
                            }
                        }
                    }
                    if (savedPlans != null) {
                        IconButton(
                            onClick = {
                                if (!saveBusy) {
                                    saveBusy = true
                                    saved = savedPlans.toggleSaved(planId)
                                    saveBusy = false
                                }
                            },
                            enabled = !saveBusy,
                        ) {
                            if (saveBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(
                                    imageVector = if (saved) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                    contentDescription = stringResource(
                                        if (saved) Res.string.fv_unsave_a11y else Res.string.share_save_a11y,
                                    ),
                                    tint = if (saved) scheme.primary else scheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                },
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
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item(key = "detail-head") {
                    SharedPlanHeader(
                        plan = current,
                        coverBitmap = coverBitmap,
                        commentCount = if (commentsLoaded) comments.size else current.comments,
                        busy = voting,
                        canVote = voter.isNotEmpty() && !current.mine,
                        onVote = {
                            if (!voting) {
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
                        },
                        onOpenComments = { tab = TAB_COMMENTS },
                    )
                }
                item(key = "detail-tabs") {
                    SharedPlanTabs(
                        selected = tab,
                        apps = current.appCount,
                        comments = if (commentsLoaded) comments.size else current.comments,
                        likes = current.recommends,
                        onSelect = { tab = it },
                    )
                }
                when (tab) {
                    TAB_APPS -> items(current.apps, key = { "detail-app-${it.packageName}" }) { app ->
                        val known = findRecommendedApp(app, catalog)
                        val approved = findApprovedSuggestion(app)
                        SharedPlanAppRow(
                            app = app,
                            catalog = catalog,
                            onOpen = {
                                val link = app.url.trim().ifBlank { known?.url.orEmpty().trim() }
                                    .ifBlank { approved?.url.orEmpty().trim() }
                                    .ifBlank { app.packageName.trim() }
                                when {
                                    // 已收录的软件先走站内推荐详情页，在那里下载；没收录才去浏览器。
                                    known != null && known.id.isNotBlank() ->
                                        onOpenCatalogApp("app", known.id)
                                    approved != null && approved.id > 0L ->
                                        onOpenCatalogApp("suggestion", approved.id.toString())
                                    link.startsWith("https://") || link.startsWith("http://") ->
                                        platform.openUrl(link)
                                    platform.installedApp(app.packageName) != null ->
                                        platform.showMessage(txtInstalled)
                                    else ->
                                        // 国内没有可用的 Play 链接，退到酷安按包名搜：那是最可能找到这
                                        // 个包的公开来源，也省得客户端内置一份应用市场清单。
                                        platform.openUrl("https://www.coolapk.com/search?q=" + app.packageName)
                                }
                            },
                        )
                    }

                    TAB_COMMENTS -> {
                        if (comments.isEmpty()) {
                            item(key = "detail-comments-empty") {
                                val loadFailure = commentsError
                                Text(
                                    text = if (loadFailure != null) {
                                        stringResource(Res.string.share_comments_load_error, loadFailure)
                                    } else {
                                        stringResource(Res.string.share_comments_empty)
                                    },
                                    style = FlText.footnote,
                                    color = if (loadFailure != null) scheme.error else scheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 12.dp),
                                )
                            }
                        }
                        items(comments, key = { "detail-comment-${it.id}" }) { comment ->
                            SharedPlanCommentRow(comment)
                        }
                        item(key = "detail-comment-box") {
                            SharedPlanCommentBox(
                                value = draft,
                                onValueChange = { draft = it },
                                sending = sending,
                                onSubmit = {
                                    val body = draft.trim()
                                    if (body.isNotEmpty() && !sending) {
                                        sending = true
                                        scope.launch {
                                            val count = store.addComment(
                                                planId,
                                                body,
                                                current.model,
                                            )
                                            sending = false
                                            if (count == null) {
                                                platform.showMessage(
                                                    txtCommentFailed.replace("%1\$s", store.lastError ?: ""),
                                                )
                                            } else {
                                                draft = ""
                                                reloads++
                                            }
                                        }
                                    }
                                },
                            )
                        }
                    }

                    else -> item(key = "detail-likes") {
                        SharedPlanLikes(
                            plan = current,
                            voters = voters,
                            votersLoaded = votersLoaded,
                            votersError = votersError,
                            canVote = voter.isNotEmpty() && !current.mine,
                            busy = voting,
                            onVote = {
                                if (!voting) {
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
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 详情页主卡：较大的封面与右侧信息并排，摘要和互动计数各自成组。 */
@Composable
private fun SharedPlanHeader(
    plan: SharedPlan,
    coverBitmap: ImageBitmap?,
    /** 评论数：评论列表拉到之后以实际列表为准（见 [SharedPlanDetailScreen] 的 `commentsLoaded`）。 */
    commentCount: Int,
    busy: Boolean,
    canVote: Boolean,
    onVote: () -> Unit,
    onOpenComments: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val cardShape = RoundedCornerShape(22.dp)
    val coverShape = RoundedCornerShape(18.dp)
    val authorName = plan.author.ifBlank { stringResource(Res.string.share_sender_none) }
    // 标题后展示机型；缺少机型时回退 ROM。
    val suffix = plan.model.ifBlank { plan.rom }
    val createdText = if (plan.createdAt.isNotBlank()) {
        stringResource(Res.string.share_created_at, shortStamp(plan.createdAt))
    } else {
        ""
    }
    val updatedText = if (plan.updatedAt.isNotBlank()) {
        stringResource(Res.string.share_updated_at, shortStamp(plan.updatedAt))
    } else {
        ""
    }
    val stampText = listOf(createdText, updatedText).filter { it.isNotBlank() }.joinToString(" · ")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(scheme.surfaceContainerLow)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.65f), cardShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (coverBitmap != null) {
                Image(
                    bitmap = coverBitmap,
                    contentDescription = null,
                    modifier = Modifier.size(72.dp).clip(coverShape),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(coverShape)
                        .background(scheme.surfaceContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    SharePlanIconCollage(
                        apps = plan.apps.take(9),
                        fallback = stringResource(Res.string.share_icon_fallback),
                        cell = if (plan.apps.size <= 4) 42.dp else 28.dp,
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (suffix.isBlank()) plan.title else plan.title + " · " + suffix,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(Res.string.share_created_by, authorName),
                    style = FlText.footnote,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (stampText.isNotBlank()) {
                    Text(
                        text = stampText,
                        style = FlText.caption2,
                        color = scheme.outline,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = stringResource(Res.string.share_apps_n, plan.appCount),
                    style = FlText.footnote,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurfaceVariant,
                )
            }
        }

        if (plan.summary.isNotBlank()) {
            Text(
                text = plan.summary,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(scheme.surfaceContainer.copy(alpha = 0.7f))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // 一人一份清单只算一票，后端主键负责去重。
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(scheme.surfaceContainer)
                    .clickable(enabled = canVote && !busy, onClick = onVote)
                    .padding(horizontal = 11.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        imageVector = Icons.Filled.ThumbUp,
                        contentDescription = stringResource(Res.string.share_recommend),
                        modifier = Modifier.size(15.dp),
                        tint = if (plan.mine) scheme.primary else scheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = plan.recommends.toString(),
                    style = FlText.footnote,
                    fontWeight = FontWeight.Medium,
                    color = if (plan.mine) scheme.primary else scheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(scheme.surfaceContainer)
                    .clickable(onClick = onOpenComments)
                    .padding(horizontal = 11.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FlGlyphIcon(
                    glyph = FlGlyphs.reply,
                    size = 15.dp,
                    tint = scheme.onSurfaceVariant,
                )
                Text(
                    text = commentCount.toString(),
                    style = FlText.footnote,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 「应用 / 评论 / 点赞」三栏，选中项下面一条 2dp 的主色短线。 */
@Composable
private fun SharedPlanTabs(
    selected: Int,
    apps: Int,
    comments: Int,
    likes: Int,
    onSelect: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val labels = listOf(
        stringResource(Res.string.share_tab_apps, apps),
        stringResource(Res.string.share_tab_comments, comments),
        stringResource(Res.string.share_tab_likes, likes),
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            Column(
                modifier = Modifier.weight(1f).clickable { onSelect(index) }.padding(vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = label,
                    style = FlText.subheadline,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) scheme.onSurface else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(
                    modifier = Modifier
                        .width(20.dp)
                        .height(2.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (active) scheme.primary else Color.Transparent),
                )
            }
        }
    }
}

/** 清单里的一行：名称与版本、包名、来源，右边保留下载入口。 */
@Composable
private fun SharedPlanAppRow(app: SharedPlanApp, catalog: Recommendations?, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val sourceLabel = installerLabel(app.source)
    val catalogApp = findRecommendedApp(app, catalog)
    val approved = findApprovedSuggestion(app)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SharedPlanAppIcon(app = app, fallback = app.label, size = 38.dp, catalog = catalog)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (catalogApp == null && approved == null) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (app.pendingReview) Res.string.share_status_pending
                            else Res.string.share_status_unlisted,
                        ),
                        style = FlText.caption2,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                if (app.version.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = app.version,
                        style = FlText.caption2,
                        color = scheme.outline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                text = app.packageName,
                style = FlText.caption2,
                color = scheme.outline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (sourceLabel.isNotBlank()) {
                Text(
                    text = stringResource(Res.string.share_source, sourceLabel),
                    style = FlText.caption2,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (app.note.isNotBlank()) {
                Text(
                    text = app.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(
            onClick = onOpen,
            shape = RoundedCornerShape(percent = 50),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
            modifier = Modifier.height(32.dp),
        ) {
            Text(text = stringResource(Res.string.share_download), style = FlText.footnote)
        }
    }
}

/**
 * 安装器包名 → 人认得的来源名。
 *
 * 只列国内真会遇到的几家；认不出来的原样显示包名 —— 编一个假名字比显示 `com.xxx` 更误导。
 * 品牌名不翻译（「酷安」「F-Droid」就是它们的名字），所以这些字面量不进 string 资源。
 */
private fun installerLabel(source: String): String {
    val pkg = source.trim()
    if (pkg.isEmpty()) return ""
    return when (pkg) {
        "com.android.vending" -> "Google Play"
        "com.coolapk.market" -> "酷安"
        "org.fdroid.fdroid" -> "F-Droid"
        "com.tencent.android.qqdownloader" -> "应用宝"
        "com.huawei.appmarket" -> "华为应用市场"
        "com.xiaomi.market" -> "小米应用商店"
        "com.heytap.market", "com.oppo.market" -> "OPPO 软件商店"
        "com.bbk.appstore", "com.vivo.appstore" -> "vivo 应用商店"
        "com.sec.android.app.samsungapps" -> "三星应用商店"
        "com.meizu.mstore" -> "魅族应用商店"
        "com.android.packageinstaller", "com.google.android.packageinstaller" -> "本地安装"
        else -> pkg
    }
}

/** 一条评论：名字与时间一行，正文一行。 */@Composable
private fun SharedPlanCommentRow(comment: SharedPlanComment) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = comment.author.ifBlank { stringResource(Res.string.share_sender_none) },
                style = FlText.footnote,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (comment.createdAt.isNotBlank()) {
                Text(
                    text = shortStamp(comment.createdAt),
                    style = FlText.caption2,
                    color = scheme.outline,
                )
            }
        }
        Text(
            text = comment.body,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurface,
        )
    }
}

/** 评论输入框 + 发送键，贴在评论列表最后。 */
@Composable
private fun SharedPlanCommentBox(
    value: String,
    onValueChange: (String) -> Unit,
    sending: Boolean,
    onSubmit: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(shape)
                .background(FlSurfaceLevel.Page.raised.colorOf(scheme))
                .border(1.dp, scheme.outlineVariant.copy(alpha = 0.7f), shape)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) {
                Text(
                    text = stringResource(Res.string.share_comment_hint),
                    style = FlText.subheadline,
                    color = scheme.onSurfaceVariant,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = { onValueChange(it.take(200)) },
                modifier = Modifier.fillMaxWidth(),
                textStyle = FlText.subheadline.copy(color = scheme.onSurface),
                cursorBrush = SolidColor(scheme.primary),
            )
        }
        Button(
            onClick = onSubmit,
            enabled = value.isNotBlank() && !sending,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (sending) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            } else {
                Text(text = stringResource(Res.string.share_comment_send), style = FlText.footnote)
            }
        }
    }
}

/** 点赞栏：多少人推荐、自己推没推、没推就给一颗按钮。 */
@Composable
private fun SharedPlanLikes(
    plan: SharedPlan,
    voters: List<SharedPlanVoter>,
    votersLoaded: Boolean,
    votersError: String?,
    canVote: Boolean,
    busy: Boolean,
    onVote: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.ThumbUp,
            contentDescription = null,
            modifier = Modifier.size(30.dp),
            tint = if (plan.mine) scheme.primary else scheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(Res.string.share_liked_n, plan.recommends),
            style = FlText.subheadline,
            color = scheme.onSurface,
        )
        if (plan.mine) {
            Text(
                text = stringResource(Res.string.share_liked_mine),
                style = FlText.footnote,
                color = scheme.primary,
            )
        } else if (canVote) {
            Button(onClick = onVote, enabled = !busy) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                } else {
                    Text(text = stringResource(Res.string.share_recommend), style = FlText.footnote)
                }
            }
        }
        when {
            votersError != null -> Text(
                text = stringResource(Res.string.share_voters_load_error),
                style = FlText.footnote,
                color = scheme.error,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            votersLoaded && voters.isEmpty() -> Text(
                text = stringResource(Res.string.share_likes_empty),
                style = FlText.footnote,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            votersLoaded -> Column(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                voters.forEach { voter ->
                    val id = voter.userId.trim()
                    val label = voter.displayName.trim().ifBlank {
                        if (id.isBlank()) stringResource(Res.string.share_sender_none)
                        else "${stringResource(Res.string.share_sender_none)} · #$id"
                    }
                    Text(
                        text = label,
                        style = FlText.subheadline,
                        color = scheme.onSurface,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
        }
    }
}
