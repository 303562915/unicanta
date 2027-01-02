package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.community.CdkAccount
import io.github.samolego.canta.data.community.CdkCode
import io.github.samolego.canta.data.community.CdkLedgerEntry
import io.github.samolego.canta.data.community.CdkRedeemResult
import io.github.samolego.canta.data.community.CdkStore
import io.github.samolego.canta.data.recommend.PointOffer
import io.github.samolego.canta.data.recommend.PointShelf
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.PersonAvatar
import io.github.samolego.canta.ui.component.WIDE_DIALOG_WIDTH
import io.github.samolego.canta.ui.fl.FlSegment
import io.github.samolego.canta.ui.fl.FlSegmentedControl
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.util.IdentitySetup
import io.github.samolego.canta.ui.component.relativeStampText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.cdk_check_network
import io.github.samolego.canta.generated.resources.cdk_checkin_awarded
import io.github.samolego.canta.generated.resources.cdk_checkin_button
import io.github.samolego.canta.generated.resources.cdk_checkin_done
import io.github.samolego.canta.generated.resources.cdk_checkin_failed
import io.github.samolego.canta.generated.resources.cdk_checkin_note
import io.github.samolego.canta.generated.resources.cdk_code_copied
import io.github.samolego.canta.generated.resources.cdk_codes_empty
import io.github.samolego.canta.generated.resources.cdk_composer_body
import io.github.samolego.canta.generated.resources.cdk_copy_code
import io.github.samolego.canta.generated.resources.cdk_empty_shelf
import io.github.samolego.canta.generated.resources.cdk_err_shelf
import io.github.samolego.canta.generated.resources.cdk_field_codes
import io.github.samolego.canta.generated.resources.cdk_field_note
import io.github.samolego.canta.generated.resources.cdk_field_note_hint
import io.github.samolego.canta.generated.resources.cdk_field_price
import io.github.samolego.canta.generated.resources.cdk_field_stock
import io.github.samolego.canta.generated.resources.cdk_field_title
import io.github.samolego.canta.generated.resources.cdk_field_title_hint
import io.github.samolego.canta.generated.resources.cdk_kind_account
import io.github.samolego.canta.generated.resources.cdk_kind_invite
import io.github.samolego.canta.generated.resources.cdk_kind_other
import io.github.samolego.canta.generated.resources.cdk_kind_sub
import io.github.samolego.canta.generated.resources.cdk_ledger_check_in
import io.github.samolego.canta.generated.resources.cdk_ledger_empty
import io.github.samolego.canta.generated.resources.cdk_ledger_other
import io.github.samolego.canta.generated.resources.cdk_ledger_redeem
import io.github.samolego.canta.generated.resources.cdk_ledger_refund
import io.github.samolego.canta.generated.resources.cdk_ledger_sold
import io.github.samolego.canta.generated.resources.cdk_ledger_title
import io.github.samolego.canta.generated.resources.cdk_list
import io.github.samolego.canta.generated.resources.cdk_listed_n
import io.github.samolego.canta.generated.resources.cdk_loading
import io.github.samolego.canta.generated.resources.cdk_mine_empty
import io.github.samolego.canta.generated.resources.cdk_no_content
import io.github.samolego.canta.generated.resources.cdk_offer_price
import io.github.samolego.canta.generated.resources.cdk_offer_sold
import io.github.samolego.canta.generated.resources.cdk_offer_stock
import io.github.samolego.canta.generated.resources.cdk_offline_note
import io.github.samolego.canta.generated.resources.cdk_offline_redeem
import io.github.samolego.canta.generated.resources.cdk_order_fallback
import io.github.samolego.canta.generated.resources.cdk_points
import io.github.samolego.canta.generated.resources.cdk_points_note
import io.github.samolego.canta.generated.resources.cdk_publish_failed
import io.github.samolego.canta.generated.resources.cdk_publish_hint
import io.github.samolego.canta.generated.resources.cdk_publish_offline
import io.github.samolego.canta.generated.resources.cdk_publish_title
import io.github.samolego.canta.generated.resources.cdk_redeem
import io.github.samolego.canta.generated.resources.cdk_sold_out
import io.github.samolego.canta.generated.resources.cdk_shop_available
import io.github.samolego.canta.generated.resources.cdk_shop_all
import io.github.samolego.canta.generated.resources.cdk_shop_sold
import io.github.samolego.canta.generated.resources.cdk_shop_empty
import io.github.samolego.canta.generated.resources.cdk_shop_published
import io.github.samolego.canta.generated.resources.cdk_shop_details
import io.github.samolego.canta.generated.resources.cdk_shop_description
import io.github.samolego.canta.generated.resources.cdk_shop_missing
import io.github.samolego.canta.generated.resources.cdk_shop_short
import io.github.samolego.canta.generated.resources.cdk_shop_confirm
import io.github.samolego.canta.generated.resources.cdk_redeem_failed_short
import io.github.samolego.canta.generated.resources.cdk_redeem_unconfirmed
import io.github.samolego.canta.generated.resources.cdk_redeem_refresh_required
import io.github.samolego.canta.generated.resources.cdk_redeem_refresh
import io.github.samolego.canta.generated.resources.cdk_redeem_reviewed_refresh
import io.github.samolego.canta.generated.resources.cdk_redeem_success
import io.github.samolego.canta.generated.resources.cdk_section_mine_codes
import io.github.samolego.canta.generated.resources.cdk_section_mine_offers
import io.github.samolego.canta.generated.resources.cdk_section_offers
import io.github.samolego.canta.generated.resources.cdk_success_body
import io.github.samolego.canta.generated.resources.cdk_success_note
import io.github.samolego.canta.generated.resources.cdk_uploading
import io.github.samolego.canta.generated.resources.cdk_yours
import io.github.samolego.canta.generated.resources.store_seller_by
import io.github.samolego.canta.generated.resources.store_seller_fallback
import io.github.samolego.canta.generated.resources.chat_got_it
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.research_invite_reward

/** 共享兑换动作的最小本地保护；UNCONFIRMED 只能由用户核对交易后手动恢复。 */
internal enum class RedeemGate { IDLE, RUNNING, REFRESHING, UNCONFIRMED }
internal enum class RedeemOutcome { ACCEPTED, REJECTED, UNCERTAIN }

internal fun canRedeem(gate: RedeemGate, hasStore: Boolean, hasIdentity: Boolean): Boolean =
    gate == RedeemGate.IDLE && hasStore && hasIdentity

