package io.github.samolego.canta.data.haoka

import io.github.samolego.canta.data.AppBlobStorage
import io.github.samolego.canta.util.currentTimeMillis
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** 用户给的“总的店”链接里的 tk；没有自己改店铺 ID 时就用它生成推广链接。 */
const val DEFAULT_HAOKA_SHOP_ID = "10eb0e6a17528dd3"

private const val H5_BASE = "https://h5api.lot-ml.com"
private const val OFFICIAL_BASE = "https://haokaopenapi.lot-ml.com"
private const val USER_AGENT = "Canta/172haoka"
private const val PAGE_SIZE = 20
private const val REQUEST_TIMEOUT_MS = 15_000L
private const val IMAGE_TIMEOUT_MS = 12_000L
private const val MAX_LINK_PAGES = 10

/** 接口配置：店铺 ID 决定推广链接归属；user_id / secret 只有官方开放接口要。 */
@Serializable
data class HaokaConfig(
    val shopId: String = DEFAULT_HAOKA_SHOP_ID,
    val userId: String = "",
    val secret: String = "",
)

/** 店铺商品列表这次要带上的筛选条件（默认值与 H5 首页的初始状态一致）。 */
data class HaokaStoreFilter(
    val title: String = "",
    val province: String = "全部",
    val city: String = "全部",
    val priceTime: String = "优惠时间",
    val liuLiang: String = "可用流量",
    val tongHua: String = "通话时长",
    val operator: String = "精选",
)

/** 店铺接口（ProductEn/Index2）返回的一条商品；shareUrl 就是可以拿去推广的链接。 */
data class HaokaStoreProduct(
    val productId: String,
    val productIdStr: String,
    val name: String,
    val image: String,
    val isp: String,
    val taocan: String,
    val nowPrice: String,
    val oldPrice: String,
    val priceUnit: String,
    val generalData: String,
    val directData: String,
    val minutes: String,
    val age1: Int,
    val age2: Int,
    val keywords: List<String>,
    val sales: Long,
    val shareUrl: String,
    val tuiPath: String,
)

data class HaokaStorePage(
    val items: List<HaokaStoreProduct>,
    val total: Int,
    /** 服务端明确说还有下一页，或（总数未知时）本页是满的。 */
    val hasMore: Boolean = false,
)

/** 官方开放接口（GetProductsV2）返回的一条代理商品；官方字段里没有推广链接。 */
data class HaokaAgentProduct(
    val productId: String,
    val name: String,
    val mainPic: String,
    val area: String,
    val disableArea: String,
    val netAddr: String,
    val onShelf: Boolean,
    val operator: String,
    val backMoneyType: String,
    val taocan: String,
    val rule: String,
    val age1: Int,
    val age2: Int,
    val priceTime: String,
    val price: String,
    val skuCount: Int,
    /** 由店铺接口的 shareUrl 按商品 ID / 名称匹配出来的推广链接；没匹配上就是空串。 */
    val shareUrl: String = "",
)

/** 简单的返回值包装：成功放 [data]，失败放 [error]；[warning] 表示主数据可用但某一步没做成。 */
data class HaokaResponse<T>(
    val data: T? = null,
    val error: String? = null,
    val warning: String? = null,
)

/** 店铺商品的推广链接：优先用接口给的 shareUrl，没有时用 tuiPath 拼成完整地址。 */
fun HaokaStoreProduct.promotionLink(): String = shareUrl.ifBlank {
    val path = tuiPath.trim()
    when {
        path.startsWith("http://") || path.startsWith("https://") -> path
        path.startsWith("//") -> "https:$path"
        path.isBlank() -> ""
        else -> "https://web.haokalingqu.com/" + path.trimStart('/')
    }
}

/**
 * 172 号卡的两套数据来源：
 *
 * - 官方开放接口（需要代理账号 + 密钥）：`GetProductsV2` 返回上架商品、佣金、资料页 `netAddr`，
 *   字段里**没有**商品推广链接。
 * - 店铺 H5 接口（不需要账号）：`ProductEn/Index2` 返回店铺在售商品，每条自带 `shareUrl`，
 *   形如 `https://web.haokalingqu.com/pdetails?tk=<店铺ID>&pro=<商品串>`，这就是推广链接。
 *   接口路径与选择器集中放在本类里，平台若改名只需改这里。
 */
