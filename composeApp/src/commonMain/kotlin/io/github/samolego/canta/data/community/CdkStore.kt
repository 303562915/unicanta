package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.recommend.PointOffer
import io.github.samolego.canta.data.recommend.PointOrder
import io.github.samolego.canta.data.recommend.PointShelf
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** 边缘那趟最多等多久：与 [EdgeWrite] 同一个数，等不到就回 Supabase 那趟。 */
private const val CDK_EDGE_TIMEOUT_MS = 10_000L

/** 后端没在回包里写 `reward` 时的一天签到分（`private.point_checkin_reward()` 目前 10）。 */
private const val CDK_CHECK_IN_REWARD = 10

/** 机场入口的解锁门槛：累计签到 30 分（每天 10 分，也就是 3 天）。目前先设为 0（不设门槛）。 */
const val AIRPORT_UNLOCK_CHECKIN_POINTS: Long = 0L
/** 连续签到天数同样能解锁（老后端没带 `checkin_points` 时按这个兜底）。目前先设为 0。 */
const val AIRPORT_UNLOCK_STREAK_DAYS: Int = 0
/** 门槛为 0 时直接放行，连账户接口都不用等（目前就是这样）。 */
const val AIRPORT_UNLOCK_REQUIRED: Boolean =
    AIRPORT_UNLOCK_CHECKIN_POINTS > 0L || AIRPORT_UNLOCK_STREAK_DAYS > 0

/**
 * 边缘那八条路由（全部 `POST`、body 与 Supabase 函数同一份 `p_*` 键）。
 *
 * 常量摆在这里而不是散在八个方法里：路径写错不会有编译错误，只会静默落回 402 的那条 RPC。
 */
private const val ACCOUNT_PATH = "/api/v1/points-account"
private const val CHECK_IN_PATH = "/api/v1/points-check-in"
private const val OFFERS_PATH = "/api/v1/point-offers"

data class OfferSale(val id: Long, val price: Int, val createdAt: String)
data class OfferSales(val sales: List<OfferSale>, val earned: Long, val count: Int, val more: Boolean)

internal sealed interface SalesResult {
    data class Page(val value: OfferSales) : SalesResult
    enum class Failure : SalesResult { IDENTITY, UNAVAILABLE, RATE_LIMIT, NETWORK, SERVICE, INVALID }
}

private const val PUBLISH_PATH = "/api/v1/point-offers/publish"
private const val REDEEM_PATH = "/api/v1/point-offers/redeem"
private const val MY_CODES_PATH = "/api/v1/point-my-codes"
private const val MY_ORDERS_PATH = "/api/v1/point-my-orders"
private const val LEDGER_PATH = "/api/v1/point-ledger"

/**
 * 我取走的一个码：哪件商品、什么标题、码本身、什么时候取的。
 *
 * 订单里也有这份快照（`point_orders.deliverable`），但这一条读的是码池，带商品标题，页面直接能画。
 */
data class CdkCode(
    val id: Long,
    val offerId: Long,
    val title: String,
    val code: String,
    val takenAt: String,
)

/** 一次上架的结果：[codes] 是真正入库的码条数，不是粘进去的行数（重复的会并掉）。 */
data class CdkPublishResult(val id: Long, val codes: Int)

/**
 * 一次兑换的结果。
 *
 * [ok] 为 false 时 [error] 是后端说的那一句人话（积分不够、码已经发完了……），不是网络失败；
 * 网络失败这个方法整个返回 null。
 */
data class CdkRedeemResult(
    val ok: Boolean,
    val balance: Long,
    val code: String,
    val title: String,
    val price: Int,
    val error: String,
)

/**
 * 钱包 + 今天的签到状态（`points_account` 逐键对应）。
 *
 * [checkedInToday] 是余额条那枚签到按钮的初值：缺了它，签完再进页面按钮又会变回「签到 +10」。
 */
data class CdkAccount(
    val balance: Long,
    val earned: Long,
    val spent: Long,
    /** 一天签到给多少分。 */
    val reward: Int,
    val checkedInToday: Boolean,
    val streak: Int,
    val todayPoints: Int,
    /** 只算签到进账的累计分（`points_ledger.reason = 'check_in'`）；机场入口按它解锁。 */
    val checkinPoints: Long = 0L,
)

