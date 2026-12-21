package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.imagebed.ImageBed
import io.github.samolego.canta.data.recommend.Recommendations
import io.github.samolego.canta.data.recommend.RecommendedApp
import io.github.samolego.canta.data.recommend.SuggestedApp
import io.github.samolego.canta.data.recommend.ApprovedSuggestionsCache
import io.github.samolego.canta.data.recommend.recommendProjectKey
import io.github.samolego.canta.util.currentTimeMillis
import io.github.samolego.canta.data.app.AppInfo
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * 清单里 `icon` 的格式：`icon565:<边长>:<base64>`，内容是 `边长²` 个**大端 RGB565** 像素
 * （每像素 2 字节，先高字节后低字节）。写在这里而不是 UI 里，是因为**写入端**（[SharedPlanStore.add]）
 * 与**读取端**（方案卡上的拼图）必须用同一个约定，改一处忘了另一处就会静默崩成色块。
 *
 * 为什么从 `icon64:`（每像素 4 字节 ARGB）换成 RGB565：旧的 64×64 × 4 字节 = 16384 字节，
 * base64 后约 21848 字符；后端一条清单最多放 300 项，而整条 RPC 正文只有约 100 KB（单条 SQL
 * 语句的上限），于是**只装得下两个图标**，第三、第四个图标在写进去的时候就被后端丢掉了 ——
 * 用户看到的就是「4 个图标只显示 2 个」。48×48 × 2 字节 = 4608 字节 → base64 6144 字符，
 * 一份四图的清单才 24576 字符，一屏几份都不再顶预算。
 */
const val SHARED_PLAN_ICON_PREFIX = "icon565:"

/**
 * 旧格式的前缀：`icon64:<边长>:<base64>`，每像素 4 字节、顺序 A、R、G、B，边长 64。
 *
 * 只留在解码这一侧：库里已经写进去的行还是这个格式，读的时候必须还认得出来，否则老清单的图标
 * 会整片变回首字母。新写入一律用 [SHARED_PLAN_ICON_PREFIX]。
 */
private const val LEGACY_ICON_PREFIX = "icon64:"

/**
 * 图标边长（像素）。48 在 30dp 的格子里仍然清晰（Density 3 时是 90px 显示区），而 RGB565 的
 * 字节数只有 4608 —— 够小，才放得下「一份清单十来个图标」。
 */
const val SHARED_PLAN_ICON_SIDE = 48

/**
 * 最多给**前 12 个**应用编码图标，第 13 个起写空串（格子退回首字母）。
 *
 * 算一下：一份清单的图标总预算按 80000 字符算，单个图标 base64 是 6144 字符，13 个就是 79872 ——
 * 再加上每项的 `"icon"` 键、`icon565:48:` 头部、包名与显示名，必然越过 80000，也必然把后端那条
 * 单条 SQL 语句（约 100 KB）顶爆，结果就是**后几个图标被静默丢弃**。12 个 = 73728 字符，留出
 * 约 6 KB 给清单本身的文字与前缀，正好卡在预算内。要改这个数，先按上面这两条预算重算一遍。
 */
const val SHARED_PLAN_ICON_MAX_APPS = 12

/**
 * 「我关注了谁」这条边缘读最多等这么久（与 `TitleStore` 的边缘读同值、同理由）。
 *
 * 边缘是**候选快源**：等不到就退回 Supabase 的 `following_of`。反过来让它卡 30 秒，一个只是
 * 拼一下「关注」按钮状态的调用会白白拖住整屏。
 */
private const val FOLLOWING_READ_TIMEOUT_MS = 12_000L

/**
 * `mine` 的宽松读法：布尔读不出来就按数字读（`0` / `1`）。
 *
 * 边缘那份是从 SQLite 读的，`mine` 可能落成 `0` / `1`；`Boolean` 硬读一个 `0` 会抛，整条数组
 * 就跟着解析失败，界面变成「一份都没有」。所以读不动布尔就退回数字，再读不动才当 false。
 */
internal object LooseBooleanSerializer : KSerializer<Boolean> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("io.github.samolego.canta.LooseBoolean", PrimitiveKind.BOOLEAN)

    override fun deserialize(decoder: Decoder): Boolean {
        val input = decoder as? JsonDecoder ?: return decoder.decodeBoolean()
        val primitive = input.decodeJsonElement() as? JsonPrimitive ?: return false
        return primitive.booleanOrNull ?: (primitive.longOrNull?.let { it != 0L } ?: false)
    }

    override fun serialize(encoder: Encoder, value: Boolean) = encoder.encodeBoolean(value)
}

/** 解码好的一张图标：边长（像素）+ 每像素一个 ARGB Int（0xAARRGGBB）。 */
class SharedPlanIcon(val side: Int, val pixels: IntArray) {

    /**
     * 纯识别用的一句话。不把 [pixels] 展开（2304 / 4096 个数字没有人想看，日志里会刷屏）。
     *
     * 这个类**故意**不是 `data class`：[pixels] 是 `IntArray`，放进 data class 的构造参数后
     * `equals` 会退化成引用比较（数组没有结构化 `equals`），两个「长得一样」的图标会被判不等，
     * `remember(icon)` 之类就会反复重算。这里只当载体用，不参与相等性判断。
     */
    override fun toString(): String = "SharedPlanIcon(side=$side, pixels=${pixels.size})"
}