class HaokaRepository(
    private val client: HttpClient,
    private val storage: AppBlobStorage,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private var cachedConfig: HaokaConfig? = null

    fun config(): HaokaConfig {
        cachedConfig?.let { return it }
        val loaded = runCatching {
            storage.read()?.decodeToString()?.let { json.decodeFromString(HaokaConfig.serializer(), it) }
        }.getOrNull() ?: HaokaConfig()
        val normalized = loaded.copy(
            shopId = loaded.shopId.trim().ifBlank { DEFAULT_HAOKA_SHOP_ID },
        )
        cachedConfig = normalized
        return normalized
    }

    suspend fun saveConfig(config: HaokaConfig): Boolean {
        val normalized = config.copy(
            shopId = config.shopId.trim().ifBlank { DEFAULT_HAOKA_SHOP_ID },
            userId = config.userId.trim(),
            secret = config.secret.trim(),
        )
        return try {
            storage.write(json.encodeToString(HaokaConfig.serializer(), normalized).encodeToByteArray())
            cachedConfig = normalized
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    /**
     * 店铺商品列表（带 shareUrl）。`Province` / `City` 为空时服务端返回 0 条，所以空值统一落成“全部”。
     * 这个接口 path 和参数名来自 H5 前端 bundle，如果对方改名，只需改这里。
     */
    suspend fun fetchStoreProducts(
        filter: HaokaStoreFilter,
        page: Int,
        shopId: String = config().shopId,
    ): HaokaResponse<HaokaStorePage> {
        var httpError: String? = null
        val text = try {
            withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                val response = client.get("$H5_BASE/api/ProductEn/Index2") {
                    header(HttpHeaders.UserAgent, USER_AGENT)
                    parameter("Id", shopId.ifBlank { DEFAULT_HAOKA_SHOP_ID })
                    parameter("title", filter.title)
                    parameter("Province", filter.province.ifBlank { "全部" })
                    parameter("City", filter.city.ifBlank { "全部" })
                    parameter("PriceTime", filter.priceTime)
                    parameter("LiuLiang", filter.liuLiang)
                    parameter("Tonghua", filter.tongHua)
                    parameter("Operator", filter.operator)
                    parameter("page", page)
                    parameter("limit", PAGE_SIZE)
                }
                if (response.status.isSuccess()) {
                    response.bodyAsText()
                } else {
                    httpError = "HTTP ${response.status.value}"
                    null
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return HaokaResponse(error = e.message?.take(160) ?: "network error")
        }
        val body = text ?: return HaokaResponse(error = httpError ?: "timeout")
        return parseStorePage(body, page)
    }

    /** 官方接口的商品列表 + 从店铺接口匹配出的推广链接。 */
    suspend fun fetchAgentProducts(config: HaokaConfig): HaokaResponse<List<HaokaAgentProduct>> {
        val products = fetchOfficialProducts(config)
        val list = products.data ?: return products
        if (list.isEmpty()) return HaokaResponse(data = emptyList())

        val byId = mutableMapOf<String, String>()
        val byName = mutableMapOf<String, String>()
        val shopId = config.shopId.ifBlank { DEFAULT_HAOKA_SHOP_ID }
        var storeFailed = false
        for (page in 1..MAX_LINK_PAGES) {
            val pageResponse = fetchStoreProducts(HaokaStoreFilter(), page, shopId)
            val payload = pageResponse.data
            if (payload == null) {
                storeFailed = true
                break
            }
            payload.items.forEach { item ->
                val url = item.promotionLink()
                if (url.isNotBlank()) {
                    if (item.productId.isNotBlank()) byId[item.productId] = url
                    val normalizedName = normalizeHaokaName(item.name)
                    if (normalizedName.isNotBlank()) byName[normalizedName] = url
                }
            }
            if (!payload.hasMore) break
        }

        val mapped = list.map { product ->
            val normalizedName = normalizeHaokaName(product.name)
            val link = byId[product.productId]
                ?: (if (normalizedName.isNotBlank()) byName[normalizedName] else null)
                ?: ""
            product.copy(shareUrl = link)
        }
        return HaokaResponse(
            data = mapped,
            warning = if (storeFailed) "store api failed" else null,
        )
    }

    /** 官方开放接口：form-data + MD5 签名。签名原文为 ProductID=&Timestamp=...&user_id=... + secret。 */
    private suspend fun fetchOfficialProducts(config: HaokaConfig): HaokaResponse<List<HaokaAgentProduct>> {
        val timestamp = (currentTimeMillis() / 1000L).toString()
        val sign = md5Hex("ProductID=&Timestamp=$timestamp&user_id=${config.userId}${config.secret}")
        var httpError: String? = null
        val text = try {
            withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                val response = client.post("$OFFICIAL_BASE/api/order/GetProductsV2") {
                    header(HttpHeaders.UserAgent, USER_AGENT)
                    setBody(
                        MultiPartFormDataContent(
                            formData {
                                append("user_id", config.userId)
                                append("Timestamp", timestamp)
                                append("ProductID", "")
                                append("user_sign", sign)
                            },
                        ),
                    )
                }
                if (response.status.isSuccess()) {
                    response.bodyAsText()
                } else {
                    httpError = "HTTP ${response.status.value}"
                    null
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return HaokaResponse(error = e.message?.take(160) ?: "network error")
        }
        val body = text ?: return HaokaResponse(error = httpError ?: "timeout")
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: return HaokaResponse(error = "invalid response")
        val code = root.text("code").toIntOrNull() ?: -1
        if (code != 0) {
            val message = root.text("message").ifBlank { root.text("msg") }
            return HaokaResponse(error = message.ifBlank { "code $code" })
        }
        val items = (root["data"] as? JsonArray)
            ?.mapNotNull { (it as? JsonObject)?.let(::toAgentProduct) }
            .orEmpty()
        return HaokaResponse(data = items)
    }

    /** 商品主图：返回原始字节，解码交给界面层（各端 ImageBitmap 解码方式一致）。 */
    suspend fun fetchImageBytes(url: String): ByteArray? {
        if (url.isBlank()) return null
        return try {
            withTimeoutOrNull(IMAGE_TIMEOUT_MS) {
                val response = client.get(url) {
                    header(HttpHeaders.UserAgent, USER_AGENT)
                }
                if (response.status.isSuccess()) response.body<ByteArray>() else null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun parseStorePage(text: String, page: Int): HaokaResponse<HaokaStorePage> {
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: return HaokaResponse(error = "invalid response")
        val code = root.text("code").toIntOrNull() ?: -1
        if (code != 0) {
            val message = root.text("msg").ifBlank { root.text("message") }
            return HaokaResponse(error = message.ifBlank { "code $code" })
        }
        val items = (root["data"] as? JsonArray)
            ?.mapNotNull { (it as? JsonObject)?.let(::toStoreProduct) }
            .orEmpty()
        // 实测字段是 count；兼容 total。两者都没有时按“本页是否满员”判断还有没有下一页。
        val total = root.text("count").toIntOrNull() ?: root.text("total").toIntOrNull() ?: 0
        val hasMore = items.isNotEmpty() &&
            if (total > 0) page * PAGE_SIZE < total else items.size >= PAGE_SIZE
        return HaokaResponse(
            data = HaokaStorePage(items = items, total = total, hasMore = hasMore),
        )
    }

    private fun toStoreProduct(o: JsonObject): HaokaStoreProduct = HaokaStoreProduct(
        productId = o.text("productID"),
        productIdStr = o.text("productIDStr"),
        name = o.text("name"),
        image = o.text("path"),
        isp = o.text("isp"),
        taocan = o.text("taocan"),
        nowPrice = o.text("nowPrice"),
        oldPrice = o.text("oldPrice"),
        priceUnit = o.text("priceUnitStr"),
        generalData = o.text("tyLiuliang"),
        directData = o.text("dxLiuliang"),
        minutes = o.text("tonghua"),
        age1 = o.text("age1").toIntOrNull() ?: 0,
        age2 = o.text("age2").toIntOrNull() ?: 0,
        keywords = o.strList("keywords"),
        sales = o.text("sales").toLongOrNull() ?: 0L,
        shareUrl = o.text("shareUrl"),
        tuiPath = o.text("tuiPath"),
    )

    private fun toAgentProduct(o: JsonObject): HaokaAgentProduct = HaokaAgentProduct(
        productId = o.text("productID"),
        name = o.text("productName"),
        mainPic = o.text("mainPic"),
        area = o.text("area"),
        disableArea = o.text("disableArea"),
        netAddr = o.text("netAddr"),
        onShelf = o.text("flag").equals("true", ignoreCase = true) || o.text("flag") == "上架中",
        operator = o.text("operator"),
        backMoneyType = o.text("BackMoneyType"),
        taocan = o.text("Taocan"),
        rule = o.text("Rule"),
        age1 = o.text("Age1").toIntOrNull() ?: 0,
        age2 = o.text("Age2").toIntOrNull() ?: 0,
        priceTime = o.text("PriceTime"),
        price = o.text("Price"),
        skuCount = (o["Skus"] as? JsonArray)?.size ?: 0,
    )

    private fun normalizeHaokaName(name: String): String =
        name.trim().replace(" ", "").replace("　", "")
}

private fun JsonObject.text(key: String): String =
    (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

private fun JsonObject.strList(key: String): List<String> =
    (this[key] as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        .orEmpty()
