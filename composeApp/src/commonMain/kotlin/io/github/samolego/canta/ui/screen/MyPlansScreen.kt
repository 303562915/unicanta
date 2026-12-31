package io.github.samolego.canta.ui.screen

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.cache.ScreenCache
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable
import io.github.samolego.canta.data.community.CommunityPlan
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.data.community.PlansByOwnerResult
import io.github.samolego.canta.data.community.PlanUsageDetail
import io.github.samolego.canta.data.community.PlanUsageDetails
import io.github.samolego.canta.generated.resources.mp_hero_eyebrow
import io.github.samolego.canta.generated.resources.mp_hero_helped
import io.github.samolego.canta.generated.resources.mp_hero_plans
import io.github.samolego.canta.generated.resources.mp_people_helped
import io.github.samolego.canta.generated.resources.mp_usage_people_unit
import io.github.samolego.canta.generated.resources.mp_usage_sorted
import io.github.samolego.canta.generated.resources.mp_usage_view_details
import io.github.samolego.canta.generated.resources.mp_usage_empty
import io.github.samolego.canta.generated.resources.mp_usage_loading
import io.github.samolego.canta.generated.resources.mp_usage_recent
import io.github.samolego.canta.generated.resources.mp_usage_times
import io.github.samolego.canta.generated.resources.posts_load_more
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.dataAgeLabel
import io.github.samolego.canta.ui.component.dataAgeText
import io.github.samolego.canta.ui.fl.FlBarButton
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.util.DeviceProfile
import io.github.samolego.canta.util.currentTimeMillis
import io.github.samolego.canta.util.romLabelOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.delete
import io.github.samolego.canta.generated.resources.mp_backend_none
import io.github.samolego.canta.generated.resources.mp_delete_body
import io.github.samolego.canta.generated.resources.mp_delete_failed
import io.github.samolego.canta.generated.resources.mp_delete_title
import io.github.samolego.canta.generated.resources.mp_deleted
import io.github.samolego.canta.generated.resources.mp_empty_body
import io.github.samolego.canta.generated.resources.mp_empty_title
import io.github.samolego.canta.generated.resources.mp_identity_pending_body
import io.github.samolego.canta.generated.resources.mp_identity_pending_title
import io.github.samolego.canta.generated.resources.mp_refresh
import io.github.samolego.canta.generated.resources.mp_stat_comments
import io.github.samolego.canta.generated.resources.mp_stat_packages
import io.github.samolego.canta.generated.resources.mp_stat_votes
import io.github.samolego.canta.generated.resources.mp_summary
import io.github.samolego.canta.generated.resources.mp_test_badge
import io.github.samolego.canta.generated.resources.mp_title
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.generated.resources.mp_updated
import io.github.samolego.canta.generated.resources.up_offline

/**
 * 这一页的一屏快照：我上传过的方案。
 *
 * 为什么要有它：这一页从安全页的入口点进来，看完返回、再点一次，原本都要先看那一个「…」等一次
 * 网络往返。上一份留在进程里，进来先画出来，网络回来再替换，页面就是立刻的。
 *
 * 只放画一屏需要的只读数据（[CommunityPlan] 是不可变 data class）；不存 MutableState、协程、回调。
 */
@Serializable
internal data class MyPlansSnapshot(val plans: List<CommunityPlan>)

/**
 * 键带上身份：这台设备（这个身份）的方案不能和别人共用一格。身份为空时不读也不写——
 * 调用方的身份是异步拿到的，第一帧那个空串槽位会被所有人串用。
 *
 * `internal` 而不是 `private`：`MineScreen` 上「我的方案」那行的数量要复用同一份缓存，
 * 顺带把这一页预热了——点进去就不用再等一次网络往返。
 */
internal fun myPlansCacheKey(owner: String): String? =
    if (owner.isEmpty()) null else "screen:myplans:$owner"

/**
 * 删掉一个方案后，把这份方案名单相关的几处快照一起作废。
 *
 * 同一份「这个人的方案」名单被缓存在好几处：这一页（[myPlansCacheKey]）、自己主页的「作品」
 * （[profileCachePrefix]）、上传者主页（[uploaderCacheKey]），以及「我的」页那行数量。只更新其中
 * 一处，别的入口下次打开仍会先把已经删掉的那条画出来——自己主页尤其明显：别人看你的主页是
 * 现拉的所以正常，你自己看先画的是本机这份旧快照。
 */