/**
 * 一份分享出去的方案里的一行：装的是什么。
 *
 * 只留包名、当时看到的显示名、版本号与安装来源——读的人照着装，名字变了也不会认错包。
 */
@Serializable
data class SharedPlanApp(
    @SerialName("package") val packageName: String = "",
    val name: String = "",
    /**
     * 图标：新格式 `icon565:<边长>:<base64>`（大端 RGB565），旧格式 `icon64:<边长>:<base64>`
     * （ARGB，见 [SHARED_PLAN_ICON_PREFIX] 与 [LEGACY_ICON_PREFIX]）。方案卡左边按这个拼成
     * 2×2 小图；空串表示分享时没拿到图标（或这一项排在第 [SHARED_PLAN_ICON_MAX_APPS] 个之后），
     * 格子退回首字母。
     */
    val icon: String = "",
    /** 分享那一刻的版本名（最多 40 字符）；老数据没有这个字段，读出来就是空串。 */
    val version: String = "",
    /** 安装来源包名，例如 `com.android.vending`；空串表示不知道。 */
    val source: String = "",
    val url: String = "",
    val note: String = "",
    /** 用户把它提交到应用库后、投票还没通过时的本地状态；已进目录的条目以目录匹配为准。 */
    val status: String = "",
) {
    /** 界面上怎么叫它：有名字用名字，没有就退回包名。 */
    val label: String get() = name.ifBlank { packageName }

    /** 只接受 http(s) 图标地址；旧的 `icon565:` / `icon64:` 压缩串不再参与展示。 */
    val remoteIconUrl: String?
        get() = icon.trim().takeIf { it.startsWith("https://") || it.startsWith("http://") }

    /** 去掉旧压缩图标，保存时把历史数据一并清理掉。 */
    fun withoutCompressedIcon(): SharedPlanApp =
        if (icon.startsWith(SHARED_PLAN_ICON_PREFIX) || icon.startsWith(LEGACY_ICON_PREFIX) ||
            icon.startsWith("RGBA64:64x64:")
        ) copy(icon = "") else this

    /** 已提交但还没被目录采纳。 */
    val pendingReview: Boolean get() = status == "pending"

    /**
     * 图标解码后的 ARGB 像素（`iconSide`² 个，每像素一个 Int）；没有图标或格式不对时为 null，
     * 格子退回首字母。
     *
     * 解码放在这里而不是 composable 里：卡片每次重组都要用它，放在数据类上就能 `remember(icon)`
     * 只算一次。**画图请配合 [iconSide] 用**（或者直接用 [decodedIcon]）：旧数据是 64 边长、
     * 新数据是 48，写死一个边长会把老图标画歪。
     */
    val iconPixels: IntArray? get() = decodedIcon?.pixels

    /** 这张图标的边长（像素）：有图标就是它自己的边长，没有图标时是 [SHARED_PLAN_ICON_SIDE]。 */
    val iconSide: Int get() = decodedIcon?.side ?: SHARED_PLAN_ICON_SIDE

    /**
     * 解好的图标：`icon565:` 与旧的 `icon64:` 都认；前缀不对、边长不对、字节数不足都答 null。
     *
     * 交给 UI 直接用，不必自己判断格式 —— 两种格式的边长不同，只有这里知道该按几个字节一个像素读。
     */
    val decodedIcon: SharedPlanIcon? get() = decodeSharedPlanIcon(icon)
}

/**
 * 分享集条目对应的系统推荐目录条目：先按包名，再按项目链接匹配。
 * 只用来优先拿系统已采集的清晰图标和链接，不把分享集内容强行当成开源推荐。
 */
fun findRecommendedApp(app: SharedPlanApp, catalog: Recommendations?): RecommendedApp? {
    val apps = catalog?.apps ?: return null
    if (app.packageName.isNotBlank()) {
        apps.firstOrNull {
            it.packageName.isNotBlank() && it.packageName.equals(app.packageName, ignoreCase = true)
        }?.let { return it }
    }
    if (app.url.isNotBlank()) {
        val key = recommendProjectKey(app.url)
        apps.firstOrNull { it.url.isNotBlank() && recommendProjectKey(it.url) == key }?.let { return it }
    }
    // 目录里少数条目没写 packageName，用精确名称兜底（已写包名的条目绝不能被同名应用错配）。
    if (app.packageName.isNotBlank() && app.name.isNotBlank()) {
        apps.firstOrNull {
            it.packageName.isBlank() && it.name.equals(app.name, ignoreCase = true)
        }?.let { return it }
    }
    return null
}

/**
 * 分享集条目对应的已上榜社区推荐：投票通过但还没进静态目录时，用它判断「待通过」已转正。
 */
fun findApprovedSuggestion(app: SharedPlanApp): SuggestedApp? {
    val rows = ApprovedSuggestionsCache.current()
    if (app.url.isNotBlank()) {
        val key = recommendProjectKey(app.url)
        rows.firstOrNull { recommendProjectKey(it.url) == key }?.let { return it }
    }
    if (app.name.isNotBlank()) {
        rows.firstOrNull { it.name.equals(app.name, ignoreCase = true) }?.let { return it }
    }
    return null
}