/** 机场入口解锁：门槛为 0 时直接放行；否则累计签到 30 分或连签满 3 天。 */
fun CdkAccount.airportUnlocked(): Boolean =
    !AIRPORT_UNLOCK_REQUIRED ||
        checkinPoints >= AIRPORT_UNLOCK_CHECKIN_POINTS ||
        streak >= AIRPORT_UNLOCK_STREAK_DAYS

/**
 * 一次签到的结果。
 *
 * [already] 为 true = 今天以前就签过了：一分没加（[awarded] 为 0），页面只把按钮换成「今天已签」，
 * 不能提示「+10」。 [balance] 是回包里的余额，签完直接拿它刷余额条，不必再拉一遍钱包。
 */
data class CdkCheckIn(
    val awarded: Int,
    val balance: Long,
    val already: Boolean,
    /** 一天多少分；按钮上的「+N」用它。 */
    val reward: Int,
    val streak: Int,
    /** 累计签到分（含本次）；老后端没这个键时是 0，由页面用 wallet + awarded 兜底。 */
    val checkinPoints: Long = 0L,
)

/**
 * 账本里的一笔：进账 / 花出去多少、为什么、指回哪一件东西、什么时候。
 *
 * 余额只是 `sum(delta)` 一个数；用户问「我的分怎么少了 30」时，只有这一份答得出来。
 * [reason] 是原因码（`check_in` / `redeem` / `sold` / `refund`），页面上翻成人话再显示。
 */
data class CdkLedgerEntry(
    val id: Long,
    /** 正数进账、负数花出去。 */
    val delta: Long,
    val reason: String,
    /** 关联的东西：`code:<码行 id>` / `offer:<商品 id>:<时间戳>` / `checkin:<身份>:<日期>`。 */
    val ref: String,
    val createdAt: String,
)

/**
 * CDK 兑换中心的数据层：一个 [CommunityRpc] 加八条边缘路由，没有本地缓存。
 *
 * 为什么不塞进 `PlanRepository`：那个类一千七百多行，推荐页的新块各自成文件各自有自己的仓储，
 * 两个文件同时改它必然撞车（`CommunityRpc` 的注释里也是这么说的）。
 *
 * **每一个方法都是「先打边缘、拿不到就原样落回 Supabase RPC」**（见 [fetch]）：Supabase 数据面
 * 整体 402，边缘那几条线上验过；但边缘挂了 / 限速 / 超时 / 正文解析不动时，行为与今天一个字不差。
 *
 * 商城整页现在都从这里读：[account] / [checkIn] 是钱包，[shelf] 是货架，[myOrders] 是「我兑换的」，
 * [publish] / [publishDeliverable] 是两种上架，[redeem] 是兑换，[myCodes] 是我取走的码。
 *
 * 失败语义与 `PlanRepository` 一致：被拒或根本没通，写方法返回 null，理由留在 [lastError]
 * （后端自己的一句话）或 [lastFailureWasNetwork]（没答过，多半是代理 / 网络）。读方法返回空表，
 * 因为"没有码"和"没拉到"在这一块是同一件可显示的事，页面不该为此转圈 —— 唯一的例外是 [myOrders]，
 * 它答 null 表示"这一趟没拿到"，好让页面留着已经画出来的那份。
 */