internal fun gateAfterResult(outcome: RedeemOutcome): RedeemGate = when (outcome) {
    RedeemOutcome.ACCEPTED, RedeemOutcome.REJECTED -> RedeemGate.REFRESHING
    RedeemOutcome.UNCERTAIN -> RedeemGate.UNCONFIRMED
}

internal fun gateAfterCancellation(): RedeemGate = RedeemGate.UNCONFIRMED

internal fun gateAfterRefresh(
    gate: RedeemGate,
    succeeded: Boolean,
    userReviewedUnconfirmedOrder: Boolean = false,
): RedeemGate = when {
    !succeeded -> gate
    gate == RedeemGate.REFRESHING -> RedeemGate.IDLE
    gate == RedeemGate.UNCONFIRMED && userReviewedUnconfirmedOrder -> RedeemGate.IDLE
    else -> gate
}

internal data class RedeemSnapshotFence(
    val walletRevision: Int,
    val shelfRevision: Int,
    val waitForWallet: Boolean,
    val waitForShelf: Boolean,
)

internal fun hostRedeemFence(
    walletTargetRevision: Int?,
    shelfTargetRevision: Int?,
    walletRevision: Int,
    shelfRevision: Int,
): RedeemSnapshotFence = RedeemSnapshotFence(
    walletRevision = walletTargetRevision ?: walletRevision,
    shelfRevision = shelfTargetRevision ?: shelfRevision,
    waitForWallet = walletTargetRevision != null,
    waitForShelf = shelfTargetRevision != null,
)

internal fun redeemSnapshotApplied(
    fresh: PointShelf,
    currentBalance: Long?,
    currentOffers: List<PointOffer>,
    requireHostRefresh: Boolean,
    fence: RedeemSnapshotFence?,
    walletAppliedRevision: Int,
    shelfAppliedRevision: Int,
): Boolean = if (requireHostRefresh) {
    fence != null && currentBalance != null &&
        (!fence.waitForWallet || walletAppliedRevision >= fence.walletRevision) &&
        (!fence.waitForShelf || shelfAppliedRevision >= fence.shelfRevision) &&
        (fence.waitForWallet || currentBalance == fresh.balance) &&
        (fence.waitForShelf || currentOffers == fresh.offers)
} else {
    currentBalance == fresh.balance && currentOffers == fresh.offers
}

// 按账号在当前进程保留待确认状态：关闭底表、切换标签或重建该列表项都不会清除锁。
private class RedeemAttempt(val gate: RedeemGate)
private data class VerifiedRedeemSnapshot(
    val attempt: RedeemAttempt,
    val shelf: PointShelf,
    val requireHostRefresh: Boolean,
    val fence: RedeemSnapshotFence?,
)
private val pendingRedemptions = mutableStateMapOf<String, RedeemAttempt>()
private val verifiedRedemptions = mutableStateMapOf<String, VerifiedRedeemSnapshot>()

/** 这一块自己左右留 16dp：父级的 LazyColumn 不管别人的边距，子项各自留才对齐。 */
private val CdkInset = 16.dp

/** 商品类型：值 → 页面上的名字，顺序就是选择器的顺序（与后端 `point_offer_publish_codes` 的归一化一致）。 */

@Composable
private fun cdkKinds(): List<Pair<String, String>> = listOf(
    "airport" to stringResource(Res.string.cdk_kind_sub),
    "invite" to stringResource(Res.string.cdk_kind_invite),
    "account" to stringResource(Res.string.cdk_kind_account),
    "other" to stringResource(Res.string.cdk_kind_other),
)

/** 粘贴框最多收多少字符：200 条 × 600 字符的正文，多出来的直接截掉，免得一个手滑粘进一整本书。 */
private const val CDK_PASTE_LIMIT = 40_000

/** 这一块在商城页被拆到三个 tab 里：货架归「商城商品」、我的码归「我的兑换」、发布归「我发布的」。 */
internal enum class CdkPane {
    /** 两侧都画（默认）：老布局，一块里从余额到「我的码」全有。 */
    ALL,
    /** 只画发布侧：贴一批码上架的入口、我挂的码。 */
    MINE,
    /** 只画货架侧：可兑换的码（不含我的码）。 */
    SHOP,
    /** 只画我的码：换到手的码，买家侧的东西。 */
    REDEEMED,
}

/**
 * CDK 兑换中心：把"一批码"当成商品卖的那一块。
 *
 * 它与积分商城的分工：商城那一条的交付内容是一段固定的话（网站链接、群号），一份卖一次；这里
 * 的交付内容是一串**互不相同**的码，卖一份就从池子里取走一个，取走的码只属于买家。所以这一块
 * 自己有一份"我的码"，商城那边只有订单。
 *
 * 现在它不再只有「四段排下来」这一种形态：商城页把它拆成三个 tab（「商城商品」/「我的兑换」/
 * 「我发布的」），这一块按 [pane] 画其中一侧，或者两侧都画（老布局）。为什么拆——三边关心的事
 * 不一样：卖家关心"我挂的码卖出去几个"，买家关心"现在有什么能换"和"我换到手了什么"。原来一整坨
 * 塞在列表里，买家要滑过自己的上架记录才看得到货架，又要滑过整排别人的码才看得到自己的码。
 *
 * 各段与 [pane] 的对应（每一段都是本文件里的一个私有 composable，不复制粘贴）：
 *
 *  1. **余额 + 签到** [CdkBalanceBar]——[CdkPane.ALL] 画整条；[CdkPane.SHOP] 只在没有宿主钱包时
 *     画签到那半条（`showBalance = false`）。签到 +10；兑换扣买家的分、全额进卖家账（平台不抽成）。
 *     商城页现在的做法是**宿主持有钱包**：顶上 `WalletCard` 读一次 `CdkStore.account()`，把同一份
 *     [CdkAccount] 传进来（[wallet]），这一块只借那份余额给「分够不够」用，**不再自己发一趟、
 *     也不画第二枚签到键**。以前两边各读一遍、各画一个数字，同一页就出现两个余额。
 *  2. **发布码** [CdkEntryRow] + `publishNote`——`ALL` 与 [CdkPane.MINE]。
 *  3. **可兑换的码**——`ALL` 与 [CdkPane.SHOP]；`SHOP` 里只列别人挂的（`offers.filter { !it.mine }`），
 *     自己挂的归「我发布的」那一栏，不在两处重复出现。
 *  4. **我挂的码**（卖家视角，`CdkOfferCard` 会显示「你的」和「剩 N 个 · 已兑 M」）——只看 [CdkPane.MINE]。
 *  5. **我的码**——`ALL` 与 [CdkPane.REDEEMED]（换到手的码是买家侧的东西）；[CdkPane.MINE] 不画。
 *  6. **积分明细** [CdkLedgerRow]——`ALL` 与 [CdkPane.REDEEMED]，紧跟在「我的码」后面：余额只是
 *     `sum(delta)` 一个数，这一栏给的是那些 delta 本身（签到 +10、兑换 -N、卖出 +N、退回 +N）。
 *
 * 数据拉取**不分侧**：余额 / 我的码 / 积分明细一次都拉；货架在商城页由宿主传入（`shelfOffers`），
 * 不再重复请求 `/point-offers`。商城页两个 tab 里的这一块用的是同一个 item key（`cdk`），切 tab 时
 * 组合被复用、`remember` 与这段 `LaunchedEffect` 都不会重跑；真按 pane 做条件拉取，切过去的那一侧
 * 就只剩一份没拉过的空表。
 *
 * 这一块**不带滚动容器**：它按设计是放进父级列表里的一个 item（`RecommendationsAirportTab` 的
 * LazyColumn 或任何 `Column(verticalScroll)`），自带 LazyColumn 会在别人的无限高约束下直接崩。
 *
 * @param store 数据层；null 时只显示一句说明，不装作有数据。
 * @param platform 用来提示和复制。
 * @param author 署名，[authorId] 为空时当身份用（与推荐页那一块同一套规则）。
 * @param authorId 身份码：积分、上架、兑换都挂在它上面。
 * @param pane 画哪一侧：`ALL` 老布局一块全有（默认，兼容只有一栏的调用点）、`MINE` 发布侧、
 *   `SHOP` 兑换侧。参数**追加在末尾**（`setupGate` 之后），调用点一律用命名参数，所以位置不影响
 *   已有的调用。
 */