internal fun invalidateOwnerPlanCaches(owner: String) {
    myPlansCacheKey(owner)?.let { ScreenCache.remove(it) }
    profileCachePrefix(owner)?.let { ScreenCache.removeWithPrefix(it) }
    uploaderCacheKey(owner)?.let { ScreenCache.remove(it) }
    invalidatePlanCount()
}

/**
 * 「我的方案」：这台设备上传过的方案，一行一个。
 *
 * 点一行进方案详情；右边的垃圾桶删掉它——删方案是把整件事都删掉（包列表、票、底下每一条评论），
 * 所以先问一句，问的对话框里把代价写清楚。
 *
 * 从前这一页还管两件事：「我写的评论」和「别人对我的互动」。两样都搬走了——评论和互动都在
 * 「消息 → 互动消息」里，一页看「我做过什么、别人对我做过什么」；这一页只剩「我上传过什么」，
 * 标题也就跟着改成了「我的方案」。
 *
 * 方案按身份取，不按手机取：换过一次系统也得还能删掉自己以前传的那份。老后端没有
 * 如果身份号尚未恢复，页面会明确提示连接状态，不会把 token 当成 owner 查询。
 */
@Composable
fun MyPlansScreen(
    repository: PlanRepository,
    /** This install's identity number: what [PlanRepository.plansByOwner] asks by. */
    owner: String = "",
    /** This install's secret, needed to delete a plan and to ask as this identity. */
    token: String = "",
    /**
     * This phone's profile — **保留在签名里，但这一页不再用它**。
     *
     * 「我上传过的方案」现在只查数据库（`plans_by_owner`）：那一条本来就精确、条数也少，
     * 不需要拿机型去全社区快照里再筛一遍（那样反而会把「换过 ROM 的自己」筛丢，
     * 见下面 `LaunchedEffect` 里那段注释）。留着参数是为了不动所有调用方。
     */
    @Suppress("UNUSED_PARAMETER")
    profile: DeviceProfile? = null,
    onOpenPlan: (Long) -> Unit = {},
    onRetryIdentity: () -> Unit = {},
    onNavigateBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val txtDeleted = stringResource(Res.string.mp_deleted)
    val txtDeleteFailed = stringResource(Res.string.mp_delete_failed)
    val txtOffline = stringResource(Res.string.up_offline)
    // 上一次画过的这份列表：有就直接铺上，`loading` 从 false 开始，不再先闪那一个「…」。
    val cacheKey = myPlansCacheKey(owner)
    val cached = remember(owner) { cacheKey?.let { key -> ScreenCache.get<MyPlansSnapshot>(key) } }
    // 旧版本写进缓存的快照里可能已经带了重复 id（边缘视图两支各出一行），首帧铺缓存前先按
    // id 去重，否则 `key = "plan-${plan.id}"` 在数据刷新回来之前就撞 key 闪退。
    var myPlans by remember(owner) { mutableStateOf(cached?.plans.orEmpty().distinctBy { it.id }) }
    var loading by remember(owner) { mutableStateOf(cached == null) }
    var reloads by remember(owner, token) { mutableIntStateOf(0) }
    var pendingDelete by remember(owner, token) { mutableStateOf<CommunityPlan?>(null) }
    var usageTarget by remember(owner, token) { mutableStateOf<CommunityPlan?>(null) }
    var usageDetails by remember(owner, token) { mutableStateOf<PlanUsageDetails?>(null) }
    var usageLoading by remember(owner, token) { mutableStateOf(false) }
    var usageLoadingMore by remember(owner, token) { mutableStateOf(false) }
    var usageByPlan by remember(owner, token) { mutableStateOf<Map<Long, Int>?>(null) }
    var notice by remember(owner, token) { mutableStateOf<String?>(null) }
    var loadError by remember(owner, token) { mutableStateOf<String?>(null) }
    // 下拉刷新：`PullToRefreshBox` 用它显示转圈指示器；加载结束（LaunchedEffect 末尾）复位。
    var isRefreshing by remember(owner, token) { mutableStateOf(false) }
    val pullState = rememberPullToRefreshState()
    /**
     * 这份列表是什么时候从后端拿到的（本机毫秒）。
     *
     * 为什么要它：这一页连着排查过两次「我上传了但这里看不见」（2026-11-27），而屏幕上
     * 分不清是**数据没到**还是**自己没刷新**。把「几分钟前拿到的」写在标题下面，
     * 一眼就知道该不该点一下右上角那个刷新。
     *
     * 0 = 还没成功拿过（第一帧就是缓存那也说得清：那是上次进这一页时的数据）。
     */
    var fetchedAt by remember(owner) { mutableLongStateOf(0L) }
    // 让「N 分钟前」自己走：只读本地时钟，不联网、不碰后端。
    var now by remember { mutableLongStateOf(currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(20_000L)
            now = currentTimeMillis()
        }
    }

    LaunchedEffect(owner, token, reloads) {
        if (owner.isBlank()) {
            loading = false
            loadError = null
            isRefreshing = false
            return@LaunchedEffect
        }
        if (myPlans.isEmpty() && fetchedAt == 0L) loading = true
        // 不点 loading：点刷新不该把已经画着的列表换成那个「…」，那是后台替换。
        // 「第一次进来什么都没有」由 `loading` 的初值（`cached == null`）管。
        loadError = null
        usageByPlan = null
        // **「我上传过的方案」只认数据库那一条路。**
        //
        // 以前这里是 `plansByOwner(owner).ifEmpty { plansFor(profile).filter { it.owner == owner } }`，
        // 那个兜底是错的、而且是 2026-11-27「点进我的方案是空的」的直接原因：
        // `plansFor` 现在**先读 GitHub 快照**并在命中时调 `markAnswered()` 把 `lastError` 清成 null，
        // 于是下面那句 `lastError == null` 判成「后端答了」，把快照里**按机型筛不出来**的空列表
        // 当成真答案写进 `myPlans` —— 把 `plansByOwner` 刚拿到的真实结果盖掉了。
        // （真我 Neo8 那次：库里 `plans_by_owner` 明明返回了 id=400，页面却是空的。）
        //
        // 这也是整份代码里唯一一处「我自己传的」列表：条数屈指可数，直接查库最准，
        // 不必也不能从全社区的快照里再筛一遍。快照那份本来就不该包含「谁传的」这种判断。
        try {
            when (val result = repository.plansByOwnerResult(owner)) {
                is PlansByOwnerResult.Success -> {
                    loadError = null
                    myPlans = result.plans
                    fetchedAt = currentTimeMillis()
                    cacheKey?.let { key -> ScreenCache.put(key, MyPlansSnapshot(result.plans)) }
                    val summary = repository.planUsageSummary()
                    if (summary != null) {
                        val counts = summary.associate { it.planId to it.people }
                        usageByPlan = result.plans.associate { it.id to (counts[it.id] ?: 0) }
                    }
                }
                is PlansByOwnerResult.Failed -> {
                    loadError = result.reason
                }
                PlansByOwnerResult.NetworkFailure -> {
                    loadError = txtOffline
                }
            }
        } finally {
            loading = false
            isRefreshing = false
        }
    }

    usageTarget?.let { plan ->
        PlanUsageDialog(
            plan = plan,
            helped = usageByPlan?.get(plan.id) ?: usageDetails?.total,
            details = usageDetails,
            loading = usageLoading,
            loadingMore = usageLoadingMore,
            offlineText = txtOffline,
            onDismiss = { usageTarget = null },
            onLoadMore = {
                val current = usageDetails
                if (!usageLoadingMore && current?.hasMore == true) {
                    val loadedItems = current.items
                    usageLoadingMore = true
                    scope.launch {
                        val next = repository.planUsageDetails(plan.id, loadedItems.size)
                        if (usageTarget?.id == plan.id && next != null) {
                            usageDetails = next.copy(items = loadedItems + next.items)
                            usageByPlan = usageByPlan.orEmpty() + (plan.id to next.total)
                        }
                        if (usageTarget?.id == plan.id) usageLoadingMore = false
                    }
                }
            },
        )
    }

    // Deleting a plan is deleting the whole thing: its packages, its votes and every comment under
    // it. A one-line confirmation cannot say that, so this one says what goes.
    pendingDelete?.let { plan ->
        CantaDialog(
            onDismissRequest = { pendingDelete = null },
            title = stringResource(Res.string.mp_delete_title),
            buttons = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(Res.string.cancel)) }
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        val ok = repository.delete(plan.id, owner, token)
                        notice = if (ok) {
                    txtDeleted.replace("%1\$s", plan.title)
                } else {
                    txtDeleteFailed
                }
                        if (ok) {
                            val remaining = myPlans.filterNot { it.id == plan.id }
                            myPlans = remaining
                            // 这一份名单在好几处都有缓存（这一页、自己主页的作品、上传者主页、
                            // 「我的」页的数量），只更新这一页的快照不够——别的入口下次打开仍会
                            // 先画出已经删掉的方案。整组作废，让它们重新问一次后端。
                            invalidateOwnerPlanCaches(owner)
                        }
                    }
                }) {
                    Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
        ) {
            Text(
                text = stringResource(Res.string.mp_delete_body, plan.title, plan.comments),
                fontSize = 12.sp,
            )
        }
    }

    Scaffold(
        topBar = {
            ScreenTopBar(
                onNavigateBack = onNavigateBack,
                title = stringResource(Res.string.mp_title),
                actions = {
                    FlBarButton(
                        glyph = FlGlyphs.refresh,
                        contentDescription = stringResource(Res.string.mp_refresh),
                        onClick = {
                            onRetryIdentity()
                            reloads++
                        },
                        iconSize = 20.dp,
                        filled = false,
                    )
                },
            )
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            MyPlansAmbientBackground()
            Column(modifier = Modifier.fillMaxSize()) {
            notice?.let { line ->
                Text(
                    text = line,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                )
            }
            if (myPlans.isNotEmpty()) loadError?.let { reason ->
                Text(
                    text = stringResource(Res.string.mp_backend_none, reason),
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                )
            }
            // 这一行回答两件事：一共几个方案、这份列表是什么时候拿到的。
            //
            // 「什么时候拿到的」不是装饰：这一页排查过两次「上传了但看不见」，而屏幕上分不清
            // 是数据没到、还是自己没刷新。写着「3 分钟前」，就知道该不该点右上角那个刷新。
            //
            // **空列表时更要显示**（2026-11-27 修）：原来这里套了 `myPlans.isNotEmpty()`，
            // 于是「一个方案都没传过」的人看到的是一片空白，连「这份数据有多新」都没有 ——
            // 而空列表恰恰是最需要证明「我真去问了，是库那边没有」的那种情况。
            // 只要这一趟真的问到过答案（fetchedAt > 0），就把 0 和时间都写出来。
            if (!loading && fetchedAt > 0L) {
                Text(
                    text = stringResource(Res.string.mp_summary, myPlans.size, ageLabel(now - fetchedAt)),
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                )
            }
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = {
                    isRefreshing = true
                    onRetryIdentity()
                    reloads++
                },
                state = pullState,
                modifier = Modifier.fillMaxSize(),
            ) {
                when {
                    loading -> Text("…", fontSize = 12.sp, modifier = Modifier.padding(14.dp))

                    owner.isBlank() -> Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                    ) {
                        Text(
                            stringResource(Res.string.mp_identity_pending_title),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(Res.string.mp_identity_pending_body),
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }

                    myPlans.isEmpty() && loadError != null -> Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                    ) {
                        Text(
                            text = stringResource(Res.string.mp_backend_none, loadError!!),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error,
                        )
                        TextButton(
                            onClick = {
                                onRetryIdentity()
                                reloads++
                            },
                            modifier = Modifier.padding(top = 4.dp),
                        ) {
                            Text(stringResource(Res.string.mp_refresh))
                        }
                    }

                    myPlans.isEmpty() -> Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                    ) {
                        Text(
                    stringResource(Res.string.mp_empty_title),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                        Text(
                            text = stringResource(Res.string.mp_empty_body),
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }

                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item(key = "plans-hero") {
                            PlansHero(
                                planCount = myPlans.size,
                                helpedCount = usageByPlan?.values?.sum() ?: 0,
                                hasUsage = usageByPlan != null,
                                updatedLabel = ageLabel(now - fetchedAt),
                            )
                        }
                        items(myPlans, key = { plan -> "plan-${plan.id}" }) { plan ->
                            MyPlanRow(
                                plan = plan,
                                onOpen = {
                                    // 列表里已经拿到这条方案：先交给详情页垫首帧，网络回来再刷新。
                                    PlanDetailPrefill.put(plan)
                                    onOpenPlan(plan.id)
                                },
                                onDelete = { pendingDelete = plan },
                                peopleHelped = usageByPlan?.get(plan.id),
                                onUsage = {
                                    usageTarget = plan
                                    usageDetails = null
                                    usageLoading = true
                                    usageLoadingMore = false
                                    scope.launch {
                                        val fetched = repository.planUsageDetails(plan.id)
                                        if (usageTarget?.id == plan.id) {
                                            usageDetails = fetched
                                            usageLoading = false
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
    }
}

/**
 * One plan this install uploaded: tapping opens it, the bin deletes it.
 *
 * 排版照安全页的方案卡（`SafetyRulesScreen` 里那个 `PlanCard`）走：同一套圆角、同一组信息顺序，
 * 只是少了票数按钮、多了右上角那个 `#id`。原来这一行只有「标题 + 一行小字」，跟社区里那些
 * 方案卡摆在一起看像半成品；现在两处读起来是同一个东西，只是权限不同。
 *
 * The row says what deleting costs — how many packages it publishes, how many people endorsed it,
 * whether it ever passed a reboot — so the confirmation is not the first time that is visible.
 */
@Composable
private fun MyPlanRow(
    plan: CommunityPlan,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    peopleHelped: Int?,
    onUsage: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var shown by remember(plan.id) { mutableStateOf(false) }
    LaunchedEffect(plan.id) { shown = true }
    val appear by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 320f),
        label = "plan-card-appear",
    )
    val shape = RoundedCornerShape(24.dp)
    SwipeToDeleteRow(onDelete = onDelete, onClick = onOpen) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    alpha = appear
                    scaleX = 0.97f + 0.03f * appear
                    scaleY = 0.97f + 0.03f * appear
                    translationY = (1f - appear) * 14f
                }
                .clip(shape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            colors.surfaceContainerHigh.copy(alpha = 0.96f),
                            colors.surfaceContainer.copy(alpha = 0.94f),
                            colors.primary.copy(alpha = 0.035f),
                        ),
                        start = Offset.Zero,
                        end = Offset(900f, 420f),
                    )
                )
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            Color.White.copy(alpha = 0.14f),
                            colors.primary.copy(alpha = 0.10f),
                            Color.Transparent,
                        )
                    ),
                    shape = shape,
                )
                .animateContentSize(spring(dampingRatio = 0.86f, stiffness = 320f)),
        ) {
            Column(modifier = Modifier.padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        colors.primary.copy(alpha = 0.18f),
                                        colors.primary.copy(alpha = 0.06f),
                                    )
                                )
                            )
                            .border(1.dp, colors.primary.copy(alpha = 0.16f), RoundedCornerShape(13.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.Inventory2,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = plan.title,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (plan.note.isNotEmpty()) {
                            Text(
                                text = plan.note,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                color = colors.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    PlanIdBadge(plan.id)
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    colors.primary.copy(alpha = 0.09f),
                                    colors.surfaceContainerHigh.copy(alpha = 0.72f),
                                )
                            )
                        )
                        .border(1.dp, colors.primary.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                        .clickable(onClick = onUsage)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(50))
                            .background(colors.primary.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.Groups,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Spacer(Modifier.width(9.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            if (peopleHelped != null) {
                                RollingNumber(
                                    value = peopleHelped,
                                    fontSize = 18.sp,
                                    color = colors.primary,
                                    fontWeight = FontWeight.Bold,
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = stringResource(Res.string.mp_usage_people_unit),
                                    fontSize = 10.sp,
                                    color = colors.primary,
                                    modifier = Modifier.padding(bottom = 2.dp),
                                )
                            } else {
                                Text(
                                    text = "—",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.primary,
                                )
                            }
                        }
                        Text(
                            text = stringResource(Res.string.mp_usage_view_details),
                            fontSize = 10.sp,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    Icon(
                        Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Row(
                    modifier = Modifier.padding(top = 12.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlanStat(
                        Icons.Outlined.Inventory2,
                        plan.packages.size,
                        stringResource(Res.string.mp_stat_packages),
                    )
                    StatDot()
                    PlanStat(
                        Icons.Outlined.ThumbUp,
                        plan.votes,
                        stringResource(Res.string.mp_stat_votes),
                    )
                    StatDot()
                    PlanStat(
                        Icons.Outlined.ChatBubbleOutline,
                        plan.comments,
                        stringResource(Res.string.mp_stat_comments),
                    )
                    StatDot()
                    val romLabel = romLabelOf(plan.rom, plan.romVersion, plan.romBuild)
                    if (romLabel.isNotBlank()) {
                        Text(
                            text = romLabel,
                            fontSize = 9.sp,
                            lineHeight = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .widthIn(max = 96.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(colors.primary.copy(alpha = 0.14f))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        text = plan.rebootedAt.take(10),
                        fontSize = 9.sp,
                        lineHeight = 12.sp,
                        color = colors.outline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.weight(1f))
                    if (plan.isTest) {
                        Text(
                            text = stringResource(Res.string.mp_test_badge),
                            fontSize = 9.sp,
                            color = colors.outline,
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(colors.surfaceVariant)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }
    }
}

/** 右上角那个 `#400`：方案编号的一小块玻璃底，不抢标题。 */
@Composable
private fun PlanIdBadge(id: Long) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(colors.surfaceVariant.copy(alpha = 0.72f))
            .border(1.dp, colors.outline.copy(alpha = 0.18f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = "#$id",
            fontSize = 9.sp,
            color = colors.outline,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** 右滑露出的删除按钮宽度：够放下垃圾桶图标和「删除」两个字。 */
private val DeleteRevealWidth = 84.dp
/** 松手收尾的甩动阈值：超过这个速度，按甩动方向决定露/收，不看位置。 */
private const val DeleteFlingThreshold = 260f
/** 露/收的弹簧：临界阻尼、无回弹，拖到哪停到哪的手感更利落。 */
private val DeleteSpring = spring<Float>(dampingRatio = 1f, stiffness = 600f)

/**
 * 右滑删除：整张卡片可以横向拖动，往左拖露出右缘的删除按钮；点删除按钮才真正走 [onDelete]
 * （由外层弹确认框），点卡片本身是 [onClick]。已经露出的卡片再点一下先收回。
 *
 * 手势照 PostsDrawer 那套：`Animatable` 存位移，拖动期间 `snapTo` 跟手，松手 `settle`
 * 按甩动速度或位置就近。点击和拖动共存（拖过 touch slop 归拖动，快速点按归点击），
 * 所以「点卡片打开方案」和「横着拖出删除」不打架。
 */
@Composable
private fun SwipeToDeleteRow(
    onDelete: () -> Unit,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val revealPx = with(density) { DeleteRevealWidth.toPx() }
    val offsetX = remember { Animatable(0f) }

    fun settle(velocity: Float) {
        val target = if (abs(velocity) >= DeleteFlingThreshold) {
            if (velocity < 0f) -revealPx else 0f
        } else {
            if (offsetX.value < -revealPx / 2f) -revealPx else 0f
        }
        scope.launch {
            offsetX.animateTo(target, DeleteSpring, initialVelocity = velocity)
            if (offsetX.value != target) offsetX.snapTo(target)
        }
    }

    val dragState = rememberDraggableState { delta ->
        scope.launch {
            if (offsetX.isRunning) offsetX.stop()
            offsetX.snapTo((offsetX.value + delta).coerceIn(-revealPx, 0f))
        }
    }

    Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))) {
        // 背景整块红：卡片往左移，右缘露出的就是它；删除按钮本身只占右缘那一条。
        Box(modifier = Modifier.matchParentSize().background(colors.error)) {
            Row(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(DeleteRevealWidth)
                    .clickable(onClick = onDelete),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                Spacer(Modifier.width(4.dp))
                Text(
            stringResource(Res.string.delete),
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
            }
        }
        // 前景：卡片跟着手指平移；点击时已露出就先收回，否则交给外层打开方案。
        // `offset` 放在 `clickable`/`draggable` 之前，手势区域跟着卡片一起平移。
        Box(
            modifier = Modifier
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .clickable {
                    if (offsetX.value < 0f) {
                        scope.launch {
                            offsetX.animateTo(0f, DeleteSpring)
                            offsetX.snapTo(0f)
                        }
                    } else {
                        onClick()
                    }
                }
                .draggable(
                    state = dragState,
                    orientation = Orientation.Horizontal,
                    onDragStopped = { velocity -> settle(velocity) },
                ),
        ) {
            content()
        }
    }
}

/** 底部那行的一个统计格：图标 + 「N 单位」，图标让数字一眼对上号。 */
@Composable
private fun RowScope.PlanStat(icon: ImageVector, count: Int, label: String) {
    val colors = MaterialTheme.colorScheme
    Icon(icon, contentDescription = null, modifier = Modifier.size(12.dp), tint = colors.outline)
    Spacer(Modifier.width(3.dp))
    Text(
        text = "$count $label",
        fontSize = 9.sp,
        lineHeight = 12.sp,
        color = colors.outline,
        maxLines = 1,
    )
}

/** 统计格之间那个「·」：小、灰，跟原来的分隔符一个字号。 */
@Composable
private fun RowScope.StatDot() {
    Text(
        text = "·",
        fontSize = 9.sp,
        lineHeight = 12.sp,
        color = MaterialTheme.colorScheme.outline,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

/**
 * 「共 N 个方案 · 几秒/几分钟前更新」那一行的时间部分。
 *
 * 规则本身在 [dataAgeLabel]（选择器那边也用同一套），这里只补一个「更新」后缀：
 * 这一行说的不是「列表建于何时」，而是「我上一次真的问到后端是哪会儿」。
 */
@Composable
private fun ageLabel(elapsedMillis: Long): String =
    dataAgeText(elapsedMillis) + stringResource(Res.string.mp_updated)

@Composable
private fun MyPlansAmbientBackground() {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                val radius = size.minDimension * 0.72f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(colors.primary.copy(alpha = 0.07f), Color.Transparent),
                        center = Offset(size.width * 0.88f, size.height * 0.05f),
                        radius = radius,
                    ),
                    radius = radius,
                    center = Offset(size.width * 0.88f, size.height * 0.05f),
                )
                val secondRadius = size.minDimension * 0.62f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(colors.secondary.copy(alpha = 0.05f), Color.Transparent),
                        center = Offset(size.width * 0.08f, size.height * 0.55f),
                        radius = secondRadius,
                    ),
                    radius = secondRadius,
                    center = Offset(size.width * 0.08f, size.height * 0.55f),
                )
            }
    )
}

@Composable
private fun PlansHero(
    planCount: Int,
    helpedCount: Int,
    hasUsage: Boolean,
    updatedLabel: String,
) {
    val colors = MaterialTheme.colorScheme
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val appear by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 260f),
        label = "plans-hero",
    )
    val shape = RoundedCornerShape(28.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = appear
                translationY = (1f - appear) * 18f
            }
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        colors.surfaceContainerHigh.copy(alpha = 0.96f),
                        colors.surfaceContainer.copy(alpha = 0.93f),
                        colors.primary.copy(alpha = 0.05f),
                    ),
                    start = Offset.Zero,
                    end = Offset(1000f, 460f),
                )
            )
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.16f),
                        colors.primary.copy(alpha = 0.14f),
                        Color.Transparent,
                    )
                ),
                shape,
            )
            .padding(18.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = stringResource(Res.string.mp_hero_eyebrow),
                    fontSize = 10.sp,
                    letterSpacing = 1.2.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary,
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                if (hasUsage) {
                    RollingNumber(
                        value = helpedCount,
                        fontSize = 42.sp,
                        color = colors.onSurface,
                        fontWeight = FontWeight.Black,
                    )
                } else {
                    Text(
                        text = "—",
                        fontSize = 42.sp,
                        fontWeight = FontWeight.Black,
                        color = colors.onSurface,
                    )
                }
                Spacer(Modifier.width(7.dp))
                Text(
                    text = stringResource(Res.string.mp_hero_helped),
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 7.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassMetricPill(
                    icon = Icons.Outlined.Inventory2,
                    text = stringResource(Res.string.mp_hero_plans, planCount),
                )
                GlassMetricPill(icon = null, text = updatedLabel)
            }
        }
    }
}

