package io.github.samolego.canta.ui.screen

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.community.AIRPORT_UNLOCK_REQUIRED
import io.github.samolego.canta.data.community.CdkStore
import io.github.samolego.canta.data.community.PendingCommentReports
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.data.community.PlansByOwnerResult
import io.github.samolego.canta.data.community.airportUnlocked
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.mine_airport_pending
import io.github.samolego.canta.generated.resources.mine_comment_jury
import io.github.samolego.canta.generated.resources.mine_hyperos_catalog
import io.github.samolego.canta.generated.resources.ah_title
import io.github.samolego.canta.generated.resources.battery_title
import io.github.samolego.canta.generated.resources.mine_about
import io.github.samolego.canta.generated.resources.mine_favorites
import io.github.samolego.canta.generated.resources.mine_plan_count
import io.github.samolego.canta.generated.resources.tab_frozen
import io.github.samolego.canta.generated.resources.mine_plans
import io.github.samolego.canta.generated.resources.mine_settings
import io.github.samolego.canta.generated.resources.account_center_title
import io.github.samolego.canta.generated.resources.telemetry_guide_title
import io.github.samolego.canta.generated.resources.mine_setup_no_avatar
import io.github.samolego.canta.generated.resources.mine_setup_no_name
import io.github.samolego.canta.generated.resources.mine_setup_none
import io.github.samolego.canta.generated.resources.mine_store
import io.github.samolego.canta.generated.resources.mine_titles
import io.github.samolego.canta.generated.resources.page_mine
import io.github.samolego.canta.generated.resources.profile_default_name
import io.github.samolego.canta.generated.resources.recommend_title
import io.github.samolego.canta.ui.component.AppCardPair
import io.github.samolego.canta.ui.component.AppCardRowGap
import io.github.samolego.canta.ui.component.AppCardRowInset
import io.github.samolego.canta.ui.component.AppLinkGroup
import io.github.samolego.canta.ui.component.AppLinkGroupRow
import io.github.samolego.canta.ui.component.AppLinkTile
import io.github.samolego.canta.ui.component.ScrollToTopEffect
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.SettingsGroup
import io.github.samolego.canta.ui.component.UserAvatar
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.viewmodel.SettingsViewModel
import io.github.samolego.canta.util.IdentitySetup
import io.github.samolego.canta.util.currentTimeMillis
import org.jetbrains.compose.resources.stringResource

/** 底栏画在这一页之上，最后一张卡片下面留出它的位置。 */
private val FloatingBarRoom = 96.dp

/**
 * 「我的方案」那行右侧那个数字，最多多少毫秒重新问一次库。
 *
 * 每次进「我的」页都查一遍 `plans_by_owner` 是没必要的：用户上传方案的频率以天计。
 * 一分钟的缓存既让「刚传完回来看」能立刻对，又不至于切一次 tab 打一次库。
 */
private const val MY_PLAN_COUNT_TTL_MS = 60_000L

/**
 * 上一次数出来的方案数（进程级）。
 *
 * 为什么放在文件级而不是 `remember`：`remember` 只活在这一页的这一次组合里，切走再回来就没了，
 * 那就等于「每进一次都查一次」。这三个变量一起构成一个一行的缓存，
 * 键是身份（换身份要重新数），过期时间见 [MY_PLAN_COUNT_TTL_MS]。
 */
private var planCountOwner: String = ""
private var planCountValue: Int? = null
private var planCountAt: Long = 0L

/**
 * 删掉一个方案后把「我的方案」那行右侧的数量缓存作废。
 *
 * 上面三个文件级变量带 60 秒 TTL（见 [MY_PLAN_COUNT_TTL_MS]），删完方案后它们仍会记着旧数目；
 * 清掉之后，下一次进「我的」页会重新问一次库（配合 [invalidateOwnerPlanCaches] 使用）。
 */
internal fun invalidatePlanCount() {
    planCountOwner = ""
    planCountValue = null
    planCountAt = 0L
}