@OptIn(ExperimentalTime::class)
@Composable
internal fun CdkCenterSection(
    store: CdkStore?,
    platform: CantaPlatform,
    author: String,
    authorId: String,
    modifier: Modifier = Modifier,
    /** 名字与头像设过了没有：没设过能兑换、能看余额，但上架不了新码（见 [IdentitySetup]）。 */
    setupGate: IdentitySetup = IdentitySetup.UNSET,
    /** 画哪一侧：商城页两个 tab 各传一侧（见 [CdkPane]）。默认 [CdkPane.ALL] 即老布局。 */
    pane: CdkPane = CdkPane.ALL,
    /**
     * 宿主已经有一份钱包（商城页顶上的 `WalletCard`）：给了就共用它——这一块不再自己读
     * `points_account`，也不画签到键（整页只留宿主那一枚）。
     */
    wallet: CdkAccount? = null,
    /** 宿主当前钱包请求编号与最近一次成功应用编号分开，避免旧在途请求误解锁。 */
    walletRequestedRevision: Int = 0,
    walletAppliedRevision: Int = 0,
    /** 兑换成功之后让宿主把同一份钱包刷一次：余额是同一个数，不能一边扣了另一边还停在旧值。 */
    onWalletChanged: (() -> Int)? = null,
    /**
     * 宿主已经有一份货架（商城页的 `StoreSnapshot`）：给了就不再自己请求 `/point-offers`，
     * 避免同一屏发两条一样的请求，也保证货架与商城首页始终是同一份数据。
     */
    shelfOffers: List<PointOffer>? = null,
    /** 宿主货架请求与成功应用编号分开，避免旧请求回包满足本次核验围栏。 */
    shelfRequestedRevision: Int = 0,
    shelfAppliedRevision: Int = 0,
    /** 宿主货架是否正在加载（仅传了 [shelfOffers] 时生效）。 */
    shelfLoading: Boolean = false,
    /** 宿主货架读不到时的理由（仅传了 [shelfOffers] 时生效）。 */
    shelfError: String? = null,
    /** 上架 / 兑换成功后通知宿主重新拉一次货架。 */
    onShelfChanged: (() -> Int)? = null,
    /** 宿主下拉刷新时递增；变化后重拉我的码与积分明细。 */
    refreshKey: Int = 0,
    sellerCard: (@Composable (PointOffer) -> Unit)? = null,
    sellerOffers: List<PointOffer>? = null,
) {
    val txtOfflineNote = stringResource(Res.string.cdk_offline_note)
    val who = remember(authorId, author) { authorId.ifEmpty { author } }
    val scope = rememberCoroutineScope()
    // 下面这些提示在回调 / 协程里赋值，那里读不了 stringResource，先在这里取好。
    val txtErrShelf = stringResource(Res.string.cdk_err_shelf)
    val txtOfflineRedeem = stringResource(Res.string.cdk_offline_redeem)
    val txtRedeemUnconfirmed = stringResource(Res.string.cdk_redeem_unconfirmed)
    val txtRedeemRefreshRequired = stringResource(Res.string.cdk_redeem_refresh_required)
    val txtRedeemRefresh = stringResource(Res.string.cdk_redeem_refresh)
    val txtRedeemReviewedRefresh = stringResource(Res.string.cdk_redeem_reviewed_refresh)
    val txtCheckNetwork = stringResource(Res.string.cdk_check_network)
    val txtRedeemFailedShort = stringResource(Res.string.cdk_redeem_failed_short)
    val txtCodeCopied = stringResource(Res.string.cdk_code_copied)
    val txtPublishOffline = stringResource(Res.string.cdk_publish_offline)
    val txtPublishFailed = stringResource(Res.string.cdk_publish_failed)
    val txtListedN = stringResource(Res.string.cdk_listed_n)
    val txtCheckInFailed = stringResource(Res.string.cdk_checkin_failed)
    val txtCheckInAwarded = stringResource(Res.string.cdk_checkin_awarded)

    /** 宿主领着钱包（商城页顶上的 `WalletCard`）：这一块只借余额，不读、不画签到。 */
    val hosted = onWalletChanged != null

    var balance by remember(store) { mutableStateOf<Long?>(null) }
    /** 今天签过没有：初值来自 `account()` 的 `checked_in_today`，签完就地变 true（不用重量一遍）。 */
    var checkedIn by remember(store) { mutableStateOf(false) }
    /** 一次签到给多少分：按钮上的「+N」用它；后端没写就用 10。 */
    var reward by remember(store) { mutableIntStateOf(10) }
    var checkInBusy by remember { mutableStateOf(false) }
    var offers by remember(store) { mutableStateOf<List<PointOffer>>(emptyList()) }
    var codes by remember(store) { mutableStateOf<List<CdkCode>>(emptyList()) }
    /** 积分流水（`/api/v1/point-ledger`）：余额下面那一段明细，最近的在前面。 */
    var ledgerEntries by remember(store) { mutableStateOf<List<CdkLedgerEntry>>(emptyList()) }
    var loading by remember(store) { mutableStateOf(true) }
    var error by remember(store) { mutableStateOf<String?>(null) }
    var verificationBusy by remember(who, store) { mutableStateOf(false) }
    var redeemRevision by remember(who) { mutableIntStateOf(0) }
    /** 换一次、贴一批之后 +1：只有它变了才重新拉。 */
    var reloadKey by remember(store) { mutableIntStateOf(0) }
    /** 正在进行的那一件事：`publish` / `redeem:<id>`。商品和各种 id 各从 1 起，不能共用一个数字。 */
    var busyKey by remember { mutableStateOf<String?>(null) }
    var composer by remember { mutableStateOf(false) }
    var publishError by remember { mutableStateOf<String?>(null) }
    /** 上架成功后留在标题下面的一句话：「已上架 N 个码」。 */
    var publishNote by remember { mutableStateOf<String?>(null) }
    var redeemed by remember { mutableStateOf<CdkRedeemResult?>(null) }
    /** 「分够不够」用的那一个数：宿主那份优先，没宿主才用自己读的。null = 不知道（不画成 0）。 */
    val shownBalance: Long? = if (hosted) wallet?.balance else balance
    val externalShelf = shelfOffers != null
    val displayOffers = shelfOffers ?: offers
    val offersLoading = if (externalShelf) shelfLoading else loading
    val offersError = if (externalShelf) shelfError else error
    val pending = pendingRedemptions[who]
    val gate = pending?.gate ?: RedeemGate.IDLE
    val verifiedSnapshot = verifiedRedemptions[who]
    // 宿主的回调只通知刷新，加载结束也可能是失败。只有按钮实际读到核验数据，才结束门闩。
    LaunchedEffect(who, verifiedSnapshot, shownBalance, displayOffers, walletAppliedRevision, shelfAppliedRevision) {
        val verified = verifiedSnapshot ?: return@LaunchedEffect
        if (pendingRedemptions[who] === verified.attempt && verifiedRedemptions[who] === verified &&
            redeemSnapshotApplied(
                verified.shelf,
                shownBalance,
                displayOffers,
                verified.requireHostRefresh,
                verified.fence,
                walletAppliedRevision,
                shelfAppliedRevision,
            )
        ) {
            verifiedRedemptions.remove(who)
            pendingRedemptions.remove(who)
        }
    }

    val latestOffers by rememberUpdatedState(displayOffers)
    val latestBalance by rememberUpdatedState(shownBalance)
    val redeemEnabled = busyKey == null && canRedeem(gate, store != null, who.isNotEmpty())

    LaunchedEffect(store, who, reloadKey, refreshKey) {
        val revision = redeemRevision
        try {
            val s = store
            if (s == null) {
                loading = false
                return@LaunchedEffect
            }
            if (!externalShelf && offers.isEmpty()) loading = true
            // 余额与「今天签过没有」一次拿到：`points_account` 两条都在回包里。
            // 宿主已经有这份钱包时不再发这一趟：同一页发两遍同样的请求，只换来两个可能不同步的数字。
            if (!hosted) {
                s.account()?.let { account ->
                    if (revision == redeemRevision && pendingRedemptions[who] == null) balance = account.balance
                    checkedIn = account.checkedInToday
                    if (account.reward > 0) reward = account.reward
                }
            }
            if (!externalShelf && pendingRedemptions[who] == null) {
                val shelf = s.offers()
                if (revision == redeemRevision && pendingRedemptions[who] == null) {
                    if (shelf != null) {
                        offers = shelf
                        error = null
                    } else {
                        error = s.lastError ?: txtErrShelf
                    }
                }
            }
            // 码只增不减（后端不会把取走的码收回去），所以这一趟没拉到东西时不要把已经画出来的擦掉。
            val mine = s.myCodes()
            if (mine.isNotEmpty()) codes = mine
            // 积分明细（这一轮新加的读路由）：同一个口径 —— 空表不改已经画出来的那份。
            val history = s.ledger()
            if (history.isNotEmpty()) ledgerEntries = history
        } finally {
            loading = false
        }
    }

    fun refreshRedeemViews() {
        reloadKey++
        onWalletChanged?.invoke()
        onShelfChanged?.invoke()
    }

    suspend fun verifyRedeemSnapshot(s: CdkStore, attempt: RedeemAttempt, reviewed: Boolean = false) {
        if (verificationBusy || pendingRedemptions[who] !== attempt) return
        // A fresh verification supersedes any earlier snapshot immediately; cancellation or a
        // failed second read must never leave the earlier one eligible to unlock this gate.
        verifiedRedemptions.remove(who)
        verificationBusy = true
        var refreshStarted = false
        try {
            val fresh = try {
                s.shelf()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (pendingRedemptions[who] !== attempt) return
            val next = gateAfterRefresh(attempt.gate, succeeded = fresh != null, userReviewedUnconfirmedOrder = reviewed)
            if (fresh == null || next != RedeemGate.IDLE) {
                verifiedRedemptions.remove(who)
                platform.showMessage(if (attempt.gate == RedeemGate.UNCONFIRMED) txtRedeemUnconfirmed else txtRedeemRefreshRequired)
                return
            }
            val requireHostRefresh = externalShelf
            val fence = if (requireHostRefresh) {
                refreshStarted = true
                reloadKey++
                val walletTarget = onWalletChanged?.invoke()
                val shelfTarget = onShelfChanged?.invoke()
                hostRedeemFence(walletTarget, shelfTarget, walletAppliedRevision, shelfAppliedRevision)
            } else null
            verifiedRedemptions[who] = VerifiedRedeemSnapshot(attempt, fresh, requireHostRefresh, fence)
            if (!hosted) balance = fresh.balance
            if (!externalShelf) {
                offers = fresh.offers
                error = null
            }
        } finally {
            verificationBusy = false
            if (!refreshStarted) refreshRedeemViews()
        }
    }

    val refreshRedeem: () -> Unit = refresh@{
        val s = store ?: return@refresh
        val attempt = pending ?: return@refresh
        if (pendingRedemptions[who] !== attempt) return@refresh
        if (attempt.gate != RedeemGate.REFRESHING && attempt.gate != RedeemGate.UNCONFIRMED) return@refresh
        scope.launch {
            verifyRedeemSnapshot(
                s,
                attempt,
                reviewed = attempt.gate == RedeemGate.UNCONFIRMED,
            )
        }
    }
    val recoveryMessage = when (gate) {
        RedeemGate.REFRESHING -> txtRedeemRefreshRequired
        RedeemGate.UNCONFIRMED -> txtRedeemUnconfirmed
        else -> null
    }
    val recoveryLabel = if (gate == RedeemGate.UNCONFIRMED) {
        txtRedeemReviewedRefresh
    } else {
        txtRedeemRefresh
    }

    var detailId by remember(who, pane) { mutableStateOf<Long?>(null) }
    val redeem: (PointOffer) -> Unit = redeem@{ offer ->
        val s = store
        if (s == null) {
            platform.showMessage(txtOfflineRedeem)
            return@redeem
        }
        val currentGate = pendingRedemptions[who]?.gate ?: RedeemGate.IDLE
        if (busyKey != null || !canRedeem(currentGate, hasStore = true, hasIdentity = who.isNotEmpty())) return@redeem
        val current = latestOffers.firstOrNull { it.id == offer.id } ?: return@redeem
        if (current != offer || !current.buyable || current.depleted) return@redeem
        if (pane == CdkPane.SHOP && latestBalance?.let { it < current.price } == true) return@redeem
        val running = RedeemAttempt(RedeemGate.RUNNING)
        pendingRedemptions[who] = running
        redeemRevision++
        busyKey = "redeem:${offer.id}"
        // 即使在调度前离开页面，也先进入 try/finally，确保未确认请求不会恢复成可兑换。
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val result = try {
                    s.redeem(current.id, current.price)
                } catch (e: CancellationException) {
                    pendingRedemptions[who] = RedeemAttempt(gateAfterCancellation())
                    platform.showMessage(txtRedeemUnconfirmed)
                    throw e
                } catch (_: Exception) {
                    null
                }
                val outcome = when {
                    result == null -> RedeemOutcome.UNCERTAIN
                    result.ok -> RedeemOutcome.ACCEPTED
                    else -> RedeemOutcome.REJECTED
                }
                val attempt = RedeemAttempt(gateAfterResult(outcome))
                pendingRedemptions[who] = attempt
                when {
                    result == null -> {
                        platform.showMessage(txtRedeemUnconfirmed)
                        refreshRedeemViews()
                    }
                    else -> {
                        if (result.ok) {
                            detailId = null
                            redeemed = result
                        } else {
                            platform.showMessage(result.error.ifBlank { txtRedeemFailedShort })
                        }
                        verifyRedeemSnapshot(s, attempt)
                    }
                }
            } finally {
                if (pendingRedemptions[who] === running) {
                    pendingRedemptions[who] = RedeemAttempt(gateAfterCancellation())
                    platform.showMessage(txtRedeemUnconfirmed)
                    refreshRedeemViews()
                }
                busyKey = null
            }
        }
    }

    // 签到：余额条上那枚按钮。回包 `already` 时不算错、也不提示加分，只把按钮换成「今天已签」。
    val checkIn: () -> Unit = checkIn@{
        val s = store
        if (s == null) {
            platform.showMessage(txtOfflineNote)
            return@checkIn
        }
        if (checkInBusy) return@checkIn
        checkInBusy = true
        scope.launch {
            val result = s.checkIn()
            checkInBusy = false
            when {
                result == null ->
                    platform.showMessage(txtCheckInFailed.replace("%1\$s", s.lastError ?: txtCheckNetwork))

                // 今天以前就签过：一分没加，按钮照样变「今天已签」，但不谎报「+10」。
                result.already -> {
                    checkedIn = true
                    balance = result.balance
                }

                else -> {
                    checkedIn = true
                    balance = result.balance
                    platform.showMessage(txtCheckInAwarded.replace("%1\$d", result.awarded.toString()))
                }
            }
        }
    }

    // 「我发布的」那一栏：自己挂的（卖家视角，卡上显示「你的」「已兑 N」）。
    // 「商城商品」那一栏：只列别人挂的——自己挂的归发布侧，不在两处重复出现。
    val mineOffers = sellerOffers ?: displayOffers.filter { it.mine }

    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = CdkInset),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 余额 + 签到：老布局整条；商城页那一侧不画了——余额与签到键都在顶上那张 WalletCard 上，
        // 宿主传了 [wallet] 就说明那里已经有（同一份）。这一块再画一次就是两个数字、两枚签到键。
        if (!hosted && (pane == CdkPane.ALL || pane == CdkPane.SHOP)) {
            CdkBalanceBar(
                balance = balance ?: 0L,
                loading = loading && balance == null,
                showBalance = pane == CdkPane.ALL,
                checkedIn = checkedIn,
                checkInBusy = checkInBusy,
                reward = reward,
                onCheckIn = checkIn,
            )
        }

        if (pane == CdkPane.ALL || pane == CdkPane.MINE) {
            CdkEntryRow(
                title = stringResource(Res.string.cdk_publish_title),
                hint = stringResource(Res.string.cdk_publish_hint),
                onClick = {
                    publishError = null
                    composer = true
                },
            )

            publishNote?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        if (pane == CdkPane.ALL || pane == CdkPane.SHOP) {
            val shop = pane == CdkPane.SHOP
            recoveryMessage?.let { message ->
                CdkRedeemRecovery(message, recoveryLabel, store != null && !verificationBusy, refreshRedeem)
            }
            var filter by rememberSaveable(who) { mutableIntStateOf(0) }
            val shelf = if (shop) displayOffers.filter { it.active && !it.mine } else displayOffers
            val visibleOffers = when {
                !shop || filter == 1 -> shelf
                filter == 2 -> shelf.filter { it.depleted }
                else -> shelf.filterNot { it.depleted }
            }
            if (shop) {
                FlSegmentedControl(
                    segments = listOf(
                        FlSegment("available", stringResource(Res.string.cdk_shop_available)),
                        FlSegment("all", stringResource(Res.string.cdk_shop_all)),
                        FlSegment("sold", stringResource(Res.string.cdk_shop_sold)),
                    ),
                    selectedIndex = filter,
                    onSelect = { filter = it },
                    insetHorizontal = 0.dp,
                    verticalPadding = 4.dp,
                )
            } else {
                CdkSectionHeader(label = stringResource(Res.string.cdk_section_offers), count = visibleOffers.size)
            }
            when {
                offersLoading && visibleOffers.isEmpty() -> CdkLoadingRow()
                visibleOffers.isEmpty() -> CdkNote(
                    when {
                        store == null -> txtOfflineNote
                        offersError != null -> offersError
                        shelf.isNotEmpty() -> stringResource(Res.string.cdk_shop_empty)
                        else -> stringResource(Res.string.cdk_empty_shelf)
                    },
                )
                else -> {
                    // 一份时钟供整页共用，刷新时间不重新请求货架。
                    var now by remember { mutableStateOf(Clock.System.now()) }
                    LaunchedEffect(Unit) {
                        while (true) {
                            delay(60_000L)
                            now = Clock.System.now()
                        }
                    }
                    visibleOffers.forEach { offer ->
                        if (shop) {
                            CdkOfferCard(offer, shownBalance, now, onOpen = { detailId = offer.id })
                        } else {
                            CdkOfferCard(
                                offer = offer,
                                balance = shownBalance,
                                now = now,
                                busy = busyKey == "redeem:${offer.id}",
                                canAct = redeemEnabled,
                                onRedeem = { redeem(offer) },
                            )
                        }
                    }
                    // 按 ID 读取最新库存和价格，不保留点击时的旧商品快照。
                    visibleOffers.firstOrNull { it.id == detailId }?.let { offer ->
                        CdkOfferDetailSheet(
                            offer = offer,
                            balance = shownBalance,
                            now = now,
                            canAct = redeemEnabled,
                            recoveryMessage = recoveryMessage,
                            recoveryLabel = recoveryLabel,
                            canRefresh = store != null && !verificationBusy,
                            onRefresh = refreshRedeem,
                            busy = busyKey == "redeem:${offer.id}",
                            onDismiss = { detailId = null },
                            onRedeem = { redeem(offer) },
                        )
                    }
                }
            }
            LaunchedEffect(detailId, visibleOffers) {
                if (detailId != null && visibleOffers.none { it.id == detailId }) detailId = null
            }
        }

        // 换到手的码是买家侧的东西：老布局归兑换侧，商城页单独给「我的兑换」那一栏。
        if (pane == CdkPane.ALL || pane == CdkPane.REDEEMED) {
            CdkSectionHeader(label = stringResource(Res.string.cdk_section_mine_codes), count = codes.size)

            if (codes.isEmpty()) {
                CdkNote(text = stringResource(Res.string.cdk_codes_empty))
            } else {
                codes.forEach { code ->
                    CdkCodeRow(
                        code = code,
                        onCopy = {
                            platform.copyToClipboard(code.code)
                            platform.showMessage(txtCodeCopied)
                        },
                    )
                }
            }
        }

        // 积分明细：余额只是 `sum(delta)` 一个数，这一栏给的是那些 delta 本身（签到 / 兑换 / 卖出 /
        // 退回）。和「我的码」同一侧（买家视角）：换到了什么、扣了多少，一屏里对得上。
        // 这一段是这一轮新接的读路由（`/api/v1/point-ledger`），最多 100 条，最近的在前面。
        if (pane == CdkPane.ALL || pane == CdkPane.REDEEMED) {
            CdkSectionHeader(label = stringResource(Res.string.cdk_ledger_title), count = ledgerEntries.size)

            if (ledgerEntries.isEmpty()) {
                CdkNote(text = stringResource(Res.string.cdk_ledger_empty))
            } else {
                ledgerEntries.forEach { entry -> CdkLedgerRow(entry = entry) }
            }
        }

        // 发布侧的「我挂的码」：卖家视角，同一张 CdkOfferCard 会画出「你的」和「剩 N 个 · 已兑 M」。
        if (pane == CdkPane.MINE) {
            CdkSectionHeader(label = stringResource(Res.string.cdk_section_mine_offers), count = mineOffers.size)

            when {
                mineOffers.isEmpty() && offersLoading -> CdkLoadingRow()

                // 发布侧不接 error：这里没有"货架没拉到"这回事，免得同一句话在两个 tab 各出现一遍。
                mineOffers.isEmpty() -> CdkNote(
                    text = stringResource(Res.string.cdk_mine_empty),
                )

                else -> mineOffers.forEach { offer ->
                    if (sellerCard != null) sellerCard(offer) else CdkOfferCard(offer, shownBalance, Clock.System.now())
                }
            }
        }
    }

    if (composer) {
        CdkPublishDialog(
            submitting = busyKey == "publish",
            error = publishError,
            onDismiss = {
                composer = false
                publishError = null
            },
            onSubmit = submit@{ title, detail, price, codesText, kind ->
                val s = store
                if (!setupGate.ready) {
                    publishError = setupGate.refusal
                    return@submit
                }
                if (s == null) {
                    publishError = txtPublishOffline
                    return@submit
                }
                if (busyKey != null) return@submit
                busyKey = "publish"
                publishError = null
                scope.launch {
                    val result = s.publish(
                        title = title,
                        detail = detail,
                        price = price,
                        codes = codesText,
                        kind = kind,
                        ownerName = author,
                    )
                    busyKey = null
                    if (result == null) {
                        publishError = s.lastError ?: txtPublishFailed
                    } else {
                        composer = false
                        publishNote = txtListedN.replace("%1\$d", result.codes.toString())
                        platform.showMessage(txtListedN.replace("%1\$d", result.codes.toString()))
                        reloadKey++
                        onShelfChanged?.invoke()
                    }
                }
            },
            setupGate = setupGate,
        )
    }

    redeemed?.let { result ->
        CdkRedeemDialog(
            result = result,
            onDismiss = { redeemed = null },
            onCopy = {
                platform.copyToClipboard(result.code)
                platform.showMessage(txtCodeCopied)
            },
        )
    }
}

