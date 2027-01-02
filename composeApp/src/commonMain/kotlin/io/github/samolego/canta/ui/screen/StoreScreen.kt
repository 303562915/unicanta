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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.cache.stableMerge
import io.github.samolego.canta.data.community.CdkAccount
import io.github.samolego.canta.data.community.CdkCheckIn
import io.github.samolego.canta.data.community.CdkStore
import io.github.samolego.canta.data.recommend.PointOffer
import io.github.samolego.canta.data.recommend.PointOrder
import io.github.samolego.canta.data.recommend.PointsAccount
import io.github.samolego.canta.ui.component.BottomBarItem
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.CollapsingBottomBar
import io.github.samolego.canta.ui.component.FloatingPillBar
import io.github.samolego.canta.ui.component.dockBackdrop
import io.github.samolego.canta.ui.component.rememberDockBackdrop
import io.github.samolego.canta.ui.component.PersonAvatar
import io.github.samolego.canta.ui.component.ScrollToTopEffect
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.WIDE_DIALOG_WIDTH
import io.github.samolego.canta.ui.component.dockScroll
import io.github.samolego.canta.ui.component.rememberDockVisibility
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlSegment
import io.github.samolego.canta.ui.fl.FlSegmentedControl
import io.github.samolego.canta.ui.fl.FlTopBarCompactHeight
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.util.IdentitySetup
import kotlinx.serialization.Serializable
import kotlinx.coroutines.launch
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.store_check_network
import io.github.samolego.canta.generated.resources.store_checkin_awarded
import io.github.samolego.canta.generated.resources.store_checkin_failed
import io.github.samolego.canta.generated.resources.store_copied
import io.github.samolego.canta.generated.resources.store_err_shelf
import io.github.samolego.canta.generated.resources.store_listed
import io.github.samolego.canta.generated.resources.store_unlisted
import io.github.samolego.canta.generated.resources.store_unlist
import io.github.samolego.canta.generated.resources.store_manage
import io.github.samolego.canta.generated.resources.store_unlist_confirm
import io.github.samolego.canta.generated.resources.store_status_failed
import io.github.samolego.canta.generated.resources.store_sold_out
import io.github.samolego.canta.generated.resources.store_loading_mine
import io.github.samolego.canta.generated.resources.store_loading_orders
import io.github.samolego.canta.generated.resources.store_mine_empty
import io.github.samolego.canta.generated.resources.store_no_identity_checkin
import io.github.samolego.canta.generated.resources.store_offer_failed
import io.github.samolego.canta.generated.resources.store_offer_offline
import io.github.samolego.canta.generated.resources.store_offline
import io.github.samolego.canta.generated.resources.store_orders_empty
import io.github.samolego.canta.generated.resources.store_publish_free
import io.github.samolego.canta.generated.resources.store_publish_hint
import io.github.samolego.canta.generated.resources.store_publish_title
import io.github.samolego.canta.generated.resources.store_publish_where
import io.github.samolego.canta.generated.resources.store_rules
import io.github.samolego.canta.generated.resources.store_rules_seller
import io.github.samolego.canta.generated.resources.store_section_mine
import io.github.samolego.canta.generated.resources.store_section_orders
import io.github.samolego.canta.generated.resources.store_tab_offers
import io.github.samolego.canta.generated.resources.store_tab_me
import io.github.samolego.canta.generated.resources.store_me_bought
import io.github.samolego.canta.generated.resources.store_me_bought_hint
import io.github.samolego.canta.generated.resources.store_me_sold
import io.github.samolego.canta.generated.resources.store_me_sold_hint
import io.github.samolego.canta.generated.resources.store_title
import io.github.samolego.canta.generated.resources.store_seller_by
import io.github.samolego.canta.generated.resources.store_seller_fallback
import io.github.samolego.canta.generated.resources.store_hero_eyebrow
import io.github.samolego.canta.generated.resources.store_hero_title
import io.github.samolego.canta.generated.resources.store_hero_hint
import io.github.samolego.canta.generated.resources.cdk_checkin_button
import io.github.samolego.canta.generated.resources.cdk_checkin_done
import io.github.samolego.canta.generated.resources.store_composer_note
import io.github.samolego.canta.generated.resources.store_copy_content
import io.github.samolego.canta.generated.resources.store_earned
import io.github.samolego.canta.generated.resources.store_field_content
import io.github.samolego.canta.generated.resources.store_field_content_hint
import io.github.samolego.canta.generated.resources.store_field_desc
import io.github.samolego.canta.generated.resources.store_field_price
import io.github.samolego.canta.generated.resources.store_field_stock
import io.github.samolego.canta.generated.resources.store_field_title
import io.github.samolego.canta.generated.resources.store_field_title_hint
import io.github.samolego.canta.generated.resources.store_kind_account
import io.github.samolego.canta.generated.resources.store_kind_invite
import io.github.samolego.canta.generated.resources.store_kind_other
import io.github.samolego.canta.generated.resources.store_kind_subscription
import io.github.samolego.canta.generated.resources.store_list_button
import io.github.samolego.canta.generated.resources.store_offer_meta
import io.github.samolego.canta.generated.resources.store_offer_sold_units
import io.github.samolego.canta.generated.resources.store_order_fallback
import io.github.samolego.canta.generated.resources.store_order_price
import io.github.samolego.canta.generated.resources.store_points
import io.github.samolego.canta.generated.resources.store_publish_dialog_title
import io.github.samolego.canta.generated.resources.store_publishing
import io.github.samolego.canta.generated.resources.store_wallet_checked_in
import io.github.samolego.canta.generated.resources.store_wallet_label
import io.github.samolego.canta.generated.resources.store_wallet_flow
import io.github.samolego.canta.generated.resources.store_wallet_not_checked_in
import io.github.samolego.canta.generated.resources.store_wallet_retry
import io.github.samolego.canta.generated.resources.store_wallet_streak
import io.github.samolego.canta.generated.resources.store_wallet_unavailable
import io.github.samolego.canta.generated.resources.checkin_title
import io.github.samolego.canta.generated.resources.store_sell_tab_offers
import io.github.samolego.canta.generated.resources.store_sell_tab_codes
import org.jetbrains.compose.resources.stringResource

