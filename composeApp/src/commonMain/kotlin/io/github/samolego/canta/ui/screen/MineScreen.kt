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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.profile_default_name
import io.github.samolego.canta.ui.component.AppCardRowGap
import io.github.samolego.canta.ui.component.AppCardRowInset
import io.github.samolego.canta.ui.component.AppLinkCard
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
    /**
     * 打开**我自己的个人主页**（`UserProfileScreen`，也就是别人点我名字看到的那一页）。
     *
     * 身份卡正文（名字那一大片）点这里：那一页才是"我对外长什么样"——作品、收藏、关注、
     * 别人的留言都在那儿；改名字换头像不是看主页时要做的事，所以拆成两个落点。
     */
    onOpenMyHome: () -> Unit = {},
    /**
     * 打开商城：积分、积分商城、兑换中心（CDK 码池）。
     *
     * 商城原来占底栏的一格，2026-11-27 撤掉了；入口放在**这一页**而不是设置页——它是"我有什么"
     * 的一件（积分、我的码、我挂的东西），不是"怎么改应用"的设置项。
     */
    onOpenStore: () -> Unit = {},
    /** 自己设的头像直链；空串就是没设过（卡片画首字母圆，见 `UserAvatar`）。 */
    avatarUrl: String = "",
    /** 打开收藏页：方案与帖子两栏，都只在本机（见 `FavoritesScreen`）。 */
    onOpenFavorites: () -> Unit = {},
    /** 还没打开过的回复数；大于 0 时「我的方案」那行点一个红点，提醒去消息页看。 */
    unreadReplies: Int = 0,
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
                planCountValue
            } else {
                myPlansCacheKey(owner)?.let { key -> ScreenCache.get<MyPlansSnapshot>(key)?.plans?.size }
            },
        )
    }
    LaunchedEffect(communityRepository, owner) {
        val repo = communityRepository ?: return@LaunchedEffect
        val key = myPlansCacheKey(owner) ?: return@LaunchedEffect
        // 刚查过同一身份、还没过期：不重复打库。
        if (planCountOwner == owner && currentTimeMillis() - planCountAt < MY_PLAN_COUNT_TTL_MS) {
            planCountValue?.let { planCount = it }
            return@LaunchedEffect
        }
        val fresh = repo.plansByOwner(owner)
        // 拉挂了不动这一格：断网不该让「我传过 3 个」变成「一个都没有」。
        if (repo.lastError == null && !repo.lastFailureWasNetwork) {
            planCount = fresh.size
            planCountOwner = owner
            planCountValue = fresh.size
            planCountAt = currentTimeMillis()
            // 顺手写回缓存：点进「我的方案」时先画的就是这一份，不用再等一次网络。
            ScreenCache.put(key, MyPlansSnapshot(fresh))
        }
    }

    Scaffold(
        topBar = { ScreenTopBar(title = "我的") },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(mineScroll)
                // 6dp 与设置页、关于页同一个顶部留白；身份卡自己那 4dp 由 AppCardRowInset 给。
                .padding(top = 6.dp, bottom = FloatingBarRoom),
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

            // 我上传过的方案：点进去是「我的方案」，一行一个，能删。
            //
            // 「我的评论」搬去了「消息 → 互动消息」——它和互动是同一个问题的两面，摆在一起才对；
            // 这一页剩下的只有「我上传过什么」，名字也就跟着改了。
            //
            // 这一行**不再挂红点**：新消息的去处是消息页，红点挂在「消息」那一栏上；挂在这里却
            // 点进「我的方案」，等于写了「N 条新消息」却把人带到没有消息的页。
            //
            // 右边的数字是「我传过几个」：这一页唯一一处要回答「我到底有多少东西」的地方，
            // 而它原来要点进去才知道。数量拿不到时传空串（[planCount] 为 null），不是 0。
            AppLinkCard(
                glyph = FlGlyphs.requests,
                title = "我的方案",
                subtitle = "我上传过的方案，点进去管理和删除",
                onClick = onOpenMyComments,
                trailing = planCount?.let { "$it 个" } ?: "",
            )

            // 收藏：方案与帖子两栏。摆在「我的方案」下面，因为两者都是"我留着的那些东西"，
            // 只是一个是自己传的、一个是别人写的。
            AppLinkCard(
                glyph = FlGlyphs.star,
                title = "收藏",
                subtitle = "收起来的方案与帖子，分两栏看",
                onClick = onOpenFavorites,
            )

            // 商城：积分、积分商城、兑换中心。底栏那一格撤掉之后，入口在这里——
            // 和「我的方案」挨着，因为两者都是"我在这台手机上攒下的东西"。
            AppLinkCard(
                glyph = FlGlyphs.profiles,
                title = "商城",
                subtitle = "积分、积分商城与兑换中心",
                onClick = onOpenStore,
            )

            // 开关都在那一页：外观、通用、权限、底栏、启动密码。
            AppLinkCard(
                glyph = FlGlyphs.settings,
                title = "设置",
                subtitle = "外观、通用、权限与底栏",
                onClick = onOpenSettings,
            )
            AppLinkCard(
                glyph = FlGlyphs.info,
                title = "关于",
                subtitle = "版本、检查更新与联系作者",
                onClick = onOpenAbout,
                // 两个理由任一成立就点一个：有新版本；或者还没点过作者的群（那一行里面带点）。
                showDot = updateAvailable || !qqGroupSeen,
            )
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
 *  * 头像、右下角那支笔、以及右边那支笔 = 改资料那一页（`ProfileScreen`）。
 *
 * 改资料要走相册、压缩、图床三步，是个"动手改"的动作，不该由"点我自己一下"触发；
 * 头像与笔本来就在视觉上写着"这里能改"，把它们留作出口既够明白，也不会误触。
 */
@Composable
private fun UserCard(
    name: String,
    identityUserId: Long = 0L,
    avatarUrl: String = "",
    /** 名字与头像设过了没有；没设过就发言发不出去，卡片要把这一条说出来。 */
    setup: IdentitySetup = IdentitySetup.UNSET,
    /** 点头像或点笔：进改资料那一页。 */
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
        // 头像 + 右下角那支小笔：**这两个才是"改资料"的出口**（点进 `ProfileScreen`，在那儿裁剪、上传）。
        // 外面这一层 Box 只是加一圈内边距，把 38dp 的头像扩成 46dp 的手指落点——卡片正文点的是主页，
        // 头像这一下必须稳，否则想换头像的人会先被带去看主页。
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onOpenEdit)
                .padding(4.dp),
            contentAlignment = Alignment.BottomEnd,
        ) {
            UserAvatar(name = shown, url = avatarUrl, size = 38.dp)
            Box(
                modifier = Modifier
                    .size(15.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = "换头像",
                    tint = Color.White,
                    modifier = Modifier.size(9.dp),
                )
            }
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
                            unnamed && incomplete -> "还没起名字、没换头像"
                            unnamed -> "还没起名字"
                            else -> "还没换头像"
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
            Text(
                text = when {
                    unnamed -> {
                        // The number is quoted back, so the request is about something the reader can
                        // see on screen rather than an abstract "rename yourself".
                        // 出口是头像/笔（卡片正文现在是"看主页"），所以这句得把手指指到笔上。
                        "点右边的笔起个名字，别拿 $shown 当名字"
                    }
                    incomplete -> setup.prompt.replaceFirst("先去「我的 → 个人主页」", "点右边的笔")
                    // 什么都不差时：说清这张卡现在是两个落点，免得点一下发现"进了主页、没在改"。
                    else -> "点这里看你的主页 · 点头像或右边的笔去改"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (unnamed || incomplete) glowText else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // 右边那支笔：和头像一样是"改资料"的出口，套一个 36dp 的透明点击区（图标本身只有 18dp）。
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .clickable(onClick = onOpenEdit),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Edit,
                contentDescription = "改名字、换头像",
                modifier = Modifier.size(18.dp),
                tint = if (unnamed || incomplete) glowText else MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
