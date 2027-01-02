package io.github.samolego.canta.data.haoka

import io.github.samolego.canta.data.AppBlobStorage
import io.github.samolego.canta.util.currentTimeMillis
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** 用户的店铺 ID（tk）：所有推广链接 / 办理链接都挂在它下面。 */
const val DEFAULT_HAOKA_SHOP_ID = "10eb0e6a17528dd3"

private const val H5_BASE = "https://h5api.lot-ml.com"
private const val USER_AGENT = "Canta/172haoka"
private const val PAGE_SIZE = 20
private const val REQUEST_TIMEOUT_MS = 15_000L
private const val IMAGE_TIMEOUT_MS = 12_000L
private const val CATALOG_CHECK_INTERVAL_MS = 10 * 60_000L
private const val PAGE_CACHE_FRESH_MS = 10 * 60_000L
private const val MAX_CATALOG_PAGES = 10
private const val MAX_CACHED_PAGES = 24
private const val MAX_CACHED_DETAILS = 80
private const val HOT_COUNT = 6

/** 店铺商品列表这次要带上的筛选条件（默认值与 H5 首页的初始状态一致）。 */
@Serializable
data class HaokaStoreFilter(
    val title: String = "",
    val province: String = "全部",
    val city: String = "全部",
    val priceTime: String = "优惠时间",
    val liuLiang: String = "可用流量",
    val tongHua: String = "通话时长",
    val operator: String = "精选",
)

/** 店铺接口（ProductEn/Index2）返回的一条商品；shareUrl 就是可以拿去推广 / 办理的链接。 */
@Serializable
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
    /** 平台标记的推荐款（列表里的 zhutui），用户端显示一枚“推荐”角标。 */
    val recommended: Boolean = false,
)

@Serializable
data class HaokaStorePage(
    val items: List<HaokaStoreProduct>,
    val total: Int,
    /** 服务端明确说还有下一页，或（总数未知时）本页是满的。 */
    val hasMore: Boolean = false,
)

/** 地区选择用的省份与城市（ProductEn/GetCitys）。 */
data class HaokaProvince(
    val name: String,
    val cities: List<String>,
)

/** IP 定位出来的默认省 / 市（ProductEn/GetLocation）。 */
data class HaokaLocation(
    val province: String,
    val city: String,
)

/**
 * 商品详情（H5OrderEn/Index）。只保留给用户看的内容：套餐、年龄、配送激活、禁发区域等；
 * 接口里的佣金 / 结算信息一律不解析、不展示。
 */
@Serializable
data class HaokaProductDetail(
    val name: String = "",
    val image: String = "",
    val nowPrice: String = "",
    val oldPrice: String = "",
    val operator: String = "",
    val taocan: String = "",
    val generalData: String = "",
    val directData: String = "",
    val minutes: String = "",
    /** 平台是否还在售：详情接口的 show / pud.flag / flags 任一表示下架就是 false。 */
    val onShelf: Boolean = true,
    val offShelfMessage: String = "",
    val orderUrl: String = "",
    val packageName: String = "",
    val packageDetail: String = "",
    val offerDetail: String = "",
    val ages: String = "",
    val contractPeriod: String = "",
    val expressMeth: String = "",
    val actMeth: String = "",
    val noCitys: String = "",
    val range: String = "",
    val offMeth: String = "",
)

/** 快照里的一个在售商品。 */
@Serializable
data class HaokaCatalogItem(
    val id: String,
    val name: String,
    val sales: Long = 0L,
)

/** 与上一次检查相比的变化；[hotIds] 是当前全店销量前几的商品 id。 */
data class HaokaCatalogChanges(
    val firstRun: Boolean,
    val added: List<HaokaCatalogItem>,
    val removed: List<HaokaCatalogItem>,
    val hotIds: Set<String>,
    val checkedAt: Long,
)

@Serializable
private data class HaokaCatalogSnapshot(
    val checkedAt: Long = 0L,
    val items: List<HaokaCatalogItem> = emptyList(),
)