/**
 * "我的"页：这个安装自己的身份，以及只有本安装才知道的东西（我写过的评论）。
 *
 * 原来这一页叫"设置"，把开关和身份挤在一起；现在开关搬到 [SettingsScreen]，
 * 这一页只回答"我是谁、我写过什么、去哪里改设置"。
 *
 * 底栏那个齿轮仍进这一页 —— 用户说"把设置改为我的"，指的就是这个入口。
 */
@Composable
fun MineScreen(
    settingsViewModel: SettingsViewModel,
    onOpenSettings: () -> Unit,
    onOpenMyComments: () -> Unit,
    /** 打开关于页：版本、更新与联系作者都在那边。 */
    onOpenAbout: () -> Unit = {},
    /**
     * 打开**改资料**那一页（`ProfileScreen`：改名、换头像、看身份号）。
     *
     * 只有身份卡上的**头像**和右边那支**笔**才走这里：那张卡还兼着"看我的主页"的入口，
     * 整卡点击改成去主页之后，改资料这件事必须留一个明确的手指落点（见 [onOpenMyHome]）。
     */
    onOpenProfile: () -> Unit = {},
    onOpenAccount: () -> Unit = {},
    /**
     * 打开**我自己的个人主页**（`UserProfileScreen`，也就是别人点我名字看到的那一页）。
     *
     * 身份卡正文（名字那一大片）点这里：那一页才是"我对外长什么样"——作品、收藏、关注、
     * 别人的留言都在那儿；改名字换头像不是看主页时要做的事，所以拆成两个落点。
     */
    onOpenMyHome: () -> Unit = {},
    /**
     * 打开评论判官：被举报评论的评审队列与处理记录。
     */
    onOpenCommentJury: () -> Unit = {},
    /**
     * 打开商城：积分、积分商城、兑换中心（CDK 码池）。
     *
     * 商城原来占底栏的一格，2026-11-27 撤掉了；入口放在**这一页**而不是设置页——它是"我有什么"
     * 的一件（积分、我的码、我挂的东西），不是"怎么改应用"的设置项。
     */
    onOpenStore: () -> Unit = {},
    /**
     * 打开「应用推荐」整页（[RecommendationsScreen]）。
     *
     * 这一页原来占底栏的一格，2026-12-06 从底栏撤掉；入口是**头像卡下面并排的两格**之一，
     * 一眼看得见，不用在下面的列表里找。点进去是二级页，顶栏带返回箭头。
     */
    onOpenRecommendations: () -> Unit = {},
    /**
     * 打开「机场」整页（推荐 / 投票 / 众筹，见 [AirportHubScreen]）。
     *
     * 与 [onOpenRecommendations] 同一个来历：同样不占底栏了，入口在这一页。未解锁时只画
     * 「待添加」，不画任何提示；点击也不会进机场页。
     */
    onOpenAirports: () -> Unit = {},
    /** 商城数据层：只用来读签到累计分，决定机场入口是否解锁。 */
    cdk: CdkStore? = null,
    /** 打开澎湃 OS 版本公告与机型目录。 */
    onOpenHyperOSCatalog: () -> Unit = {},
    /** 自己设的头像直链；空串就是没设过（卡片画首字母圆，见 `UserAvatar`）。 */
    avatarUrl: String = "",
    /** 打开收藏页：方案与帖子两栏，都只在本机（见 `FavoritesScreen`）。 */
    onOpenFavorites: () -> Unit = {},

    /** 冻结池：池子里与设备上冻着的应用都在这一页，和 Hail 首页一样点一下冻结/解冻。 */
    onOpenFrozen: () -> Unit = {},
    /** 打开遥测组件管理：查看并卸载预置的厂商遥测组件。 */
    onOpenTelemetryGuide: () -> Unit = {},
    /** 打开电池健康：选小米 bugreport 测电池容量与健康度，看历史记录。 */
    onOpenBatteryHealth: () -> Unit = {},
    /** 打开称号页：全部称号、获得条件，以及自己的进度（见 `TitlesScreen`）。 */
    onOpenTitles: () -> Unit = {},
    /** 还没打开过的回复数；大于 0 时「我的方案」那行点一个红点，提醒去消息页看。 */
    unreadReplies: Int = 0,
    /** 收藏的内容有更新：收藏那行点一个红点，引导去收藏页看。 */
    favoritesUpdated: Boolean = false,
    /** 有新版本：关于入口带同样的红点，和底栏那个一致。 */
    updateAvailable: Boolean = false,
    /** 问方案数用；null 就不显示那一格（不在 Android 上跑单测的预览里是这种）。 */
    communityRepository: PlanRepository? = null,
    /** 这个身份号：`plans_by_owner` 按它问，缓存也按它分区。 */
    owner: String = "",
) {
    val userName by settingsViewModel.userName.collectAsStateWithLifecycle()
    val identityUserId by settingsViewModel.identityUserId.collectAsStateWithLifecycle()
    // 名字和头像都设过没有：没设过就发不了言，这张卡要把缺口说清（见 `IdentitySetup`）。
    val setup by settingsViewModel.identitySetup.collectAsStateWithLifecycle()
    // 双击底栏「我的」那一格：这一页用的是普通竖向滚动，也跟着回顶部。
    val mineScroll = rememberScrollState()
    ScrollToTopEffect(mineScroll)
    // 关于页「作者的群」是否点过：没点过时，关于入口也跟着点一个。
    val qqGroupSeen by settingsViewModel.qqGroupSeen.collectAsStateWithLifecycle()
    val seenJuryReportId by settingsViewModel.commentJurySeenReportId.collectAsStateWithLifecycle()

    // 「我的方案」那行右边的数量。
    //
    // 先读「我的方案」那一页的缓存（同一份 `MyPlansSnapshot`）：多数时候用户是从这一页点进去的，
    // 缓存本来就有，这一格就能立刻显示，也顺带把那一页预热了。缓存没有、或超过
    // [MY_PLAN_COUNT_TTL_MS] 才真去问一次库。
    //
    // 数量拿不到（没网、后端没返回）时显示空串，**不显示 0** —— 0 是「你一个都没传过」这个
    // 确定结论，而拿不到只是一个不知道。
    var planCount by remember(owner) {
        mutableStateOf(
            if (planCountOwner == owner && currentTimeMillis() - planCountAt < MY_PLAN_COUNT_TTL_MS) {
                planCountValue?.takeIf { it > 0 }
            } else {
                myPlansCacheKey(owner)?.let { key ->
                    ScreenCache.get<MyPlansSnapshot>(key)?.plans?.size?.takeIf { it > 0 }
                }
            },
        )
    }
    LaunchedEffect(communityRepository, owner) {
        val repo = communityRepository ?: return@LaunchedEffect
        val key = myPlansCacheKey(owner) ?: return@LaunchedEffect
        // 刚查过同一身份、还没过期：不重复打库。
        if (planCountOwner == owner && currentTimeMillis() - planCountAt < MY_PLAN_COUNT_TTL_MS) {
            planCountValue?.takeIf { it > 0 }?.let {
                planCount = it
                return@LaunchedEffect
            }
        }
        when (val result = repo.plansByOwnerResult(owner)) {
            is PlansByOwnerResult.Success -> {
                planCount = result.plans.size
                planCountOwner = owner
                planCountValue = result.plans.size
                planCountAt = currentTimeMillis()
                // 顺手写回缓存：点进「我的方案」时先画的就是这一份，不用再等一次网络。
                ScreenCache.put(key, MyPlansSnapshot(result.plans))
            }
            PlansByOwnerResult.NetworkFailure,
            is PlansByOwnerResult.Failed -> {
                planCount = planCount?.takeIf { it > 0 }
            }
        }
    }

    // 机场入口默认隐藏（显示「待添加」）：门槛为 0 时直接放行；以后把门槛调高再读签到累计分。
    var airportEntryUnlocked by remember(owner) { mutableStateOf(!AIRPORT_UNLOCK_REQUIRED) }
    var pendingJuryReports by remember(owner) { mutableStateOf<PendingCommentReports?>(null) }
    var locallySeenJuryReportId by remember(owner) { mutableStateOf(0L) }
    val effectiveSeenJuryReportId = maxOf(seenJuryReportId, locallySeenJuryReportId)
    LaunchedEffect(communityRepository, owner) {
        val repo = communityRepository ?: return@LaunchedEffect
        while (true) {
            repo.pendingCommentReports()?.let { pendingJuryReports = it }
            delay(5 * 60_000L)
        }
    }
    LaunchedEffect(cdk, owner) {
        if (!AIRPORT_UNLOCK_REQUIRED) {
            airportEntryUnlocked = true
            return@LaunchedEffect
        }
        val store = cdk ?: return@LaunchedEffect
        if (owner.isEmpty()) return@LaunchedEffect
        airportEntryUnlocked = store.account()?.airportUnlocked() == true
    }

    Scaffold(
        topBar = { ScreenTopBar(title = stringResource(Res.string.page_mine)) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(mineScroll)
                // 6dp 与设置页、关于页同一个顶部留白；身份卡自己那 4dp 由 AppCardRowInset 给。
                .padding(top = 2.dp, bottom = FloatingBarRoom),
            // 一页里所有卡片之间的行距都交给这一个数字，卡片自己不再插 Spacer：
            // 原来上半截有 10dp 的 Spacer、下半截（设置 / 关于）一张也没有，
            // 于是同一页里上面松、下面挤。见 AppCards.kt 的 AppCardRowGap。
            verticalArrangement = Arrangement.spacedBy(AppCardRowGap),
        ) {
            // 身份在最上面：头像、名字，卡片正文点一下看**自己的个人主页**，
            // 头像与右边那支笔点一下才进**改资料**那一页（改名、换头像）。
            //
            // 外面这层 [AppCardRowInset] 是补 [SettingsGroup] 没有的那点呼吸：其它卡片自带
            // 4dp 上下留白，这一张没有的话，它到「我的方案」之间会比别处窄 4dp。
            SettingsGroup(modifier = Modifier.padding(vertical = AppCardRowInset)) {
                UserCard(
                    name = userName,
                    identityUserId = identityUserId,
                    avatarUrl = avatarUrl,
                    setup = setup,
                    onOpenEdit = onOpenProfile,
                    onOpenHome = onOpenMyHome,
                )
            }

            // 冻结池和遥测组件管理并排放在身份卡下面，常用的手机管理入口一眼能找到。
            AppCardPair {
                AppLinkTile(
                    glyph = FlGlyphs.lock,
                    title = stringResource(Res.string.tab_frozen),
                    onClick = onOpenFrozen,
                )
                AppLinkTile(
                    glyph = FlGlyphs.appsList,
                    title = stringResource(Res.string.telemetry_guide_title),
                    onClick = onOpenTelemetryGuide,
                )
            }

            // 应用推荐与机场原来各占底栏一格，2026-12-06 撤出底栏后放到头像卡下方。
            AppCardPair {
                AppLinkTile(
                    glyph = FlGlyphs.appsList,
                    title = stringResource(Res.string.recommend_title),
                    onClick = onOpenRecommendations,
                )
                AppLinkTile(
                    glyph = FlGlyphs.connections,
                    title = if (airportEntryUnlocked) {
                        stringResource(Res.string.ah_title)
                    } else {
                        stringResource(Res.string.mine_airport_pending)
                    },
                    onClick = {
                        if (airportEntryUnlocked) onOpenAirports()
                    },
                )
            }

            // 上半截：我的方案、收藏、商城 —— 都是"我有什么"这类内容入口，并进一张卡、用发丝线隔开。
            AppLinkGroup {
                AppLinkGroupRow(
                    glyph = FlGlyphs.droplet,
                    title = stringResource(Res.string.battery_title),
                    onClick = onOpenBatteryHealth,
                )
                AppLinkGroupRow(
                    glyph = FlGlyphs.requests,
                    title = stringResource(Res.string.mine_plans),
                    onClick = onOpenMyComments,
                    trailing = planCount?.let { stringResource(Res.string.mine_plan_count, it) } ?: "",
                )
                AppLinkGroupRow(
                    glyph = FlGlyphs.star,
                    title = stringResource(Res.string.mine_favorites),
                    onClick = onOpenFavorites,
                    showDot = favoritesUpdated,
                )
                AppLinkGroupRow(
                    glyph = FlGlyphs.profiles,
                    title = stringResource(Res.string.mine_store),
                    onClick = onOpenStore,
                )
                AppLinkGroupRow(
                    glyph = FlGlyphs.checkCircle,
                    title = stringResource(Res.string.mine_titles),
                    onClick = onOpenTitles,
                )
                AppLinkGroupRow(
                    glyph = FlGlyphs.warning,
                    title = stringResource(Res.string.mine_comment_jury),
                    onClick = {
                        pendingJuryReports?.let { pending ->
                            locallySeenJuryReportId = maxOf(locallySeenJuryReportId, pending.latestId)
                            if (pending.latestId > 0L) {
                                settingsViewModel.saveCommentJurySeenReportId(pending.latestId)
                            }
                        }
                        onOpenCommentJury()
                    },
                    showDot = pendingJuryReports?.hasUnseen(effectiveSeenJuryReportId) == true,
                )
                AppLinkGroupRow(
                    glyph = FlGlyphs.appsList,
                    title = stringResource(Res.string.mine_hyperos_catalog),
                    onClick = onOpenHyperOSCatalog,
                    divider = false,
                )
            }

            // 下半截单独一张卡：设置与关于是"改应用本身"的两件事，和上面那几项不是一类。
            // 分开摆之后，它们落在整页最下面，手指找它们时不用在一张五行的卡里挑。
            AppLinkGroup {
                AppLinkGroupRow(
                    glyph = FlGlyphs.lock,
                    title = stringResource(Res.string.account_center_title),
                    onClick = onOpenAccount,
                )
                AppLinkGroupRow(
                    glyph = FlGlyphs.settings,
                    title = stringResource(Res.string.mine_settings),
                    onClick = onOpenSettings,
                )
                AppLinkGroupRow(
                    glyph = FlGlyphs.info,
                    title = stringResource(Res.string.mine_about),
                    onClick = onOpenAbout,
                    // 两个理由任一成立就点一个：有新版本；或者还没点过作者的群（那一行里面带点）。
                    showDot = updateAvailable || !qqGroupSeen,
                    divider = false,
                )
            }
        }
    }
}