/**
 * 别人分享出来的一份「我这台手机装了哪些软件」。
 *
 * 和方案（`plans`，那是**要卸掉哪些**）不是一回事：这一份是**留着用哪些**，看的人照着装。
 * 后端那边是 `shared_plans` 一张表 + 五个函数（见 `server/supabase/migrations/20261215160000_shared_plans.sql`）。
 */
@Serializable
data class SharedPlan(
    val id: Long = 0L,
    val title: String = "",
    val summary: String = "",
    val apps: List<SharedPlanApp> = emptyList(),
    /** 分享者的显示名，以及背后的身份号（「我分享的」按它认）。 */
    val author: String = "",
    @SerialName("author_id") val authorId: String = "",
    /** 分享时那台机器的机型与 ROM：同一份清单换个环境未必照抄得上。 */
    val model: String = "",
    val rom: String = "",
    @SerialName("created_at") val createdAt: String = "",
    /**
     * 这份清单最后一次被改动的时间（后端下一轮才回这个字段）。
     *
     * 缺省空串时界面只显示 [createdAt]——「不知道改过没有」不该画成「刚刚改过」。
     */
    @SerialName("updated_at") val updatedAt: String = "",
    /** 有多少人点过「推荐」。 */
    val recommends: Int = 0,
    /** 有多少条评论（后端 `comments` 列，与 [recommends] 一样是聚合出来的数）。 */
    val comments: Int = 0,
    /** 这台手机投过没有：灯亮着的那一颗就是「推荐过了」。 */
    @Serializable(with = LooseBooleanSerializer::class)
    val mine: Boolean = false,
    val visibility: String = "public",
    @SerialName("cover_image") val coverImage: String = "",
    @SerialName("is_owner") val isOwner: Boolean = false,
) {
    val appCount: Int get() = apps.size
}

/** 一名推荐人：仅公开身份号与显示名，空名由界面以匿名和 ID 回退。 */
@Serializable
data class SharedPlanVoter(
    @SerialName("user_id") val userId: String = "",
    @SerialName("display_name") val displayName: String = "",
)

/**
 * 一份清单下面的一条评论。
 *
 * 与 `CommunityComments.kt` 那套（帖子评论、`community_comments`）是分开的两组表：这里的
 * `planId` 指的是 [SharedPlan.id]，不是方案（`plans`）的 id。字段名与后端 `shared_plan_comments` 的列一一对应，所以除了驼峰
 * 与下划线的差别，不需要额外映射。
 */
@Serializable
data class SharedPlanComment(
    val id: Long = 0L,
    val author: String = "",
    @SerialName("author_id") val authorId: String = "",
    val body: String = "",
    /** 发评论那台机器的机型（后端截断后的字符串，可能是空串）。 */
    val model: String = "",
    @SerialName("created_at") val createdAt: String = "",
)

/**
 * 「分享方案」那一页的后端：一份清单的读写。
 *
 * 与帖子/兑换那些一样走 [CommunityRpc]（同一个后台、同一份身份凭据），不再往 `PlanRepository`
 * 里挤——那个类已经四千多行，再加一块必然撞车。
 *
 * 每个调用各自对应一个 Postgres 函数：`shared_plans` / `shared_plan_add` / `shared_plan_vote`
 * / `shared_plan_comments` / `shared_plan_comment`，关注那两个是社交侧的 `following_of` / `follow_set`
 * （边缘那两条 `GET /api/v1/following` / `POST /api/v1/follow` 先手）。
 * 老后端没有这几个函数时 [functionMissing] 为真，页面据此说「这个版本的服务端还不支持」而不是
 * 报一个红字。
 */
class SharedPlanStore(private val rpc: CommunityRpc) {

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 边缘那几条（见 [EdgeWrite] / [EDGE_WRITE_ENABLED]）：与 RPC 同一个 client，不多开连接。
     *
     * 只认 2xx，其余一律答 null —— 正好是「这次没拿到，走原来那趟」的意思；`lazy` 是为了
     * 开关关着时一行都不碰它。
     */
    private val edgeWrite: EdgeWrite by lazy {
        EdgeWrite(rpc.httpClient, EDGE_API_BASE_URL)
    }

    /** 上一次为什么没成：后端的一句话，或 null（网络没通）。 */
    val lastError: String? get() = rpc.lastError

    /** 上一次失败是不是因为「这个部署还没有这几个函数」。 */
    val functionMissing: Boolean get() = rpc.functionMissing

    /** 上一次失败是不是根本没答（超时、断网），而不是后端拒绝。 */
    val lastFailureWasNetwork: Boolean get() = rpc.lastFailureWasNetwork

    /**
     * 读整张榜；读不到返回 null（调用方把 [lastError] 原样说出来）。
     *
     * [viewer] 是这台手机的身份号：后端靠它把「我投过没有」贴回来，别的字段都一样。
     */
    private var lastList: List<SharedPlan>? = null

    fun cachedList(): List<SharedPlan>? = lastList