@Serializable
private data class HaokaCachedStorePage(
    val key: String,
    val savedAt: Long,
    val items: List<HaokaStoreProduct> = emptyList(),
    val total: Int = 0,
    val hasMore: Boolean = false,
)

@Serializable
private data class HaokaCachedDetail(
    val productId: String,
    val savedAt: Long,
    val detail: HaokaProductDetail,
)

@Serializable
private data class HaokaPageCache(
    val pages: List<HaokaCachedStorePage> = emptyList(),
    val details: List<HaokaCachedDetail> = emptyList(),
)

/** 简单的返回值包装：成功放 [data]，失败放 [error]（给界面直接展示的文字）。 */
data class HaokaResponse<T>(
    val data: T? = null,
    val error: String? = null,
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
 * 172 号卡店铺的只读数据层（用户端）：
 *
 * - 商品列表：`ProductEn/Index2`，每条自带 `shareUrl` / `tuiPath`，即办理 / 推广链接。
 * - 商品详情：`H5OrderEn/Index`（POST JSON），给套餐说明、年龄、配送激活、禁发区域和上下架状态。
 *
 * 接口路径与参数名集中放在本类里；平台改名时只改这里。上架 / 下架由平台决定：
 * 列表接口只返回在售商品，详情接口的上下架标记用来在详情里拦下已下架商品。
 */
class HaokaRepository(
    private val client: HttpClient,
    private val storage: AppBlobStorage? = null,
    private val pageStorage: AppBlobStorage? = null,
) {
    private val shopId = DEFAULT_HAOKA_SHOP_ID
    private val json = Json { ignoreUnknownKeys = true }
    /** 省份 / 城市列表与 IP 定位在本进程内缓存：切回页面、重试时不用重复请求。 */
    private var provincesCache: List<HaokaProvince>? = null
    private var locationCache: HaokaLocation? = null
    /** 商品主图的内存缓存（最多 60 张、单张不超过 2MB）：列表来回滚动不重复下载。 */
    private val imageCache = LinkedHashMap<String, ByteArray>()
    private val pageCacheMutex = Mutex()

    private fun pageCacheKey(filter: HaokaStoreFilter, page: Int): String = listOf(
        page,
        filter.title,
        filter.province,
        filter.city,
        filter.priceTime,
        filter.liuLiang,
        filter.tongHua,
        filter.operator,
    ).joinToString("\u001f")

    private fun readPageCache(): HaokaPageCache = runCatching {
        pageStorage?.read()?.decodeToString()?.let {
            json.decodeFromString(HaokaPageCache.serializer(), it)
        }
    }.getOrNull() ?: HaokaPageCache()

    private suspend fun updatePageCache(transform: (HaokaPageCache) -> HaokaPageCache) {
        pageCacheMutex.withLock {
            val next = transform(readPageCache())
            try {
                pageStorage?.write(json.encodeToString(HaokaPageCache.serializer(), next).encodeToByteArray())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Cache is best-effort; a failed write never blocks the live result.
            }
        }
    }

    /**
     * 店铺商品列表（带 promote 链接）。`Province` / `City` 为空时服务端返回 0 条，所以空值统一落成“全部”。
     */
    suspend fun fetchStoreProducts(
        filter: HaokaStoreFilter,
        page: Int,
        forceRefresh: Boolean = false,
    ): HaokaResponse<HaokaStorePage> {
        val cacheKey = pageCacheKey(filter, page)
        val cached = if (forceRefresh) null else readPageCache().pages.firstOrNull { it.key == cacheKey }
        val cachedResponse = cached?.let {
            HaokaResponse(data = HaokaStorePage(it.items, it.total, it.hasMore))
        }
        if (!forceRefresh && cached != null && currentTimeMillis() - cached.savedAt in 0..PAGE_CACHE_FRESH_MS) {
            return cachedResponse!!
        }
        var httpError: String? = null
        val text = try {
            withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                val response = client.get("$H5_BASE/api/ProductEn/Index2") {
                    header(HttpHeaders.UserAgent, USER_AGENT)
                    parameter("Id", shopId)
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
            return cachedResponse ?: HaokaResponse(error = e.message?.take(160) ?: "网络连接失败")
        }
        val body = text ?: return cachedResponse ?: HaokaResponse(error = httpError ?: "请求超时")
        val parsed = parseStorePage(body, page)
        val result = parsed.data
        if (result != null) {
            updatePageCache { cache ->
                val entry = HaokaCachedStorePage(cacheKey, currentTimeMillis(), result.items, result.total, result.hasMore)
                cache.copy(pages = (cache.pages.filterNot { it.key == cacheKey } + entry).takeLast(MAX_CACHED_PAGES))
            }
            return parsed
        }
        return cachedResponse ?: parsed
    }

    /** 商品详情：给用户看套餐说明、年龄、配送/激活、禁发区域与上下架状态。 */
    suspend fun fetchProductDetail(
        productIdStr: String,
        forceRefresh: Boolean = false,
    ): HaokaResponse<HaokaProductDetail> {
        if (productIdStr.isBlank()) return HaokaResponse(error = "商品编号无效")
        val cached = if (forceRefresh) null else readPageCache().details.firstOrNull { it.productId == productIdStr }
        val cachedResponse = cached?.let { HaokaResponse(data = it.detail) }
        if (!forceRefresh && cached != null && currentTimeMillis() - cached.savedAt in 0..PAGE_CACHE_FRESH_MS) {
            return cachedResponse!!
        }
        var httpError: String? = null
        val text = try {
            withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                val payload = buildJsonObject {
                    put("userid", shopId)
                    put("pudiD", productIdStr)
                    put("chUserName", "")
                }.toString()
                val response = client.post("$H5_BASE/api/H5OrderEn/Index") {
                    header(HttpHeaders.UserAgent, USER_AGENT)
                    header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    setBody(payload)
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
            return cachedResponse ?: HaokaResponse(error = e.message?.take(160) ?: "网络连接失败")
        }
        val body = text ?: return cachedResponse ?: HaokaResponse(error = httpError ?: "请求超时")
        val parsed = parseDetail(body)
        val detail = parsed.data
        if (detail != null) {
            updatePageCache { cache ->
                val entry = HaokaCachedDetail(productIdStr, currentTimeMillis(), detail)
                cache.copy(details = (cache.details.filterNot { it.productId == productIdStr } + entry).takeLast(MAX_CACHED_DETAILS))
            }
            return parsed
        }
        return cachedResponse ?: parsed
    }

    /** 商品主图：返回原始字节，解码交给界面层（各端 ImageBitmap 解码方式一致）。 */
    suspend fun fetchImageBytes(url: String): ByteArray? {
        if (url.isBlank()) return null
        imageCache[url]?.let { return it }
        val bytes = try {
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
        if (bytes != null && bytes.size <= 2 * 1024 * 1024) {
            if (imageCache.size >= 60) {
                imageCache.keys.firstOrNull()?.let { imageCache.remove(it) }
            }
            imageCache[url] = bytes
        }
        return bytes
    }

    /** 地区选择要用的省份 / 城市列表。 */
    suspend fun fetchProvinces(): HaokaResponse<List<HaokaProvince>> {
        provincesCache?.let { return HaokaResponse(data = it) }
        val textResponse = getText("$H5_BASE/api/ProductEn/GetCitys")
        val body = textResponse.data ?: return HaokaResponse(error = textResponse.error)
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: return HaokaResponse(error = "接口返回数据异常")
        val code = root.text("code").toIntOrNull()
        if (code != null && code != 0) {
            return HaokaResponse(error = root.text("message").ifBlank { "错误码 $code" })
        }
        val list = (root["data"] as? JsonArray)
            ?.mapNotNull { element ->
                val o = element as? JsonObject ?: return@mapNotNull null
                val name = o.text("province")
                if (name.isBlank()) {
                    null
                } else {
                    HaokaProvince(name = name, cities = o.strList("cities"))
                }
            }
            .orEmpty()
        if (list.isNotEmpty()) provincesCache = list
        return HaokaResponse(data = list)
    }

    /** IP 定位：拿不到就返回错误，界面回退到“全部地区”。 */
    suspend fun fetchLocation(): HaokaResponse<HaokaLocation> {
        locationCache?.let { return HaokaResponse(data = it) }
        val textResponse = getText("$H5_BASE/api/ProductEn/GetLocation")
        val body = textResponse.data ?: return HaokaResponse(error = textResponse.error)
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: return HaokaResponse(error = "接口返回数据异常")
        val code = root.text("code").toIntOrNull()
        if (code != null && code != 0) {
            return HaokaResponse(error = root.text("message").ifBlank { "定位失败" })
        }
        val data = root["data"] as? JsonObject
            ?: return HaokaResponse(error = root.text("message").ifBlank { "定位失败" })
        val province = data.text("province")
        if (province.isBlank()) return HaokaResponse(error = "定位失败")
        val city = data.text("city")
        val location = HaokaLocation(province = province, city = city.ifBlank { "全部" })
        locationCache = location
        return HaokaResponse(data = location)
    }

    private suspend fun getText(url: String): HaokaResponse<String> {
        var httpError: String? = null
        val text = try {
            withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                val response = client.get(url) {
                    header(HttpHeaders.UserAgent, USER_AGENT)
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
            return HaokaResponse(error = e.message?.take(160) ?: "网络连接失败")
        }
        val body = text ?: return HaokaResponse(error = httpError ?: "请求超时")
        return HaokaResponse(data = body)
    }

    /**
     * 对比全店在售清单与“这台设备上一次检查”的快照，找出新上架 / 已下架，并给出销量靠前的商品 id。
     *
     * 平台接口不提供上下架时间 / 变动推送，所以这只是本机口径：在检查这一刻与上次快照比，不代表平台何时改的。
     * 没有 storage、拉取失败或拿到空清单时返回 null（避免把网络失败误报成下架）；[force] 为 true 时忽略 10 分钟节流。
     */
    suspend fun checkCatalogChanges(force: Boolean): HaokaCatalogChanges? {
        val store = storage ?: return null
        val now = currentTimeMillis()
        val previous = loadCatalogSnapshot(store)
        if (!force && previous.checkedAt > 0L && now - previous.checkedAt < CATALOG_CHECK_INTERVAL_MS) {
            val hotIds = previous.items.sortedByDescending { it.sales }.take(HOT_COUNT).map { it.id }.toSet()
            return HaokaCatalogChanges(
                firstRun = false,
                added = emptyList(),
                removed = emptyList(),
                hotIds = hotIds,
                checkedAt = previous.checkedAt,
            )
        }
        val current = fetchFullCatalog() ?: return null
        if (current.isEmpty()) return null
        val firstRun = previous.items.isEmpty()
        val previousById = previous.items.associateBy { it.id }
        val currentById = current.associateBy { it.id }
        val added = if (firstRun) emptyList() else current.filter { it.id !in previousById }
        val removed = if (firstRun) emptyList() else previous.items.filter { it.id !in currentById }
        val snapshot = HaokaCatalogSnapshot(checkedAt = now, items = current)
        try {
            store.write(json.encodeToString(HaokaCatalogSnapshot.serializer(), snapshot).encodeToByteArray())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 快照没写进去就下次再对比，本次仍可用内存里的结果。
        }
        val hotIds = current.sortedByDescending { it.sales }.take(HOT_COUNT).map { it.id }.toSet()
        return HaokaCatalogChanges(
            firstRun = firstRun,
            added = added,
            removed = removed,
            hotIds = hotIds,
            checkedAt = now,
        )
    }

    private fun loadCatalogSnapshot(store: AppBlobStorage): HaokaCatalogSnapshot =
        runCatching {
            store.read()?.decodeToString()?.let {
                json.decodeFromString(HaokaCatalogSnapshot.serializer(), it)
            }
        }.getOrNull() ?: HaokaCatalogSnapshot()

    /** 全店在售清单：默认筛选下逐页拉完（最多 10 页）；中途失败返回 null，避免误判下架。 */
    private suspend fun fetchFullCatalog(): List<HaokaCatalogItem>? {
        val out = mutableListOf<HaokaCatalogItem>()
        val seen = mutableSetOf<String>()
        for (page in 1..MAX_CATALOG_PAGES) {
            val payload = fetchStoreProducts(HaokaStoreFilter(), page, forceRefresh = true).data ?: return null
            payload.items.forEach { item ->
                val id = item.productIdStr.ifBlank { item.productId }
                if (id.isNotBlank() && seen.add(id)) {
                    out += HaokaCatalogItem(id = id, name = item.name, sales = item.sales)
                }
            }
            if (!payload.hasMore) break
        }
        return out
    }

    private fun parseStorePage(text: String, page: Int): HaokaResponse<HaokaStorePage> {
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: return HaokaResponse(error = "接口返回数据异常")
        val code = root.text("code").toIntOrNull() ?: -1
        if (code != 0) {
            val message = root.text("msg").ifBlank { root.text("message") }
            return HaokaResponse(error = message.ifBlank { "错误码 $code" })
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

    private fun parseDetail(text: String): HaokaResponse<HaokaProductDetail> {
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: return HaokaResponse(error = "接口返回数据异常")
        val code = root.text("code").toIntOrNull()
        if (code != null && code != 0) {
            val message = root.text("message").ifBlank { root.text("msg") }
            return HaokaResponse(error = message.ifBlank { "错误码 $code" })
        }
        val data = root["data"] as? JsonObject
        if (data == null) {
            val message = root.text("message").ifBlank { root.text("msg") }
            return HaokaResponse(error = message.ifBlank { "商品暂不可用" })
        }
        val pud = data["pud"] as? JsonObject
        if (pud == null) {
            val message = data.text("message").ifBlank { root.text("message") }
            return HaokaResponse(error = message.ifBlank { "商品暂不可用" })
        }
        val pack = data["pack"] as? JsonObject ?: JsonObject(emptyMap())
        val flags = data.text("flags")
        val show = !data.text("show").equals("false", ignoreCase = true)
        val flagValue = pud.text("flag")
        val onShelf = show && flags != "1" && !flagValue.equals("false", ignoreCase = true)
        val flagMessage = data.text("flagMsg")
        return HaokaResponse(
            data = HaokaProductDetail(
                name = pud.text("productName").ifBlank { pack.text("name") },
                image = pud.text("mainPic"),
                nowPrice = pud.text("nowPrice"),
                oldPrice = pud.text("oldPrice"),
                operator = pud.text("operator"),
                taocan = pud.text("taocan"),
                generalData = pud.text("tyLiuliang"),
                directData = pud.text("dxLiuliang"),
                minutes = pud.text("tonghua"),
                onShelf = onShelf,
                offShelfMessage = if (onShelf) "" else flagMessage,
                orderUrl = data.text("h5url"),
                packageName = pack.text("name"),
                packageDetail = htmlToText(pack.text("packageDetail")),
                offerDetail = htmlToText(pack.text("offerDetail")),
                ages = pack.text("ages"),
                contractPeriod = pack.text("contractPeriod"),
                expressMeth = pack.text("expressMeth"),
                actMeth = pack.text("actMeth"),
                noCitys = pack.text("noCitys"),
                range = pack.text("range"),
                offMeth = htmlToText(pack.text("offMeth")),
            ),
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
        recommended = o.text("zhutui").equals("true", ignoreCase = true),
    )

    /** 把套餐说明里的简单 HTML 转成纯文本；图片标签直接丢掉。 */
    private fun htmlToText(html: String): String {
        if (html.isBlank()) return ""
        return html
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</p\\s*>"), "\n")
            .replace(Regex("(?i)<img[^>]*>"), "")
            .replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace(Regex("[ \\t]+\\n"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }
}

private fun JsonObject.text(key: String): String =
    (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

private fun JsonObject.strList(key: String): List<String> =
    (this[key] as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        .orEmpty()