/**
 * Who the page belongs to: the avatar (the picture they set, or the first character of the name),
 * the name itself, and the two taps this card now carries.
 *
 * 原来整张卡只有一个出口（进 `ProfileScreen` 改名换头像）。但那张卡看起来是"我"这个人，
 * 用户点它最想看的其实是**自己的主页**长什么样——所以现在拆成两个落点：
 *
 *  * 卡片正文（名字那一大片，也就是点进空白处）= 自己的个人主页（`UserProfileScreen`）；
 *  * 头像 = 改资料那一页（`ProfileScreen`）。
 *
 * 改资料要走相册、压缩、图床三步，是个"动手改"的动作，不该由"点我自己一下"触发；
 * 头像本来就在视觉上写着"这里能改"，把它留作出口既够明白，也不会误触。
 */
@Composable
private fun UserCard(
    name: String,
    identityUserId: Long = 0L,
    avatarUrl: String = "",
    /** 名字与头像设过了没有；没设过就发言发不出去，卡片要把这一条说出来。 */
    setup: IdentitySetup = IdentitySetup.UNSET,
    /** 点头像：进改资料那一页。 */
    onOpenEdit: () -> Unit,
    /** 点卡片正文：看自己的个人主页。 */
    onOpenHome: () -> Unit,
) {
    val defaultName = stringResource(Res.string.profile_default_name)
    // What this install is called when nobody picked a name: the number the backend gave it —
    // "#10134" — which is also what every other reader sees beside its plans and comments. It is
    // not a name, and showing it back is the point of the pulse below.
    val identityTag = if (identityUserId > 0L) "#$identityUserId" else ""
    val shown = name.trim().ifEmpty { identityTag.ifEmpty { defaultName } }
    val unnamed = isDefaultIdentityName(name) || (name.isBlank() && identityTag.isNotEmpty())
    // 还没设完（缺名字或缺头像）= 现在发不了言：卡片按同一种黄提示，不另起一套颜色。
    val incomplete = !setup.ready
    // The pulse: pale yellow fading in and out for as long as the name is a number. Slow on
    // purpose — a fast blink reads as an error to dismiss, while this is a request the page makes
    // until it is answered, and nothing but picking a name switches it off.
    val transition = rememberInfiniteTransition(label = "rename-pulse")
    val glow by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "rename-glow",
    )
    // Kept inside 0.10..0.20 alpha: enough to notice out of the corner of an eye, soft enough that
    // the row stays readable — a wall of colour would read as a warning, and this is a nudge.
    val highlight = if (unnamed || incomplete) 0.10f + 0.10f * glow else 0f
    val glowText = Color(0xFF8A6D00)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (unnamed || incomplete) Color(0xFFFFE96B).copy(alpha = highlight) else Color.Transparent)
            .clickable(onClick = onOpenHome)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 头像：**这是"改资料"的出口**（点进 `ProfileScreen`，在那儿改名、换头像）。
        // 外面这一层 Box 只是加一圈内边距，把 38dp 的头像扩成 46dp 的手指落点——卡片正文点的是主页，
        // 头像这一下必须稳，否则想换头像的人会先被带去看主页。
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onOpenEdit)
                .padding(4.dp),
        ) {
            UserAvatar(name = shown, url = avatarUrl, size = 38.dp)
        }
        Spacer(modifier = Modifier.width(11.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = shown,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = if (unnamed || incomplete) glowText else Color.Unspecified,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (unnamed || incomplete) {
                    Spacer(Modifier.width(6.dp))
                    // The one place the page says why it keeps pulsing, instead of a dialog the
                    // reader would dismiss without reading.
                    Text(
                        text = when {
                            unnamed && incomplete -> stringResource(Res.string.mine_setup_none)
                            unnamed -> stringResource(Res.string.mine_setup_no_name)
                            else -> stringResource(Res.string.mine_setup_no_avatar)
                        },
                        fontSize = 9.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xFFFFE96B).copy(alpha = 0.45f))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                        color = Color(0xFF6B5400),
                    )
                }
            }
        }
    }
}

/**
 * Whether [name] is still the identity the backend handed out rather than a name somebody picked.
 *
 * Empty and "#10134" both mean "no name": the first is an install that never opened the dialog, the
 * second is one that saved the number it was shown. Nothing else counts — a user who calls
 * themselves "用户" made a choice, and telling them otherwise would be wrong.
 */
internal fun isDefaultIdentityName(name: String): Boolean {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return true
    return trimmed.length > 1 && trimmed.startsWith("#") && trimmed.drop(1).all { it.isDigit() }
}

// 改名对话框原来在这一页（`RenameDialog`），现在在 `ProfileScreen.kt` 里：名字和头像同一个地方改，
// 两处各一份会变成两套长度限制、两套提示文案。