/** 余额条：数字、单位、这一套积分怎么转的一句话，和「签到」那一枚按钮。 */
@Composable
private fun CdkBalanceBar(
    balance: Long,
    loading: Boolean,
    /** 画不画那个数字：[CdkPane.SHOP] 只在没有宿主钱包时才画（那种形态下这一块自己读、自己签）。 */
    showBalance: Boolean,
    /** 今天签过了没有：按钮据此变「今天已签」并灰掉。 */
    checkedIn: Boolean,
    checkInBusy: Boolean,
    /** 一天多少分，按钮上的「+N」。 */
    reward: Int,
    onCheckIn: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(FlSurfaceLevel.Block.colorOf(scheme))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (showBalance) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = balance.toString(),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = scheme.primary,
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(Res.string.cdk_points),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                Text(
                    text = stringResource(Res.string.cdk_points_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(
                    text = stringResource(Res.string.cdk_checkin_note, reward),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (loading) {
            Spacer(modifier = Modifier.width(8.dp))
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        } else {
            Spacer(modifier = Modifier.width(8.dp))
            // 签到失败要让人知道结果（项目约定：该让用户知道的结果弹 toast，不是只写日志），
            // 所以这里只负责开关，提示在 [CdkCenterSection] 的 `checkIn` 里。
            Button(onClick = onCheckIn, enabled = !checkInBusy && !checkedIn) {
                Text(
                    when {
                        checkedIn -> stringResource(Res.string.cdk_checkin_done)
                        checkInBusy -> "…"
                        else -> stringResource(Res.string.cdk_checkin_button, reward)
                    },
                )
            }
        }
    }
}

/** 一行能点的入口：加号、标题、一句说明（与机场那一块的入口同一副样子，组件是这里自己的）。 */
@Composable
private fun CdkEntryRow(title: String, hint: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(FlSurfaceLevel.Block.colorOf(scheme))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(scheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "+", color = scheme.onPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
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

/** 一个区块的标题：名字 + 条数。 */
@Composable
private fun CdkSectionHeader(label: String, count: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 一句解释 / 空状态。 */
@Composable
private fun CdkNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
    )
}

/** 第一次拉货架时的一行转圈：不占满屏，父级列表还在它上下画别的东西。 */
@Composable
private fun CdkLoadingRow() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(Res.string.cdk_loading),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val PointOffer.depleted: Boolean get() = soldOut || stock <= 0

@Composable
private fun CdkOfferCard(
    offer: PointOffer,
    balance: Long?,
    now: Instant,
    busy: Boolean = false,
    canAct: Boolean = false,
    onRedeem: (() -> Unit)? = null,
    onOpen: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    val action = stringResource(Res.string.cdk_shop_details)
    Column(
        modifier = Modifier.fillMaxWidth().clip(shape).background(scheme.surfaceContainerLow)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.34f), shape)
            .then(if (onOpen == null) Modifier else Modifier.clickable(onClickLabel = action, role = Role.Button, onClick = onOpen))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OfferSummary(offer, balance, now, expanded = false)
        if (onOpen == null && offer.detail.isNotBlank()) {
            Text(
                offer.detail,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            onOpen != null -> Text(
                action + "  ›", style = MaterialTheme.typography.labelLarge, color = scheme.primary,
                modifier = Modifier.align(Alignment.End),
            )
            onRedeem != null && offer.buyable && !offer.depleted -> CdkRedeemButton(
                text = stringResource(if (busy) Res.string.cdk_loading else Res.string.cdk_redeem),
                enabled = canAct && !busy,
                onClick = onRedeem,
            )
        }
    }
}

@Composable
private fun OfferSummary(offer: PointOffer, balance: Long?, now: Instant, expanded: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val kind = cdkKinds().firstOrNull { it.first == offer.kind.lowercase() }?.second
        ?: stringResource(Res.string.cdk_kind_other)
    val status = when {
        offer.mine -> stringResource(Res.string.cdk_yours)
        offer.depleted -> stringResource(Res.string.cdk_shop_sold)
        !offer.active -> stringResource(Res.string.cdk_sold_out)
        else -> stringResource(Res.string.cdk_shop_available)
    }
    Text(
        "$kind · $status", style = MaterialTheme.typography.labelMedium,
        color = scheme.onSecondaryContainer,
        modifier = Modifier.background(scheme.secondaryContainer, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
    Text(
        offer.title, fontWeight = FontWeight.Bold,
        style = if (expanded) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
        maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
    )
    val price = stringResource(Res.string.cdk_offer_price, offer.price)
    val stock = stringResource(Res.string.cdk_offer_stock, offer.stock.coerceAtLeast(0))
    val sold = stringResource(Res.string.cdk_offer_sold, offer.sold)
    Text(price + stock + sold, style = MaterialTheme.typography.labelLarge,
        color = if (offer.buyable && balance != null && balance < offer.price) scheme.error else scheme.primary)
    val seller = offer.seller.ifBlank { stringResource(Res.string.store_seller_fallback) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PersonAvatar(name = seller, owner = offer.sellerId, size = 28.dp)
        Column(Modifier.weight(1f)) {
            Text(stringResource(Res.string.store_seller_by, seller), style = MaterialTheme.typography.bodySmall,
                maxLines = if (expanded) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
            if (offer.createdAt.isNotBlank()) {
                Text(
                    stringResource(Res.string.cdk_shop_published, relativeStampText(offer.createdAt, now)),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CdkOfferDetailSheet(
    offer: PointOffer,
    balance: Long?,
    now: Instant,
    canAct: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onRedeem: () -> Unit,
    recoveryMessage: String?,
    recoveryLabel: String,
    canRefresh: Boolean,
    onRefresh: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = scheme.surface,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OfferSummary(offer, balance, now, expanded = true)
            Text(stringResource(Res.string.cdk_shop_description), style = MaterialTheme.typography.titleSmall)
            Text(
                offer.detail.ifBlank { stringResource(Res.string.cdk_shop_missing) },
                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().background(scheme.surfaceContainerLow, RoundedCornerShape(16.dp))
                    .padding(16.dp),
            )
        }
        if (recoveryMessage != null) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                CdkRedeemRecovery(recoveryMessage, recoveryLabel, canRefresh, onRefresh)
            }
        }
        val short = balance != null && balance < offer.price
        Button(
            onClick = onRedeem,
            enabled = canAct && offer.buyable && !offer.depleted && !short && !busy,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            when {
                busy -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                offer.mine -> Text(stringResource(Res.string.cdk_yours))
                !offer.buyable || offer.depleted -> Text(stringResource(Res.string.cdk_shop_sold))
                short -> Text(stringResource(Res.string.cdk_shop_short))
                else -> Text(stringResource(Res.string.cdk_shop_confirm, offer.price))
            }
        }
    }
}

@Composable
private fun CdkRedeemRecovery(message: String, action: String, enabled: Boolean, onRefresh: () -> Unit) {
    CdkNote(message)
    TextButton(onClick = onRefresh, enabled = enabled) { Text(action) }
}

/** Legacy ALL pane keeps its inline redemption action. */
@Composable
private fun CdkRedeemButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(percent = 50))
            .background(if (enabled) scheme.primary else scheme.surfaceContainerHighest)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) scheme.onPrimary else scheme.onSurfaceVariant,
        )
    }
}

/** 积分明细的一行：原因 + 日期在左，进账 / 花出去的数字在右（进账用主色，花出去用报错色）。 */
@Composable
private fun CdkLedgerRow(entry: CdkLedgerEntry) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainerLow)
            .padding(horizontal = 11.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = ledgerReasonLabel(entry.reason),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (entry.delta > 0) "+${entry.delta}" else entry.delta.toString(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (entry.delta > 0) scheme.primary else scheme.error,
            )
        }
        if (entry.createdAt.isNotBlank()) {
            Text(
                // 后端盖的是 UTC 的时间戳，只取日期：到秒的 UTC 在中文界面上会被读成本地时间
                // （与 `CdkCodeRow` 同一口径）。
                text = entry.createdAt.take(10),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 原因码 → 页面上的一句话。
 *
 * 认不出来的码**原样显示**：后端以后加了新原因（比如运营发放），页面不该只剩一行空白 ——
 * 明文的 `gift_xxx` 至少能让人对上账。
 */
@Composable
private fun ledgerReasonLabel(reason: String): String = when (reason) {
    "check_in" -> stringResource(Res.string.cdk_ledger_check_in)
    "research_invite" -> stringResource(Res.string.research_invite_reward)
    "redeem" -> stringResource(Res.string.cdk_ledger_redeem)
    "sold" -> stringResource(Res.string.cdk_ledger_sold)
    "refund" -> stringResource(Res.string.cdk_ledger_refund)
    "grant" -> stringResource(Res.string.cdk_ledger_other)
    else -> reason.ifBlank { stringResource(Res.string.cdk_ledger_other) }
}

/** 我的一个码：标题 + 取走的日子，码文本本身点一下就复制。 */
@Composable
private fun CdkCodeRow(code: CdkCode, onCopy: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainerLow)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = code.title.ifBlank { stringResource(Res.string.cdk_order_fallback, code.id) },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (code.takenAt.isNotBlank()) {
                Text(
                    // 后端盖的是 UTC 的时间戳，只取日期：到秒的 UTC 在中文界面上会被读成本地时间。
                    text = code.takenAt.take(10),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        Text(
            text = code.code,
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(FlSurfaceLevel.Page.raised.colorOf(scheme))
                .clickable(role = Role.Button, onClick = onCopy)
                .padding(horizontal = 8.dp, vertical = 6.dp),
        )
    }
}

/** 贴一批码的表单：标题、说明、价格、类型，和一大段码。 */
@Composable
private fun CdkPublishDialog(
    submitting: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSubmit: (String, String, Int, String, String) -> Unit,
    /** 名字与头像设过了没有：没设过上架键灰掉并说一句为什么（见 [IdentitySetup]）。 */
    setupGate: IdentitySetup = IdentitySetup.UNSET,
) {
    val kinds = cdkKinds()
    val scheme = MaterialTheme.colorScheme
    var title by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("20") }
    var kindIndex by remember { mutableIntStateOf(0) }
    var codes by remember { mutableStateOf("") }

    val priceValue = price.toIntOrNull()?.coerceIn(1, 5000)
    val canSend = title.trim().isNotEmpty() && codes.isNotBlank() && priceValue != null &&
        !submitting && setupGate.ready

    CantaDialog(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.cdk_publish_title),
        widthFraction = WIDE_DIALOG_WIDTH,
        scrollable = true,
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
            Button(
                enabled = canSend,
                onClick = {
                    onSubmit(
                        title.trim(),
                        detail.trim(),
                        priceValue ?: 20,
                        codes,
                        kinds[kindIndex].first,
                    )
                },
            ) { Text(stringResource(if (submitting) Res.string.cdk_uploading else Res.string.cdk_list)) }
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
            text = stringResource(Res.string.cdk_composer_body),
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))
        FlSegmentedControl(
            segments = kinds.map { FlSegment(it.first, it.second) },
            selectedIndex = kindIndex,
            onSelect = { kindIndex = it },
            // 对话框自己已经有 22dp 的边距，选择器再缩 16 就会比下面的输入框窄一截。
            insetHorizontal = 0.dp,
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = title,
            onValueChange = { title = it.take(80) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(Res.string.cdk_field_title)) },
            placeholder = { Text(stringResource(Res.string.cdk_field_title_hint)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = price,
                onValueChange = { price = it.filter { ch -> ch.isDigit() }.take(4) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text(stringResource(Res.string.cdk_field_price)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            Spacer(modifier = Modifier.width(8.dp))
            // 份数不由人填：份数就是码的条数，填一个和粘贴内容对不上的数字只会让人以为挂错了。
            Text(
                text = stringResource(Res.string.cdk_field_stock),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        OutlinedTextField(
            value = detail,
            onValueChange = { detail = it.take(400) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            label = { Text(stringResource(Res.string.cdk_field_note)) },
            placeholder = { Text(stringResource(Res.string.cdk_field_note_hint)) },
            textStyle = MaterialTheme.typography.bodySmall,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
        Spacer(modifier = Modifier.height(4.dp))
        OutlinedTextField(
            value = codes,
            onValueChange = { codes = it.take(CDK_PASTE_LIMIT) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 6,
            maxLines = 12,
            label = { Text(stringResource(Res.string.cdk_field_codes)) },
            placeholder = {
                Text("https://…/api/v1/client/subscribe?token=…\nABCD-1234-EFGH\n…")
            },
            textStyle = MaterialTheme.typography.bodySmall,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        )
        if (error != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(text = error, style = MaterialTheme.typography.labelSmall, color = scheme.error)
        }
    }
}

/** 兑换成功：把换到的码摆出来，能直接复制走。 */
@Composable
private fun CdkRedeemDialog(
    result: CdkRedeemResult,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    CantaDialog(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.cdk_redeem_success),
        widthFraction = WIDE_DIALOG_WIDTH,
        scrollable = true,
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.chat_got_it)) }
            if (result.code.isNotBlank()) {
                Button(onClick = onCopy) { Text(stringResource(Res.string.cdk_copy_code)) }
            }
        },
    ) {
        Text(
            text = stringResource(Res.string.cdk_success_body, result.title, result.price, result.balance),
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))
        if (result.code.isNotBlank()) {
            Text(
                text = result.code,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(FlSurfaceLevel.Page.raised.colorOf(scheme))
                    .padding(10.dp),
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(Res.string.cdk_success_note),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        } else {
            Text(
                text = stringResource(Res.string.cdk_no_content),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}