@Composable
private fun GlassMetricPill(icon: ImageVector?, text: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(colors.surface.copy(alpha = 0.45f))
            .border(1.dp, colors.onSurface.copy(alpha = 0.10f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(12.dp),
            )
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text = text,
            fontSize = 10.sp,
            color = colors.onSurfaceVariant,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun RollingNumber(
    value: Int,
    fontSize: TextUnit,
    color: Color,
    fontWeight: FontWeight = FontWeight.Black,
) {
    val animated by animateFloatAsState(
        targetValue = value.toFloat(),
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 180f),
        label = "rolling-number",
    )
    Text(
        text = animated.roundToInt().toString(),
        fontSize = fontSize,
        lineHeight = fontSize,
        fontWeight = fontWeight,
        color = color,
    )
}

@Composable
private fun PlanUsageDialog(
    plan: CommunityPlan,
    helped: Int?,
    details: PlanUsageDetails?,
    loading: Boolean,
    loadingMore: Boolean,
    offlineText: String,
    onDismiss: () -> Unit,
    onLoadMore: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    CantaDialog(
        onDismissRequest = onDismiss,
        title = null,
        widthFraction = 0.94f,
        scrollable = false,
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(480.dp),
        ) {
            val heroShape = RoundedCornerShape(24.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(heroShape)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                colors.surfaceContainerHigh.copy(alpha = 0.96f),
                                colors.surfaceContainer.copy(alpha = 0.92f),
                                colors.primary.copy(alpha = 0.06f),
                            ),
                            start = Offset.Zero,
                            end = Offset(900f, 360f),
                        )
                    )
                    .border(
                        1.dp,
                        Brush.linearGradient(
                            listOf(
                                Color.White.copy(alpha = 0.18f),
                                colors.primary.copy(alpha = 0.14f),
                            )
                        ),
                        heroShape,
                    )
                    .padding(16.dp),
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.primary.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = plan.title,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        if (helped != null) {
                            RollingNumber(
                                value = helped,
                                fontSize = 38.sp,
                                color = colors.primary,
                                fontWeight = FontWeight.Black,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(Res.string.mp_usage_people_unit),
                                fontSize = 12.sp,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 6.dp),
                            )
                        } else {
                            Text(
                                text = "—",
                                fontSize = 38.sp,
                                fontWeight = FontWeight.Black,
                                color = colors.primary,
                            )
                        }
                    }
                    Text(
                        text = if (helped != null) {
                            stringResource(Res.string.mp_people_helped, helped)
                        } else {
                            stringResource(Res.string.mp_usage_loading)
                        },
                        fontSize = 11.sp,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(Res.string.mp_usage_sorted),
                    fontSize = 10.sp,
                    color = colors.outline,
                    modifier = Modifier.weight(1f),
                )
                if (details != null) {
                    Text(
                        text = "${details.items.size}/${details.total}",
                        fontSize = 10.sp,
                        color = colors.outline,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            when {
                loading -> Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(Res.string.mp_usage_loading),
                        fontSize = 12.sp,
                        color = colors.outline,
                    )
                }

                details == null -> Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(Res.string.mp_backend_none, offlineText),
                        fontSize = 11.sp,
                        color = colors.outline,
                    )
                }

                details.items.isEmpty() -> Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(Res.string.mp_usage_empty),
                        fontSize = 12.sp,
                        color = colors.outline,
                    )
                }

                else -> LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(
                        items = details.items,
                        key = { index, item -> "$index-${item.name}-${item.lastUsedAt}" },
                    ) { index, adopter ->
                        UsageAdopterRow(item = adopter, index = index)
                    }
                    if (details.hasMore) {
                        item(key = "usage-load-more") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.primary.copy(alpha = 0.12f))
                                    .border(1.dp, colors.primary.copy(alpha = 0.20f), RoundedCornerShape(14.dp))
                                    .clickable(enabled = !loadingMore, onClick = onLoadMore)
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (loadingMore) {
                                        stringResource(Res.string.mp_usage_loading)
                                    } else {
                                        stringResource(Res.string.posts_load_more)
                                    },
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.primary,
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
private fun UsageAdopterRow(item: PlanUsageDetail, index: Int) {
    val colors = MaterialTheme.colorScheme
    var shown by remember(item) { mutableStateOf(false) }
    LaunchedEffect(item) {
        delay((index.coerceAtMost(8) * 45).toLong())
        shown = true
    }
    val progress by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f),
        label = "adopter-row",
    )
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = progress
                translationY = (1f - progress) * 14f
            }
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        colors.surfaceContainerHigh.copy(alpha = 0.96f),
                        colors.surfaceContainer.copy(alpha = 0.92f),
                    )
                )
            )
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.12f),
                        colors.primary.copy(alpha = 0.08f),
                    )
                ),
                shape,
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(50))
                .background(
                    Brush.linearGradient(
                        listOf(
                            colors.primary.copy(alpha = 0.22f),
                            colors.primary.copy(alpha = 0.06f),
                        )
                    )
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = item.name.take(1).ifBlank { "?" },
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = colors.primary,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.name,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.device.isNotBlank()) {
                Text(
                    text = item.device,
                    fontSize = 10.sp,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = stringResource(
                    Res.string.mp_usage_recent,
                    item.lastUsedAt.replace('T', ' ').take(19),
                ),
                fontSize = 9.sp,
                color = colors.outline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(colors.primary.copy(alpha = 0.14f))
                .padding(horizontal = 8.dp, vertical = 3.dp),
        ) {
            Text(
                text = stringResource(Res.string.mp_usage_times, item.useCount),
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.primary,
                maxLines = 1,
            )
        }
    }
}