class CdkStore(private val rpc: CommunityRpc) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 边缘上一趟非 2xx 正文里的 `message`（后端写给用户的那句话）。
     *
     * 只在「退回 RPC 也没成」时才拿出来用：Supabase 那边 402 的正文是一段配额错误，用户看不懂，
     * 而边缘这句「没认出身份，登录一下再来」是他能照着做的。
     */
    private var edgeRefusal: String? = null

    /** 上一次调用为什么没成：边缘那句话优先，其次后端的一句话（拒绝）或 null（网络没通）。原样透出去给页面用。 */
    val lastError: String?
        get() = edgeRefusal ?: rpc.lastError

    /** 上一次失败是不是"根本没答"，而不是"答了但拒绝"。 */
    val lastFailureWasNetwork: Boolean
        get() = rpc.lastFailureWasNetwork

    /** 这个部署还没有 CDK 那几个函数（老后端）：页面据此藏起这一块，而不是弹红字。 */
    val functionMissing: Boolean
        get() = rpc.functionMissing

    /**
     * 我的积分余额。认不出身份时后端答 0，这里也就是 0，不是 null。
     *
     * 只是 [account] 的一半：只读钱的时候不必把连签、今日分也一起带出去。
     */
    suspend fun balance(): Long? = account()?.balance

    /**
     * 钱包 + 今天的签到状态。
     *
     * 走 `points_account`：它的 `balance` 与 `point_offers` 里那份是同一个数，但余额条还要
     * 「今天签过没有」，那也只有这一条答得出来。
     */
    suspend fun account(): CdkAccount? {
        val proof = rpc.token()
        val body = buildJsonObject {
            put("p_owner", "")
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        return fetch(ACCOUNT_PATH, body, proof) { text ->
            val o = json.parseToJsonElement(text).jsonObject
            CdkAccount(
                balance = o["balance"]?.jsonPrimitive?.longOrNull ?: 0L,
                earned = o["earned"]?.jsonPrimitive?.longOrNull ?: 0L,
                spent = o["spent"]?.jsonPrimitive?.longOrNull ?: 0L,
                reward = o["reward"]?.jsonPrimitive?.longOrNull?.toInt() ?: CDK_CHECK_IN_REWARD,
                checkedInToday = o["checked_in_today"]?.jsonPrimitive?.booleanOrNull == true,
                streak = o["streak"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                todayPoints = o["today_points"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                checkinPoints = o["checkin_points"]?.jsonPrimitive?.longOrNull ?: 0L,
            )
        }
    }

    /**
     * 今天的签到：一天一次。同一天再调**不加分**，回包说 [CdkCheckIn.already]。
     *
     * 没有它，新用户余额永远是 0，兑换这条路搬过来也是死的。身份只认请求头（body 里的
     * `p_token` 是 Supabase 那条兜底用的），认不出来时边缘答 401、RPC 答 null，这里就是 null。
     */
    suspend fun checkIn(): CdkCheckIn? {
        val proof = rpc.token()
        val body = buildJsonObject {
            put("p_owner", "")
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        return fetch(CHECK_IN_PATH, body, proof) { text ->
            val o = json.parseToJsonElement(text).jsonObject
            CdkCheckIn(
                awarded = o["awarded"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                balance = o["balance"]?.jsonPrimitive?.longOrNull ?: 0L,
                already = o["already"]?.jsonPrimitive?.booleanOrNull == true,
                reward = o["reward"]?.jsonPrimitive?.longOrNull?.toInt() ?: CDK_CHECK_IN_REWARD,
                streak = o["streak"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                checkinPoints = o["checkin_points"]?.jsonPrimitive?.longOrNull ?: 0L,
            )
        }
    }

    /**
     * 货架：所有在架商品，价格低的在前（后端排好序）。
     *
     * 返回与 [shelf] 相同的 [PointOffer]，这样商城页只需要一条货架请求，商品卡也能直接拿到
     * `seller_id` 画发布者头像。
     */
    suspend fun offers(): List<PointOffer>? {
        val proof = rpc.token()
        val body = buildJsonObject {
            put("p_owner", "")
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        return fetch(OFFERS_PATH, body, proof) { text ->
            json.parseToJsonElement(text).jsonObject["offers"]?.jsonArray?.map(::parseShelfOffer).orEmpty()
        }
    }

    /**
     * 贴一批码上架：[codes] 是一整段文本，一行一个（后端也认逗号和空白）。
     *
     * 价格由后端夹在 1–5000 之间；一条有效码都没有时后端会拒绝，理由在 [lastError] 里。
     */
    suspend fun publish(
        title: String,
        detail: String,
        price: Int,
        codes: String,
        kind: String,
        ownerName: String,
    ): CdkPublishResult? {
        if (title.isBlank() || codes.isBlank()) return null
        val proof = rpc.token()
        val body = buildJsonObject {
            put("p_title", title)
            put("p_detail", detail)
            put("p_price", price)
            put("p_codes", codes)
            put("p_kind", kind)
            // 署名，不是身份：后端只用它当挂东西的人写的名字，身份取自 token。
            put("p_owner", ownerName)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        return fetch(PUBLISH_PATH, body, proof) { text ->
            val o = json.parseToJsonElement(text).jsonObject
            CdkPublishResult(
                id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
                codes = o["codes"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            )
        }
    }

    /**
     * 兑换一件商品：买家扣分、卖家全额到账、有码池的话从池子里取走一个码。
     *
     * 拒绝（分不够、码已经发完了、自己挂的、已下架）不是网络失败：边缘与 RPC 都是
     * **200 + `{ok:false,error}`**，这里原样带回去给页面显示。
     */
    suspend fun redeem(offerId: Long, expectedPrice: Int? = null): CdkRedeemResult? {
        if (offerId <= 0L) return null
        val proof = rpc.token()
        val body = buildJsonObject {
            put("p_offer_id", offerId)
            if (expectedPrice != null) put("p_expected_price", expectedPrice)
            put("p_owner", "")
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        return fetch(REDEEM_PATH, body, proof) { text ->
            val o = json.parseToJsonElement(text).jsonObject
            CdkRedeemResult(
                ok = o["ok"]?.jsonPrimitive?.booleanOrNull == true,
                balance = o["balance"]?.jsonPrimitive?.longOrNull ?: 0L,
                // 有码池的商品把码放在 `code` 里，`deliverable` 是同一份快照（老客户端读它）；
                // 没有码池的商品只有 `deliverable`。
                code = o["code"]?.jsonPrimitive?.contentOrNull
                    ?: o["deliverable"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                title = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                price = o["price"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                error = o["error"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }
    }

    /**
     * 我取走的码，最近的在前，最多 100 条。
     *
     * 失败时是空表而不是 null：这一块"没有东西"和"没拉到"都只能画成一句提示，用 null 会让
     * 调用方每处都要判两遍。
     */
    suspend fun myCodes(): List<CdkCode> {
        val proof = rpc.token()
        val body = buildJsonObject {
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        return fetch(MY_CODES_PATH, body, proof) { text ->
            json.parseToJsonElement(text).jsonArray.map { element ->
                val o = element.jsonObject
                CdkCode(
                    id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
                    offerId = o["offer_id"]?.jsonPrimitive?.longOrNull ?: 0L,
                    title = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    code = o["code"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    takenAt = o["taken_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
            }
        }.orEmpty()
    }

    /**
     * 货架 + 余额：商城顶部「积分商城」那一栏读的就是它。
     *
     * 边缘 `offersView` 的键名与 `point_offers` 逐字相同（`{balance, offers}`），所以这里直接出
     * [PointShelf] —— 页面顶部那几张商品卡、以及本地缓存 `StoreSnapshot`（`@Serializable`）存的
     * 都是这一套模型。
     *
     * 拿不到（边缘没答、RPC 也还是 402）返回 null，理由留在 [lastError]：页面据此留一句
     * 「货架没读到」，而不是把空列表画成「还没有人挂东西」。
     */
    suspend fun shelf(): PointShelf? {
        val proof = rpc.token()
        val body = buildJsonObject {
            put("p_owner", "")
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        return fetch(OFFERS_PATH, body, proof) { text ->
            val o = json.parseToJsonElement(text).jsonObject
            val offers = o["offers"]?.jsonArray?.map(::parseShelfOffer) ?: return@fetch null
            PointShelf(
                balance = o["balance"]?.jsonPrimitive?.longOrNull ?: 0L,
                offers = offers,
                myOffers = (o["my_offers"]?.jsonArray?.map(::parseShelfOffer) ?: offers).filter { it.mine },
            )
        }
    }

    private suspend fun manageOffer(
        id: Long,
        action: String,
        onStatus: (Int) -> Unit = {},
        fields: JsonObjectBuilder.() -> Unit = {},
    ): JsonObject? {
        val proof = rpc.token()
        if (proof.isBlank() || id <= 0) {
            onStatus(if (proof.isBlank()) 401 else 404)
            return null
        }
        val body = buildJsonObject {
            put("p_offer_id", id)
            put("p_action", action)
            fields()
        }.toString()
        val text = edgePost("$OFFERS_PATH/manage", body, proof, onStatus) ?: return null
        return runCatching {
            json.parseToJsonElement(text).jsonObject.takeIf {
                it["ok"]?.jsonPrimitive?.booleanOrNull == true && it["id"]?.jsonPrimitive?.longOrNull == id
            }
        }.getOrNull()
    }

    suspend fun editOffer(id: Long, title: String, detail: String, price: Int): Boolean =
        manageOffer(id, "edit") {
            put("p_title", title.trim())
            put("p_detail", detail.trim())
            put("p_price", price)
        } != null

    suspend fun addStock(id: Long, amount: Int, expectedStock: Int): Boolean =
        manageOffer(id, "stock") {
            put("p_stock", amount)
            put("p_expected_stock", expectedStock)
        } != null

    suspend fun appendCodes(id: Long, codes: List<String>): Int? =
        manageOffer(id, "codes") {
            put("p_codes", JsonArray(codes.map { JsonPrimitive(it) }))
        }?.get("added")?.jsonPrimitive?.longOrNull?.toInt()?.takeIf { it in 1..codes.size }

    suspend fun deleteOffer(id: Long): Boolean = manageOffer(id, "delete") != null

    suspend fun offerSales(id: Long, before: Long?): OfferSales? =
        (loadSales(id, before) as? SalesResult.Page)?.value

    internal suspend fun loadSales(id: Long, before: Long?): SalesResult {
        // 与货架刷新可能并发，不能从共享的 lastError 推断这次明细请求的结果。
        var status = 0
        val page = manageOffer(id, "sales", onStatus = { status = it }) {
            if (before != null) put("p_before", before)
        } ?: return when (status) {
            0 -> SalesResult.Failure.NETWORK
            401, 403 -> SalesResult.Failure.IDENTITY
            404, 405 -> SalesResult.Failure.UNAVAILABLE
            429 -> SalesResult.Failure.RATE_LIMIT
            in 200..299 -> SalesResult.Failure.INVALID
            else -> SalesResult.Failure.SERVICE
        }
        return try {
            var cursor = before
            val rows = page.getValue("sales").jsonArray.map { element ->
                val row = element.jsonObject
                val order = row.getValue("id").jsonPrimitive.content.toLong()
                require(order > 0 && order < (cursor ?: Long.MAX_VALUE))
                cursor = order
                OfferSale(
                    id = order,
                    price = row.getValue("price").jsonPrimitive.content.toInt(),
                    createdAt = row.getValue("created_at").jsonPrimitive.contentOrNull.orEmpty(),
                )
            }
            val count = page.getValue("count").jsonPrimitive.content.toInt()
            val earned = page.getValue("earned").jsonPrimitive.content.toLong()
            val more = page.getValue("more").jsonPrimitive.content.toBooleanStrict()
            require(count >= rows.size && earned >= 0 && rows.all { it.price >= 0 })
            require(!more || rows.isNotEmpty())
            if (before == null) require(more == (count > rows.size))
            SalesResult.Page(OfferSales(rows, earned, count, more))
        } catch (_: Exception) {
            SalesResult.Failure.INVALID
        }
    }

    suspend fun setListed(offerId: Long, listed: Boolean): Boolean {
        val proof = rpc.token()
        if (proof.isBlank() || offerId <= 0) return false
        val body = buildJsonObject {
            put("p_offer_id", offerId)
            put("p_active", listed)
        }.toString()
        return fetch("$OFFERS_PATH/status", body, proof) { text ->
            val o = json.parseToJsonElement(text).jsonObject
            o["ok"]?.jsonPrimitive?.booleanOrNull == true &&
                o["id"]?.jsonPrimitive?.longOrNull == offerId &&
                o["active"]?.jsonPrimitive?.booleanOrNull == listed
        } == true
    }

    /**
     * 我兑换过的（店页「我的兑换」那一栏），最近的在前，最多 50 条。
     *
     * 边缘那条读的是**码池 ∪ 账本**（`claimed_by = 我` 的那几行，加上账本里 `reason = 'redeem'`、
     * `ref LIKE 'offer:%'` 的非码池成交），键名是 `code` / `taken_at`，账本行的 `id` 是负数；
     * RPC `point_orders` 那边是 `deliverable` / `created_at`。[parseOrder] 两套都认，所以这一趟
     * 落到哪边都画得出来。
     *
     * **null 与空表不是一回事**：null = 这一趟没拿到（网络没通或两边都拒绝），调用方该留着已经
     * 画出来的那份；空表 = 后端真答了「没有」。以前 `myPointOrders` 两种都给空表，页面因此会在
     * 一次断网后把「我兑换的」清空。
     */
    suspend fun myOrders(): List<PointOrder>? {
        val proof = rpc.token()
        val body = buildJsonObject {
            put("p_owner", "")
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        return fetch(MY_ORDERS_PATH, body, proof) { text ->
            json.parseToJsonElement(text).jsonArray.map(::parseOrder)
        }
    }

    /**
     * 我的积分流水（店页「积分明细」那一栏），最近的在前，最多 100 条。
     *
     * 边缘 `POST /api/v1/point-ledger` 要身份（401 就落回 RPC `points_ledger`）；键名与 RPC 那份
     * 完全一致（`id / delta / reason / ref / created_at`），所以解析只写一遍。
     *
     * 失败时是空表而不是 null：这一块「一笔都没有」和「没拉到」都只能画成一句提示，与 [myCodes]
     * 同一个口径（[myOrders] 那个 null 是给「留着已经画出来的那份」用的，这里列表本身就是明细，
     * 空了也只是少几行字）。
     */
    suspend fun ledger(): List<CdkLedgerEntry> {
        val proof = rpc.token()
        val body = buildJsonObject {
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        return fetch(LEDGER_PATH, body, proof) { text ->
            json.parseToJsonElement(text).jsonArray.map { element ->
                val o = element.jsonObject
                CdkLedgerEntry(
                    id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
                    delta = o["delta"]?.jsonPrimitive?.longOrNull ?: 0L,
                    reason = o["reason"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    ref = o["ref"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    createdAt = o["created_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
            }
        }.orEmpty()
    }

    /**
     * 挂一件**没有码池**的商品：写一段交付内容、有几份（`point_offer_publish` 那条）。
     *
     * 与 [publish]（贴一批码，`point_offer_publish_codes`）走同一条边缘路由，差别只在 body：
     * 这条路发 `p_stock` / `p_deliverable`、不发 `p_codes`。边缘那边按「有没有码」自己分两支，
     * 所以两条客户端方法共用一个端点、一个限速桶。
     */
    suspend fun publishDeliverable(
        title: String,
        detail: String,
        price: Int,
        stock: Int,
        kind: String,
        deliverable: String,
        ownerName: String,
    ): CdkPublishResult? {
        if (title.isBlank() || deliverable.isBlank()) return null
        val proof = rpc.token()
        val body = buildJsonObject {
            put("p_title", title)
            put("p_detail", detail)
            put("p_price", price)
            put("p_stock", stock)
            put("p_kind", kind)
            put("p_deliverable", deliverable)
            // 署名，不是身份：身份只认 token（与 [publish] 同一口径）。
            put("p_owner", ownerName)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        return fetch(PUBLISH_PATH, body, proof) { text ->
            val o = json.parseToJsonElement(text).jsonObject
            CdkPublishResult(
                id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
                codes = o["codes"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            )
        }
    }

    /**
     * 只走边缘：拿不到（null / 非 2xx / 超时 / 正文解析不动）就答 null，不再回落 Supabase 那条 RPC。
     *
     * 理由留在 [lastError]；[parse] 答 null 就是「这份正文解析不动」，按失败处理。
     */
    private suspend fun <T> fetch(
        path: String,
        body: String,
        token: String,
        parse: (String) -> T?,
    ): T? {
        val text = edgePost(path, body, token) ?: return null
        return runCatching { parse(text) }.getOrNull()
    }

    /**
     * 边缘的一次 `POST`：同一份 body，`Authorization: Bearer` + `X-Canta-Token` 两个头
     * （与 [EdgeWrite] 同一套鉴权：请求头优先，body 里的 `p_token` 只是兜底）。
     *
     * **2xx 才答正文**；400 / 401 / 403 / 429 / 503、超时、连不上、读正文出错一律答 null，
     * 唯一含义是「这一趟没拿到，请走原来那条 RPC」。非 2xx 正文里的 `message` 记进 [edgeRefusal]。
     */
    private suspend fun edgePost(
        path: String, body: String, token: String, onStatus: (Int) -> Unit = {},
    ): String? {
        edgeRefusal = null
        return try {
            // 超时（TimeoutCancellationException）由 withTimeoutOrNull 自己收掉，这里拿到 null。
            withTimeoutOrNull(CDK_EDGE_TIMEOUT_MS) {
                val response = rpc.httpClient.post(EDGE_API_BASE_URL + path) {
                    header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    val proof = token.trim()
                    // token 为空就不带：那种请求边缘必然 401，正好落回 Supabase 那趟。
                    if (proof.isNotEmpty()) {
                        header(HttpHeaders.Authorization, "Bearer $proof")
                        header("X-Canta-Token", proof)
                    }
                    setBody(body)
                }
                if (response.status.isSuccess()) {
                    response.bodyAsText().also { onStatus(response.status.value) }
                } else {
                    onStatus(response.status.value)
                    // 非 2xx 的正文带 `message`（后端写给用户的一句话），别让页面显示一段 JSON。
                    edgeRefusal = runCatching {
                        json.parseToJsonElement(response.bodyAsText())
                            .jsonObject["message"]?.jsonPrimitive?.contentOrNull
                    }.getOrNull()?.takeIf { it.isNotBlank() }
                    null
                }
            }?.takeIf { it.isNotBlank() }
        } catch (e: CancellationException) {
            // 调用方被取消（页面关掉、协程被替掉）不是「边缘没答」，得照原样往上传。
            throw e
        } catch (_: Exception) {
            // 连不上、被挡、读响应体出错：都算「这次没拿到」。
            null
        }
    }

    /**
     * 货架上的一件商品，页面上那一套模型（[PointOffer]）：与 [shelf] 读的是同一份 JSON，
     * `active` / `sold_out` 分开留着 —— 商品卡要区分「下架」与「卖完」两种不能按的理由。
     */
    private fun parseShelfOffer(element: kotlinx.serialization.json.JsonElement): PointOffer {
        val o = element.jsonObject
        return PointOffer(
            id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
            title = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            detail = o["detail"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            price = o["price"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            stock = o["stock"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            kind = o["kind"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "other" },
            sellerId = o["seller_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            seller = o["seller"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            active = o["active"]?.jsonPrimitive?.booleanOrNull != false,
            sold = o["sold"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            mine = o["mine"]?.jsonPrimitive?.booleanOrNull == true,
            soldOut = o["sold_out"]?.jsonPrimitive?.booleanOrNull == true,
            hasPool = o["has_pool"]?.jsonPrimitive?.booleanOrNull == true,
            earned = o["earned"]?.jsonPrimitive?.longOrNull,
            createdAt = o["created_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }

    /**
     * 我兑换过的一件：[myOrders] 走的两条路键名不同（边缘 `code` / `taken_at`，RPC
     * `deliverable` / `created_at`），这里两套都认，谁缺就退回另一套的默认值。
     */
    private fun parseOrder(element: kotlinx.serialization.json.JsonElement): PointOrder {
        val o = element.jsonObject
        return PointOrder(
            id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
            offerId = o["offer_id"]?.jsonPrimitive?.longOrNull ?: 0L,
            title = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            price = o["price"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            sellerId = o["seller_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            seller = o["seller"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            deliverable = o["deliverable"]?.jsonPrimitive?.contentOrNull
                ?: o["code"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            createdAt = o["created_at"]?.jsonPrimitive?.contentOrNull
                ?: o["taken_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }
}