    suspend fun list(viewer: String = ""): List<SharedPlan>? {
        val body = buildJsonObject { put("p_voter", viewer) }.toString()
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：原 `shared_plans` 这阵子整体 402，榜读不下来。
        // 凭据只放请求头（[EdgeWrite] 那两个头读）；匿名也读得动，带了 token 才可能把这台手机
        // 投过的标成 `mine=true`，所以这一趟必须带上 [CommunityRpc.token]。
        if (EDGE_WRITE_ENABLED) {
            val edgeText = edgeWrite.postJson("/api/v1/shared-plans", body, rpc.token())
            if (edgeText != null) {
                val plans = runCatching {
                    json.decodeFromString(ListSerializer(SharedPlan.serializer()), edgeText)
                }.getOrNull()
                if (plans != null) {
                    lastList = plans
                    return plans
                }
            }
        }
        val text = rpc.post("shared_plans", body) ?: return null
        return runCatching {
            json.decodeFromString(ListSerializer(SharedPlan.serializer()), text)
        }.getOrNull()?.also { lastList = it }
    }

    /**
     * 分享一份清单：从这台手机装着的应用里挑出来的那些。
     *
     * 后端会再校验一遍（标题非空、清单非空、最多 300 项），并把这台机器记在 [authorId] 名下；
     * 答回来的是这一份的编号，没发出去就是 null。
     *
     * 图标只给**前 [SHARED_PLAN_ICON_MAX_APPS] 个**：后端单条 SQL 语句约 100 KB、图标总预算
     * 80000 字符，再多就整条写不进去（老版本的后果是后几个图标被静默丢光）。第 13 个起写
     * `icon = ""`，界面退回显示首字母。
     *
     * 每项的 `version` 是**拼好的标签**（`2.4.0 (261126)`，只按 40 字符截断），`source` 是安装
     * 来源包名（`AppInfo.installerPackage`，平台不说就是空串）——读的人靠这两项判断「是不是同一
     * 个包、是不是官方渠道」。
     */
    suspend fun add(
        title: String,
        summary: String,
        apps: List<AppInfo>,
        author: String,
        authorId: String,
        model: String = "",
        rom: String = "",
        visibility: String = "public",
        coverImage: String = "",
    ): Long? {
        if (title.isBlank() || apps.isEmpty()) return null
        val token = rpc.token()
        val body = buildJsonObject {
            put("p_title", title)
            put("p_summary", summary)
            put(
                "p_apps",
                buildJsonArray {
                    apps.forEachIndexed { index, app ->
                        add(
                            buildJsonObject {
                                put("package", app.packageName)
                                put("name", app.name)
                                // 参考设计里版本显示成 `2.4.0 (261126)`：name 与 code 缺一不可，
                                // 所以拼好再发，后端只按 40 字符截断，不解析。
                                val label = app.versionName + " (" + app.versionCode + ")"
                                put("version", label.take(40))
                                // 谁装的（应用商店的包名）：读的人据此判断这一项是不是官方渠道来的。
                                put("source", app.installerPackage.take(60))
                                put("icon", "")
                            },
                        )
                    }
                },
            )
            put("p_author", author)
            put("p_author_id", authorId)
            put("p_model", model)
            put("p_rom", rom)
            put("p_visibility", visibility)
            put("p_cover_image", coverImage)
            if (token.isNotEmpty()) put("p_token", token)
        }.toString()
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：原 `shared_plan_add` 这阵子整体 402，一贴也发不出去。
        // 正文原样共用（边缘只认请求头里的 token）。**200 + 字面量 `null` 是业务拒绝**（标题空 /
        // 清单清洗后为空），不是没打通：拿到正文就不再回退，下面那行解析会如实答 null。
        val text = (if (EDGE_WRITE_ENABLED) edgeWrite.postJson("/api/v1/shared-plans/add", body, token) else null)
            ?: rpc.post("shared_plan_add", body)
            ?: return null
        val id = runCatching {
            json.parseToJsonElement(text).jsonObject["id"]?.jsonPrimitive?.longOrNull
        }.getOrNull()
        if (id != null) {
            lastList = lastList.orEmpty() + SharedPlan(
                id = id,
                title = title,
                summary = summary,
                author = author,
                authorId = authorId,
                model = model,
                rom = rom,
                visibility = visibility,
                coverImage = coverImage,
                apps = apps.map { app ->
                    SharedPlanApp(
                        packageName = app.packageName,
                        name = app.name,
                        version = app.versionName + " (" + app.versionCode + ")",
                        source = app.installerPackage,
                        icon = "",
                    )
                },
            )
        }
        return id
    }