/** 商品类型：值 → 页面上的名字。 */

@Composable
private fun offerKinds(): List<Pair<String, String>> = listOf(
    "airport" to stringResource(Res.string.store_kind_subscription),
    "invite" to stringResource(Res.string.store_kind_invite),
    "account" to stringResource(Res.string.store_kind_account),
    "other" to stringResource(Res.string.store_kind_other),
)

/**
 * 商城一屏的快照：余额、货架、我兑换过的。
 *
 * 按身份分槽（见 [storeCacheKey]）：余额和订单都是某一个人的，串了槽就是拿别人的钱画给这个人。
 */
@Serializable
private data class StoreSnapshot(
    val balance: Long = 0L,
    val offers: List<PointOffer> = emptyList(),
    val orders: List<PointOrder> = emptyList(),
    val myOffers: List<PointOffer> = offers.filter { it.mine },
)

/** 商城这一屏在 [ScreenCache] 里的键：每人一格。 */
private fun storeCacheKey(who: String): String = "screen:store:$who"

/**
 * 商城：积分怎么来、怎么花。
 *
 * 它以前挤在机场页里，和"机场榜单"共用一条长列表，结果两个系统互相看着像同一件事。现在
 * 拆成自己的一页，跟 cdk.linux.do 那个站一个思路：上面是余额，下面是能换的东西，兑换完的码
 * 留在自己手里。**机场页只剩投票榜单**。
 *
 * 一页分四个 tab，底部一条胶囊栏（和主底栏同款）：买家逛货架、买家看自己换到的东西、卖家看自己挂的、我的钱包。
 * 以前它是顶部两个 tab，而且「我兑换的」埋在「商城商品」长列表最下面，要看自己换过什么得往下翻。
 *
 *  1. **商城商品**——品牌横幅，下面是 `CdkCenterSection` 的货架：可兑换的码。
 *     **货架只画这一遍**：以前这一栏上面还有一个「商城商品」分区标题 + 一排 `OfferCard`，画的是
 *     同一批商品；那时顶部是 402 空的，所以收不到后面那栏时看不出重复。现在商品列表整体归下面那块。
 *  2. **我的兑换**——我兑换的（订单 + 交付内容）、CDK 我的码、积分明细。
 *  3. **我发布的**——发布入口、我挂的商品（卖出去几份、进账多少）、自己发布的 CDK。
 *  4. **我的**——钱包（余额 / 连签 / 签到）和买/卖入口；商城首页不再重复显示余额。
 *
 * **钱包状态只有一份**：从 `CdkStore.account()` 读一次，CDK 那一块共用同一个对象，所以整页只有一个余额、
 * 一枚签到键；独立签到页也复用这一份，不另起数据。
 *
 * 钱本身的来路没变：每天进来领 10 分（后端按天幂等，刷新不会刷分）；谁都能挂一件（订阅、邀请码、
 * 账号），兑换的人扣分、挂的人全额得分；CDK 码池一次贴一批码，兑换时取一个没用过的，取到的码在
 * 「我的码」里随时回看、复制。
 *
 * @param cdk 兑换中心的数据层（钱包、货架、我的订单、上架、兑换、我的码都在这一条上，走边缘）；
 *   null 时页面只说明、不装作有数据。
 * @param author 署名，[authorId] 为空时当身份用。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun StoreScreen(
    platform: CantaPlatform,
    cdk: CdkStore?,
    author: String,
    authorId: String,
    modifier: Modifier = Modifier,
    /** 名字与头像设过了没有：没设过能买能兑换，但上不了架（见 [IdentitySetup]）。 */
    setupGate: IdentitySetup = IdentitySetup.UNSET,
    /**
     * 顶栏的返回箭头。
     *
     * 商城不再是底栏的一格（见设置页「商城」那一行），所以它现在是一个**二级页**：顶栏要有回退，
     * 否则进来之后只能靠系统返回键出去。
     */
    onNavigateBack: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val who = remember(authorId, author) { authorId.ifEmpty { author } }
    val listState = rememberLazyListState()
    // 双击底栏「商城」那一格：这一页回顶部。
    ScrollToTopEffect(listState)
    // 底部胶囊栏随滚动收起/展开：往下滑藏起来，往上滑出来（与主底栏同一套）。
    val (dock, dockScroll) = rememberDockVisibility()

    // 钱包只有一份，而且只从边缘那一趟来（`CdkStore.account()`）：余额、签到状态、奖励值都读它。
    // 以前这三处各走各的（`pointsAccount` / `pointShelf` / `points_check_in` 都是 Supabase 那条整体
    // 402 的死路，同一块 CDK 又自己读边缘），于是同一页会出现两个余额、两枚「签到 +10」。
    var wallet by remember(who) { mutableStateOf<CdkAccount?>(null) }
    /** 第一趟还在路上：这一段画「…」，不画「暂时读不到」（还没失败，说读不到也是假话）。 */
    var walletReading by remember(who) { mutableStateOf(true) }
    /** 读不到时的一句理由，边缘那句话优先。 */
    var walletError by remember { mutableStateOf<String?>(null) }
    /** 点一次「重试」+1；CDK 那一块兑换完也靠它把同一份钱包刷一遍。 */
    var walletKey by remember { mutableIntStateOf(0) }
    var walletAppliedRevision by remember(who) { mutableIntStateOf(0) }
    var shelfAppliedRevision by remember(who) { mutableIntStateOf(0) }
    // 上一屏画出来的那一份（见 [ScreenCache]）：**在 state 初始化时就摆上**，和方案详情、消息页一样。
    // 以前是"先 `loading = true`，再用 `LaunchedEffect(who)` 补缓存"，那一帧的转圈是躲不掉的：
    // 缓存明明在内存里，第一帧还是画了 `CircularProgressIndicator`，身份晚到一点就多转几百毫秒。
    val cached = remember(who) {
        if (who.isEmpty()) null else ScreenCache.get<StoreSnapshot>(storeCacheKey(who))
    }
    var balance by remember(who) { mutableStateOf(cached?.balance ?: 0L) }
    var offers by remember(who) { mutableStateOf(cached?.offers.orEmpty()) }
    var orders by remember(who) { mutableStateOf(cached?.orders.orEmpty()) }
    // 有缓存就不挂 loading：那一屏刚才还在，再转一圈只会让人以为页面没进来。
    var loading by remember(who) { mutableStateOf(cached == null) }
    /** 货架请求是否在飞：首屏有缓存时 loading 为 false，但后台仍在刷新。 */
    var shelfLoading by remember(who) { mutableStateOf(cached == null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    /** 下拉刷新 / 手动刷新：同时触发钱包、货架、订单与 CDK 明细。 */
    var refreshing by remember { mutableStateOf(false) }
    var cdkRefreshKey by remember { mutableIntStateOf(0) }
    /** 正在进行的那一件事：`checkin`（兑换那一件事归 `CdkCenterSection`，它自己有 `busyKey`）。 */
    var busyKey by remember { mutableStateOf<String?>(null) }
    /** 打开独立签到页；它和商城共用同一份钱包状态，返回后余额/连签不会两处打架。 */
    var showCheckIn by rememberSaveable { mutableStateOf(false) }
    /** 晚间签到提醒开关；先保存在商城页状态里，返回商城再进签到页不会重置。 */
    var checkInReminder by rememberSaveable { mutableStateOf(true) }
    var offerComposer by remember { mutableStateOf(false) }
    var offerBusy by remember { mutableStateOf(false) }
    var offerError by remember { mutableStateOf<String?>(null) }
    // 0 商城商品、1 我买的、2 我卖的、3 我的（钱包/签到 + 入口）。默认停在商城商品：进商城第一件事是看能换什么。
    var tab by remember { mutableIntStateOf(0) }
    /** 「我卖的」内部两格：商品 / 码池；只在 tab==2 时生效。 */
    var sellTab by rememberSaveable { mutableIntStateOf(0) }
    // 共用一条列表状态，所以切过去要回顶部，否则落点还是上一份货架的滚动位置。
    // **首次组合不算切换**：`rememberLazyListState` 是 saveable 的，从别的页退回来时本来就该落在
    // 上次那一格（见 `ScrollToTop`），无条件回顶部等于把恢复出来的位置又抹掉一次。
    var shownTab by remember { mutableIntStateOf(tab) }
    LaunchedEffect(tab) {
        if (tab == shownTab) return@LaunchedEffect
        shownTab = tab
        listState.scrollToItem(0)
        // 切过去回顶部后，底栏该露出来，别停在上一 tab 藏起来的状态。
        dock.show()
    }
    // 管理列表包含本人主动下架的商品，不受公共货架排序和数量限制。
    var mineOffers by remember(who) { mutableStateOf(cached?.myOffers.orEmpty()) }
    var pendingUnlist by remember(who, cdk) { mutableStateOf<PointOffer?>(null) }
    var changing by remember(who, cdk) { mutableStateOf<PointOffer?>(null) }

    // 下面这些提示在协程 / 回调里赋值，那里读不了 stringResource，先在这里取好。
    val txtErrShelf = stringResource(Res.string.store_err_shelf)
    val txtOffline = stringResource(Res.string.store_offline)
    val txtNoIdentity = stringResource(Res.string.store_no_identity_checkin)
    val txtCheckinFailed = stringResource(Res.string.store_checkin_failed)
    val txtCheckinAwarded = stringResource(Res.string.store_checkin_awarded)
    val txtCheckNetwork = stringResource(Res.string.store_check_network)
    val txtCopied = stringResource(Res.string.store_copied)
    val txtOfferOffline = stringResource(Res.string.store_offer_offline)
    val txtListed = stringResource(Res.string.store_listed)
    val txtOfferFailed = stringResource(Res.string.store_offer_failed)
    val txtUnlisted = stringResource(Res.string.store_unlisted)
    val txtStatusFailed = stringResource(Res.string.store_status_failed)
    LaunchedEffect(who, cdk, changing) {
        val offer = changing ?: return@LaunchedEffect
        val listed = !offer.active
        try {
            if (cdk?.setListed(offer.id, listed) == true) {
                mineOffers = mineOffers.map { if (it.id == offer.id) it.copy(active = listed) else it }
                if (!listed) offers = offers.filterNot { it.id == offer.id }
                ScreenCache.put(storeCacheKey(who), StoreSnapshot(balance, offers, orders, mineOffers))
                platform.showMessage(if (listed) txtListed else txtUnlisted)
            } else {
                platform.showMessage(txtStatusFailed)
            }
            reloadKey++
        } finally {
            changing = null
        }
    }
    var managing by remember(who, cdk) { mutableStateOf<PointOffer?>(null) }
    val onManage: (PointOffer) -> Unit = { offer ->
        if (changing == null && offer.mine) managing = offer
    }
    managing?.let { offer ->
        if (cdk != null) SellerManagement(
            offer = offer,
            cdk = cdk,
            onDismiss = { managing = null },
            onToggle = {
                managing = null
                if (offer.active) pendingUnlist = offer else changing = offer
            },
            onSaved = { updated ->
                managing = null
                // 已确认的修改先写入两处缓存；即使随后断网，删除的商品也不会重新出现。
                fun replace(items: List<PointOffer>) = items.mapNotNull {
                    if (it.id == offer.id) updated else it
                }
                mineOffers = replace(mineOffers)
                offers = replace(offers)
                ScreenCache.put(storeCacheKey(who), StoreSnapshot(balance, offers, orders, mineOffers))
                reloadKey++
            },
        )
    }
    pendingUnlist?.let { offer ->
        CantaDialog(
            title = stringResource(Res.string.store_unlist),
            onDismissRequest = { pendingUnlist = null },
            buttons = {
                TextButton(onClick = { pendingUnlist = null }) { Text(stringResource(Res.string.cancel)) }
                Button(onClick = {
                    pendingUnlist = null
                    changing = offer
                }) { Text(stringResource(Res.string.store_unlist)) }
            },
        ) { Text(stringResource(Res.string.store_unlist_confirm, offer.title)) }
    }
    // 余额 / 签到状态 / 奖励值只读一次；用户从「每日签到」页点按钮后，才调用 checkIn 写入。
    LaunchedEffect(cdk, who, walletKey) {
        val requestedRevision = walletKey
        val store = cdk
        // 没数据层 / 没身份时也别画 0：说清楚是哪一种没读到。
        if (store == null) {
            walletError = txtOffline
            walletReading = false
            return@LaunchedEffect
        }
        if (who.isEmpty()) {
            walletError = txtNoIdentity
            walletReading = false
            return@LaunchedEffect
        }
        walletReading = true
        val acct = store.account()
        if (requestedRevision == walletKey) {
            // Only the current successful request is an applied refresh receipt.
            if (acct != null) {
                wallet = acct
                walletAppliedRevision = requestedRevision
            }
            walletError = if (acct == null) store.lastError ?: txtCheckNetwork else null
            walletReading = false
        }
    }

    LaunchedEffect(cdk, who, reloadKey) {
        val requestedRevision = reloadKey
        val store = cdk
        if (store == null) {
            loading = false
            shelfLoading = false
            error = txtOffline
            return@LaunchedEffect
        }
        // 身份还没认出来就先去请求，只会拿一个空 `who` 换回一份空货架，白跑一趟。
        if (who.isEmpty()) {
            loading = false
            shelfLoading = false
            return@LaunchedEffect
        }
        if (offers.isEmpty()) loading = true
        shelfLoading = true
        try {
            // 货架走边缘（`point_offers` 那条整体 402 的 RPC 只在边缘没答时才兜底，见 `CdkStore.shelf`）。
            // 回包同时带余额：`balance` 与 WalletCard 那份是同一个数（都出自账本求和）。
            val shelf = store.shelf()
            if (requestedRevision == reloadKey) {
                if (shelf != null) {
                    balance = shelf.balance
                    // 就地合并：价格、库存没变的商品沿用旧实例，货架不整块重画。
                    val merged = stableMerge(offers, shelf.offers) { it.id }
                    if (merged !== offers) offers = merged
                    val mergedMine = stableMerge(mineOffers, shelf.myOffers) { it.id }
                    if (mergedMine !== mineOffers) mineOffers = mergedMine
                    shelfAppliedRevision = requestedRevision
                    error = null
                } else {
                    // 这一趟挂了要留一句话：空货架照画就成了「还没有人挂东西」，那是假话。
                    error = store.lastError ?: txtErrShelf
                }
            }
            // 订单那趟没拿到时是 null：照着画就等于因为一次断网把「我兑换的」清空，缓存里那份也白留了，
            // 所以只在真答了的时候替换。
            store.myOrders()?.let { orders = it }
            // 存回本地：下次进来先画这一份，再等网络顶上去。
            // 成功的空货架也要保存：最后一件商品可能刚被下架。
            if (shelf != null || offers.isNotEmpty()) {
                ScreenCache.put(storeCacheKey(who), StoreSnapshot(balance, offers, orders, mineOffers))
            }
        } finally {
            loading = false
            shelfLoading = false
        }
    }

    // 钱包卡与独立签到页共用这一枚签到动作：签完把回包折进同一份钱包，不再拉第二遍——
    // 余额不会出现「卡片 20 / 下面 30」那种瞬间。
    val checkIn: () -> Unit = {
        val store = cdk
        if (store == null) {
            platform.showMessage(txtOffline)
        } else if (who.isEmpty()) {
            platform.showMessage(txtNoIdentity)
        } else if (busyKey == null) {
            busyKey = "checkin"
            scope.launch {
                val claim = store.checkIn()
                busyKey = null
                if (claim == null) {
                    platform.showMessage(txtCheckinFailed.replace("%1\$s", store.lastError ?: txtCheckNetwork))
                } else {
                    wallet = mergeCheckIn(wallet, claim)
                    // `already` 时一分没加：按钮换成「已签」，但不谎报 +10。
                    if (!claim.already && claim.awarded > 0) {
                        platform.showMessage(txtCheckinAwarded.replace("%1\$d", claim.awarded.toString()))
                    }
                }
            }
        }
    }

    LaunchedEffect(refreshing, shelfLoading, walletReading) {
        if (refreshing && !shelfLoading && !walletReading) {
            refreshing = false
        }
    }

    if (showCheckIn) {
        BackHandler(enabled = true) { showCheckIn = false }
        DailyCheckInScreen(
            account = wallet,
            reading = walletReading,
            error = walletError,
            busy = busyKey == "checkin",
            reminderEnabled = checkInReminder,
            onReminderChanged = { checkInReminder = it },
            onCheckIn = checkIn,
            onRetry = { walletKey++ },
            onNavigateBack = { showCheckIn = false },
        )
        return
    }

    // 兑换键只在下面 `CdkCenterSection(pane = SHOP)` 那张商品卡上（它自己走 `CdkStore.redeem`，
    // 成功后用 `onWalletChanged` 把这一份钱包刷一遍）。这一屏以前自己也有一份兑换入口，是同一批
    // 商品画两遍留下的第二份，已随顶部那一栏一起去掉。

    val refreshAll: () -> Unit = {
        if (!refreshing) {
            refreshing = true
            shelfLoading = true
            walletKey++
            reloadKey++
            cdkRefreshKey++
        }
    }
    val topContentInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() +
        FlTopBarCompactHeight - 8.dp
    Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        // 顶栏改成透明浮层：内容从它下面滚过去，不再由 Scaffold 占掉一整条白色横带。
        PullToRefreshBox(
            isRefreshing = refreshing && (shelfLoading || walletReading),
            onRefresh = refreshAll,
            modifier = Modifier.fillMaxSize().dockScroll(dockScroll),
        ) {
            val dockBackdrop = rememberDockBackdrop()
            LazyColumn(
                modifier = Modifier.fillMaxSize().dockBackdrop(dockBackdrop),
                state = listState,
                contentPadding = PaddingValues(top = topContentInset, bottom = 96.dp),
            ) {
                // 钱包详情在「我的」页；首页顶部另有一张轻量余额 / 签到卡。
                if (tab == 3) {
                    item(key = "wallet") {
                        WalletCard(
                            wallet = wallet,
                            reading = walletReading,
                            error = walletError,
                            onOpenCheckIn = { showCheckIn = true },
                            onRetry = { walletKey++ },
                            inset = 16.dp,
                        )
                    }
                }

                // 0 = 商城商品、1 = 我买的、2 = 我卖的、3 = 我的（钱包/签到 + 入口）。
                when (tab) {
                    0 -> {
                        item(key = "store-hero") {
                            StoreHeroCard(
                                inset = 16.dp,
                                wallet = wallet,
                                walletLoading = walletReading,
                                onOpenCheckIn = { showCheckIn = true },
                            )
                        }

                        item(key = "cdk") {
                            // 货架侧：池子里有什么可以换（可兑换的码）。
                            CdkCenterSection(
                                store = cdk,
                                platform = platform,
                                author = author,
                                authorId = who,
                                setupGate = setupGate,
                                pane = CdkPane.SHOP,
                                // 钱包由宿主共用（同一份），这一块不再自己读一遍余额。
                                wallet = wallet,
                                walletRequestedRevision = walletKey,
                                walletAppliedRevision = walletAppliedRevision,
                                onWalletChanged = {
                                    walletKey++
                                    walletKey
                                },
                                shelfOffers = offers,
                                shelfRequestedRevision = reloadKey,
                                shelfAppliedRevision = shelfAppliedRevision,
                                shelfLoading = shelfLoading,
                                shelfError = error,
                                onShelfChanged = {
                                    reloadKey++
                                    reloadKey
                                },
                                refreshKey = cdkRefreshKey,
                            )
                        }

                        item(key = "foot") {
                            Note(
                                text = stringResource(Res.string.store_rules) +
                                    stringResource(Res.string.store_rules_seller),
                                inset = 16.dp,
                            )
                        }
                    }

                    1 -> {
                        item(key = "orders-head") {
                            StoreSectionHeader(label = stringResource(Res.string.store_section_orders), count = orders.size)
                        }

                        if (orders.isEmpty()) {
                            item(key = "orders-empty") {
                                Note(
                                    text = if (loading) {
                                        stringResource(Res.string.store_loading_orders)
                                    } else {
                                        stringResource(Res.string.store_orders_empty)
                                    },
                                    inset = 16.dp,
                                )
                            }
                        }

                        items(orders, key = { "order-${it.id}" }) { order ->
                            OrderCard(
                                order = order,
                                inset = 16.dp,
                                onCopy = {
                                    platform.copyToClipboard(order.deliverable)
                                    platform.showMessage(txtCopied)
                                },
                            )
                        }

                        item(key = "cdk") {
                            // 兑换侧：换到手的码在「我的码」里，随时能复制。
                            CdkCenterSection(
                                store = cdk,
                                platform = platform,
                                author = author,
                                authorId = who,
                                setupGate = setupGate,
                                pane = CdkPane.REDEEMED,
                                // 钱包是同一份，否则切页会换个数。
                                wallet = wallet,
                                walletRequestedRevision = walletKey,
                                walletAppliedRevision = walletAppliedRevision,
                                onWalletChanged = {
                                    walletKey++
                                    walletKey
                                },
                                shelfOffers = offers,
                                shelfRequestedRevision = reloadKey,
                                shelfAppliedRevision = shelfAppliedRevision,
                                shelfLoading = shelfLoading,
                                shelfError = error,
                                onShelfChanged = {
                                    reloadKey++
                                    reloadKey
                                },
                                refreshKey = cdkRefreshKey,
                            )
                        }
                    }

                    2 -> {
                        item(key = "sell-tabs") {
                            FlSegmentedControl(
                                segments = listOf(
                                    FlSegment("offers", stringResource(Res.string.store_sell_tab_offers)),
                                    FlSegment("codes", stringResource(Res.string.store_sell_tab_codes)),
                                ),
                                selectedIndex = sellTab,
                                onSelect = { sellTab = it },
                                insetHorizontal = 16.dp,
                                verticalPadding = 6.dp,
                            )
                        }

                        if (sellTab == 0) {
                            item(key = "store-new") {
                                EntryRow(
                                    title = stringResource(Res.string.store_publish_title),
                                    hint = stringResource(Res.string.store_publish_hint),
                                    inset = 16.dp,
                                    onClick = {
                                        offerError = null
                                        offerComposer = true
                                    },
                                )
                            }

                            item(key = "mine-head") {
                                StoreSectionHeader(
                                    label = stringResource(Res.string.store_section_mine),
                                    count = mineOffers.size,
                                )
                            }

                            if (mineOffers.isEmpty()) {
                                item(key = "mine-empty") {
                                    Note(
                                        text = when {
                                            loading -> stringResource(Res.string.store_loading_mine)
                                            else -> error ?: stringResource(Res.string.store_mine_empty)
                                        },
                                        inset = 16.dp,
                                    )
                                }
                            }

                            items(mineOffers, key = { "mine-${it.id}" }) { offer ->
                                SellerOfferCard(
                                    offer = offer,
                                    inset = 16.dp,
                                    busy = changing != null || cdk == null,
                                    onManage = { onManage(offer) },
                                )
                            }

                            // 一件没挂的时候不画这句：上面的空状态和下面 CDK 的空状态已经把「贴上来换积分」
                            // 说过两遍了，第三遍只会让人以为漏看了什么。
                            if (mineOffers.isNotEmpty()) {
                                item(key = "foot") {
                                    Note(
                                        text = stringResource(Res.string.store_publish_free) +
                                            stringResource(Res.string.store_publish_where),
                                        inset = 16.dp,
                                    )
                                }
                            }
                        } else {
                            item(key = "cdk") {
                                // 发布侧：贴一批码进池子，看自己发的那几批换走了多少。
                                CdkCenterSection(
                                    store = cdk,
                                    platform = platform,
                                    author = author,
                                    authorId = who,
                                    setupGate = setupGate,
                                    pane = CdkPane.MINE,
                                    wallet = wallet,
                                    walletRequestedRevision = walletKey,
                                    walletAppliedRevision = walletAppliedRevision,
                                    onWalletChanged = {
                                    walletKey++
                                    walletKey
                                },
                                    shelfOffers = offers,
                                    shelfRequestedRevision = reloadKey,
                                    shelfAppliedRevision = shelfAppliedRevision,
                                    sellerOffers = mineOffers,
                                    sellerCard = { offer ->
                                        SellerOfferCard(
                                            offer = offer,
                                            inset = 0.dp,
                                            busy = changing != null || cdk == null,
                                            onManage = { onManage(offer) },
                                        )
                                    },
                                    shelfLoading = shelfLoading,
                                    shelfError = error,
                                    onShelfChanged = {
                                    reloadKey++
                                    reloadKey
                                },
                                    refreshKey = cdkRefreshKey,
                                )
                            }
                        }
                    }

                    else -> {
                        item(key = "me-bought") {
                            EntryRow(
                                title = stringResource(Res.string.store_me_bought),
                                hint = stringResource(Res.string.store_me_bought_hint),
                                inset = 16.dp,
                                onClick = { tab = 1 },
                            )
                        }
                        item(key = "me-sold") {
                            EntryRow(
                                title = stringResource(Res.string.store_me_sold),
                                hint = stringResource(Res.string.store_me_sold_hint),
                                inset = 16.dp,
                                onClick = { tab = 2 },
                            )
                        }
                        item(key = "foot") {
                            Note(
                                text = stringResource(Res.string.store_rules) +
                                    stringResource(Res.string.store_rules_seller),
                                inset = 16.dp,
                            )
                        }
                    }
                }
            }

            CollapsingBottomBar(
                visible = dock.visible,
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                FloatingPillBar(
                    backdrop = dockBackdrop,
                    items = listOf(
                        BottomBarItem("shop", FlGlyphs.dashboard, stringResource(Res.string.store_tab_offers), tab == 0),
                        BottomBarItem("bought", FlGlyphs.key, stringResource(Res.string.store_me_bought), tab == 1),
                        BottomBarItem("sold", FlGlyphs.upload, stringResource(Res.string.store_me_sold), tab == 2),
                        BottomBarItem("me", FlGlyphs.profiles, stringResource(Res.string.store_tab_me), tab == 3),
                    ),
                    onSelect = { key ->
                        tab = when (key) {
                            "bought" -> 1
                            "sold" -> 2
                            "me" -> 3
                            else -> 0
                        }
                    },
                    // 双击当前这一格 → 回顶部（与主底栏同一套手势）。
                    onReselect = { scope.launch { listState.scrollToItem(0) } },
                )
            }
        }
        Box(modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter)) {
            ScreenTopBar(
                title = stringResource(Res.string.store_title),
                onNavigateBack = onNavigateBack,
                height = FlTopBarCompactHeight,
            )
        }
    }

    if (offerComposer) {
        OfferComposerDialog(
            submitting = offerBusy,
            error = offerError,
            onDismiss = {
                offerComposer = false
                offerError = null
            },
            onSubmit = submit@{ title, kind, price, stock, detail, deliverable ->
                val store = cdk
                if (!setupGate.ready) {
                    offerError = setupGate.refusal
                    return@submit
                }
                if (store == null) {
                    offerError = txtOfferOffline
                    return@submit
                }
                scope.launch {
                    offerBusy = true
                    offerError = null
                    // 这一支没有码池：交付的是 `deliverable` 那一段话，一份库存换一份
                    // （`point_offer_publish`；贴码上架在下面 CDK 那一块走 `CdkStore.publish`）。
                    val listed = store.publishDeliverable(
                        title = title,
                        detail = detail,
                        price = price,
                        stock = stock,
                        kind = kind,
                        deliverable = deliverable,
                        ownerName = author,
                    )
                    offerBusy = false
                    if (listed != null) {
                        offerComposer = false
                        reloadKey++
                        platform.showMessage(txtListed)
                    } else {
                        offerError = store.lastError ?: txtOfferFailed
                    }
                }
            },
            setupGate = setupGate,
        )
    }
}