    /** Create a shared collection from the editor's already-normalized app rows. */
    suspend fun addCollection(
        title: String,
        summary: String,
        apps: List<SharedPlanApp>,
        author: String,
        authorId: String,
        model: String = "",
        rom: String = "",
        visibility: String = "public",
        coverImage: String = "",
    ): Long? {
        if (title.isBlank() || apps.isEmpty()) return null
        val token = rpc.token()
        val body = buildJsonObject {
            put("p_title", title)
            put("p_summary", summary)
            put("p_apps", buildJsonArray {
                apps.forEach { app ->
                    val clean = app.withoutCompressedIcon()
                    add(buildJsonObject {
                        put("package", clean.packageName)
                        put("name", clean.name)
                        put("version", clean.version.take(40))
                        put("source", clean.source.take(60))
                        put("icon", clean.icon)
                        if (clean.url.isNotBlank()) put("url", clean.url)
                        if (clean.note.isNotBlank()) put("note", clean.note.take(500))
                        if (clean.status == "pending") put("status", "pending")
                    })
                }
            })
            put("p_author", author)
            put("p_author_id", authorId)
            put("p_model", model)
            put("p_rom", rom)
            put("p_visibility", visibility)
            put("p_cover_image", coverImage)
            if (token.isNotEmpty()) put("p_token", token)
        }.toString()
        val text = (if (EDGE_WRITE_ENABLED) edgeWrite.postJson("/api/v1/shared-plans/add", body, token) else null)
            ?: rpc.post("shared_plan_add", body)
            ?: return null
        val id = runCatching { json.parseToJsonElement(text).jsonObject["id"]?.jsonPrimitive?.longOrNull }.getOrNull()
        if (id != null) {
            lastList = lastList.orEmpty() + SharedPlan(
                id = id,
                title = title,
                summary = summary,
                apps = apps.map { it.withoutCompressedIcon() },
                author = author,
                authorId = authorId,
                model = model,
                rom = rom,
                visibility = visibility,
                coverImage = coverImage,
            )
        }
        return id
    }

    /**
     * 给清单 [id] 投一票「推荐」，答回来的是它现在的推荐数；没投上就是 null。
     *
     * 一台机器一份清单只算一票（后端主键管住），重复点不会变成两票，所以这里不必先问「投过没」。
     */
    private suspend fun writeManage(path: String, payload: String): Boolean {
        val token = rpc.token()
        val text = edgeWrite.postJson(path, payload, token) ?: return false
        return text.trim() != "null" && runCatching {
            json.parseToJsonElement(text).jsonObject["id"]?.jsonPrimitive?.longOrNull != null
        }.getOrDefault(false)
    }

    suspend fun update(
        plan: SharedPlan,
        title: String,
        summary: String,
        visibility: String,
        coverImage: String,
        apps: List<SharedPlanApp> = plan.apps,
    ): Boolean {
        if (plan.id <= 0L || title.isBlank()) return false
        val payload = buildJsonObject {
            put("p_id", plan.id)
            put("p_title", title)
            put("p_summary", summary)
            put("p_visibility", visibility)
            put("p_cover_image", coverImage)
            put("p_apps", buildJsonArray {
                apps.forEach { app ->
                    val clean = app.withoutCompressedIcon()
                    add(buildJsonObject {
                        put("package", clean.packageName)
                        put("name", clean.name)
                        put("version", clean.version)
                        put("source", clean.source)
                        put("icon", clean.icon)
                        if (clean.url.isNotBlank()) put("url", clean.url)
                        if (clean.note.isNotBlank()) put("note", clean.note.take(500))
                        if (clean.status == "pending") put("status", "pending")
                    })
                }
            })
        }.toString()
        val ok = writeManage("/api/v1/shared-plans/update", payload)
        if (ok) lastList = lastList?.map {
            if (it.id == plan.id) it.copy(
                title = title,
                summary = summary,
                visibility = visibility,
                coverImage = coverImage,
                apps = apps.map { it.withoutCompressedIcon() },
                updatedAt = currentTimeMillis().toString(),
            ) else it
        }
        return ok
    }

    suspend fun update(
        id: Long,
        owner: String,
        title: String,
        summary: String,
        visibility: String,
        coverImage: String,
        apps: List<SharedPlanApp>,
    ): Boolean {
        if (owner.isBlank()) return false
        val existing = lastList?.firstOrNull { it.id == id } ?: list(owner)?.firstOrNull { it.id == id } ?: return false
        if (existing.authorId != owner) return false
        return update(existing, title, summary, visibility, coverImage, apps)
    }