/** 商城首页的品牌横幅：让「积分」从普通列表变成有入口感的小店。 */
@Composable
private fun StoreHeroCard(
    inset: Dp,
    wallet: CdkAccount?,
    walletLoading: Boolean,
    onOpenCheckIn: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = inset, end = inset, top = 10.dp, bottom = 4.dp)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        scheme.primaryContainer.copy(alpha = 0.76f),
                        scheme.tertiaryContainer.copy(alpha = 0.46f),
                        FlSurfaceLevel.Card.colorOf(scheme),
                    ),
                ),
            )
            .border(1.dp, scheme.primary.copy(alpha = 0.16f), shape)
            .padding(horizontal = 15.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(scheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    FlGlyphIcon(glyph = FlGlyphs.star, size = 17.dp, tint = scheme.onPrimaryContainer)
                }
                Spacer(modifier = Modifier.width(9.dp))
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = stringResource(Res.string.store_hero_eyebrow),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(Res.string.store_hero_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                text = stringResource(Res.string.store_hero_hint),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(0.dp)) {
                Text(
                    text = stringResource(Res.string.store_wallet_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
                Text(
                    text = wallet?.balance?.toString() ?: if (walletLoading) "…" else "—",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = scheme.primary,
                    maxLines = 1,
                )
            }
            Button(
                onClick = onOpenCheckIn,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier.height(32.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(
                    text = if (wallet?.checkedInToday == true) {
                        stringResource(Res.string.cdk_checkin_done)
                    } else {
                        stringResource(Res.string.cdk_checkin_button, wallet?.reward ?: PointsAccount.DEFAULT_CHECK_IN_REWARD)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 钱包卡：余额、今天领没领、连签几天，以及"这些分哪来的"。
 *
 * 四个数字全从宿主那一份 [CdkAccount] 来（与下面 CDK 那一块是同一个对象），所以同一页只有一个月亮。
 * 「读不到」必须画成「读不到」：以前 `account()` 没答时这里画的是 `0`，那是假话。
 */
@Composable
private fun WalletCard(
    wallet: CdkAccount?,
    /** 第一趟还在路上：画「…」，不画「暂时读不到」。 */
    reading: Boolean,
    /** 读不到时的一句理由（边缘原话优先）。 */
    error: String?,
    /** 打开独立签到页；钱包卡本身不再直接写签到，避免和用户手动点击抢跑。 */
    onOpenCheckIn: () -> Unit,
    /** 读不到时的那枚「重试」：只重读钱包这一趟。 */
    onRetry: () -> Unit,
    inset: Dp,
) {
    val scheme = MaterialTheme.colorScheme
    // 取一份本地 val：下面 `buildString` 里要用它的字段，走智能转换比读可空更稳。
    val acct = wallet
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = inset, end = inset, top = 10.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(FlSurfaceLevel.Block.colorOf(scheme))
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (acct == null) {
                // 没读到就没有余额：说一句「暂时读不到」，不摆一个 0 出来（与 CDK 那一块同一个口径）。
                Text(
                    text = if (reading) "…" else stringResource(Res.string.store_wallet_unavailable),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!reading) {
                    Text(
                        text = error ?: stringResource(Res.string.store_check_network),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(
                    text = stringResource(Res.string.store_wallet_label),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = acct.balance.toString(),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = scheme.primary,
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(Res.string.store_points),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                Text(
                    text = buildString {
                        append(
                            if (acct.checkedInToday) {
                                stringResource(Res.string.store_wallet_checked_in, acct.reward)
                            } else {
                                stringResource(Res.string.store_wallet_not_checked_in)
                            },
                        )
                        if (acct.streak > 1) append(stringResource(Res.string.store_wallet_streak, acct.streak))
                        if (acct.earned > 0 || acct.spent > 0) {
                            append(stringResource(Res.string.store_wallet_flow, acct.earned, acct.spent))
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (acct == null) {
            // 读不到时不摆签到键：不知道今天签没签，按下去只会再换来一句「没成功」。
            if (!reading) {
                TextButton(onClick = onRetry) { Text(stringResource(Res.string.store_wallet_retry)) }
            }
        } else {
            Button(onClick = onOpenCheckIn) {
                Text(text = stringResource(Res.string.checkin_title))
            }
        }
    }
}

/**
 * 签到的回包里就有余额、连签与奖励：就地折进同一份钱包，不再拉第二遍。
 *
 * 两个数字打架，恰恰就发生在这种「签完再另外读一遍」的间隙里。`earned` / `spent` 只在没读过钱包
 * 时未知，那时卡片不画「收到/花掉」那半句，不编一个 0 出来。
 */
private fun mergeCheckIn(wallet: CdkAccount?, claim: CdkCheckIn): CdkAccount {
    val checkinPoints = when {
        claim.checkinPoints > 0L -> claim.checkinPoints
        claim.awarded > 0 -> (wallet?.checkinPoints ?: 0L) + claim.awarded
        else -> wallet?.checkinPoints ?: 0L
    }
    return CdkAccount(
        balance = claim.balance,
        earned = wallet?.earned ?: 0L,
        spent = wallet?.spent ?: 0L,
        reward = claim.reward.takeIf { it > 0 } ?: wallet?.reward ?: 10,
        checkedInToday = true,
        streak = claim.streak.takeIf { it > 0 } ?: wallet?.streak ?: 0,
        todayPoints = claim.awarded.takeIf { it > 0 } ?: wallet?.todayPoints ?: 0,
        checkinPoints = checkinPoints,
    )
}

/** 一行能点的入口：加号、标题、一句说明。 */
@Composable
private fun EntryRow(
    title: String,
    hint: String,
    inset: Dp,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = inset, end = inset, top = 10.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(FlSurfaceLevel.Block.colorOf(scheme))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(9.dp))
                .background(scheme.primary)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        ) {
            Text(text = "+", color = scheme.onPrimary, fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 一个区块的标题。 */
@Composable
private fun StoreSectionHeader(label: String, count: Int) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = scheme.onSurface,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSecondaryContainer,
            modifier = Modifier
                .clip(RoundedCornerShape(percent = 50))
                .background(scheme.secondaryContainer)
                .padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

/** 一句解释 / 空状态。 */
@Composable
private fun Note(text: String, inset: Dp) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(start = inset, end = inset, top = 8.dp, bottom = 2.dp),
    )
}

/**
 * 自己挂的一件：卖家视角。
 *
 * 排版照买家那一张商品卡（`CdkOfferCard`），但右边没有兑换键——自己挂的自己兑不了
 * （`PointOffer.buyable` 就把它挡掉了），
 * 换成一行「已进账」：挂上去之后能一眼看出这件东西值不值得补货。
 */
@Composable
private fun SellerOfferCard(
    offer: PointOffer,
    inset: Dp,
    busy: Boolean,
    onManage: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    // 改价不追溯历史订单；旧缓存没有成交总额时等服务器回包。
    val earned = offer.earned ?: 0L
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = inset, end = inset, top = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(scheme.surfaceContainerLow)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = offer.title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = offer.kindLabel,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSecondaryContainer,
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(scheme.secondaryContainer)
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(when {
                    !offer.active -> Res.string.store_unlisted
                    offer.soldOut -> Res.string.store_sold_out
                    else -> Res.string.store_listed
                }),
                style = MaterialTheme.typography.labelSmall,
                color = if (offer.active) scheme.primary else scheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(enabled = !busy && offer.mine, onClick = onManage) {
                Text(stringResource(Res.string.store_manage))
            }
        }
        Text(
            text = buildString {
                append(stringResource(Res.string.store_offer_meta, offer.price, offer.stock))
                if (offer.sold > 0) append(stringResource(Res.string.store_offer_sold_units, offer.sold))
            },
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
        )
        // 一件没换出去时不画这一行：0 积分不是"进账"，是还没开张。
        if (earned > 0) {
            Text(
                text = stringResource(Res.string.store_earned, earned),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.primary,
            )
        }
        if (offer.detail.isNotBlank()) {
            Text(
                text = offer.detail,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 我兑换过的一件：标题、价格和交付内容。 */
@Composable
private fun OrderCard(order: PointOrder, inset: Dp, onCopy: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val sellerName = order.seller.ifBlank { stringResource(Res.string.store_seller_fallback) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = inset, end = inset, top = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(scheme.surfaceContainerLow)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = order.title.ifBlank { stringResource(Res.string.store_order_fallback, order.id) },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(Res.string.store_order_price, order.price),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }
        if (order.deliverable.isNotBlank()) {
            Text(
                text = order.deliverable,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(FlSurfaceLevel.Page.raised.colorOf(scheme))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
            )
        }
        if (order.seller.isNotBlank() || order.sellerId.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PersonAvatar(
                    name = sellerName,
                    owner = order.sellerId,
                    size = 22.dp,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(Res.string.store_seller_by, sellerName),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        TextButton(onClick = onCopy, enabled = order.deliverable.isNotBlank()) {
            Text(stringResource(Res.string.store_copy_content), style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** 发布商品的表单。 */
@Composable
private fun OfferComposerDialog(
    submitting: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSubmit: (String, String, Int, Int, String, String) -> Unit,
    /** 名字与头像设过了没有：没设过上架键灰掉并说一句为什么（见 [IdentitySetup]）。 */
    setupGate: IdentitySetup = IdentitySetup.UNSET,
) {
    val kinds = offerKinds()
    val scheme = MaterialTheme.colorScheme
    var title by remember { mutableStateOf("") }
    var kindIndex by remember { mutableIntStateOf(0) }
    var price by remember { mutableStateOf("20") }
    var stock by remember { mutableStateOf("1") }
    var detail by remember { mutableStateOf("") }
    var deliverable by remember { mutableStateOf("") }

    val priceValue = price.toIntOrNull()?.coerceIn(1, 5000)
    val stockValue = stock.toIntOrNull()?.coerceIn(0, 999)
    val canSend = title.trim().isNotEmpty() && priceValue != null && stockValue != null &&
        !submitting && setupGate.ready

    CantaDialog(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.store_publish_dialog_title),
        widthFraction = WIDE_DIALOG_WIDTH,
        scrollable = true,
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
            Button(
                enabled = canSend,
                onClick = {
                    onSubmit(
                        title.trim(),
                        kinds[kindIndex].first,
                        priceValue ?: 10,
                        stockValue ?: 1,
                        detail.trim(),
                        deliverable.trim(),
                    )
                },
            ) { Text(
                    stringResource(
                        if (submitting) Res.string.store_publishing else Res.string.store_list_button,
                    ),
                ) }
        },
    ) {
        if (!setupGate.ready) {
            Text(
                text = setupGate.prompt,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.error,
            )
            Spacer(modifier = Modifier.height(6.dp))
        }
        Text(
            text = stringResource(Res.string.store_composer_note),
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))
        FlSegmentedControl(
            segments = kinds.map { FlSegment(it.first, it.second) },
            selectedIndex = kindIndex,
            onSelect = { kindIndex = it },
            insetHorizontal = 0.dp,
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = title,
            onValueChange = { title = it.take(80) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.store_field_title)) },
            placeholder = { Text(stringResource(Res.string.store_field_title_hint)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = price,
                onValueChange = { price = it.filter { ch -> ch.isDigit() }.take(4) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text(stringResource(Res.string.store_field_price)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedTextField(
                value = stock,
                onValueChange = { stock = it.filter { ch -> ch.isDigit() }.take(3) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text(stringResource(Res.string.store_field_stock)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        OutlinedTextField(
            value = detail,
            onValueChange = { detail = it.take(400) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            label = { Text(stringResource(Res.string.store_field_desc)) },
            textStyle = MaterialTheme.typography.bodySmall,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
        Spacer(modifier = Modifier.height(4.dp))
        OutlinedTextField(
            value = deliverable,
            onValueChange = { deliverable = it.take(600) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            label = { Text(stringResource(Res.string.store_field_content)) },
            placeholder = { Text(stringResource(Res.string.store_field_content_hint)) },
            textStyle = MaterialTheme.typography.bodySmall,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        )
        if (error != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(text = error, style = MaterialTheme.typography.labelSmall, color = scheme.error)
        }
    }
}