    suspend fun uploadCover(owner: String, bytes: ByteArray): String? {
        if (owner.isBlank() || bytes.isEmpty()) return null
        val id = "unicanta/应用集/${owner.trim()}-${currentTimeMillis()}.jpg"
        val boundary = ImageBed.newBoundary()
        val body = ImageBed.multipartBody(
            boundary = boundary,
            fields = listOf(
                "uid" to ImageBed.TOKEN,
                "folder" to ImageBed.folderOf(id),
                "fileName" to ImageBed.fileNameOf(id),
                "overwrite" to "0",
            ),
            fileName = ImageBed.fileNameOf(id),
            contentType = ImageBed.contentTypeOf(bytes),
            bytes = bytes,
        )
        return try {
            val response = rpc.httpClient.post(ImageBed.UPLOAD_URL) {
                header(HttpHeaders.ContentType, "multipart/form-data; boundary=$boundary")
                setBody(body)
            }
            val text = response.bodyAsText()
            if (!response.status.isSuccess()) null else runCatching {
                json.parseToJsonElement(text).jsonObject["url"]?.jsonPrimitive?.contentOrNull
            }.getOrNull() ?: ImageBed.fileUrl(id)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun delete(id: Long): Boolean {
        if (id <= 0L) return false
        val payload = buildJsonObject { put("p_id", id) }.toString()
        val ok = writeManage("/api/v1/shared-plans/delete", payload)
        if (ok) lastList = lastList?.filterNot { it.id == id }
        return ok
    }

    /** 404 not_found 始终终止回退；其它 Edge 失败仅在调用方明确标记公开资源时才回退 RPC。 */
    private suspend fun postSharedPlanWithFallback(
        path: String,
        rpcName: String,
        payload: String,
        token: String,
        allowRpcFallback: Boolean = false,
    ): String? {
        val edge = if (EDGE_WRITE_ENABLED) edgeWrite.postJsonResponse(path, payload, token) else null
        if (edge != null) {
            if (edge.statusCode in 200..299 && edge.body.isNotBlank()) {
                rpc.clearFailure()
                return edge.body
            }
            val isPrivateNotFound = edge.statusCode == 404 && runCatching {
                json.parseToJsonElement(edge.body).jsonObject["error"]?.jsonPrimitive?.contentOrNull == "not_found"
            }.getOrDefault(false)
            if (isPrivateNotFound) {
                rpc.clearFailure()
                return null
            }
        }
        return if (allowRpcFallback) rpc.post(rpcName, payload) else null
    }

    suspend fun vote(
        id: Long,
        voter: String,
        allowRpcFallback: Boolean = false,
    ): Int? {
        if (id <= 0L) return null
        val token = rpc.token()
        val body = buildJsonObject {
            put("p_id", id)
            put("p_voter", voter)
            if (token.isNotEmpty()) put("p_token", token)
        }.toString()
        // Edge 不可用时仅公开清单允许回退到 RPC；私有计划由调用方保持 fail-closed。
        // **200 + 字面量 `null` 是「方案不存在」**，拿到正文就不再回退，如实答 null。
        val text = postSharedPlanWithFallback(
            path = "/api/v1/shared-plans/vote",
            rpcName = "shared_plan_vote",
            payload = body,
            token = token,
            allowRpcFallback = allowRpcFallback,
        ) ?: return null
        return runCatching {
            json.parseToJsonElement(text).jsonObject["recommends"]?.jsonPrimitive?.longOrNull?.toInt()
        }.getOrNull()
    }

    /**
     * 推荐人名单，按投票时间升序。D1 是该名单的唯一数据源；不存在对应的旧 RPC，不回退到虚构端点。
     * 公开清单匿名可读；私有清单由请求头中的 owner token 控制，只返回身份号与显示名。
     * null = 未读到，emptyList = 已读到且尚无人推荐。
     */
    suspend fun voters(planId: Long): List<SharedPlanVoter>? {
        if (planId <= 0L || !EDGE_WRITE_ENABLED) return null
        val body = buildJsonObject { put("p_id", planId) }.toString()
        val text = edgeWrite.postJson("/api/v1/shared-plans/voters", body, rpc.token()) ?: return null
        if (text.trim() == "null") return null
        return runCatching {
            json.decodeFromString(ListSerializer(SharedPlanVoter.serializer()), text)
        }.getOrNull()?.also { rpc.clearFailure() }
    }

    /**
     * 读清单 [planId] 下的评论（新的在前，顺序由后端定）；清单不存在、或这次没拿到，都答 null。
     *
     * 公开清单评论匿名可读；私有清单评论由边缘按请求头 owner token 控制。`token` 只放请求头，不进正文。
     * 正文里字面量 `null` 表示「这份清单已经不在了」，与「网络没通」都是 null —— 调用方按
     * [lastError] 区分要不要说一句。
     */
    suspend fun comments(
        planId: Long,
        allowRpcFallback: Boolean = false,
    ): List<SharedPlanComment>? {
        if (planId <= 0L) return null
        val token = rpc.token()
        val body = buildJsonObject { put("p_id", planId) }.toString()
        // 私有清单始终 fail-closed；公开清单在边缘不可用时按原约定回 Supabase。
        val text = postSharedPlanWithFallback(
            path = "/api/v1/shared-plans/comments",
            rpcName = "shared_plan_comments",
            payload = body,
            token = token,
            allowRpcFallback = allowRpcFallback,
        ) ?: return null
        if (text.trim() == "null") return null
        return runCatching {
            json.decodeFromString(ListSerializer(SharedPlanComment.serializer()), text)
        }.getOrNull()
    }

    /**
     * 在清单 [planId] 下写一条评论，答回来的是**这条清单现在的评论数**；没写上（清单没了、正文空、
     * 被限速）就是 null。
     *
     * [model] 是发评论那台机器的机型，后端会自己截断；调用方不知道就留空，不影响写入。
     */
    suspend fun addComment(
        planId: Long,
        body: String,
        model: String = "",
        allowRpcFallback: Boolean = false,
    ): Int? {
        if (planId <= 0L) return null
        val token = rpc.token()
        // 形参叫 `body`（调用方按名字传），所以这里的正文变量不能再叫 body，免得遮蔽。
        val payload = buildJsonObject {
            put("p_id", planId)
            put("p_body", body)
            put("p_model", model)
        }.toString()
        // 私有清单始终 fail-closed；仅公开清单的 Edge 失败可按调用方设置回退 RPC。
        val text = postSharedPlanWithFallback(
            path = "/api/v1/shared-plans/comment",
            rpcName = "shared_plan_comment",
            payload = payload,
            token = token,
            allowRpcFallback = allowRpcFallback,
        ) ?: return null
        if (text.trim() == "null") return null
        return runCatching {
            json.parseToJsonElement(text).jsonObject["comments"]?.jsonPrimitive?.longOrNull?.toInt()
        }.getOrNull()
    }

    /**
     * 我关注了谁：一次读回一串身份号。
     *
     * 读不到返回 **null**（调用方按「不知道」处理），**不是**空集合——把「不知道」说成「一个都没
     * 关注」，界面就会把已经关注过的人重新画成「关注」按钮，人一点就变成了两次写入。
     *
     * 读口是边缘的 `GET /api/v1/following?owner=…`：`EdgeWrite` 只有 `postJson`，所以这一条直接
     * 用 [CommunityRpc.httpClient] 自己发（**同一个 client**，不新开连接池）。边缘拿不到就退回
     * Supabase 的 `following_of`（同一份 `p_owner`）；两边回包逐键同形（一个数组，每行
     * `owner` / `name` / `created_at` / `i_follow` / `follows_me`），所以下面只有一份解析。
     */
    suspend fun followingIds(owner: String): Set<String>? {
        val who = owner.trim()
        if (who.isEmpty()) return null
        val proof = rpc.token()
        val edgeText = followingViaEdge(who, proof)
        if (edgeText != null) {
            // 边缘成功要清掉残留的失败痕迹：`lastError` / `functionMissing` 直接转发
            // `CommunityRpc` 的同名成员，留着旧值会让一个刚拿到手的名单被当成「后端还没这一版」。
            rpc.clearFailure()
            return parseFollowingIds(edgeText)
        }
        val body = buildJsonObject { put("p_owner", who) }.toString()
        val text = rpc.post("following_of", body) ?: return null
        return parseFollowingIds(text)
    }

    /**
     * 关注 / 取关 [target]（对方身份号）。
     *
     * 成功（后端答 `following: true`）返回 true；失败 false，调用方说一句 toast。
     *
     * 写口是边缘的 `POST /api/v1/follow`，正文 `{"p_target": …, "p_follow": …}`，**身份靠请求头**：
     * 边缘那条分支要求认得出 token，认不出时回 200 + `following:false`（与 Supabase 原文同形），
     * 那是「这次没关注上」，不是通讯失败。边缘没答（4xx / 5xx / 超时 / 连不上）再退回
     * `follow_set`——它的签名里 `p_actor` 没有默认值，必须显式给，所以传空串把身份交给 token。
     */
    suspend fun setFollow(target: String, follow: Boolean): Boolean {
        val who = target.trim()
        if (who.isEmpty()) return false
        val proof = rpc.token()
        val payload = buildJsonObject {
            put("p_target", who)
            put("p_follow", follow)
        }.toString()
        val edgeText = if (EDGE_WRITE_ENABLED) edgeWrite.postJson("/api/v1/follow", payload, proof) else null
        if (edgeText != null) {
            val following = parseFollowingFlag(edgeText)
            if (following != null) {
                rpc.clearFailure()
                return following
            }
        }
        val body = buildJsonObject {
            put("p_actor", "")
            put("p_target", who)
            put("p_follow", follow)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = rpc.post("follow_set", body) ?: return false
        return parseFollowingFlag(text) == true
    }

    /**
     * 边缘的关注名单读口：`GET /api/v1/following?owner=…`，2xx 才答正文，别的都答 null。
     *
     * null 只有一个含义 —— 这次没拿到，请走原来那条 `following_of`。`owner` 交给 ktor 的
     * [parameter] 拼（它自己按 URL 规则转义），不手拼 `?owner=`：手拼时容易对已经是 `%xx` 的
     * 串二次编码，也容易漏掉 `&` / `#` 这类字符。`owner` 为空就不发（边缘对这种请求只回 `[]`，
     * 那是「这个号没人关注」，和「读不到」混在一起会误判）。
     */
    private suspend fun followingViaEdge(owner: String, token: String): String? {
        if (!EDGE_WRITE_ENABLED) return null
        if (owner.isEmpty()) return null
        return try {
            // 超时（TimeoutCancellationException）由 withTimeoutOrNull 自己收掉，这里拿到 null。
            withTimeoutOrNull(FOLLOWING_READ_TIMEOUT_MS) {
                val response = rpc.httpClient.get("$EDGE_API_BASE_URL/api/v1/following") {
                    // 只发边缘认识的那一个参数：多一个未知参数它整条判 400。
                    parameter("owner", owner)
                    // token 为空就不带：那种请求边缘必然 401，正好落回 `following_of` 那趟。
                    if (token.isNotEmpty()) {
                        header(HttpHeaders.Authorization, "Bearer $token")
                        header("X-Canta-Token", token)
                    }
                }
                if (response.status.isSuccess()) response.bodyAsText() else null
            }
        } catch (e: CancellationException) {
            // 调用方取消（页面关掉、协程被替掉）不是「边缘没答」，得照原样往上传。
            throw e
        } catch (_: Exception) {
            // 连不上、被挡、读响应体出错：都算「这次没拿到」。
            null
        }
    }

    /**
     * 关注名单的解析：`[{owner, name, created_at, i_follow, follows_me}, …]` → 身份号集合。
     *
     * 边缘与 `following_of` 逐键同形，所以只有这一份解析。三种形状都认：元素是对象（取 `owner`，
     * 老数据可能只有 `id`）、元素直接是字符串（一串身份号）、以及 `[]`。正文是字面量 `null`
     * 或根本不是数组时答 **null**（「读不到」，不是「没关注」）。
     */
    private fun parseFollowingIds(text: String): Set<String>? {
        if (text.trim() == "null") return null
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return null
        val rows = runCatching { root.jsonArray }.getOrNull() ?: return null
        return rows.mapNotNull { element ->
            runCatching {
                (element as? JsonPrimitive)?.contentOrNull
                    ?: element.jsonObject.let { row ->
                        row["owner"]?.jsonPrimitive?.contentOrNull
                            ?: row["id"]?.jsonPrimitive?.contentOrNull
                    }
            }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        }.toSet()
    }

    /** `follow` 的答案：对象里的 `following`，或者直接就是一个布尔；都认不出算 null。 */
    private fun parseFollowingFlag(text: String): Boolean? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed == "null") return null
        val root = runCatching { json.parseToJsonElement(trimmed) }.getOrNull() ?: return null
        val direct = runCatching { root.jsonPrimitive.booleanOrNull }.getOrNull()
        if (direct != null) return direct
        return runCatching {
            root.jsonObject["following"]?.jsonPrimitive?.booleanOrNull
        }.getOrNull()
    }
}

/**
 * 按前缀认格式，把 `icon` 解成 [SharedPlanIcon]：
 *
 * - `icon565:` → 大端 RGB565，每像素 2 字节（[SHARED_PLAN_ICON_PREFIX]）；
 * - `icon64:` → 旧数据，ARGB 每像素 4 字节、顺序 A、R、G、B（[LEGACY_ICON_PREFIX]）；
 * - 其它前缀：null。
 */
private fun decodeSharedPlanIcon(icon: String): SharedPlanIcon? = when {
    icon.startsWith(SHARED_PLAN_ICON_PREFIX) -> decodeRgb565Icon(icon.removePrefix(SHARED_PLAN_ICON_PREFIX))
    icon.startsWith(LEGACY_ICON_PREFIX) -> decodeLegacyIcon(icon.removePrefix(LEGACY_ICON_PREFIX))
    else -> null
}

/**
 * 解新格式：`rest` 形如 `<边长>:<base64>`，每像素 2 字节大端 RGB565。
 *
 * 解回 ARGB 用位扩展（把 5/6/5 位的最高位往低位补，`x * 255 / 31` 就是这件事的精确写法），
 * alpha 恒 255：当代的应用图标有透明边，但清单卡片下面是纯底色，半透明会让边缘发脏。
 */
@OptIn(ExperimentalEncodingApi::class)
private fun decodeRgb565Icon(rest: String): SharedPlanIcon? {
    val side = rest.substringBefore(':').toIntOrNull() ?: return null
    // 边长上限只是个保险：边长一旦被写坏（比如 100000），`IntArray(side * side)` 会直接 OOM。
    if (side !in 1..512) return null
    val bytes = decodeIconBytes(rest, side * side * 2) ?: return null
    val pixels = IntArray(side * side) { index ->
        val i = index * 2
        val hi = bytes[i].toInt() and 0xff
        val lo = bytes[i + 1].toInt() and 0xff
        val v = (hi shl 8) or lo
        val r = ((v shr 11) and 0x1f) * 255 / 31
        val g = ((v shr 5) and 0x3f) * 255 / 63
        val b = (v and 0x1f) * 255 / 31
        (0xff shl 24) or (r shl 16) or (g shl 8) or b
    }
    return SharedPlanIcon(side, pixels)
}

/** 解旧数据：`rest` 形如 `<边长>:<base64>`，每像素 4 字节、顺序 A、R、G、B（边长 64）。 */
@OptIn(ExperimentalEncodingApi::class)
private fun decodeLegacyIcon(rest: String): SharedPlanIcon? {
    val side = rest.substringBefore(':').toIntOrNull() ?: return null
    if (side !in 1..512) return null
    val bytes = decodeIconBytes(rest, side * side * 4) ?: return null
    val pixels = IntArray(side * side) { index ->
        val i = index * 4
        val a = bytes[i].toInt() and 0xff
        val r = bytes[i + 1].toInt() and 0xff
        val g = bytes[i + 2].toInt() and 0xff
        val b = bytes[i + 3].toInt() and 0xff
        (a shl 24) or (r shl 16) or (g shl 8) or b
    }
    return SharedPlanIcon(side, pixels)
}

/**
 * 取 `<边长>:<base64>` 里冒号后那段的字节，并要求长度正好等于 [expectedBytes]；否则 null。
 *
 * 长度必须严格相等：base64 解出来的长度不对，说明这段数据不是按这个格式写的（旧格式套新前缀、
 * 或者被后端截断过），这时候按 `side` 硬切出来的图只会是雪花。
 */
@OptIn(ExperimentalEncodingApi::class)
private fun decodeIconBytes(rest: String, expectedBytes: Int): ByteArray? {
    if (expectedBytes <= 0) return null
    val encoded = rest.substringAfter(':', "")
    if (encoded.isEmpty()) return null
    val bytes = runCatching { Base64.decode(encoded) }.getOrNull() ?: return null
    return bytes.takeIf { it.size == expectedBytes }
}
