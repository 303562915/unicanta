package io.github.samolego.canta.data.community

import io.github.samolego.canta.BuildInfo
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.imagebed.ImageBed
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.util.LogUtils
import io.github.samolego.canta.util.currentTimeMillis
import io.github.samolego.canta.data.recommend.AirportDetail
import io.github.samolego.canta.data.recommend.AirportListCache
import io.github.samolego.canta.data.recommend.AirportRatingResult
import io.github.samolego.canta.data.recommend.AirportSubscription
import io.github.samolego.canta.data.recommend.AirportTagVoteResult
import io.github.samolego.canta.data.recommend.AirportVoteResult
import io.github.samolego.canta.data.recommend.ApkChannel
import io.github.samolego.canta.data.recommend.AtomRelease
import io.github.samolego.canta.data.recommend.CheckInResult
import io.github.samolego.canta.data.recommend.CommunityAirport
import io.github.samolego.canta.data.recommend.CrowdAirport
import io.github.samolego.canta.data.recommend.CrowdPledgeResult
import io.github.samolego.canta.data.recommend.GithubApk
import io.github.samolego.canta.data.recommend.GithubAsset
import io.github.samolego.canta.data.recommend.GithubRelease
import io.github.samolego.canta.data.recommend.PointLedgerEntry
import io.github.samolego.canta.data.recommend.PointOffer
import io.github.samolego.canta.data.recommend.PointOrder
import io.github.samolego.canta.data.recommend.PointRedeemResult
import io.github.samolego.canta.data.recommend.PointShelf
import io.github.samolego.canta.data.recommend.PointsAccount
import io.github.samolego.canta.data.recommend.RecommendAppMetadata
import io.github.samolego.canta.data.recommend.ReleasePick
import io.github.samolego.canta.data.recommend.SuggestedApp
import io.github.samolego.canta.data.recommend.SuggestedAppVote
import io.github.samolego.canta.data.recommend.rememberSuggestedApps
import io.github.samolego.canta.data.recommend.githubOwnerOf
import io.github.samolego.canta.data.recommend.githubProxyUrl
import io.github.samolego.canta.data.recommend.githubRepoOf
import io.github.samolego.canta.data.recommend.parseExpandedAssets
import io.github.samolego.canta.data.recommend.parseNewestWithApk
import io.github.samolego.canta.data.recommend.parseReleaseAtom
import io.github.samolego.canta.data.recommend.parseReleaseList
import io.github.samolego.canta.data.recommend.parseReleases
import io.github.samolego.canta.data.recommend.recommendProjectKey
import io.github.samolego.canta.data.recommend.releasePickFromAssets
import io.github.samolego.canta.data.recommend.sortGithubAssets
import io.github.samolego.canta.util.DeviceProfile
import io.github.samolego.canta.util.DeviceIdentity
import io.github.samolego.canta.util.TelemetryConfig
import io.github.samolego.canta.util.androidReleaseOf
import io.github.samolego.canta.util.romLabelOf
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.head
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.encodeURLPathPart
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.random.Random

/** How long one backend call may take before the app treats it as never having arrived. */
private const val RPC_TIMEOUT_MS = 30_000L

/** How long the preflight waits for any answer at all: a phone with no route must be told quickly. */
private const val PROBE_TIMEOUT_MS = 6_000L

/** GitHub 的 releases 接口最多等这么久：它只是列一份资产清单，不该比后端那趟还慢。 */
private const val RELEASES_TIMEOUT_MS = 15_000L

/**
 * 消息中心那两条边缘读最多等这么久（与 [CommentEdgeRead] 的读超时同值、同理由）。
 *
 * 边缘是**候选快源**：等不到就回 Supabase 那趟，用户最多晚一点看到消息；反过来让它卡 30 秒，
 * 一个本来 1 秒就能出内容的页面会白等半分钟。
 */
private const val EDGE_INBOX_TIMEOUT_MS = 12_000L

/**
 * `/api/v1/inbox` 的 `kind` 集合：只有客户端认识的四类。
 *
 * **必须显式给，不能用边缘的默认值**（虽然现在两者相同）：`InboxKind.of(src)` 把不认识的
 * `src` 当回复读，帖子域那两栏（`post_reply` / `post_boost`）一旦混进来，画出来就是一条打不开的
 * 「回复」。要加它们得先给客户端加枚举与分组，那是一次单独的决定。
 */
private const val INBOX_EDGE_KINDS = "reply,plan_comment,comment_heart,plan_heart"

/** 边缘 `/api/v1/inbox` 的窗口上限：`per_source` 1..50、`offset` 0..1000，越界一律 400。 */
private const val INBOX_EDGE_MAX_PER_SOURCE = 50
private const val INBOX_EDGE_MAX_OFFSET = 1000

/** 边缘写一次最多等这么久：与 [EdgeWrite] 里那个 10 秒同一个口径（它是 private，这里另立一个）。 */
private const val EDGE_OWN_CONTENT_TIMEOUT_MS = 10_000L

/**
 * 一次边缘写的三种结局。
 *
 * 与 [EdgeWrite.postJson] 的区别只有一条：**4xx 业务拒绝也交回来**。那个方法把非 2xx 一律当
 * 「边缘没答」，而「只有作者本人能改 / 删」、名单超限、格式不合法、限流都是边缘已经给出的答案；
 * 把它们当网络失败退回 Supabase（那边整体 402），用户就永远看不到那句话。
 * 401（没带凭据）、5xx、超时、连不上仍然是 [Miss]：那些本来就该走回原来的路。
 */
internal sealed interface EdgePostResult {
    /** 2xx：正文原样交回。 */
    class Ok(val text: String) : EdgePostResult

    /** 4xx：边缘答了「不行」，[error] 就是它那句话，**不要**退回 Supabase。 */
    class Refused(val error: String) : EdgePostResult

    /** 没答（或者答的东西这一层用不上）：调用方照旧走 Supabase。 */
    data object Miss : EdgePostResult
}

/**
 * 边缘写一次，**把 400 / 403 / 413 / 429 也当成一种答案**。
 *
 * 为什么不放进 [EdgeWrite]：那个文件被别的域依赖，这一轮不动它（与 [PlanRepository] 里 `edgeGet`
 * 同一个理由）。头和 token 的处理跟 `EdgeWrite.send` 逐字一致：`Authorization: Bearer` 与
 * `X-Canta-Token` 都发；token 为空就一个都不带——那种请求边缘必然 401，正好落回 [EdgePostResult.Miss]。
 */
internal suspend fun HttpClient.edgePostChecked(
    path: String,
    body: String,
    token: String,
): EdgePostResult = try {
    // 超时（TimeoutCancellationException）由 withTimeoutOrNull 自己收掉，这里拿到 null。
    withTimeoutOrNull(EDGE_OWN_CONTENT_TIMEOUT_MS) {
        val response = post(EDGE_API_BASE_URL + path) {
            header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            val proof = token.trim()
            if (proof.isNotEmpty()) {
                header(HttpHeaders.Authorization, "Bearer $proof")
                header("X-Canta-Token", proof)
            }
            setBody(body)
        }
        val text = runCatching { response.bodyAsText() }.getOrDefault("")
        when {
            response.status.isSuccess() ->
                if (text.isBlank()) EdgePostResult.Miss else EdgePostResult.Ok(text)
            response.status.value == 403 || response.status.value == 400 ||
                response.status.value == 413 || response.status.value == 429 ->
                EdgePostResult.Refused(edgeRefusalOf(text))
            else -> EdgePostResult.Miss
        }
    } ?: EdgePostResult.Miss
} catch (cancelled: CancellationException) {
    // 调用方取消（页面关掉、协程被替掉）不是「边缘没答」，得照原样往上传。
    throw cancelled
} catch (_: Exception) {
    EdgePostResult.Miss
}

/** 边缘 4xx 正文里的原因：优先取 `error`（有 `field` / `max` 时补上），取不到退回原文。 */
private fun edgeRefusalOf(text: String): String {
    val obj = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
    val error = obj?.get("error")?.jsonPrimitive?.contentOrNull.orEmpty().trim()
    val field = obj?.get("field")?.jsonPrimitive?.contentOrNull.orEmpty().trim()
    val max = obj?.get("max")?.jsonPrimitive?.contentOrNull.orEmpty().trim()
    val reason = when (error) {
        "invalid_body" -> if (field.isNotEmpty()) {
            "参数 $field 不合法" + if (max.isNotEmpty()) "（上限 $max）" else ""
        } else {
            error
        }
        "payload_too_large" -> "名单太大，单次上传超出限制"
        "rate_limited" -> "操作太频繁，稍后再试"
        "identity_required" -> "身份未识别，请重启应用后再试"
        else -> error
    }
    return reason.ifBlank { text.trim().take(200) }.ifBlank { "请求被边缘拒绝" }
}

/** GitHub 对没有 User-Agent 的匿名请求直接回 403，所以这条必须有；仓库名沿用这个名字。 */
private const val GITHUB_USER_AGENT = "UniCanta"

/**
 * 网页通道的 User-Agent：`github.com` 的页面是给人看的，用浏览器式的串更稳（有些中间层会拦
 * 非浏览器 UA 的 HTML 请求）。
 */
private const val GITHUB_WEB_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) UniCanta"

/**
 * GitHub 直装包查一次缓存多久。
 *
 * 详情页会为同一个仓库问两遍（进页面问"最新是多少"、点下载再问一次），而匿名额度是每小时 60 次：
 * 连续翻几个条目就能打满，打满之后**所有**条目都显示"限流了"。
 *
 * **10 分钟**（原 64 秒）。原因是那 60 次是**按出口 IP** 算的，不是按人：走机场的人几千个共用一个
 * 出口，64 秒的缓存在热门节点上根本挡不住重复请求。10 分钟还是"发一版十分钟内就能看到"的量级，
 * 对"版本里多了哪一版"这件事没有可感知的延迟。
 */
private const val GITHUB_APK_CACHE_MILLIS = 600_000L

/**
 * 被 GitHub 回过一次 403/429 之后，多久之内不再打 API。
 *
 * 这段窗口里所有 GitHub 请求都走网页通道（`releases.atom` + `expanded_assets`，不计匿名额度）。
 * 存在的理由：额度是按小时恢复的，不知道具体还剩多少时，连续重试只会把 60 次里的一小撮继续烧掉，
 * 而且每一次都换来一个 403 加一句"限流了"。冷却 3 分钟是折中：够短，额度真的回来了（别人用了
 * 一轮之后）能立刻恢复；够长，不在一分钟内把每个条目都试一遍。
 */
private const val GITHUB_API_COOLDOWN_MILLIS = 180_000L

/**
 * 网页通道一次最多探几条 release 的资产清单。
 *
 * 每条要单独请求一次 `expanded_assets/{tag}`，探太多就把"省 API 额度"换成"发一堆网页请求"。
 * 5 条足够覆盖"最新几条里总有一条挂着 APK"的常见形状；都不挂包时，剩下的结论本来就是
 * 「这个项目没有可直装的包」，多探也没有用。
 */
private const val GITHUB_WEB_LOOKUPS = 5

/**
 * 离线快照的默认地址：`db-backup.yml` 每轮导出的 `site/db/plans.json`。
 *
 * 三个渠道按 **图床 → Pages → raw** 的顺序试（图床那组在下面）；
 * Pages 那份走 GitHub 的国内 CDN，raw 那份直连 GitHub——都失效才算真读不到。
 */
const val PAGES_SNAPSHOT_URL = "https://303562915.github.io/unicanta/db/plans.json"
const val GITHUB_SNAPSHOT_URL =
    "https://raw.githubusercontent.com/303562915/unicanta/master/site/db/plans.json"

/**
 * 包的安全分数（`package_scores_for`）快照的两个地址。
 *
 * 那个函数是只读的、**不接受身份参数**：同一个 ROM 上所有人拿到同一份数据，所以整份表适合搬进
 * 仓库。实测 377,695 个数据块（第二大，最大的是 `conversations_for` 但它要身份，搬不了）。
 * 内容是 `[{"rom","rom_version","scores":[...]}]`，`rom_version = -1` 是整个家族。
 *
 * 客户端先在这里按 rom / rom_version 本地筛，筛不出来才问后端（见 Telemetry.fetchScores）。
 */
const val PAGES_SCORES_URL = "https://303562915.github.io/unicanta/db/package_scores.json"
const val GITHUB_SCORES_URL =
    "https://raw.githubusercontent.com/303562915/unicanta/master/site/db/package_scores.json"

/**
 * 同一批快照在**图床**（国内线路）上的地址，目录 `unicanta/db`。
 *
 * 三个渠道的优先级是固定的：**图床 → Pages → GitHub raw**（读的地方见 [offlinePlans] /
 * 包分数那边见 `Telemetry.deviceScoresFromSnapshot`）。
 *
 *   * 图床是自建的 Cloudflare ImageBed，国内直连最快——APK 更新包早就走这条路（`file_bed`），
 *     这几份 JSON 是同一套做法；
 *   * 它在 GitHub 之外**另存一份**：`db-backup.yml` 每一轮把 `site/db/` 下那几份 JSON 与
 *     `ops/db-backup/` 的存档一起传上去，回读比对 sha256 通过才算数。仓库丢了/被墙了，
 *     图床上那份还在；
 *   * Pages 走 GitHub 的国内 CDN，raw 直连 GitHub——两个都失效才算真读不到；
 *   * 再往下才是磁盘落盘那份、APK 内置那份（`bundledSnapshot()`），那是断网时的保底。
 *
 * 域名与根目录不在这里写死：拼自 `ImageBed.kt`，换图床只改那一处。
 */
const val BED_DB_BASE_URL = ImageBed.BASE_URL + "/file/" + ImageBed.ROOT + "/db"

/** 方案快照的图床地址（`db-backup.yml` 传的 `site/db/plans.json`）。 */
const val BED_SNAPSHOT_URL = "$BED_DB_BASE_URL/plans.json"

/** 包安全分数快照的图床地址（`db-backup.yml` 传的 `site/db/package_scores.json`）。 */
const val BED_SCORES_URL = "$BED_DB_BASE_URL/package_scores.json"

/**
 * 机场价目目录的图床地址（`airport-catalog-sync.yml` 传的 `site/airports/catalog.json`）。
 *
 * 客户端以前只读随包那一份，于是「新机场 / 调价」要等发版；现在先读图床、再读 Pages，
 * 都读不到才回随包那份（见 `AirportCatalog.load`）。
 */
const val BED_AIRPORTS_URL = "$BED_DB_BASE_URL/airports.json"

/** 机场价目目录的 Pages 地址：图床不通时的第二渠道（与 [BED_AIRPORTS_URL] 同一份文件）。 */
const val PAGES_AIRPORTS_URL = "https://303562915.github.io/unicanta/airports/catalog.json"

/**
 * 已上榜推荐应用的最新版 APK 镜像清单（`tools/mirror-apps.py` 生成、`app-mirror.yml` 每 6 小时跑）。
 *
 * 键是 `owner/repo`，每条带 `tag` / `size` / 图床直链。客户端用它回答「这条应用有没有国内源、
 * 国内源是不是和 GitHub 上这一版同一版」——只有 tag 对得上才用镜像，对不上说明镜像还没同步到这一版。
 */
const val BED_APP_MIRROR_URL = "$BED_DB_BASE_URL/app_mirror.json"

/** 同一份清单的 Pages 地址（`site/apps/mirror.json`，随全站发到 gh-pages）。 */
const val PAGES_APP_MIRROR_URL = "https://303562915.github.io/unicanta/apps/mirror.json"

/**
 * 机型图片清单的图床地址（`tools/device_images/crawl.py` 生成，传 `unicanta/db/device_images.json`）。
 *
 * 这是「别人主页 / 方案卡上那台手机长什么样」的图源：按零售编号（`model`）查一张图。
 * 与方案快照同一套 图床 → Pages → raw 顺序（见 [BED_DEVICE_IMAGES_URL] 的读法 [deviceImage]）。
 */
const val BED_DEVICE_IMAGES_URL = "$BED_DB_BASE_URL/device_images.json"
const val PAGES_DEVICE_IMAGES_URL = "https://303562915.github.io/unicanta/db/device_images.json"
const val GITHUB_DEVICE_IMAGES_URL =
    "https://raw.githubusercontent.com/303562915/unicanta/master/site/db/device_images.json"

/** 一台机型的一张图：酷安原始图 + 图床镜像。键是 [model]（零售编号）。 */
@Serializable
data class DeviceImage(
    val model: String,
    @SerialName("market_name")
    val marketName: String = "",
    /** `device_images.json` 里归一化后的别名（多为中文营销名）。 */
    @SerialName("matched_alias")
    val matchedAlias: String = "",
    /**
     * 酷安原始 https 图。`image.coolapk.com` 的 https 对 png/jpg 会被腾讯 EdgeOne 拦成 567 错误页
     * （webp 不受影响），所以客户端实际加载走 [image]，这里只留作溯源。
     */
    @SerialName("coolapk_logo")
    val coolapkLogo: String = "",
    /** 图床直链（`unicanta/机型/<model>.<ext>`），客户端实际加载的图。 */
    val image: String = "",
)

/** `site/db/device_images.json` 的顶层结构。 */
@Serializable
private data class DeviceImagesPayload(val images: List<DeviceImage> = emptyList())

/**
 * 社区机场列表快照的地址（`db-backup.yml` 传的 `site/db/airport_entries.json`）。
 *
 * 机场列表原来只走 `airport_entries` RPC：后端一挂、或者一个只开了内网的人，机场页就是
 * 「还没拉到」。快照让它和方案一样有 图床 → Pages → raw → 本地 这条兜底。
 * **不含订阅链接**：订阅只由 `airport_subscription` 按身份现发，快照里没有也不该有。
 */
const val BED_AIRPORT_ENTRIES_URL = "$BED_DB_BASE_URL/airport_entries.json"
const val PAGES_AIRPORT_ENTRIES_URL = "https://303562915.github.io/unicanta/db/airport_entries.json"
const val GITHUB_AIRPORT_ENTRIES_URL =
    "https://raw.githubusercontent.com/303562915/unicanta/master/site/db/airport_entries.json"

/** 众筹机场快照的地址（`db-backup.yml` 传的 `site/db/crowd_airports.json`），渠道同上。 */
const val BED_CROWD_AIRPORTS_URL = "$BED_DB_BASE_URL/crowd_airports.json"
const val PAGES_CROWD_AIRPORTS_URL = "https://303562915.github.io/unicanta/db/crowd_airports.json"
const val GITHUB_CROWD_AIRPORTS_URL =
    "https://raw.githubusercontent.com/303562915/unicanta/master/site/db/crowd_airports.json"

/** 快照最多等这么久；它是兜底，不该比一次正常请求还慢。 */
private const val SNAPSHOT_TIMEOUT_MS = 15_000L

/** 图床那一源单独用一个更短的超时：下一条源是 GitHub，没必要为一个国内直连地址等满 15 秒。 */
private const val SNAPSHOT_BED_TIMEOUT_MS = 6_000L

/** 推荐页是用户点击进入详情的热路径：CF 快照等 8 秒就够，失败后尽快用静态快照。 */
private const val RECOMMEND_SNAPSHOT_TOTAL_BUDGET_MS = 8_000L

/** CF 读失败后短时间内不再重复等满 8 秒；用本机快照/RPC 顶一下，30 秒后再试 CF。 */
private const val RECOMMEND_EDGE_RETRY_BACKOFF_MS = 30_000L

/**
 * 公开快照一次要多少行：Pages 那条投影的上限就是 100（要多了直接 400），所以取上限，
 * 剩下靠 `before` 游标由 [PublicSnapshotAdapter.refresh] 翻完。
 */
private const val SNAPSHOT_PAGE_LIMIT = 100

/**
 * 一个投影字段当**可空**数字读：缺格、null、不是数字都给 null。
 *
 * 与 [snapshotLong] 的分工：「没填」和「填了 0」在金额、群号这类字段上不是一回事——众筹整单总价
 * 空着就不画那一格，总价 0 是「免费」；群号 0 更是根本不存在的群。拿 0 顶替「没填」会凭空画出一个
 * 错的数字。只给这两格用，所以留在这个文件里而不是放进 `PublicSnapshotAdapter.kt` 的公共助手。
 */
private fun JsonObject.optionalSnapshotLong(key: String): Long? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toLongOrNull()

private fun JsonObject.optionalSnapshotDouble(key: String): Double? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toDoubleOrNull()

/**
 * 某份 CF 快照是不是「这次运行里刚读到过」（[SNAPSHOT_CACHE_TTL_MS] 之内）。
 *
 * `readAt == 0` = 还没读过，一律算不新鲜（先去刷一次）。见机场那两处 `airportSnapshotReadAt`。
 */
private fun snapshotFresh(readAt: Long): Boolean =
    readAt != 0L && currentTimeMillis() - readAt < SNAPSHOT_CACHE_TTL_MS

/**
 * 把几个源各自的失败原因拼成一句短话，给「路线」日志用。
 *
 * 例：`图床=超时或连不上 / Pages=HTTP 404 / GitHub raw=内容为空`。一个都没记下来
 * （三个源 URL 全是空串）时给一句人话，别把空串写进日志。
 */
private fun routeFailures(failures: List<String>): String =
    if (failures.isEmpty()) "三个源都没配" else failures.joinToString(" / ")

/**
 * 快照读失败之后，多久之内不再重试。
 *
 * 这条现在是「每次列方案都会走」的热路径（见 [offlinePlans]）。三个源各有超时，
 * 断网时一次刷新就是几十秒的等待；失败后停 60 秒，期间直接走后端那条路。
 */
private const val SNAPSHOT_RETRY_BACKOFF_MS = 60_000L

/**
 * 快照内存缓存的有效期。
 *
 * **5 分钟**（原 30 秒）。30 秒是 2026-11-27 为「提交完立刻能看到」收紧的，那会儿 `plans.json`
 * 才 320 KB，带宽不要钱。现在它 **878 KB**，而且快照已经从「后端挂了才走的兜底」变成了
 * [plansAll] / [plansFor] 的**首选来源**：进应用详情页、进安全规则页、刷一次列表，只要距上次
 * 拉取超过 30 秒，就要把整份 878 KB 从图床重新下一遍。图床是 Cloudflare Pages + Functions 的
 * 免费档，10 万次 Functions 请求一天，已经被打到 75%，而最大的单一来源就是客户端自己这轮狂拉。
 *
 * 所以时效不再靠短 TTL 兜：**写路径自己主动失效**（见 [dropSnapshotCaches]）——刚提交完方案、
 * 刚投完票，缓存当场作废，下一次读必然去拿新的，「提交完立刻能看到」照样成立；没人写的时候
 * 就安心用旧的那份。TTL 现在只剩「别人改的，我这边多久能看到」这一个用途，5 分钟够。
 *
 * 这条缓存**必须有**：2026-11-27 有人提交方案后，自己开着 App 一天都看不到它，
 * 就是因为缓存原来永不过期（见 [snapshotCache]）。现在兜住这件事的是两条：TTL 兜底 +
 * 写成功之后的主动失效。
 */
private const val SNAPSHOT_CACHE_TTL_MS = 300_000L

/**
 * 自己刚写过方案之后，多久之内「快照与后端都没答上」仍允许退回离线快照。
 *
 * 方案读路径始终先把边缘快照放第一位（`plans_visible` 已即时并集本机写入），写窗口不再用来
 * 绕开快照 —— 绕开只会去问已经 402 的 Supabase RPC。这个时间只影响失败后的最后一道兜底。
 */
private const val PLAN_WRITE_FRESH_MS = 90_000L

/**
 * 随包带的那一份方案快照（composeResources/files/plans_snapshot.json）。
 *
 * 由 db-backup.yml 在每次生成 site/db/plans.json 之后一并写进来，所以它和线上那份同源。
 * 只在两张网络源都读不到时用它 —— 断网的人看到的应该是"某个时刻的真实社区"，不是空白。
 */
private const val BUNDLED_SNAPSHOT_PATH = "files/plans_snapshot.json"

/** 推荐应用元数据接口：匿名批量读 / 带 token 记录下载事件。 */
private const val RECOMMEND_APP_META_PATH = "/api/v1/recommend-app-meta"
private const val RECOMMEND_APP_META_BATCH_SIZE = 30
private const val RECOMMEND_APP_META_CACHE_TTL_MS = 60_000L

/** One community plan: a set of packages someone removed and confirmed by a reboot. */
@Serializable
data class CommunityPlan(
    val id: Long,
    val title: String,
    val note: String,
    val packages: List<String>,
    val votes: Int,
    val comments: Int,
    val createdAt: String,
    val rebootedAt: String,
    /** Identity of the uploader; only that identity may delete the plan. */
    val owner: String = "",
    /** True for a plan uploaded without a reboot proof: older rows, kept and labelled as such. */
    val isTest: Boolean = false,
    /** The name the uploader uses today; empty when the backend does not send it (old deployment). */
    val uploader: String = "",
    /**
     * The phone the plan was made on. Empty on rows from a deployment that predates the device
     * columns; the page then cannot say whether the plan fits this phone, and treats it as "this
     * one" instead of inventing a mismatch.
     */
    val brand: String = "",
    val model: String = "",
    /**
     * The model's marketing name ("Redmi K70") when the uploader's ROM reported one. The retail
     * number in [model] is what MIUI/HyperOS puts in `ro.product.model`, and nobody recognises it.
     */
    val marketName: String = "",
    val rom: String = "",
    val romVersion: Int = 0,
    /**
     * The ROM's own build string ("16.0.3"), as the uploader's phone reported it. Empty on rows
     * from a deployment that predates the column.
     *
     * One model ships several builds a year, and the package set that is safe on one is not the
     * same claim on the next: two plans for the same phone can differ only in this. The label
     * shows it, [sameBuild] compares it, and the page warns when it is not the reader's build.
     */
    val romBuild: String = "",
    /**
     * The Android API level the uploader ran when the reboot check passed. 0 on rows from a
     * deployment that predates the column, which is why it only ever extends [deviceLabel] and
     * never stands in for something the row does not have.
     */
    val sdk: Int = 0,
    /**
     * 服务端按本机 token 认出的查看者算出来的「我这一票还在不在」：
     * `true` 投过且仍生效，`false` 没投过 / 已撤回，`null` = 旧边缘没给这一格（或匿名读）。
     * 导入的旧逐人票也在服务端按 active 语义答出来，所以老用户的按钮能在这里点亮。
     */
    val myVote: Boolean? = null,
) {
    /**
     * What the card shows next to the avatar: the uploader's name, or the identity number
     * ("#10000") for a plan from before names were synced.
     */
    val authorName: String
        get() = uploader.ifBlank { if (owner.isNotEmpty()) "#$owner" else "" }

    /**
     * "Redmi K70 · HyperOS 2", or "" when the backend did not say which device this is for.
     *
     * Every part here comes from the row — the *uploader's* phone and build — never from the reader's
     * own [DeviceProfile]: the detail page also shows the reader's device next to it, and a header
     * that repeated the reader's model would say "this plan is mine" about somebody else's phone.
     * A row that carries only a model code still reads as something: the code is better than silence.
     *
     * The Android release comes from the plan's own [sdk] — the level the uploader ran when the
     * reboot check passed — so the line describes one phone start to finish. Backends that predate
     * that column send no [sdk], and the line then stops after the ROM instead of guessing.
     */
    val deviceLabel: String
        get() = buildList {
            val phone = marketName.ifBlank { model }
            if (phone.isNotBlank()) add(phone)
            if (rom.isNotBlank()) add(romLabelOf(rom, romVersion, romBuild))
            androidReleaseOf(sdk).takeIf { it.isNotEmpty() }?.let { add("Android $it") }
        }.joinToString(" · ")

    /**
     * Whether this plan was made for [profile]'s own build. A plan from an older deployment
     * carries no device at all, and "unknown" must not read as "another phone": only a known,
     * different model or build does.
     */
    fun matches(profile: DeviceProfile?): Boolean {
        if (profile == null || model.isBlank()) return true
        if (!model.equals(profile.model, ignoreCase = true)) return false
        if (rom.isBlank()) return true
        return rom.equals(profile.rom, ignoreCase = true) && romVersion == profile.romVersion
    }

    /**
     * Whether this plan was proven on exactly the build [profile] runs — "16.0.501" against
     * "16.0.3" answers false.
     *
     * [matches] deliberately stays at the major version: hiding every plan of the same ROM because
     * the phone took a point update would empty the page for most readers. This is the narrower
     * question the detail page asks, to say out loud that the package list may not fit yet.
     */
    fun sameBuild(profile: DeviceProfile?): Boolean {
        if (profile == null) return true
        if (romBuild.isBlank() || profile.romBuild.isBlank()) return true
        return romBuild.equals(profile.romBuild, ignoreCase = true)
    }
}

/**
 * 一个人同步到云端的「卸载记录」：他当前卸掉的包 + 冻结的包。默认私密（[isPublic] false），
 * 只有本人能看；开了公开之后别人才能在主页看到这份名单。
 */
sealed interface DeletionRecordResult {
    data class Found(val record: DeletionRecord) : DeletionRecordResult
    data object Empty : DeletionRecordResult
    data object NetworkFailure : DeletionRecordResult
    data object InvalidResponse : DeletionRecordResult
    data class Failed(val reason: String) : DeletionRecordResult
}

/**
 * 某个人方案列表的这次调用结果。
 *
 * 用来把「后端答了空列表」和「这次没拿到」分开：共享的 `lastError` / `lastFailureWasNetwork`
 * 会被同一个仓储上并行的其它请求改写，页面不能靠回读它们判断这一趟成没成。
 */
sealed interface PlansByOwnerResult {
    data class Success(val plans: List<CommunityPlan>) : PlansByOwnerResult
    data object NetworkFailure : PlansByOwnerResult
    data class Failed(val reason: String) : PlansByOwnerResult
}

/** 一次卸载记录同步的结果，语义与 [PlansByOwnerResult] 相同。 */
sealed interface DeletionSyncResult {
    /** 后端答了：`accepted` 为 false 是业务拒绝（身份对不上），不是网络失败。 */
    data class Answered(val accepted: Boolean) : DeletionSyncResult
    data class Failed(val reason: String) : DeletionSyncResult
    data object NetworkFailure : DeletionSyncResult
}

data class DeletionRecord(
    val owner: String = "",
    val uninstall: List<String> = emptyList(),
    val frozen: List<String> = emptyList(),
    val isPublic: Boolean = false,
    val updatedAt: String = "",
    /**
     * 这份名单是哪台手机同步上来的：`brand` / `rom` / `romVersion` / `model`（零售编号）/
     * `codename`（机型代号）。全空表示旧客户端同步的、后端还没有这几列——那时没法算机型专属规则。
     */
    val brand: String = "",
    val rom: String = "",
    val romVersion: Int? = null,
    val model: String = "",
    val codename: String = "",
) {
    val total: Int get() = uninstall.size + frozen.size
    val counts: String get() = "卸载 ${uninstall.size} · 冻结 ${frozen.size}"

    /**
     * 「23127PN0CC · HyperOS 16」这样一行，给详情页说明"这份名单来自哪台手机"。型号优先用
     * [model]（零售编号），没有就退机型代号；ROM 名由 [romLabelOf] 拼。设备信息全空时是空串。
     */
    val deviceLabel: String
        get() {
            val phone = model.ifBlank { codename }
            // rom 为空时 romLabelOf 会回一句「Android」，那是猜测不是记录，所以只在真有 ROM 时才拼。
            val system = if (rom.isBlank()) "" else romLabelOf(rom, romVersion ?: 0, "")
            return listOf(phone, system).filter { it.isNotBlank() }.joinToString(" · ")
        }

    /**
     * 拿这份名单的来源设备当 [DeviceProfile]，给安全规则算标记用。
     *
     * 只填规则真正看的三样（[DeviceProfile.brand] / [DeviceProfile.rom] /
     * [DeviceProfile.romVersion] / [DeviceProfile.device]），其余留空：那些是「本机」才有的东西
     * （指纹、构建号），别人的名单里没有，也不该编一个出来。设备信息全空时返回 null——
     * 老记录照旧只命中全机型规则，不能假装它是某台机。
     */
    fun deviceProfile(): DeviceProfile? {
        if (brand.isBlank() && rom.isBlank() && codename.isBlank()) return null
        return DeviceProfile(
            brand = brand,
            model = model,
            device = codename,
            sdk = 0,
            release = "",
            rom = rom,
            romVersion = romVersion ?: 0,
            fingerprint = "",
        )
    }
}

/** Id of the local "test upload" row: never a server id, so it can be told apart. */
const val TEST_PLAN_ID: Long = -1L

/**
 * A comment under a plan or an app page.
 *
 * [replyTo] is what makes a thread: 0 for the comment that starts the conversation, the starter's
 * [id] for an answer to it. A backend that predates the thread table sends neither id nor parent,
 * which is why both default to 0 and the row still reads as a plain comment.
 */
@Serializable
data class PlanComment(
    val author: String,
    val body: String,
    val createdAt: String,
    /** The comment's own id; 0 when the server did not send one. */
    val id: Long = 0L,
    /** The comment this one answers; 0 when it starts a thread. */
    val replyTo: Long = 0L,
    /**
     * The identity number behind [author], as the backend keeps it. A display name can be picked
     * twice or changed at any time; the number is what says a comment belongs to the plan's
     * uploader ("作者"), and what keeps "delete" working after a rename.
     */
    val authorId: String = "",
    /** How many answers hang under this comment. */
    val replies: Int = 0,
    /**
     * How many hearts the comment carries. It is the only reaction a comment has: a wrong comment is
     * answered, not counted down, which is why there is no second number beside this one.
     */
    val likes: Int = 0,
    /** Whether this install is one of those hearts. */
    val liked: Boolean = false,
    /** The phone it was written on ("Redmi K70"); empty on comments written before it was kept. */
    val deviceModel: String = "",
    /** Its system, the way the ROM line reads ("HyperOS 2"); the API level is not shown at all. */
    val systemName: String = "",
    /**
     * 写这条评论的人**到底卸没卸**这个包（只在应用页有）：true = 他的方案/卸载记录里有它，
     * false = 他留过卸载清单但里面没有它，null = 他什么都没留下、或者不知道是谁写的。
     *
     * 为什么不看投票：点一票只要一下，跟正文里那句「可以删」是同一句话。方案里那一串包才是他
     * 在自己手机上真动过的东西，所以页面拿它摆在名字旁边，红「删」/ 绿「未删」。
     */
    val authorRemoved: Boolean? = null,
    /**
     * 这条评论的星级：1..5；**0 = 后端还没给这一列**（不是"打了 0 星"）。
     *
     * TODO(comment-rating)：`comments_for` 现在没有 `rating`。客户端先按这个字段名读，缺列时
     * 整行星星不画，评论本身照常显示——所以后端一加列，界面自动亮，不用再改一次前端。
     * 后端要做的：`community_comments` 加 `rating smallint`（1..5，可空），`comments_for` 输出
     * `rating`，`comment_add` 收 `p_rating`（见 `RecommendDetailScreen` 里发送那一段的 TODO）。
     */
    val rating: Int = 0,
    /** 点踩数；TODO(comment-dislike)：等 `comments_for` 输出 `dislikes`。 */
    val dislikes: Int = 0,
    /** 本机踩过没有；TODO(comment-dislike)：等 `comments_for` 输出 `disliked`。 */
    val disliked: Boolean = false,
    /**
     * 写这条评论的人的用户等级（1..N）；0 = 后端没给。
     *
     * TODO(comment-level)：等级由后端按身份算（经验/活跃度），客户端只负责画徽章。
     * 要的接口：`comments_for` 输出 `level`（或 `identity_level`）。
     */
    val level: Int = 0,
    /** 当前这条评论对应的举报单；0 / 空串 = 没有人举报过。 */
    val reportId: Long = 0L,
    /** pending = 评审中，banned = 已处理；空串 = 没有举报。 */
    val reportStatus: String = "",
    val reportAgree: Int = 0,
    val reportDisagree: Int = 0,
) {
    /** "Redmi K70 · HyperOS 2", or "" when the writer's device is unknown. */
    val deviceLabel: String
        get() = buildList {
            if (deviceModel.isNotBlank()) add(deviceModel)
            if (systemName.isNotBlank()) add(systemName)
        }.joinToString(" · ")
}

/**
 * A comment's hearts, as the backend counts them: how many there are, and whether this install is
 * one of them. Returned by the tap so the page shows the server's number, not its own guess.
 */
data class CommentLikes(val likes: Int = 0, val liked: Boolean = false)

/**
 * 本机对一个包的表态：可以删 / 不可以删 / 不知道。
 *
 * 加「不知道」的原因和级别修正那一页一样：一个没见过、也没试过的包，本来就只有两句话可选，
 * 硬选一边等于往票箱里塞噪声——而且这一票会算进「X 人可以删 · 60%」那个比例里。
 * 表态成 [UNKNOWN] 表示「我看过这个问题，但我不确定」；它**不进任何比例的分母**，
 * 后端 `package_vote_counts` 的 yes/no 只数 true/false（`can_remove` 为 null 的行天然被排除）。
 *
 * [wire] 就是后端 `package_vote_choice` 收的那三个值。
 */
@Serializable
enum class PackageVerdict(val wire: String, val label: String) {
    CAN_REMOVE("yes", "可以删"),
    CANNOT_REMOVE("no", "不可以删"),
    UNKNOWN("unknown", "不知道"),
    ;

    companion object {
        /** 后端 `package_my_vote_choice` 回的值；认不出来是 null（等于"没问到"）。 */
        fun ofWire(raw: String?): PackageVerdict? =
            values().firstOrNull { it.wire == raw?.trim()?.lowercase() }

        /**
         * 本机笔记（`AppNoteStore.packageVerdicts`）只有两态：那是在「不知道」之前存的，
         * true = 可以删、false = 不可以删、null = 这一栏本来就没有记录。
         */
        fun ofLocal(canRemove: Boolean?): PackageVerdict? = when (canRemove) {
            true -> CAN_REMOVE
            false -> CANNOT_REMOVE
            null -> null
        }
    }
}

/**
 * What people said about removing one package: "it was fine" against "it broke something".
 *
 * Two scopes at once, because both are worth seeing: [canRemove]/[cannotRemove] only count the
 * votes cast on this model and ROM version, the `all` ones count every device.
 *
 * [unknown]/[allUnknown] 只是"有多少人说了不知道"，**不是票**：它们不进 [total] / [share]，
 * 页面单独写成一句「N 人不知道”。因为拿一句弃权去摊薄那个百分比是没有道理的。
 */
@Serializable
data class PackageVotes(
    val canRemove: Int = 0,
    val cannotRemove: Int = 0,
    val allCanRemove: Int = 0,
    val allCannotRemove: Int = 0,
    val bySystem: Map<String, Pair<Int, Int>> = emptyMap(),
    val unknown: Int = 0,
    val allUnknown: Int = 0,
    /** 每个系统版本里说「不知道」的人数；与 [bySystem] 同一个键。 */
    val bySystemUnknown: Map<String, Int> = emptyMap(),
) {
    /** Votes on this device. */
    val total: Int get() = canRemove + cannotRemove

    /** Votes on every device. */
    val allTotal: Int get() = allCanRemove + allCannotRemove

    /** Share of "this can go" on this device, null while nobody voted. */
    val share: Float? get() = if (total == 0) null else canRemove.toFloat() / total

    /** Share of "this can go" across all devices, null while nobody voted. */
    val allShare: Float? get() = if (allTotal == 0) null else allCanRemove.toFloat() / allTotal

    companion object {
        val EMPTY = PackageVotes()
    }
}

/**
 * 后端 `ban_status` 的答案：这台机器被封了没有，以及封的是谁、为什么、什么时候。
 *
 * 它不是"一整张黑名单"，只回答**命中本机**的那一条——所以可以放心落到本机存储里（见
 * `util/BanRecord.kt`），断网后照样拦人。
 */
data class BanStatus(
    val banned: Boolean = false,
    /** 命中的那条封禁记的 token（可能为空：只封了设备指纹）。 */
    val token: String = "",
    /** 命中的那条封禁记的设备指纹（可能为空：只封了 token）。 */
    val deviceKey: String = "",
    /** 被封的身份号；空串 = 后端没记。 */
    val userId: String = "",
    /** 封号时那个号用的名字；空串 = 不知道。 */
    val name: String = "",
    /** 运营填的理由；空串 = 没填。 */
    val reason: String = "",
    /** 封禁时间（后端的时间戳文本）；空串 = 不知道。 */
    val at: String = "",
)

/**
 * An identity as the backend knows it: the token it resolves to, the number it owns, and the
 * display name the user picked. [name] is empty until they rename themselves, in which case the
 * install code is shown instead.
 */
data class UserProfile(
    val token: String,
    val userId: Long,
    val name: String = "",
    /** 后端带回来的「是否设过头像」；没这个字段的老后端当没设过。 */
    val hasAvatar: Boolean = false,
    /**
     * Cloudflare 设备命中时，当前 token 是否已被挂到返回的身份上。
     * false 表示 token 还归另一个身份，旧客户端如果直接采用返回的 userId，就会出现「主页是旧号、
     * 聊天却按 token 的新号发」；null 表示老后端没有这个字段。
     */
    val tokenAdopted: Boolean? = null,
)
/**
 * Reads and writes the community plans for the caller's own device. Matching is exact on model,
 * codename, ROM and ROM version: a plan for another build is worthless and potentially harmful,
 * so it is never shown.
 */
class PlanRepository(
    private val client: HttpClient,
    private val baseUrl: String = TelemetryConfig.BASE_URL,
    private val apiKey: String = TelemetryConfig.PUBLISHABLE_KEY,
    /**
     * 这台手机的身份凭据。上传方案、投票、写评论这三件"署上自己的名"的事会把它一起交给后端，
     * 后端据此确认号码真是这个 token 的，而不是信客户端自报的那一串——号码在界面上是公开的，
     * 只认它等于谁都能替别人署名。
     *
     * 默认拿不到凭据（空串），那时一个 `p_token` 也不发，后端照旧按自报的号码处理。
     * [delete] / [setNote] / [deleteComment] 那几条本来就把 token 当必填参数收，不受这个默认值影响。
     */
    private val identityToken: suspend () -> String = { "" },
    /** 当前查看者的快照缓存键；默认取进程记住的身份（有号用号，否则 token）。 */
    private val viewerKey: () -> String = { rememberedViewerKey() },
/**
     * 后端整个不通时，社区方案从 GitHub 读。
     *
     * `.github/workflows/db-backup.yml` 每天把"重启验证通过的方案"导成 `site/db/plans.json`，形如
     * `plans_for` / `plans_all` 的返回行（点赞已算好、按点赞排序）。后端挂掉（2026-11-24 那三次
     * 全站空白）或者这台手机根本连不上 Supabase 时，社区至少还能看着这份离线快照。
     *
     * 只覆盖"读方案"这一条：上传、投票、评论都得写库，离线快照不假装能写。
     */
    private val snapshotUrl: String = GITHUB_SNAPSHOT_URL,
    /**
     * 同一份快照的**第一渠道**：图床（国内直连最快，也是 GitHub 之外的另一份）。
     *
     * 传空串就是「这一趟先跳过图床」，顺序不变（接着试 Pages、raw）。
     */
    private val snapshotBedUrl: String = BED_SNAPSHOT_URL,
    /** 同一份快照的备用源：Pages 走国内 CDN，raw 走 GitHub，总有一个先通。 */
    private val snapshotMirrorUrl: String = PAGES_SNAPSHOT_URL,
    /**
     * 快照读到之后落盘的那一处；null 表示不落盘（测试、或接线的人还没接）。
     *
     * 2026-11-26 加。三个源的分工现在是：
     *   ① Pages / ② raw —— 有网时最新；
     *   ③ APK 内置 —— 断网时是**装机那天**的社区；
     *   ④ 这一处 —— 断网时是**上次联网时**的社区，比 ③ 新。
     *
     * ③ 和 ④ 的差别就是「装完机一直没网」和「昨天还联过网」：后者才是一个人真正会遇到的场景。
     * 落盘复用既有的 `PlanCache`（`StoredData.PLAN_CACHE`，本来就在存「上次看到的方案」），
     * 所以这里只传两个挂起函数，不把整个仓储和数据层绑在一起。
     */
    private val persistSnapshot: (suspend (List<CommunityPlan>) -> Unit)? = null,
    /** 读回 [persistSnapshot] 存下的那一份；null 表示没有或读不出来。 */
    private val loadPersisted: (suspend () -> List<CommunityPlan>)? = null,
) {
    private val json = Json { ignoreUnknownKeys = true }
    /**
     * 快照读成功过一次就记着，别每次进列表都重新拉一遍几百 KB。
     *
     * **但它会过期**（[SNAPSHOT_CACHE_TTL_MS]）。2026-11-27 的真事：有人 03:36 提交了方案
     * （`plans.id=381`，真我 Neo8），而 `db-backup` 03:24 刚生成过快照、下一次要到 03:45，
     * 于是 GitHub 上那份还没有他。这时如果他（或任何人）在 03:24 之后已经打开过列表，
     * 这一格缓存**永远不会失效**——App 开着一天就一天看不到，刷新也没用，因为刷新走的是
     * 同一个 `offlinePlans()`，第一行就是 `snapshotCache?.let { return it }`。
     *
     * 所以缓存要带时间：过了 TTL 就重新去网上读一次。五分钟这个量级既不会让用户等
     * （有旧内容可用时先画旧的、后台换新的），也不会让一份 878 KB 的文件被反复下载；
     * 自己刚提交完这种「必须立刻看到」的场景由 [dropSnapshotCaches] 直接作废缓存兜住。
     */
    private var snapshotCache: List<CommunityPlan>? = null

    /** [snapshotCache] 是什么时候填的；配合 [SNAPSHOT_CACHE_TTL_MS] 判过期。 */
    private var snapshotCachedAt: Long = 0L

    /**
     * 边缘整表方案快照上一次成功刷新的时间。
     *
     * `plansAll` 以前只要盘上有缓存就永远直接返回，别人新传的方案、自己刚改的内容可能一直停在
     * 旧计数（群里「还停留在 117 个方案」「新上传的没同步」）。现在按 [SNAPSHOT_CACHE_TTL_MS]
     * 过期重拉；自己写过方案时 [dropSnapshotCaches] 会把它清零，下一次读必然重新刷新。
     */
    private var planSnapshotReadAt: Long = 0L

    /** Last successful network read time for plans.json (image bed / Pages / GitHub raw). */
    val plansSnapshotSyncedAt: Long
        get() = snapshotCachedAt

    /**
     * 最近一次**方案写入**（提交 / 改备注 / 删除）的时间，0 = 这次运行还没写过。
     *
     * 见 [PLAN_WRITE_FRESH_MS]：方案读路径始终优先边缘快照（`plans_visible` 已并集本机写行），
     * 这个时间只决定「快照与后端都没答上时是否退回落盘快照」。不加锁：这个值只当「近似判据」用，
     * 并发下读到旧值最坏的后果是多读一次快照，不会给出错误答案 —— 为它去抢 [plansSnapshotLock]
     * 反而会把列表读串行化。
     */
    private var planWrittenAt: Long = 0L

    /** 记下「刚写过方案」。 */
    private fun markPlanWritten() {
        planWrittenAt = currentTimeMillis()
    }

    /** [PLAN_WRITE_FRESH_MS] 之内写过方案：快照与后端都没答上时仍允许退回离线快照。 */
    private val planWrittenRecently: Boolean
        get() = planWrittenAt != 0L && currentTimeMillis() - planWrittenAt < PLAN_WRITE_FRESH_MS

    /**
     * 推荐域写成功后作废本机落盘/内存快照缓存：下一次读必须重新问 D1
     * （`recommendations_visible` 已即时并集本机写入）；边缘不可用时仍走磁盘缓存/后端回落。
     */
    private fun invalidateRecommendationSnapshot() {
        invalidateSnapshotCache(RECOMMENDATION_SNAPSHOT_CACHE_KEY)
    }

    /**
     * 上一次「两个源都读不到」的时间（单调递增的本机时钟）。
     *
     * 2026-11-26 加：快照从「兜底」变成了 [plansAll] / [plansFor] 的**首选来源**，于是它从
     * 「后端挂了才走」变成「每次列表都要走」。Cache 只在**成功**时填，读失败就会反复重来 ——
     * 而这里两轮各 15 秒超时，真要断网，一次列表刷新就要卡 30 秒。
     *
     * 所以失败之后 [SNAPSHOT_RETRY_BACKOFF_MS] 内直接返回空（调用方于是走后端那条路），
     * 不再重试。用单调时钟而不是墙上时间：用户改系统时间不该影响这里的判断。
     */
    private var snapshotFailedAt: Long = 0L

    /**
     * 方案快照离线链同一时刻只让一个协程去拉（推荐快照改走 D1 接口后不再需要单独的锁）。
     */
    private val plansSnapshotLock = Mutex()

    /** 机型图片清单读成功一次的缓存；与 [snapshotCache] 同理（一份十几 KB，别反复拉）。 */
    @Volatile
    private var deviceImagesCache: Map<String, DeviceImage>? = null

    /** [deviceImagesCache] 的填充时间，配合 [SNAPSHOT_CACHE_TTL_MS] 判过期。 */
    private var deviceImagesCachedAt: Long = 0L

    /** 上一次三个源都不通的时间；与 [snapshotFailedAt] 同一条退避规矩。 */
    private var deviceImagesFailedAt: Long = 0L

    /** 机型图片清单的离线链锁；与 [plansSnapshotLock] 同一理由。 */
    private val deviceImagesLock = Mutex()

    /**
     * `plan_catalog`（232 行、约 46 KB）读成功一次的缓存。
     *
     * 它回答的是「社区里有哪些机型、各多少方案/人」，**所有人看同一份**，且变化比方案本身还慢
     * （新机型才 +1 行）。之前没有任何缓存，选择器每开一次就整包重拉 46 KB。复用
     * [SNAPSHOT_CACHE_TTL_MS] 的 5 分钟窗口，业务上无感，出站少一条热路径。
     */
    @Volatile
    private var catalogCache: List<CatalogBuild>? = null

    /** [catalogCache] 的填充时间，配合 [SNAPSHOT_CACHE_TTL_MS] 判过期。 */
    private var catalogCachedAt: Long = 0L

    /**
     * 让两份快照缓存立刻过期：自己刚写过库，下一次读必须拿新的。
     *
     * 只在自己那次写**成功**之后调（被拒还清缓存等于白拉一次 878 KB）。有了它，
     * [SNAPSHOT_CACHE_TTL_MS] 才敢放长到分钟级：「提交完立刻能看到」由这里保证，
     * 不再靠把每一份快照的下载频率压到 30 秒。
     */
    private fun dropSnapshotCaches() {
        snapshotCache = null
        snapshotCachedAt = 0L
        planSnapshotReadAt = 0L
        // 边缘方案快照是本机落盘的那份按 viewer 分格的缓存：三份路由实例（整表 / 我的 / 按机型）
        // 写后都要作废旧内容，否则刚写的方案或票会被写前缓存盖住。
        invalidateSnapshotCache(PLAN_SNAPSHOT_CACHE_KEY)
        invalidateSnapshotCache(PLANS_BY_OWNER_SNAPSHOT_CACHE_KEY)
        invalidateSnapshotCache(PLANS_FOR_MODEL_SNAPSHOT_CACHE_KEY)
    }

    /**
     * 读离线快照：先图床，再 Pages，再 raw；三个都不通才落到磁盘 / 随包那份。
     *
     * 失败不出声（不写 [lastError] / [lastFailureWasNetwork]）：这一趟是**内容来源**，
     * 不是一次业务请求，它失败时调用方看到的是「这边没有，去问后端」，不该被改写成另一种错误。
     */
    suspend fun offlinePlans(): List<CommunityPlan> {
        // 缓存只在 TTL 内算数（见 snapshotCache 的注释）：过了就重新去网上读一次。
        // 读失败时下面还有「磁盘 → APK 内置」两层，所以这里不用担心把内容弄丢。
        snapshotCache?.let {
            if (currentTimeMillis() - snapshotCachedAt < SNAPSHOT_CACHE_TTL_MS) return it
        }
        return plansSnapshotLock.withLock {
            // 等锁的这段时间里别的调用可能已经拉到了一份，先看缓存。
            snapshotCache?.let {
                if (currentTimeMillis() - snapshotCachedAt < SNAPSHOT_CACHE_TTL_MS) return@withLock it
            }
            // 刚失败过就别再去网上试：这条现在是热路径（每次列表），不能让它反复等满超时。
            // 但**不能就此返回空** —— 那把这个"保底"自己变成了坏消息。退避期间读本地：
            // 先磁盘（上次联网那份），再 APK 内置（打包那份）。
            if (snapshotFailedAt != 0L && currentTimeMillis() - snapshotFailedAt < SNAPSHOT_RETRY_BACKOFF_MS) {
                val persisted = runCatching { loadPersisted?.invoke() }.getOrNull().orEmpty()
                if (persisted.isNotEmpty()) {
                    // 磁盘那份也不标成「刚读到」：它可能比网上那份旧，下一轮该继续尝试联网。
                    return@withLock persisted
                }
                return@withLock bundledSnapshot()
            }
            // 图床给更短的超时：它就在国内，6 秒没回基本就是连不上；GitHub 那两个源保持 15 秒。
            // 三个源全断时这一趟最多 6+15+15 秒，只比原来两轮多 6 秒，失败退避照样挡住后续。
            //
            // 第三个分量是「路线」的名字：日志页的「路线」筛选按它读（见 LogUtils.ROUTE_TAG），
            // 所以这里的字面量就是界面上会看到的字，别随手改。
            val sources = listOf(
                Triple(snapshotBedUrl, SNAPSHOT_BED_TIMEOUT_MS, "图床"),
                Triple(snapshotMirrorUrl, SNAPSHOT_TIMEOUT_MS, "Pages"),
                Triple(snapshotUrl, SNAPSHOT_TIMEOUT_MS, "GitHub raw"),
            )
            // 每个源为什么没成：会拼进最后那条 WARNING，日志页才看得出这次是超时、404 还是空文件。
            val failures = mutableListOf<String>()
            for ((url, timeoutMs, route) in sources) {
                if (url.isBlank()) continue
                val text = try {
                    withTimeoutOrNull(timeoutMs) {
                        val response = client.get(url)
                        if (response.status.isSuccess()) {
                            response.bodyAsText()
                        } else {
                            failures += "$route=HTTP ${response.status.value}"
                            null
                        }
                    }
                } catch (e: CancellationException) {
                    // 页面切走 / 刷新重建会把这一趟取消。那**不是**「源不可用」：既不该记成
                    // 失败，也不该触发 60 秒退避（否则接下来一分钟都只能读本地那份）。
                    // `runCatching` 会把 CancellationException 一起吞掉，所以这里必须用 try/catch。
                    throw e
                } catch (e: Throwable) {
                    failures += "$route=${e::class.simpleName ?: "异常"}"
                    null
                }
                if (text == null) {
                    if (failures.none { it.startsWith("$route=") }) failures += "$route=超时或连不上"
                    continue
                }
                val rows = parsePlans(text)
                // 解析出一个空表多半是文件被写坏了：那也算没读到，接着试下一个源。
                if (rows.isEmpty()) {
                    failures += "$route=内容为空"
                    continue
                }
                LogUtils.i(LogUtils.ROUTE_TAG, "方案快照 · $route（${rows.size} 条）")
                snapshotCache = rows
                snapshotCachedAt = currentTimeMillis()
                snapshotFailedAt = 0L
                // 同时落盘：下次断网时读的就是这一份（比 APK 内置那份新）。
                // 失败吞掉 —— 存不进去不该让这次成功的读取变成失败。
                runCatching { persistSnapshot?.invoke(rows) }
                return@withLock rows
            }
            // 三个网络源都不通 → 先用**上次联网时落盘的那一份**。
            //
            // 2026-11-26 加：前两个源都在网络上，一个断网的人（或者一个只开了内网的人）会得到
            // 空列表，而方案列表现在是 [plansAll] / [plansFor] 的**首选**来源 —— 空列表直接等于
            // 「社区是空的」，那是在说假话。
            //
            // 顺序是「磁盘 → APK 内置」而不是反过来：磁盘那份是这个手机上**最近一次**看到的社区，
            // 内置那份是**打包那天**的。只有在从来没联网成功过（磁盘是空的）时才退回内置。
            snapshotFailedAt = currentTimeMillis()
            val persisted = runCatching { loadPersisted?.invoke() }.getOrNull().orEmpty()
            if (persisted.isNotEmpty()) {
                LogUtils.w(
                    LogUtils.ROUTE_TAG,
                    "方案快照 · ${routeFailures(failures)} → 磁盘那份（${persisted.size} 条）",
                )
                snapshotCache = persisted
                return@withLock persisted
            }
            LogUtils.w(LogUtils.ROUTE_TAG, "方案快照 · ${routeFailures(failures)} → 随包内置")
            bundledSnapshot()
        }
    }

    /**
     * 按零售编号查一台机型的图：先图床，再 Pages，再 raw；读不到返回 null。
     *
     * 失败不出声（不写 [lastError] / [lastFailureWasNetwork]）：这是一条「装饰」来源，
     * 没有图就退回纯文字，不该被当成一次业务错误。
     */
    suspend fun deviceImage(model: String): DeviceImage? {
        val key = model.trim().lowercase()
        if (key.isBlank()) return null
        return deviceImages()?.get(key)
    }

    /**
     * 按营销名查机型图：`device_images.json` 按零售编号存，HyperOS 目录只有设备名
     * （`小米 13`、`REDMI K90 Pro Max`、多别名用 `/` 分隔）。归一化后在 `model` /
     * `market_name` / `matched_alias` 上比较，查不到返回 null。
     */
    suspend fun deviceImageByName(name: String): DeviceImage? {
        val wanted = name.split('/', '|')
            .map { normalizeDeviceImageName(it) }
            .filter { it.isNotBlank() }
            .toSet()
        if (wanted.isEmpty()) return null
        return deviceImages()?.values?.firstOrNull { image ->
            listOf(image.model, image.marketName, image.matchedAlias).any { value ->
                val key = normalizeDeviceImageName(value)
                key.isNotBlank() && key in wanted
            }
        }
    }

    private fun normalizeDeviceImageName(value: String): String = buildString {
        value.lowercase().forEach { ch -> if (ch.isLetterOrDigit()) append(ch) }
    }

    /** 读一次清单并在内存里保留（图床 → Pages → raw，失败退避）。 */
    private suspend fun deviceImages(): Map<String, DeviceImage>? {
        deviceImagesCache?.let {
            if (currentTimeMillis() - deviceImagesCachedAt < SNAPSHOT_CACHE_TTL_MS) return it
        }
        return deviceImagesLock.withLock {
            deviceImagesCache?.let {
                if (currentTimeMillis() - deviceImagesCachedAt < SNAPSHOT_CACHE_TTL_MS) return@withLock it
            }
            // 刚失败过就别再去网上试（退避窗口内退回上一份缓存，没有就是 null）。
            if (deviceImagesFailedAt != 0L && currentTimeMillis() - deviceImagesFailedAt < SNAPSHOT_RETRY_BACKOFF_MS) {
                return@withLock deviceImagesCache
            }
            val sources = listOf(
                Triple(BED_DEVICE_IMAGES_URL, SNAPSHOT_BED_TIMEOUT_MS, "图床"),
                Triple(PAGES_DEVICE_IMAGES_URL, SNAPSHOT_TIMEOUT_MS, "Pages"),
                Triple(GITHUB_DEVICE_IMAGES_URL, SNAPSHOT_TIMEOUT_MS, "GitHub raw"),
            )
            for ((url, timeoutMs, route) in sources) {
                if (url.isBlank()) continue
                val text = try {
                    withTimeoutOrNull(timeoutMs) {
                        val response = client.get(url)
                        if (response.status.isSuccess()) response.bodyAsText() else null
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    null
                }
                if (text.isNullOrBlank()) continue
                val images = runCatching { json.decodeFromString<DeviceImagesPayload>(text) }
                    .getOrNull()?.images.orEmpty()
                if (images.isEmpty()) continue
                val map = images.associateBy { it.model.trim().lowercase() }
                LogUtils.i(LogUtils.ROUTE_TAG, "机型图片 · $route（${images.size} 台）")
                deviceImagesCache = map
                deviceImagesCachedAt = currentTimeMillis()
                deviceImagesFailedAt = 0L
                return@withLock map
            }
            deviceImagesFailedAt = currentTimeMillis()
            deviceImagesCache
        }
    }

    /**
     * 读随包那一份方案快照；读不到就是空表（文件被删、或打包时漏了）。
     *
     * 单独提出来是因为它现在有两个调用点：网络两张源都失败时，以及 [SNAPSHOT_RETRY_BACKOFF_MS]
     * 的退避窗口内。两处都必须给出「有内容」，否则保底这一层等于不存在。
     */
    private suspend fun bundledSnapshot(): List<CommunityPlan> {
        // 同一份 TTL：内置那份是 APK 里读出来的，内容不会变，但**缓存里可能已经换成网络那份**
        // （磁盘 → 内置这条链上，读到的可能是别的来源留下的旧值），所以同样按时间放行。
        snapshotCache?.let {
            if (currentTimeMillis() - snapshotCachedAt < SNAPSHOT_CACHE_TTL_MS) return it
        }
        val rows = runCatching {
            parsePlans(Res.readBytes(BUNDLED_SNAPSHOT_PATH).decodeToString())
        }.getOrDefault(emptyList())
        // 成功读出来就进缓存：后面整个会话都不必再碰这个文件。
        if (rows.isNotEmpty()) {
            snapshotCache = rows
            // 内置那份不标成新鲜：它最旧，下一轮该继续尝试联网。
        }
        return rows
    }

    /**
     * 机场列表的快照兜底：图床 → Pages → raw → 盘上那份 → 随包那份。
     *
     * 与 [offlinePlans] 同一套顺序，但**不进内存缓存**：机场票数变得快，快照只该在后端没答时
     * 兜底，下一次刷新仍先问后端。读到就用 [AirportListCache.write] 落盘，冷启动的盘上那份
     * 因此也会换成新的。
     */
    private suspend fun airportSnapshot(who: String): List<CommunityAirport> {
        val sources = listOf(
            Triple(BED_AIRPORT_ENTRIES_URL, SNAPSHOT_BED_TIMEOUT_MS, "图床"),
            Triple(PAGES_AIRPORT_ENTRIES_URL, SNAPSHOT_TIMEOUT_MS, "Pages"),
            Triple(GITHUB_AIRPORT_ENTRIES_URL, SNAPSHOT_TIMEOUT_MS, "GitHub raw"),
        )
        readJsonRows(sources, ::parseAirport, "机场列表快照")?.let { rows ->
            AirportListCache.write(who, rows)
            return rows
        }
        val disk = AirportListCache.read(who)
        if (disk.isNotEmpty()) {
            LogUtils.w(LogUtils.ROUTE_TAG, "机场列表快照 · 三源都不通 → 盘上那份（${disk.size} 家）")
            return disk
        }
        return bundledAirportEntries()
    }

    /** 众筹列表的快照兜底；规则与 [airportSnapshot] 一致。 */
    private suspend fun crowdAirportSnapshot(who: String): List<CrowdAirport> {
        val sources = listOf(
            Triple(BED_CROWD_AIRPORTS_URL, SNAPSHOT_BED_TIMEOUT_MS, "图床"),
            Triple(PAGES_CROWD_AIRPORTS_URL, SNAPSHOT_TIMEOUT_MS, "Pages"),
            Triple(GITHUB_CROWD_AIRPORTS_URL, SNAPSHOT_TIMEOUT_MS, "GitHub raw"),
        )
        readJsonRows(sources, ::parseCrowdAirport, "众筹机场快照")?.let { rows ->
            AirportListCache.writeCrowd(who, rows)
            return rows
        }
        val disk = AirportListCache.readCrowd(who)
        if (disk.isNotEmpty()) {
            LogUtils.w(LogUtils.ROUTE_TAG, "众筹机场快照 · 三源都不通 → 盘上那份（${disk.size} 条）")
            return disk
        }
        return bundledCrowdAirports()
    }

    /** 三个源里读第一份能解析出非空列表的；都读不到返回 null（失败原因进「路线」日志）。 */
    private suspend fun <T> readJsonRows(
        sources: List<Triple<String, Long, String>>,
        parse: (kotlinx.serialization.json.JsonElement) -> T,
        label: String,
    ): List<T>? {
        val failures = mutableListOf<String>()
        for ((url, timeoutMs, route) in sources) {
            if (url.isBlank()) continue
            val text = try {
                withTimeoutOrNull(timeoutMs) {
                    val response = client.get(url)
                    if (response.status.isSuccess()) response.bodyAsText() else null
                }
            } catch (e: CancellationException) {
                // 切页面把这一趟取消 ≠ 源不可用：不记失败，原样抛出去。
                throw e
            } catch (_: Throwable) {
                null
            }
            if (text == null) {
                failures += "$route=超时或连不上"
                continue
            }
            val rows = runCatching {
                json.parseToJsonElement(text).jsonArray.map(parse)
            }.getOrNull()
            if (rows.isNullOrEmpty()) {
                failures += "$route=内容为空"
                continue
            }
            LogUtils.i(LogUtils.ROUTE_TAG, "$label · $route（${rows.size} 条）")
            return rows
        }
        LogUtils.w(LogUtils.ROUTE_TAG, "$label · ${routeFailures(failures)}")
        return null
    }

    /** 随包的机场列表快照（`files/airports_snapshot.json`）；读不到就是空表。 */
    private suspend fun bundledAirportEntries(): List<CommunityAirport> = runCatching {
        json.parseToJsonElement(Res.readBytes("files/airports_snapshot.json").decodeToString())
            .jsonArray.map(::parseAirport)
    }.getOrDefault(emptyList())

    /** 随包的众筹列表快照（`files/crowd_airports_snapshot.json`）；读不到就是空表。 */
    private suspend fun bundledCrowdAirports(): List<CrowdAirport> = runCatching {
        json.parseToJsonElement(Res.readBytes("files/crowd_airports_snapshot.json").decodeToString())
            .jsonArray.map(::parseCrowdAirport)
    }.getOrDefault(emptyList())

    /**
     * 这一次写调用要带上的凭据；取不到就是空串。
     *
     * 出错吞掉：凭据读失败不该让一次投票整个失败，最坏只是回到"信自报号码"的老样子。
     */
    private suspend fun callerToken(): String =
        runCatching { identityToken() }.getOrDefault("").trim()

    /** 级别修正这边要同一份凭据；`LevelFixRepository` 拿不到 private 的 [callerToken]。 */
    suspend fun callerTokenForLevelFix(): String = callerToken()

    /**
     * 边缘的一次**公开读**（`GET`，只带查询串）：给别的仓储用的薄包装。
     *
     * 为什么放在这里而不是让 `LevelFixRepository` 自己发请求：它手上那个 [HttpClient] 是一次性的
     * （`EdgeWrite(HttpClient(), …)`），而读侧要的是本仓储这套已经配好的客户端与同一套超时 /
     * 「拿不到就答 null」的约定（见 [edgeGet]）。null 的含义照旧只有一个：这次没拿到，请走 RPC。
     *
     * `token` 默认空 = 匿名读；「我投过哪一档」那种要认人的读自己把凭据传进来。
     */
    internal suspend fun edgeReadJson(
        path: String,
        query: List<Pair<String, String>>,
        token: String = "",
    ): String? = edgeGet(path = path, query = query, token = token)

    /** 这个应用有多少账号收藏了它；读不到返回 null，页面就不显示数字。 */
    suspend fun favoriteAppCount(packageName: String): Int? {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return null
        val text = edgeReadJson(
            path = "/api/v1/favorite-apps",
            query = listOf("count" to "1", "package" to pkg),
        ) ?: return null
        return runCatching {
            json.parseToJsonElement(text).jsonObject["count"]?.jsonPrimitive?.intOrNull
        }.getOrNull()
    }

    /**
     * 一个包的级别修正（`level_fixes_for`），原样返回 JSON。
     *
     * 级别修正放在 [io.github.samolego.canta.data.community.LevelFixRepository] 里解析，这里只管
     * 发请求：应用的列表页每进一次已经四个请求了，级别修正不能让它变五个。
     */
    suspend fun levelFixesFor(body: String): String? = rpc("level_fixes_for", body)

    /** 提一条级别修正（`level_fix_add`），返回原样 JSON。 */
    suspend fun addLevelFix(body: String): String? = rpc("level_fix_add", body)

    /** 给级别修正投票（`level_fix_vote`），返回原样 JSON。 */
    suspend fun voteLevelFix(body: String): String? = rpc("level_fix_vote", body)

    /**
     * 三个维度（级别 / 后果 / 系统应用）的投票现状（`level_fix_ballots_for`），原样返回 JSON。
     *
     * 解析在 [LevelFixRepository] 里做，与上面三条同一个分工：这里只管发请求。
     */
    suspend fun levelFixBallotsFor(body: String): String? = rpc("level_fix_ballots_for", body)

    /** 投三个维度里的一个（`level_fix_ballot_vote_v2`：带显示名），返回投完之后三个维度的完整计数。 */
    suspend fun voteLevelFixBallot(body: String): String? = rpc("level_fix_ballot_vote_v2", body)

    /** 最近的投票记录（`level_fix_ballot_history`），原样返回 JSON：谁在哪个维度投了什么。 */
    suspend fun levelFixBallotHistory(body: String): String? = rpc("level_fix_ballot_history", body)

    /**
     * 一个包的印章票数（`stamp_votes_for`）：每枚章几票、我投了哪一枚、现在盖的是哪一枚。
     *
     * 解析在 [LevelFixRepository] 里做，与上面几条同一个分工。
     */
    suspend fun stampsFor(body: String): String? = rpc("stamp_votes_for", body)

    /** 给一个包盖一枚章（`stamp_vote`）：一人一包一票，重复投 = 改票。 */
    suspend fun voteStamp(body: String): String? = rpc("stamp_vote", body)

    /**
     * Why the last call came back empty: the backend's own message when it refused (a missing
     * function, a rejected upload, a bad key), or the network error. "上传失败" without this is a
     * dead end, so the pages that can fail show it.
     */
    var lastError: String? = null
        private set

    /**
     * True when the last call failed because nothing answered — no route out, a blocked host, a
     * timeout — rather than because the server refused what was sent. An upload that never left the
     * phone has to be told apart from one the server rejected: only the first is a network or VPN
     * problem, and only the first is worth telling the user to check their connection.
     */
    var lastFailureWasNetwork: Boolean = false
        private set

    /**
     * 把「上一次调用」的错误状态清成「答上了」。
     *
     * 快照命中时**必须**调它：那条路一个请求都不发，于是 [lastError] /
     * [lastFailureWasNetwork] 会保留上一次调用留下的值；调用方普遍按
     * `lastError == null && !lastFailureWasNetwork` 判断这一趟的结果可不可信，
     * 残留值会把一份明明拿到手的列表判成「没读到」。
     *
     * 2026-11-27 的真事：别人给某人的方案点了赞，他从互动消息点进去却看不到那个方案 ——
     * 列表其实查到了（快照里就有），只是被残留的错误状态判成失败，页面停在旧内容上。
     *
     * **新增任何「不发请求就返回」的路径，都要调这个。**
     */
    private fun markAnswered() {
        lastError = null
        lastFailureWasNetwork = false
    }

    /**
     * The newest row of each kind this install was actually shown by [inboxPage], keyed by kind.
     *
     * The inbox is four sources merged into one stream, and the page hands the whole stream to a
     * list that filters it in place: switching tabs makes no call and reports nothing, so "this tab
     * was opened" does not exist as a signal here. What does exist is the rows that reached the
     * screen — and that is the honest evidence for moving a tab's read position. A kind whose rows
     * were served has been seen; a kind that still has news below the first page has not.
     *
     * Only ever grows, and only ever forwards: an old entry is behind the stored cursor and does
     * nothing. Replaced wholesale rather than mutated, so a concurrent read sees one consistent map.
     */
    private var servedSinceCount: Map<InboxKind, String> = emptyMap()

    /** Which identity [servedSinceCount] belongs to: another account's rows are not evidence here. */
    private var servedOwner: String = ""

    /**
     * GitHub 直装包的短缓存：`owner/repo|通道|abis` → （查的时刻，答案）。
     *
     * 答案是 `GithubApk?`，null 也缓存——"这个项目确实没有可装的包"同样是结论，重复问一遍
     * 只会白白吃掉匿名额度。
     */
    private val githubApkCache = mutableMapOf<String, Pair<Long, GithubApk?>>()

    /**
     * 「这个项目有哪些版本」的短缓存：`owner/repo|abis` → （查的时刻，列表）。
     *
     * 与 [githubApkCache] **分开两张表**，TTL 却用同一个 [GITHUB_APK_CACHE_MILLIS]：
     *   - 分开是因为 key 的语义不同，硬塞进一张表（例如把 `ApkChannel` 那一段写成 `"all"`）会让
     *     两边互相污染——一次通道查询失败留下的 null 会被当成"这个项目没有版本"；
     *   - 同一个 TTL 是因为它们打的是同一个受限资源：匿名每小时 60 次。详情页进来就会连着问
     *     「有哪些版本」和「默认那条装不装得上」，两条都按 64 秒挡一遍，正好是同一轮页面刷新。
     *
     * key 里不放通道：这一趟要的就是全部通道一次列全。
     */
    private val githubReleasesCache = mutableMapOf<String, Pair<Long, List<GithubRelease>>>()

    /**
     * 上一次被 GitHub 回 403/429 的时刻 + [GITHUB_API_COOLDOWN_MILLIS]；在此之前不再打 API。
     *
     * 只有一个数、没有按仓库分开：额度是按**出口 IP** 算的，一个仓库撞限流就说明这个 IP 已经被
     * 别人用完了，换下一个仓库去问只会同样被回 403——而每一次 403 都是一次真实请求。
     */
    private var githubApiBlockedUntil = 0L

    /** What one call to the backend came back as. */
    private sealed interface Call {
        class Ok(val text: String) : Call
        class Refused(val reason: String) : Call
        object Unreachable : Call
    }

    /**
     * Whether the community backend answers at all.
     *
     * 探的是上传方案真正会走的 CF 边缘（`GET [EDGE_API_BASE_URL]/api/v1/upload-challenge`，不带凭据，
     * 边缘只答 405、不签发 nonce）：以前探的是 Supabase 的 REST 根，Supabase 整体 402 或连不上时，
     * 明明 CF 能收的提交也被预检拦在按钮上。Any answer proves reachability — a 405 is still a host
     * that answered — so the check is about the route, not about the call.
     */
    suspend fun isReachable(): Boolean =
        answers { client.get(EDGE_API_BASE_URL + "/api/v1/upload-challenge") }
    // 这里不写 BackendHealth：调用它的人自己知道该怎么处理这个答案。
    // 主界面的确认探测要连着两次失败才置位，页面上的上传预检只把结果画在自己的提示条里——
    // 谁都不是"这一次失败就等于断网"。

    /** True when [request] came back inside [PROBE_TIMEOUT_MS]; a connection that never opens is not an answer. */
    private suspend fun answers(request: suspend () -> Any?): Boolean =
        // `withTimeoutOrNull` answers null when the probe ran out of time, and runCatching answers a
        // failure; both are "no". The Boolean is spelled out on the lambda rather than inferred:
        // the nested ternaries of the two wrappers are what turned this into a Boolean? once.
        runCatching {
            withTimeoutOrNull(PROBE_TIMEOUT_MS) {
                request()
                true
            } ?: false
        }.getOrDefault(false)

    private suspend fun call(name: String, body: String, timeoutMs: Long = RPC_TIMEOUT_MS): Call {
        // 取消要原样抛出去，**不能**记成"没答上"。
        //
        // 这里以前是 `runCatching { withTimeoutOrNull(...) }`：页面切走、或者身份从空变成真值时
        // `LaunchedEffect(repository, who, …)` 换 key，这一趟被取消，异常被 runCatching 吞成
        // `Call.Unreachable`，`rpc` 于是把 `lastFailureWasNetwork` 置真、返回 null。页面照这个
        // 答案写一句「机场列表没拉到，检查一下网络或代理（下拉再试）」，下一趟请求成功了才换成
        // 列表——这就是「先显示没拉到 / 没有符合条件，再显示」的真正来源：那一次失败是自己取消的。
        val answered = try {
            withTimeoutOrNull(timeoutMs) {
                val response = client.post(baseUrl + name) {
                    header("apikey", apiKey)
                    header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    setBody(body)
                }
                if (response.status.isSuccess()) {
                    Call.Ok(response.bodyAsText())
                } else {
                    // PostgREST answers a refusal with a JSON body carrying `message`; keep a short
                    // form of it so the upload dialog can say what the server did not like.
                    val text = runCatching { response.bodyAsText() }.getOrDefault("")
                    val message = runCatching {
                        Json.parseToJsonElement(text).jsonObject["message"]?.jsonPrimitive?.contentOrNull
                    }.getOrNull().orEmpty().ifBlank { text.take(200) }
                    Call.Refused(message.ifBlank { "HTTP ${response.status.value}" })
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            null
        }
        // A call that threw, and a call that ran out of time, both mean nothing answered.
        return answered ?: Call.Unreachable
    }

    private suspend fun callWithRetry(name: String, body: String): Call = backendCallWithRetry(name, body)

    private suspend fun backendCallWithRetry(
        name: String,
        body: String,
        timeoutMs: Long = RPC_TIMEOUT_MS,
        retry: Boolean = true,
    ): Call {
        // 手机到 supa 那一跳最容易断（换基站、切 WiFi、后台被限速）：一次 Unreachable 不该
        // 让整页变成"机场列表没拉到"，隔 700ms 再试一次，第二次仍不通才算真的没通。
        val first = call(name, body, timeoutMs)
        if (!retry || first !is Call.Unreachable) return first
        delay(700)
        return call(name, body, timeoutMs)
    }

    /** 把 [rpc] / 结果型读方法那三个分支的共享状态更新收在一处，语义保持逐字不变。 */
    private fun recordCall(result: Call) {
        when (result) {
            is Call.Ok -> {
                lastFailureWasNetwork = false
                lastError = null
                BackendHealth.reportReachable()
            }
            is Call.Refused -> {
                lastFailureWasNetwork = false
                lastError = result.reason
                BackendHealth.reportRefusal(result.reason)
            }
            Call.Unreachable -> {
                lastFailureWasNetwork = true
                lastError = null
                BackendHealth.reportUnreachable()
            }
        }
    }

    private suspend fun rpc(name: String, body: String): String? {
        val result = backendCallWithRetry(name, body)
        recordCall(result)
        return (result as? Call.Ok)?.text
    }

    /** 短超时的 Supabase 调用（如评论读取），不用于推荐路径。 */
    private suspend fun rpcShortCall(name: String, body: String, timeoutMs: Long = 8_000L): Call {
        val result = backendCallWithRetry(name, body, timeoutMs = timeoutMs, retry = false)
        recordCall(result)
        return result
    }

    /**
     * True when the last call failed only because this deployment does not have the function yet:
     * an older backend answers PostgREST with `PGRST202` / "Could not find the function". The pages
     * use it to fall back to the calls that deployment does have instead of reporting a failure.
     */
    private val functionMissing: Boolean
        get() = lastError?.let { it.contains("PGRST202") || it.contains("Could not find the function") } == true

    /** Verified plans for [profile], most liked first; empty on any failure.
     *
     *  [fresh] = true 跳过 GitHub 快照，直接问后端：上传 / 编辑 / 删除之后的那一次重读要
     *  立刻反映自己刚做的改动，而快照是 `db-backup.yml` 约 8 分钟一轮才更新一份，等它等于
     *  用户刚传的方案半天不出现、刚删的半天还挂着。
     *
     *  默认读路径始终优先边缘快照：`plans_visible` 已把本机新写的行并集进来，写后无需绕开。
     */
    suspend fun plansFor(profile: DeviceProfile?, fresh: Boolean = false): List<CommunityPlan> {
        profile ?: return emptyList()

        // 写窗口（`planWrittenRecently`）在这条路上**不能要**：`plans_visible` 从 `0025` 起就把
        // 本机新写的 `plans` 行 UNION 进来了，刚提交的那条立刻读得到。带着写窗口的后果是：刚传完的
        // 90 秒里跳过快照去问 Supabase，那边 402，页面就出现「列表有数据」+「后端没有返回列表：
        // exceed_egress_quota」两件事同时发生（2026-12-16 用户实录）。
        if (PLAN_SNAPSHOT_READ_ENABLED && !fresh) {
            edgeSnapshot.cached()?.let { cached ->
                val matching = mineFor(cached, profile)
                if (matching.isNotEmpty()) {
                    markAnswered()
                    return matching
                }
            }
            when (val edge = edgeSnapshot.refreshResult(limit = 100)) {
                is SnapshotRefreshResult.Success -> {
                    // 200 空列表也是成功答案：直接交出去，不再落回旧快照 / Supabase。
                    markAnswered()
                    return mineFor(edge.rows, profile)
                }
                SnapshotRefreshResult.Unavailable -> Unit
            }
        }
        // **先在 GitHub 快照里本地筛**，筛不出来才问后端。方向与 [plansAll] 同一个理由：
        // `plans_for` 实测 88 次调用读掉 12,192 个数据块，而它要回答的问题只是
        // 「哪些方案是给这台机型的」——快照里 model / rom / rom_version / rom_build 都在，
        // 在本地过滤是纯内存操作，一次网络往返都不用。
        //
        // 尺子与后端那句 `where model = ... and rom = ... and rom_version = ...` 对齐：
        // 型号、ROM、主版本三项相同即算。**不能**加上 romBuild 做硬过滤 ——
        // 那会让刚打了一个点更新的人看到空页面（后端也只是把它排前面，不排除）。
        val snapshot = if (fresh) emptyList() else offlinePlans()
        if (snapshot.isNotEmpty()) {
            // **必须清掉错误状态**：调用方（`PlanDetailScreen` 等）靠
            // `lastError == null && !lastFailureWasNetwork` 判断「这一次的答案可不可信」。
            // 快照命中时不发任何请求，这两个字段会**保留上一次调用的残留值** ——
            // 之前任何一次失败都会让它们非空，于是调用方把一份明明拿到手的列表判成「没读到」，
            // 屏幕上就停着旧内容。这正是 2026-11-27「别人给我点了赞、点进去却看不到那个方案」
            // 的形状：列表其实查到了，只是被判成失败。
            markAnswered()
            return mineFor(snapshot, profile)
        }

        val build = profile.romBuild
        val body = buildJsonObject {
            put("p_model", profile.model)
            put("p_codename", profile.device)
            put("p_rom", profile.rom)
            put("p_rom_version", profile.romVersion)
            // The exact build: the backend then puts the plans proven on this same build on top.
            // It does not filter the others out — hiding a whole major version would empty the page
            // for everybody who just took a point update.
            if (build.isNotBlank()) put("p_rom_build", build)
        }.toString()
        rpc("plans_for", body)?.let { return parsePlans(it) }

        // A deployment without the `p_rom_build` parameter refuses the call above; ask again the
        // way it does understand, and the rows simply carry no build.
        if (functionMissing && build.isNotBlank()) {
            val legacy = buildJsonObject {
                put("p_model", profile.model)
                put("p_codename", profile.device)
                put("p_rom", profile.rom)
                put("p_rom_version", profile.romVersion)
            }.toString()
            rpc("plans_for", legacy)?.let { return parsePlans(it) }
        }
        // 后端没答上时退回快照：一份旧的列表好过一片空白，下一次刷新会把刚写的那条补进来。
        // 以前这里带 `planWrittenRecently` 条件（只有「为了写完立刻看见而跳过快照」的那趟才兜底），
        // 现在列表永远先读快照，于是兜底对每一趟都成立。
        val fallback = offlinePlans()
        if (fallback.isNotEmpty()) return mineFor(fallback, profile)
        return emptyList()
    }

    /**
     * 「这台机器的方案」：从一份全量列表里筛出来，按后端的排序交出去。
     *
     * 尺子与后端那句 `where model = ... and rom = ... and rom_version = ...` 对齐：
     * 型号、ROM、主版本三项相同即算。**不能**加上 romBuild 做硬过滤 ——
     * 那会让刚打了一个点更新的人看到空页面（后端也只是把它排前面，不排除）。
     */
    private fun mineFor(plans: List<CommunityPlan>, profile: DeviceProfile): List<CommunityPlan> {
        val mine = plans.filter { plan ->
            // 型号必须相符：这是唯一真实的「这台机器」标识。
            if (!plan.model.equals(profile.model, ignoreCase = true)) return@filter false
            // ROM 系列**同族**即算，不要求字面相等。理由见 [sameRomFamily]：
            // 同一台真我 Neo8 昨天报 `realmeui 7`、今天报 `coloros 17`（同一个人）。
            // 原因是 OPPO/realme 系那几个系统属性有时读得到、有时读不到，读不到就落到下一个键。
            if (!sameRomFamily(plan.rom, profile.rom)) return@filter false
            // **同族但不同名时，不比版本号**。这是上面那台机器的第二个坑：
            // realme UI 的 7 和它 ColorOS 底座的 17 是同一代系统的**两个编号体系**，
            // 数字天然对不上（realme UI N ↔ ColorOS N+10 的说法在港台论坛也是这么写的）。
            // 同名时才比版本：那时数字是同一套体系，跨代该区分开。
            if (plan.rom.equals(profile.rom, ignoreCase = true)) {
                if (plan.romVersion != profile.romVersion && plan.romVersion != 0 && profile.romVersion != 0) {
                    return@filter false
                }
            }
            true
        }
        // 排序照后端：**同一个 build 的排前面**（`p_rom_build` 的作用就是这个），
        // 然后才是票数多的在前。不能反过来——先按票数排的话，同一 build 的那几条
        // 会被票数更高的别的 build 挤到后面，"这台机器实测过"就看不出来了。
        //
        // 上面放宽了 ROM 系列，这里补一道：**ROM 字面相符的排在同族前面**。
        // 那台真我 Neo8 的 5 条方案里，`realmeui` 那条才是他昨天在这台机器上实测的，
        // `coloros` 那几条是今天属性读不到时记下的同族数据 —— 先给他看真正属于他的。
        return mine.sortedWith(
            compareByDescending<CommunityPlan> { it.rom.equals(profile.rom, ignoreCase = true) }
                .thenByDescending { it.romBuild.equals(profile.romBuild, ignoreCase = true) }
                .thenByDescending { it.votes },
        )
    }

    /** Every plan row in [text]; an answer the parser cannot read is an empty list, not a crash. */
    private fun parsePlans(text: String): List<CommunityPlan> = runCatching {
        json.parseToJsonElement(text).jsonArray.mapNotNull { element -> parsePlan(element.jsonObject) }
    }.getOrDefault(emptyList())

    /**
     * The plans of one model (and optionally one of its builds) — what the model chips open.
     *
     * [rom] empty asks for every build of the model, which is the "全部" chip. The answer carries
     * the device columns, so the list can say which of these plans are for another phone. Null when
     * the backend could not be reached; an empty list is an answer ("nobody uploaded here yet").
     *
     * A deployment without `plans_for_model` still answers `plans_for`, which matches on model and
     * build alone when the codename is left out: the same rows, without the device columns.
     */
    suspend fun plansForModel(
        brand: String,
        model: String,
        rom: String = "",
        romVersion: Int = 0,
        romBuild: String = "",
    ): List<CommunityPlan>? {
        if (model.isBlank()) return null
        // **先读边缘**（`GET /api/v1/plans?brand=&model=&rom=&romVersion=`，`limit` 一页 100）：
        // `plans_for_model` 在 Supabase 402 之后每次都要先白等两轮重试才退到离线快照，而 D1 投影本来
        // 就有这四个过滤（`edge/src/snapshot-read.js` 的 `plans` 分支）。边缘整轮成功（包括 200 +
        // 空列表）就是答案，直接返回；只有这一轮没拿到（开关关着 / 超时 / 400 / 503 / 比 12 小时还旧 /
        // 解析失败）才照旧走下面的 `plans_for_model` → 离线快照。
        if (PLAN_SNAPSHOT_READ_ENABLED) {
            val params = mutableMapOf<String, String>()
            if (brand.isNotBlank()) params["brand"] = brand
            params["model"] = model
            // 空 `rom` 是「全部」那一档：不能带 `rom` / `romVersion`，否则会把整台机器的方案
            // 筛成「某个 ROM 版本」的那几条。
            if (rom.isNotBlank()) {
                params["rom"] = rom
                // 边缘那条只认 1..3 位十进制（`/^\d{1,3}$/`），越界会 400；那种值就当没给。
                if (romVersion in 1..999) params["romVersion"] = romVersion.toString()
            }
            when (val edge = edgePlansForModelSnapshot.refreshResult(limit = SNAPSHOT_ROWS_PER_PAGE, extraParams = params)) {
                is SnapshotRefreshResult.Success -> {
                    val plans = edge.rows.filter { plan -> inModelScope(plan, model, rom, romVersion, romBuild) }
                    markAnswered()
                    return plans
                }
                SnapshotRefreshResult.Unavailable -> Unit
            }
        }
        // This query's result belongs to a model/build, not to the viewer's phone. Reuse the
        // shared community snapshot when the live RPC is down, then keep only rows for this scope.
        val body = buildJsonObject {
            put("p_brand", brand)
            put("p_model", model)
            put("p_rom", rom)
            put("p_rom_version", romVersion)
            // The chip the user picked is one build ("16.0.501"), not the whole major version.
            if (rom.isNotBlank() && romBuild.isNotBlank()) put("p_rom_build", romBuild)
        }.toString()
        rpc("plans_for_model", body)?.let { return parsePlans(it) }

        if (functionMissing) {
            val legacy = buildJsonObject {
                put("p_brand", brand)
                put("p_model", model)
                put("p_rom", rom)
                put("p_rom_version", romVersion)
            }.toString()
            rpc("plans_for_model", legacy)?.let { return parsePlans(it) }

            if (rom.isNotBlank() && romVersion > 0) {
                val viaPlansFor = buildJsonObject {
                    put("p_model", model)
                    // Empty codename: `plans_for` then matches the model and build, whichever the
                    // device codename of that phone is.
                    put("p_codename", "")
                    put("p_rom", rom)
                    put("p_rom_version", romVersion)
                }.toString()
                rpc("plans_for", viaPlansFor)?.let { return parsePlans(it) }
            }
        }

        // A failed RPC is distinct from an empty successful response. Fall back only on failure;
        // never let an old snapshot overwrite a legitimate empty result after a plan was removed.
        val snapshot = offlinePlans()
        if (snapshot.isEmpty()) return null
        val selected = snapshot.filter { plan -> inModelScope(plan, model, rom, romVersion, romBuild) }
        // This endpoint is allowed to return rows for a device other than the viewer's. A live
        // snapshot is the complete shared plans_all dataset: if this scope has no match, that is a
        // successful empty answer, not evidence that the transport failed.
        markAnswered()
        return selected
    }

    /**
     * 「本机」那一页的列表：这台手机的**型号**下的所有系统版本，尺子与在机型选择器里选
     * 「这台机型 + 全部版本」完全一样。`brand` 留空 —— 同一型号在不同批次里品牌写成
     * `Xiaomi` / `Redmi` 的都算（实测 K70 就有一条 `Redmi`）。
     *
     * 以前这里用 [plansFor]，它按「型号 + 主版本」过滤：一台 K70 的 5 条方案（1.x / 3.x / 4.x）
     * 在本机只剩 4.x 的 2 条，而选机型 + 全部版本能看到 5 条 —— 用户看到的就是这个差。
     * 同一台手机各个系统版本的细分交给页面上的版本胶囊（`SafetyRulesScreen` 的 `ownBuild`）。
     */
    suspend fun plansForOwnModel(profile: DeviceProfile): List<CommunityPlan>? =
        plansForModel(brand = "", model = profile.model)

    /**
     * 一条方案行是不是这次机型范围要的那台机器 —— 边缘那条读（[plansForModel] 的 `extraParams`）
     * 与离线快照那条分支共用同一把尺子。
     *
     * 尺子与后端那句 `where model = ... and rom = ... and rom_version = ...` 对齐：型号、ROM、主版本
     * 三项相同即算；`romBuild` 是边缘投影里**没有**的过滤，只在本地收窄，而且只收窄「两边都写了
     * build」的行 —— 否则刚打了一个点更新的人会看到空页面。
     */
    private fun inModelScope(
        plan: CommunityPlan,
        model: String,
        rom: String,
        romVersion: Int,
        romBuild: String,
    ): Boolean {
        if (plan.model.isNotBlank() && !plan.model.equals(model, ignoreCase = true)) return false
        if (rom.isNotBlank() && plan.rom.isNotBlank()) {
            if (!plan.rom.equals(rom, ignoreCase = true) || plan.romVersion != romVersion) return false
        }
        if (romBuild.isNotBlank() && plan.romBuild.isNotBlank() &&
            !plan.romBuild.equals(romBuild, ignoreCase = true)
        ) return false
        return true
    }

    /**
     * Every verified plan the backend has, whatever the phone — the ranking's widest scope.
     *
     * A phone that matches nothing (a fresh install on a model nobody uploaded for, a young
     * community) would otherwise read an empty page although the server has plans. Null when the
     * backend could not be reached; an empty list is an answer ("nobody uploaded anything yet").
     */
    suspend fun plansAll(limit: Int = 2000): List<CommunityPlan>? {
        if (limit <= 0) return emptyList()
        // **先读 GitHub 上的快照**，不通才问后端。这是 2026-11-26 调换的方向，
        // 原来反着来（先问后端，网络失败才读快照），代价是每台手机每次都打一次
        // `plans_all` —— 实测 90 次调用读掉 596,253 个数据块（约 4.6 GB），
        // 而那台免费实例只有 426 MB 内存、磁盘突发余额 0%。方案列表是**所有人看同一份**的
        // 只读内容，没有理由让每台手机各自去库里算一遍。
        //
        // 快照由 `db-backup.yml` 定时生成（`site/db/plans.json`，字段与 `plans_all` 返回逐列对齐，
        // 点赞与评论数都已算好），Pages 的流量额度对它来说远远够用。
        //
        // 代价只有一个：别人刚发的方案最多晚一轮（约 8 分钟）才出现在这里。这是**可以接受**的
        // ——这一趟只负责"有哪些方案、各多少票"，自己的投票在本地先更新、后台再同步。
        // 现在快照永远优先读（`plans_visible` 已含本机写行），写窗口只在失败后兜底退回落盘快照。
        // 以前这里带 `planWrittenRecently` 条件绕开快照，402 时反而把刚写的方案藏了起来。
        // 边缘整表快照优先：带 token 读时每行带 `my_vote`，方案列表的旧逐人票
        // 才能在「全部机型」范围也点亮；不可用再退离线静态快照（图床 → Pages → GitHub raw）。
        if (PLAN_SNAPSHOT_READ_ENABLED) {
            val cachedFresh = planSnapshotReadAt != 0L &&
                currentTimeMillis() - planSnapshotReadAt < SNAPSHOT_CACHE_TTL_MS
            if (cachedFresh) {
                edgeSnapshot.cached()?.let { cached ->
                    markAnswered()
                    return cached.take(limit)
                }
            }
            when (val edge = edgeSnapshot.refreshResult(limit = SNAPSHOT_ROWS_PER_PAGE)) {
                is SnapshotRefreshResult.Success -> {
                    planSnapshotReadAt = currentTimeMillis()
                    markAnswered()
                    return edge.rows.take(limit)
                }
                SnapshotRefreshResult.Unavailable -> Unit
            }
        }
        val snapshot = offlinePlans()
        if (snapshot.isNotEmpty()) {
            // 与 [plansFor] 同一条规矩：快照命中也要清掉错误状态，否则上一次任何一次失败
            // 都会让调用方把这份列表判成「没读到」。
            markAnswered()
            return snapshot.take(limit)
        }

        // 快照读不到（没发布过 / 两个源都断）：退回后端，然后再退回"没有"。
        val body = buildJsonObject { put("p_limit", limit) }.toString()
        rpc("plans_all", body)?.let { return parsePlans(it) }
        // 为了「写完立刻看见」而跳过快照的那一趟，后端没答上时仍然退回快照：
        // 一份旧的列表好过一片空白（`null` 会让调用方画成「没读到」）。
        if (planWrittenRecently) {
            val fallback = offlinePlans()
            if (fallback.isNotEmpty()) {
                markAnswered()
                return fallback.take(limit)
            }
        }
        return null
    }

    /**
     * 全社区里收了这个包的方案，不分机型：应用详情页右上角那个抽屉的第二部分。
     *
     * 「本机型」那一趟只回答「这台手机上有没有人证明过这个包能卸」，而应用页真正想问的是
     * 「别人怎么卸的」——老机型、别的 ROM、甚至同品牌另一台，里面的包名和顺序照样能抄。
     * 所以本机型为空时不能画成「还没有人写过」，那是凭空的结论。按点赞排序，等点赞时才按时间。
     */
    suspend fun plansForPackage(packageName: String, limit: Int = 200): List<CommunityPlan>? {
        if (packageName.isBlank()) return null
        // 没有「按包名查方案」的后端函数时，退成拉全量再在本地筛：社区方案量级还不大，
        // 一次 200 条已经把「谁收了这个包」覆盖得差不多了。后端不通时 `plansAll` 自己会退回
        // GitHub 快照，所以这一条在没有网、或者后端整个挂掉的时候照样有内容。
        plansAll(limit)?.let { all -> return all.filter { packageName in it.packages } }
        return null
    }

    /**
     * The phones this exact set of packages was reboot-proven on, most-proven first.
     *
     * A plan page says which device *the uploader* held; this says whether anyone else with the
     * same list came back with a working phone, which is the question a reader actually has. The
     * set is compared by content, so two uploads with the packages in a different order match.
     *
     * ## 纯本地算（2026-11-27 改成不再发请求）
     *
     * `plan_device_coverage` 的 SQL 只有一句话：把 `plans` 里 `is_test = false`、`packages` 去重
     * 排序后**等于**这个集合的行拿出来，按
     * `(brand, model, market_name, rom, rom_version, only_build, sdk)` 分组数 `count(*)`，
     * 按 `verified desc, model asc` 排前 `p_limit`（夹在 1..20）。它**不读身份参数**、不加任何
     * 客户端拿不到的字段；唯一的"额外知识"是 `private.only_build(model, rom, rom_version)` ——
     * 那是「同一型号同一 ROM 主版本下没有歧义时的那一个 build」，纯粹由 `plans` 自己的行推出来，
     * 见 [coverageBuild]。
     *
     * 这份行集合正是 `site/db/plans.json` 那份快照（[offlinePlans]）的来源：`db-backup.yml`
     * 往里导的就是 `plans` 里重新启动验证过的行，`brand / model / market_name / rom /
     * rom_version / rom_build / sdk / packages` 逐列都在。所以「这些包在别的机型上被卸载过吗」
     * 在本地就是一次过滤 + 聚合：**不联网、不算错**。
     *
     * 唯一的等价性前提是「快照里装的就是全部非测试方案」：本是 151 行、`reboot_verified` 全真、
     * 快照 148 行（少的三行是绝大快照导出后几分钟才传的），也就是说快照漏掉的最多只有比快照更新的
     * 那几条。所以仍然保留一次后端回退：快照为空（没网、没打过包那层也没读出来）时才问库，
     * 拿到结果后不再缓存 —— 不致于让这条路径变成每次都要往返一次。
     *
     * Empty when neither the snapshot nor the backend answers — the page then shows the
     * uploader's device alone, as before.
     */
    suspend fun deviceCoverage(packages: List<String>, limit: Int = 5): List<DeviceCoverage> {
        if (packages.isEmpty()) return emptyList()
        // 后端那句 `limit greatest(1, least(coalesce(p_limit, 5), 20))`，本地照抄同一个尺子。
        val capped = limit.coerceIn(1, 20)

        // 始终优先离线 / 边缘快照；后端只作为快照不可用时的回落。
        val snapshot = offlinePlans()
        if (snapshot.isNotEmpty()) return coverageFrom(snapshot, packages, capped)

        val body = buildJsonObject {
            putJsonArray("p_packages") { packages.forEach { add(JsonPrimitive(it)) } }
            put("p_limit", limit)
        }.toString()
        val text = rpc("plan_device_coverage", body) ?: run {
            // 后端没答上：退回快照再算一遍，保留页面上已有的覆盖信息。
            val fallback = if (planWrittenRecently) offlinePlans() else emptyList()
            if (fallback.isNotEmpty()) return coverageFrom(fallback, packages, capped)
            return emptyList()
        }
        return runCatching {
            json.parseToJsonElement(text).jsonArray.mapNotNull { element ->
                val o = element.jsonObject
                val model = o["model"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (model.isBlank()) return@mapNotNull null
                DeviceCoverage(
                    brand = o["brand"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    model = model,
                    marketName = o["market_name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    rom = o["rom"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    romVersion = o["rom_version"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                    romBuild = o["rom_build"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    sdk = o["sdk"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                    verified = o["verified"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                )
            }
        }.getOrNull().orEmpty()
    }

    /**
     * `plan_device_coverage` 的本地版：在 [all] 里找包集合**完全相同**的方案，按机型+build+SDK 聚合。
     *
     * 与 SQL 逐步对齐（每一条都不能省）：
     *  - `is_test = false`、`packages is not null`：测试方案不算，没写包的跳过；
     *  - 集合比较：两边都去重排序后比 —— 顺序无关、重复包不影响（SQL 用的也是
     *    `array_agg(distinct ... order by ...)` 再相等）；
     *  - 分组键带上 `market_name` / `sdk`：同一台机器如果两条方案填了不同的名字或不同的 SDK，
     *    后端会算成两行，这里也一样；
     *  - `rom_build` 走 [coverageBuild]，不是简单取 `p.rom_build`；
     *  - 排序 `verified desc, model asc`：`model` 用字典序（SQL 的 `asc` 是库排序规则，
     *    对 `23127PN0CC` 这种型号，与 `compareTo` 一致）。
     */
    private fun coverageFrom(
        all: List<CommunityPlan>,
        packages: List<String>,
        limit: Int,
    ): List<DeviceCoverage> {
        val mine = packages.filter { it.isNotBlank() }.distinct().sorted()
        if (mine.isEmpty()) return emptyList()
        val wanted = mine.toSet()

        val matching = all.filter { plan ->
            !plan.isTest && plan.packages.isNotEmpty() && plan.packages.toSet() == wanted
        }
        if (matching.isEmpty()) return emptyList()

        // `only_build` 看的是**整张** plans 表（那是快照的全部来源），所以用 all，而不是 matching。
        val rows = matching.groupBy { plan ->
            CoverageKey(
                brand = plan.brand,
                model = plan.model,
                marketName = plan.marketName,
                rom = plan.rom,
                romVersion = plan.romVersion,
                build = coverageBuild(plan, all),
                sdk = plan.sdk,
            )
        }.map { (key, plans) ->
            DeviceCoverage(
                brand = key.brand,
                model = key.model,
                marketName = key.marketName,
                rom = key.rom,
                romVersion = key.romVersion,
                romBuild = key.build,
                sdk = key.sdk,
                verified = plans.size,
            )
        }

        return rows.sortedWith(
            compareByDescending<DeviceCoverage> { it.verified }.thenBy { it.model },
        ).take(limit)
    }

    /**
     * `private.only_build(model, rom, rom_version)` 的本地复刻。
     *
     * 后端那句的意思是：在**同型号、同 ROM、同主版本**的所有行里，如果位数最多的那个 build
     * （数字段最多的，如 `OS4.0.5.0.XAFCNXM` 比 `OS4.0` 多）是**唯一**的，就用它；有多个并列
     * （或者一个都没有）就返回空串。调用方再 `coalesce(..., p.rom_build, '')` 回退到这一行自己的 build。
     *
     * 为什么要它：同一个机型同一主版本下，有的行填了完整 build、有的没填，页面要靠这条把它们
     * 归到同一个 build 上显。**型号/ROM 的比较用 `lower()`**（后端口径），所以这里也忽略大小写。
     *
     * 代价是每个被聚合的行扫一遍 [all]；方案量级是百来条，可忽略。
     */
    private fun coverageBuild(plan: CommunityPlan, all: List<CommunityPlan>): String {
        val known = all.asSequence()
            .filter { it.romBuild.isNotBlank() }
            .filter { it.model.equals(plan.model, ignoreCase = true) }
            .filter { it.rom == plan.rom && it.romVersion == plan.romVersion }
            .map { it.romBuild }
            .distinct()
            .toList()
        if (known.isNotEmpty()) {
            val segmentsOf = { build: String -> Regex("[0-9]+").findAll(build).count() }
            val most = known.maxOf { segmentsOf(it) }
            val winners = known.filter { segmentsOf(it) == most }
            if (winners.size == 1) return winners.single()
        }
        return plan.romBuild
    }

    /** 后端 `group by` 的那一组列，原样本地当键用。 */
    private data class CoverageKey(
        val brand: String,
        val model: String,
        val marketName: String,
        val rom: String,
        val romVersion: Int,
        val build: String,
        val sdk: Int,
    )

    /**
     * Why the last [catalog] read came back null, in the terms the picker needs to explain itself.
     *
     * [lastError] / [lastFailureWasNetwork] are shared by every call on this repository, so another
     * request running at the same time can overwrite them between the read and the read of the
     * fields. The catalog therefore records its own verdict at the moment it answers.
     */
    var lastCatalogFailure: CatalogFailureKind = CatalogFailureKind.None
        private set

    /** The backend's own words when it refused, for showing the reason instead of guessing. */
    var lastCatalogError: String? = null
        private set

    /**
     * True when the list currently held came from the shared plan snapshot rather than from
     * `plan_catalog`. The picker says so, because "these are the builds as of the last snapshot"
     * and "these are the builds right now" are different promises.
     */
    var catalogCameFromSnapshot: Boolean = false
        private set

    /**
     * Every model the community has plans for, one row per build, with how many plans and people
     * each has. Null when the backend could not be reached or predates the catalog call.
     */
    suspend fun catalog(): List<CatalogBuild>? {
        catalogCache?.let {
            if (currentTimeMillis() - catalogCachedAt < SNAPSHOT_CACHE_TTL_MS) return it
        }
        // **先问 CF，再问 Supabase。** 这一条以前是全场唯一「每次进页面先打 Supabase」的读，
        // 2026-12-16 Supabase 整体 402 之后，先是白等两轮重试、再落到快照 —— 机型选择器于是
        // 每次进「方案」页都慢一拍。快照本来就是 `public.plans` 的行（图床第一渠道，见
        // [offlinePlans]），折出来就是 `plan_catalog` 的形状，所以顺序翻过来只是少等两趟，
        // 答案不变；而「刚提交完要立刻看到」由 [dropSnapshotCaches] 照旧保证。
        //
        // 快照读空（首次启动还没下完 / 三个源都不通）时不表态，继续走 `plan_catalog`：
        // 那条路的失败分支下面还会再试一次快照，行为与以前逐字相同。
        if (PLAN_SNAPSHOT_READ_ENABLED) {
            catalogFromSnapshot()?.let {
                lastCatalogFailure = CatalogFailureKind.None
                lastCatalogError = null
                return it
            }
        }
        return when (val call = backendCallWithRetry("plan_catalog", "{}")) {
            is Call.Ok -> {
                BackendHealth.reportReachable()
                val parsed = runCatching {
                    json.parseToJsonElement(call.text).jsonArray.mapNotNull { element -> parseCatalogBuild(element.jsonObject) }
                }.getOrNull()
                if (parsed == null) {
                    // 答了 200 但内容不是目录：多半是代理/门户页换掉了响应体，不是后端拒绝。
                    lastCatalogFailure = CatalogFailureKind.Unreadable
                    lastCatalogError = null
                    catalogFromSnapshot()?.also { lastCatalogFailure = CatalogFailureKind.None }
                } else {
                    lastCatalogFailure = CatalogFailureKind.None
                    lastCatalogError = null
                    catalogCameFromSnapshot = false
                    parsed.also {
                        catalogCache = it
                        catalogCachedAt = currentTimeMillis()
                    }
                }
            }
            is Call.Refused -> {
                lastCatalogFailure = CatalogFailureKind.Refused
                lastCatalogError = call.reason.ifBlank { "refused" }
                BackendHealth.reportRefusal(call.reason)
                catalogFromSnapshot()?.also { lastCatalogFailure = CatalogFailureKind.None }
            }
            Call.Unreachable -> {
                lastCatalogFailure = CatalogFailureKind.Unreachable
                lastCatalogError = null
                BackendHealth.reportUnreachable()
                catalogFromSnapshot()?.also { lastCatalogFailure = CatalogFailureKind.None }
            }
        }
    }

    /**
     * The catalog itself, built from the same snapshot the plan list already reads
     * (图床 → Pages → raw → 磁盘 → APK 内置)。[catalog] 现在先问它，`plan_catalog` 退成兜底。
     *
     * 为什么要有它：`plan_catalog` 曾是**唯一**一个每次进页面都直接打 Supabase 的读接口，
     * 而它恰恰是选择机型的全部内容。结果是「方案列表有快照看得见、机型列表却一片空白」——
     * 断网、代理没开、或者那一跳超时，整个选择器就只剩一句"没连上"。Supabase 402 之后
     * 连「有网」也是重试两轮再空手，所以这里从兜底升成首选。
     *
     * 快照就是 `public.plans` 的行，字段够聚合出 `plan_catalog` 的形状，所以这里不必多一次请求：
     * 同一份数据按 model + ROM build 折起来，plans/people 现算。
     */
    private suspend fun catalogFromSnapshot(): List<CatalogBuild>? {
        val plans = runCatching { offlinePlans() }.getOrNull().orEmpty()
        if (plans.isEmpty()) return null
        val builds = plans.toCatalogBuilds()
        if (builds.isEmpty()) return null
        LogUtils.i(LogUtils.ROUTE_TAG, "机型目录 · 快照聚合（${builds.size} 个 build）")
        catalogCache = builds
        catalogCachedAt = currentTimeMillis()
        catalogCameFromSnapshot = true
        return builds
    }

    /**
     * Fold plan rows into the `plan_catalog` shape: one entry per model + ROM build.
     *
     * `plans` / `people` are this build's numbers; `modelPlans` / `modelPeople` are the whole
     * model's, which is what the chip shows — somebody who registered on the model without
     * publishing anything still joined it, and the snapshot does record their row.
     */
    private fun List<CommunityPlan>.toCatalogBuilds(): List<CatalogBuild> {
        val usable = filter { it.model.isNotBlank() }
        if (usable.isEmpty()) return emptyList()
        val byModel = usable.groupBy { it.model.lowercase() }
        return usable
            .groupBy { Triple(it.model.lowercase(), it.rom, it.romVersion to it.romBuild) }
            .map { (key, rows) ->
                val modelRows = byModel[key.first].orEmpty()
                val first = rows.first()
                CatalogBuild(
                    brand = first.brand,
                    model = first.model,
                    marketName = rows.firstOrNull { it.marketName.isNotBlank() }?.marketName
                        ?: modelRows.firstOrNull { it.marketName.isNotBlank() }?.marketName.orEmpty(),
                    rom = first.rom,
                    romVersion = first.romVersion,
                    romBuild = first.romBuild,
                    plans = rows.size,
                    people = rows.map { it.owner }.filter { it.isNotBlank() }.distinct().size,
                    modelPlans = modelRows.size,
                    modelPeople = modelRows.map { it.owner }.filter { it.isNotBlank() }.distinct().size,
                )
            }
            .sortedWith(compareByDescending<CatalogBuild> { it.modelPlans }.thenByDescending { it.plans })
    }

    private fun parseCatalogBuild(o: JsonObject): CatalogBuild? {
        val model = o["model"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (model.isBlank()) return null
        return CatalogBuild(
            brand = o["brand"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            model = model,
            marketName = o["market_name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            rom = o["rom"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            romVersion = o["rom_version"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            romBuild = o["rom_build"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            plans = o["plans"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            people = o["people"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            modelPlans = o["model_plans"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            modelPeople = o["model_people"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
        )
    }

    /**
     * Every plan [owner] uploaded, whatever device it was matched to, newest first.
     *
     * "Manage my plans" needs this: after an OS update the plan no longer matches this phone's
     * `plans_for` row, so a list built from that call would lose the very plans the user wants to
     * delete. Empty when the backend cannot be reached or predates the call.
     *
     * **先问边缘，再问 Supabase。** 2026-12-16 Supabase 整体 402 时 `plans_by_owner` 整条不通，
     * 「我的方案」于是只剩一句「后端没有返回列表」（`mp_backend_none`），而 D1 里那份投影本来就有
     * `owner` 这一列（`plans_visible.owner`，投影行与本机写行在视图里统一过），`GET /api/v1/plans`
     * 加个 `?owner=` 就能把这份列表答出来 —— 不必新开一条路径，也不必等 Supabase 恢复。
     *
     * 失败语义：边缘整轮成功（包括 200 空列表）直接返回；只有没拿到（开关关着 / 超时 / 400 / 503 /
     * 比 12 小时还旧 / 解析失败）才照旧 `rpc("plans_by_owner")`；两边都拿不到才 `emptyList()`，
     * `lastError` 由 [rpc] 自己保留，页面那句文案不用改。
     *
     * 刚写过方案时**也要读快照**：`plans_visible` 从 `0025` 起就把本机新写的 `plans` 行 UNION
     * 进来了，刚提交的那条立刻读得到。反过来给这条加 `PLAN_WRITE_FRESH_MS` 会出事 ——
     * 刚传完的 90 秒里跳过快照去问 Supabase，那边 402，于是页面同时出现「列表有数据」和
     * 「后端没有返回列表：exceed_egress_quota」两件事（2026-12-16 用户实录）。
     */
    suspend fun plansByOwner(owner: String): List<CommunityPlan> =
        (plansByOwnerResult(owner) as? PlansByOwnerResult.Success)?.plans.orEmpty()

    /**
     * 与 [plansByOwner] 同一条读取路径与快照口径，但把这一趟的成败直接带回来。
     *
     * 页面不该在这之后回读共享的 `lastError`：`deletionGetResult` / `planById` 等并行请求
     * 会改写那两位，把「他真的没有方案」误判成「这次没拿到」，或者把旧错误挂到这一页。
     */
    suspend fun plansByOwnerResult(owner: String): PlansByOwnerResult {
        if (owner.isEmpty()) return PlansByOwnerResult.Success(emptyList())
        if (PLAN_SNAPSHOT_READ_ENABLED) {
            // 适配器把整份缓存与这次读到的行合并后交回来；这里只留这一个人的行。
            // 边缘整轮成功（包括 200 + 空列表）就是答案：Success(emptyList()) 不再回落 Supabase。
            when (
                val edge = edgePlansByOwnerSnapshot.refreshResult(
                    limit = SNAPSHOT_ROWS_PER_PAGE,
                    extraParams = mapOf("owner" to owner),
                )
            ) {
                is SnapshotRefreshResult.Success -> {
                    // 边缘视图 `plans_visible` 曾把同一个 id 从快照与本地两支各出一行
                    // （本机写的方案被桥接进 Supabase 后又刷回 `plans_snapshot`）。Compose 的
                    // `key = "plan-${plan.id}"` 撞 key 直接闪退，这里按 id 去重兜底。
                    val plans = edge.rows.filter { it.owner == owner }.distinctBy { it.id }
                    // 这条路一个 Supabase 请求都没发，残留的错误状态会把「拿到了」判成「没拿到」。
                    markAnswered()
                    return PlansByOwnerResult.Success(plans)
                }
                SnapshotRefreshResult.Unavailable -> Unit
            }
        }
        val body = buildJsonObject { put("p_owner", owner) }.toString()
        val response = callWithRetry("plans_by_owner", body)
        recordCall(response)
        return when (response) {
            is Call.Ok -> {
                val plans = runCatching {
                    json.parseToJsonElement(response.text).jsonArray.mapNotNull { parsePlan(it.jsonObject) }
                }.getOrDefault(emptyList()).distinctBy { it.id }
                PlansByOwnerResult.Success(plans)
            }
            is Call.Refused -> PlansByOwnerResult.Failed(response.reason)
            Call.Unreachable -> PlansByOwnerResult.NetworkFailure
        }
    }

    /**
     * One plan by id, whatever device it was uploaded for.
     *
     * The page a comment or a notification links to may not be in this phone's own list: another
     * model, a plan the list did not carry, or one whose ROM version changed since. Asking for that
     * one plan is what still lets the page open instead of "找不到这个方案".
     *
     * 三步，顺序固定：**先边缘单条读**（`GET /api/v1/plans?id=`，见 [planFromEdge]）→ `plan_get` →
     * 本机那份离线快照。以前只有后两步：Supabase 数据面 402 时 `plan_get` 整条不通，于是从评论 /
     * 通知点进来只能落在 12 小时前那份离线快照上，快照里没有就是「找不到」。第一步拿到就返回；
     * 没拿到（开关关着 / 超时 / 那一行不在投影里）才往下走，语义与以前逐字相同。
     *
     * Null when it is gone — or when every step answered nothing.
     */
    suspend fun planById(id: Long): CommunityPlan? {
        if (id <= 0L) return null
        planFromEdge(id)?.let { return it }
        val text = rpc("plan_get", buildJsonObject { put("p_id", id) }.toString())
        if (text == null) {
            val cached = offlinePlans().firstOrNull { it.id == id }
            if (cached != null) markAnswered()
            return cached
        }
        return runCatching {
            json.parseToJsonElement(text).jsonArray.firstNotNullOfOrNull { parsePlan(it.jsonObject) }
        }.getOrNull()
    }

    /**
     * 单条方案的边缘读：`GET /api/v1/plans?id=<十进制 id>`（`snapshot-read.js` 的方案路由，
     * `?id=` 是给 `plan_get` 留的那条替代路，形状与列表同一份行形状）。
     *
     * 返回 `null` 一律是「这一趟没拿到」：开关关着、超时、400、503、或者投影里没有这一行。
     * 调用方据此退回 `plan_get` —— 把「没拿到」说成「这个方案不存在」，详情页就会显示「找不到」。
     *
     * 这里**不看快照年龄**（[edgePlansByOwnerSnapshot] 那一类适配器会拒一份 12 小时前的投影）：
     * 单条读没有下一页，也不需要「这份多新」来决定用不用它 —— 后面那两步只会离现况更远，
     * 而一条方案的正文（标题 / 包列表 / note）几乎不变。
     */
    private suspend fun planFromEdge(id: Long): CommunityPlan? {
        if (!PLAN_SNAPSHOT_READ_ENABLED) return null
        // 带本机 token：边缘认出查看者后才会给这一行补 `my_vote`（含导入的旧票）。
        val text = edgeGet(
            path = "/api/v1/plans",
            query = listOf("id" to id.toString(), "limit" to "1"),
            token = callerToken(),
        ) ?: return null
        // 用 [decodePlanSnapshotPage]（不是 `parsePlan`）：边缘那一份行形状是驼峰 + `packages` 数组，
        // 与 Supabase 的 `plan_get` 行（`is_test` / `packages` 文本数组）不同；两者各有各的解码器。
        val plan = decodePlanSnapshotPage(text)?.firstOrNull { it.id == id } ?: return null
        // 边缘答了话 = 这台手机到社区服务是通的，顺手清掉「后端不可用」那张卡片（与评论那条读一致）。
        BackendHealth.reportReachable()
        markAnswered()
        return plan
    }

    /** One row of `plans_for` / `plan_get`, or null when it carries no id. */
    private fun parsePlan(o: JsonObject): CommunityPlan? {
        val id = o["id"]?.jsonPrimitive?.longOrNull ?: return null
        return CommunityPlan(
            id = id,
            title = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            note = o["note"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            packages = (o["packages"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
            votes = o["votes"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            comments = o["comments"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            createdAt = o["created_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            rebootedAt = o["rebooted_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            owner = o["owner"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            isTest = o["is_test"]?.jsonPrimitive?.booleanOrNull ?: false,
            uploader = o["owner_name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            // Absent on a deployment that predates the device catalog: the page then treats the
            // plan as this phone's, which is what the old backend meant anyway.
            brand = o["brand"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            model = o["model"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            marketName = o["market_name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            rom = o["rom"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            romVersion = o["rom_version"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            // The exact build the uploader ran ("16.0.3"); absent on a deployment that predates
            // the column, and the row then says only its major version.
            romBuild = o["rom_build"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            // The API level the uploader ran; absent on a deployment that predates the column.
            sdk = o["sdk"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            myVote = o["my_vote"]?.let { (it as? JsonPrimitive)?.booleanOrNull },
        )
    }

    /** 服务端签的挑战是 64 位 hex；短了、长了、带别的字符都说明读歪了，按失败回退。 */
    private val planNoncePattern = Regex("^[0-9a-fA-F]{64}$")

    /**
     * 边缘那条**两步**提交：`POST /api/v1/upload-challenge` 换 nonce，再用它 `POST /api/v1/plan-submits`。
     *
     * **两步都成才答 id**；任意一步失败（非 2xx / 超时 / 正文读不动 / nonce 不是 64 位 hex / id ≤ 0）
     * 就答 null，调用方据此把整条回退到 Supabase 的「取挑战 → `plan_submit`」。
     *
     * 这正是与 [uploadChallenge] 分开写的理由：这里拿到的 nonce **只活在这个函数的栈上**，答 null 的
     * 那一刻它已经没了，绝不会被拿去打 `plan_submit`——那一趟的 nonce 只由 [uploadChallenge] 从
     * Supabase 取。反过来说，边缘拿了 nonce 却半路失败，就整条当没发生过。
     *
     * 身份只走请求头（[EdgeWrite] 发 `Authorization: Bearer` + `X-Canta-Token`），所以正文里**不**带
     * `p_token`：边缘不读它，Supabase 那一趟照旧自己带。
     */
    private suspend fun submitViaEdge(
        plan: kotlinx.serialization.json.JsonElement,
        planId: Long,
        proof: String,
    ): Long? {
        val nonce = edgeWrite.postJson(
            "/api/v1/upload-challenge",
            buildJsonObject { put("p_kind", "plan_submit") }.toString(),
            proof,
        )?.let { text ->
            runCatching {
                json.parseToJsonElement(text).jsonObject["nonce"]?.jsonPrimitive?.contentOrNull
            }.getOrNull()
        }?.trim()?.takeIf { planNoncePattern.matches(it) } ?: return null
        val id = edgeWrite.postJson(
            "/api/v1/plan-submits",
            buildJsonObject {
                put("p_plan", plan)
                put("p_nonce", nonce)
                // 带 id = 改自己那条（票数与评论保留），不带 = 新建；与下面 RPC 那一份同一个语义。
                if (planId > 0L) put("p_id", planId)
            }.toString(),
            proof,
        )?.let { text ->
            runCatching { json.parseToJsonElement(text).jsonPrimitive.longOrNull }.getOrNull()
        }
        // 边缘回的是**裸十进制 bigint**，与 RPC 同形；0 / 负数不是 id，按失败回退。
        return id?.takeIf { it > 0L }
    }

    /**
     * 一次性的上传挑战：服务端签发、绑来源 IP、5 分钟过期，提交时用一次就作废。
     *
     * 拿到就跟着 [submit] 一起发，服务端据此把这条方案记成 `challenge`；拿不到（后端还没这个
     * 函数、网络不通）就返回 null，上传照旧走老路径，库里记成 `self-reported`。
     *
     * 这里失败不该让上传失败：挑战是加强，不是前提。它挡的是「截获一份提交再原样重放」，
     * 不是「伪造一份提交」——后者在纯客户端模型下没有可验证的证据能挡。
     */
    private suspend fun uploadChallenge(): String? =
        when (val result = call("upload_challenge", buildJsonObject { put("p_kind", "plan_submit") }.toString())) {
            is Call.Ok -> runCatching {
                json.parseToJsonElement(result.text).jsonObject["nonce"]?.jsonPrimitive?.contentOrNull
            }.getOrNull()?.takeIf { it.isNotBlank() }
            else -> null
        }

    /**
     * Uploads [packages] as a plan.
     *
     * The app only calls this with a batch the restart check proved, so [test] is false on every
     * upload this build makes; the flag is kept because the server still understands and stores it
     * for rows that older builds sent, and the list has to label those for what they are.
     */
    suspend fun submit(
        profile: DeviceProfile,
        title: String,
        note: String,
        packages: List<String>,
        rebootedAt: String,
        reporter: String,
        owner: String = "",
        test: Boolean = false,
        planId: Long = 0L,
    ): Long? {
        if (packages.isEmpty()) return null
        val body = buildJsonObject {
            put("brand", profile.brand)
            put("model", profile.model)
            // The name people recognise, so the model chips read "Redmi K70" and not "23113RKC6C".
            put("market_name", profile.marketName)
            put("codename", profile.device)
            put("rom", profile.rom)
            put("rom_version", profile.romVersion)
            // The exact build ("16.0.3"): one model ships several a year, and the row has to say
            // which one its package list was proven on. A backend that predates the column ignores
            // the key; the plan is then matched on the major version alone, as before.
            put("rom_build", profile.romBuild)
            put("sdk", profile.sdk)
            put("title", title)
            put("note", note)
            putJsonArray("packages") { packages.forEach { add(it) } }
            put("reboot_verified", true)
            put("rebooted_at", rebootedAt)
            put("reporter", reporter)
            put("owner", owner)
            put("test", test)
        }.toString()
        val proof = callerToken()
        val plan = Json.parseToJsonElement(body)
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `upload_challenge` / `plan_submit` 整体 402。
        // 两步都在 [submitViaEdge] 里，两步都成才算数；它答 null 就整条走下面那套原样序列——
        // 边缘那个 nonce 是那个函数的局部变量，答 null 时已经随栈消失，不会被拿来打 `plan_submit`。
        val edgeId = if (EDGE_WRITE_ENABLED) submitViaEdge(plan, planId, proof) else null
        val id = edgeId ?: run {
            // 先取服务端的挑战：同一份提交被截获重放时，这个 nonce 在第一次提交里已经作废。
            val challenge = uploadChallenge()
            rpc(
                "plan_submit",
                buildJsonObject {
                    put("p_plan", plan)
                    if (proof.isNotEmpty()) put("p_token", proof)
                    if (challenge != null) put("p_nonce", challenge)
                    // 带 id = 更新这条已有的方案（票数与评论保留），不带 = 新建。
                    if (planId > 0L) put("p_id", planId)
                }.toString(),
            )
                ?.let { runCatching { json.parseToJsonElement(it).jsonPrimitive.longOrNull }.getOrNull() }
        }
        // 自己刚写进去的这条立刻在 `plans_visible` 里；清掉快照缓存让下一次读拿到新投影。
        // 写窗口不再绕开快照（见 [PLAN_WRITE_FRESH_MS]）。
        if (id != null) {
            dropSnapshotCaches()
            markPlanWritten()
        }
        return id
    }

    /**
     * Deletes a plan uploaded by [owner]. The server needs the [token] of that identity as well,
     * so this returns false for somebody else's plan — or for a guessed number — instead of
     * doing anything.
     */
    suspend fun delete(planId: Long, owner: String, token: String): Boolean {
        if (owner.isEmpty() || token.isEmpty() || planId <= 0) return false
        val body = buildJsonObject {
            put("p_id", planId)
            put("p_owner", owner)
            put("p_token", token)
        }.toString()
        // 先试边缘（`POST /api/v1/plan-deletes`，成功回**裸** `true`，与 RPC 同形）。
        // 「不是作者本人」是 403 + 一句话：**不是网络失败**，别退回 Supabase（那边 402），
        // 把那句话留在 [lastError] 上让页面显示；拿不到 / 读不动才落到下面那一行。
        if (EDGE_WRITE_ENABLED) {
            when (val edge = client.edgePostChecked("/api/v1/plan-deletes", body, token)) {
                is EdgePostResult.Ok -> {
                    val written = runCatching {
                        json.parseToJsonElement(edge.text).jsonPrimitive.booleanOrNull
                    }.getOrNull()
                    if (written != null) {
                        if (written) {
                            dropSnapshotCaches()
                            markPlanWritten()
                        }
                        return written
                    }
                }
                is EdgePostResult.Refused -> {
                    lastFailureWasNetwork = false
                    lastError = edge.error
                    return false
                }
                EdgePostResult.Miss -> Unit
            }
        }
        val deleted = rpc("plan_delete", body)
            ?.let { runCatching { json.parseToJsonElement(it).jsonPrimitive.booleanOrNull }.getOrNull() } == true
        // 删掉的那条还在快照里，下一次读别再把它拿回来。
        if (deleted) {
            dropSnapshotCaches()
            markPlanWritten()
        }
        return deleted
    }

    /**
     * Rewrites the note under [planId], which is the one part of a plan its author can still change
     * after uploading. Both [owner] and [token] are needed, exactly as for [delete]: a plan's
     * number is printed next to every plan and every comment, so it proves nothing on its own.
     *
     * Returns false when the backend refused — somebody else's plan, a stale token, no note.
     */
    suspend fun setNote(planId: Long, owner: String, token: String, note: String): Boolean {
        if (owner.isEmpty() || token.isEmpty() || planId <= 0) return false
        val body = buildJsonObject {
            put("p_id", planId)
            put("p_owner", owner)
            put("p_token", token)
            put("p_note", note)
        }.toString()
        // 先试边缘（`POST /api/v1/plan-note`，成功回**裸** `true`）：与 [delete] 同一套口径，
        // 越权 403 的那句话直接落到 [lastError] 上，不回退 Supabase。
        if (EDGE_WRITE_ENABLED) {
            when (val edge = client.edgePostChecked("/api/v1/plan-note", body, token)) {
                is EdgePostResult.Ok -> {
                    val written = runCatching {
                        json.parseToJsonElement(edge.text).jsonPrimitive.booleanOrNull
                    }.getOrNull()
                    if (written != null) {
                        if (written) {
                            dropSnapshotCaches()
                            markPlanWritten()
                        }
                        return written
                    }
                }
                is EdgePostResult.Refused -> {
                    lastFailureWasNetwork = false
                    lastError = edge.error
                    return false
                }
                EdgePostResult.Miss -> Unit
            }
        }
        val written = rpc("plan_set_note", body)
            ?.let { runCatching { json.parseToJsonElement(it).jsonPrimitive.booleanOrNull }.getOrNull() } == true
        // 备注也写在快照里，改完要让缓存作废。
        if (written) {
            dropSnapshotCaches()
            markPlanWritten()
        }
        return written
    }

    /**
     * 同步这台手机**当前**的卸载名单 + 冻结名单到云端（upsert）。[isPublic] 决定别人能不能在主页
     * 看到；关掉就是私密。返回后端是否接受（owner 与 token 对不上就 false）。
     */
    suspend fun deletionSync(
        owner: String,
        token: String,
        uninstall: List<String>,
        frozen: List<String>,
        isPublic: Boolean,
        /** 这台手机是谁：别人点进这份记录时要按机型算安全标记，所以跟着名单一起传上去。 */
        profile: DeviceProfile? = null,
    ): Boolean =
        (deletionSyncResult(owner, token, uninstall, frozen, isPublic, profile) as? DeletionSyncResult.Answered)
            ?.accepted == true

    /**
     * 与 [deletionSync] 同一条路径，但把这一趟的成败直接交回来，页面不用回读共享的
     * `lastError`（并行的 `deletionGetResult` / `planById` 会把它改写）。
     */
    suspend fun deletionSyncResult(
        owner: String,
        token: String,
        uninstall: List<String>,
        frozen: List<String>,
        isPublic: Boolean,
        profile: DeviceProfile? = null,
    ): DeletionSyncResult {
        if (owner.isEmpty() || token.isEmpty()) return DeletionSyncResult.Answered(false)
        val body = buildJsonObject {
            put("p_owner", owner)
            put("p_token", token)
            putJsonArray("p_uninstall") { uninstall.forEach { add(it) } }
            putJsonArray("p_frozen") { frozen.forEach { add(it) } }
            put("p_is_public", isPublic)
            // 老后端不认识这几个参数会直接 400，所以只在拿得到设备信息时才塞进去。
            if (profile != null) {
                put("p_brand", profile.brand)
                put("p_rom", profile.rom)
                put("p_rom_version", profile.romVersion)
                put("p_model", profile.model)
                put("p_codename", profile.device)
            }
        }.toString()
        // 先试边缘（`POST /api/v1/deletion-sync`）：整份名单一次发过去，一人一行、全量覆盖，与原文同义。
        // body 里的 `p_token` 边缘不看，凭据只从请求头来，所以 token 仍要显式给。
        //
        //  * `true`：写进去了。
        //  * `false`：**业务拒绝**（`p_owner` 与边缘认出的身份对不上），200 里的裸布尔 —— 不是网络失败，
        //    直接交回去，别回退 Supabase：那边 402 只会更慢，还会把这句真话换成一句 402。清掉残留错误，
        //    页面就会退到「请检查身份」那句提示。
        //  * 400 / 413 / 429（名单超限、正文过大、限流）同样是 [EdgePostResult.Refused]：它们是边缘给出的
        //    真原因，不回退 Supabase，直接把原因交给页面显示。客户端不截断名单，宁可让这次失败暴露出来。
        if (EDGE_WRITE_ENABLED) {
            when (val edge = client.edgePostChecked("/api/v1/deletion-sync", body, token)) {
                is EdgePostResult.Ok -> {
                    val accepted = runCatching {
                        json.parseToJsonElement(edge.text).jsonPrimitive.booleanOrNull
                    }.getOrNull()
                    // 回的不是裸布尔 = 这一层用不上，照旧走下面那条 RPC。
                    if (accepted != null) {
                        markAnswered()
                        return DeletionSyncResult.Answered(accepted)
                    }
                }
                is EdgePostResult.Refused -> {
                    lastFailureWasNetwork = false
                    lastError = edge.error
                    return DeletionSyncResult.Failed(edge.error)
                }
                EdgePostResult.Miss -> Unit
            }
        }
        val response = callWithRetry("deletion_sync", body)
        recordCall(response)
        return when (response) {
            is Call.Ok -> {
                val accepted = runCatching {
                    json.parseToJsonElement(response.text).jsonPrimitive.booleanOrNull
                }.getOrNull() == true
                DeletionSyncResult.Answered(accepted)
            }
            is Call.Refused -> DeletionSyncResult.Failed(response.reason)
            Call.Unreachable -> DeletionSyncResult.NetworkFailure
        }
    }

    /**
     * 读某个人同步到云端的卸载记录。本人（带 token）能读到自己那份私密的；别人只能读到公开的。
     * 返回值携带这一次 RPC 的失败状态，避免详情页把「无同步记录」与并发请求的错误混淆。
     */
    suspend fun deletionGetResult(owner: String): DeletionRecordResult {
        if (owner.isEmpty()) return DeletionRecordResult.Empty
        val proof = callerToken()
        val body = buildJsonObject {
            put("p_owner", owner)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        // 先试边缘（`GET /api/v1/deletion-get?owner=…`）：回的也是**数组**（0/1 行、键名逐字相同），
        // 所以下面那段解析一行不用改。两件事别弄错：
        //  * 空的 `[]` 是**正常结果**：可见性口径是「公开的谁都能读，私密的只有本人」，匿名读一份私密
        //    记录就是这个空数组 —— 按「没有记录」交回去，**不回落** Supabase（回落只会再慢一趟问出
        //    同一个答案）。
        //  * null（400 / 401 / 5xx / 超时 / 连不上）才是「边缘没答」，走原来那行 `callWithRetry`。
        // 凭据只认请求头，所以仍然要带：本人那份私密只有带 token 才读得到。
        val edgeText = edgeGet(
            path = "/api/v1/deletion-get",
            query = listOf("owner" to owner),
            token = proof,
        )
        // 显式标 [Call]：两边的类型都得是同一个，别让推断去猜。
        val response: Call = edgeText?.let { Call.Ok(it) } ?: try {
            callWithRetry("deletion_get", body)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            lastFailureWasNetwork = true
            lastError = null
            return DeletionRecordResult.NetworkFailure
        }
        val text = when (response) {
            is Call.Ok -> {
                lastFailureWasNetwork = false
                lastError = null
                BackendHealth.reportReachable()
                response.text
            }
            is Call.Refused -> {
                lastFailureWasNetwork = false
                lastError = response.reason
                BackendHealth.reportRefusal(response.reason)
                return DeletionRecordResult.Failed(response.reason)
            }
            Call.Unreachable -> {
                lastFailureWasNetwork = true
                lastError = null
                BackendHealth.reportUnreachable()
                return DeletionRecordResult.NetworkFailure
            }
        }
        return try {
            val rows = json.parseToJsonElement(text).jsonArray
            val first = rows.firstOrNull() ?: return DeletionRecordResult.Empty
            val o = first as? JsonObject ?: return DeletionRecordResult.InvalidResponse
            DeletionRecordResult.Found(
                DeletionRecord(
                    owner = o["owner"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    uninstall = (o["uninstall"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
                    frozen = (o["frozen"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
                    isPublic = o["is_public"]?.jsonPrimitive?.booleanOrNull ?: false,
                    updatedAt = o["updated_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    brand = o["brand"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    rom = o["rom"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    // 旧记录这一列是 null，`intOrNull` 也就给 null，正好表示「不知道是哪台机」。
                    romVersion = o["rom_version"]?.jsonPrimitive?.intOrNull,
                    model = o["model"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    codename = o["codename"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                ),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            DeletionRecordResult.InvalidResponse
        }
    }

    /** Backwards-compatible convenience for callers that only need the public/private record value. */
    suspend fun deletionGet(owner: String): DeletionRecord? =
        (deletionGetResult(owner) as? DeletionRecordResult.Found)?.record

    /**
     * This install's token, number and display name, creating the row on first use.
     *
     * [deviceKey] is the phone's stable lookup key (see `CantaPlatform.deviceKey`). When that phone
     * already bound a token — i.e. the app was reinstalled — the backend answers with the old one,
     * so the identity, its number and its name survive the reinstall. The returned [UserProfile.token]
     * is therefore the token the caller must use from now on, which may differ from [token].
     *
     * Null when the backend cannot be reached; the caller then keeps its local token.
     */
    suspend fun identify(
        token: String,
        deviceKey: String = "",
        profile: DeviceProfile? = null,
        privilege: String = "",
        androidId: String = "",
    ): UserProfile? {
        if (token.isEmpty()) return null
        // 身份先问 Cloudflare（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `identity_bind` 现在整体 402，
        // 新装机拿不到号码就等于「能看不能写」。边缘答不上来（超时 / 非 2xx / 解析不动）才走下面那条。
        if (EDGE_WRITE_ENABLED) {
            identifyViaEdge(token, deviceKey, profile, androidId)?.let { return it }
        }
        val body = buildJsonObject {
            put("p_token", token)
            put("p_device_key", deviceKey)
            // 这台机器的 ANDROID_ID：别人的主页要显示它，用来判断两台手机是不是算出了同一个
            // 设备键（那正是"登成别人的号"的唯一来源）。空串在老机型上是常态，后端会忽略。
            put("p_android_id", androidId)
            // The phone travels with the identity, not only with the community page's sign-in: an
            // install that never opens that page still says which model it is, which is what the
            // catalog's people counts are built from.
            put("p_model", profile?.model.orEmpty())
            put("p_codename", profile?.device.orEmpty())
            // Which route is granting the privilege right now, so "how many people run on Dhizuku"
            // is a query on `canta_users` instead of a guess. Older backends ignore the argument.
            put("p_privilege", privilege)
            // 这台机器现在跑的具体系统版本。登录是每台装机都会做的事，所以放在这里：用户一上线，
            // 他自己那些还没记版本的老方案就能补上具体版本号，界面上才分得出 16.0.3 和 16.0.501。
            profile?.rom?.takeIf { it.isNotBlank() }?.let { put("p_rom", it) }
            put("p_rom_version", profile?.romVersion ?: 0)
            profile?.romBuild?.takeIf { it.isNotBlank() }?.let { put("p_rom_build", it) }
        }.toString()
        rpc("identity_bind", body)?.let { return parseProfile(it) }
        // A deployment without the three build arguments refuses the call above; bind the identity
        // the way that deployment understands, rather than failing to sign in at all.
        if (functionMissing) {
            val legacy = buildJsonObject {
                put("p_token", token)
                put("p_device_key", deviceKey)
                put("p_model", profile?.model.orEmpty())
                put("p_codename", profile?.device.orEmpty())
                put("p_privilege", privilege)
            }.toString()
            rpc("identity_bind", legacy)?.let { return parseProfile(it) }
        }
        return null
    }

    /**
     * 身份绑定的 Cloudflare 那一路：`POST /api/v1/identity-bind`。
     *
     * 只认 `userId`（纯数字，可能被当字符串发，所以走文本再 `toLongOrNull`，不用 `toLong()`）：
     * 解析不动、不是正数、或者这次根本没答，都答 null，让 [identify] 继续走 Supabase 的
     * `identity_bind`。`derived` / `via` 只写日志——`derived=true` 表示这个号码是边缘按 token
     * 推出来的（还没落回 `canta_users`），对客户端来说与真号没有区别，不参与任何判断。
     *
     * `displayName` 与 `hasAvatar`：边缘现在只回名字，没有头像标记，所以 `hasAvatar` 一律 false。
     * 这正是 `SettingsViewModel` 里「后端没这个标记」那一支的输入——它会按身份号去图床探一次头像，
     * 有就补上直链，不会把设过头像的人误锁掉。
     */
    private suspend fun identifyViaEdge(
        token: String,
        deviceKey: String,
        profile: DeviceProfile?,
        androidId: String = "",
    ): UserProfile? {
        val body = buildJsonObject {
            put("token", token)
            // 登录时顺手上报当前客户端版本，供 D1 统计用户版本分布。
            BuildInfo.VERSION_NAME.trim().takeIf { it.isNotEmpty() }?.let { put("app_version", it) }
            // 空串不发：边缘把缺省当成「没有设备键」，发空串只会让它多判一次。
            if (deviceKey.isNotEmpty()) put("deviceKey", deviceKey)
            // 主页显示那台手机的 ANDROID_ID（旧 user_profile 公开字段），空/unknown 保留旧值。
            androidId.trim().takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
                ?.let { put("android_id", it) }
            // 0045 设备 / 属地元数据的持续同步：只发真实读到的字段；没读到/unknown 不发，
            // 边缘按「这次不知道」保留已有值。
            profile?.let { p ->
                p.brand.trim().takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
                    ?.let { put("brand", it) }
                p.model.trim().takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
                    ?.let { put("model", it) }
                p.device.trim().takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
                    ?.let { put("codename", it) }
                p.rom.trim().takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
                    ?.let { put("rom", it) }
                if (p.romVersion > 0) put("rom_version", p.romVersion)
                p.romBuild.trim().takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
                    ?.let { put("rom_build", it) }
                p.marketName.trim().takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
                    ?.let { put("market_name", it) }
            }
        }.toString()
        val text = edgeWrite.postJson("/api/v1/identity-bind", body) ?: return null
        val o = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val raw = (o["userId"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val userId = raw.toLongOrNull() ?: return null
        if (userId <= 0L) return null
        // via / derived 只进日志：derived=true 说的是号码是边缘按 token 推出来的（还没落回
        // `canta_users`），对客户端来说与真号没有区别，不参与任何判断。
        val via = (o["via"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty().ifEmpty { "?" }
        val derived = (o["derived"] as? JsonPrimitive)?.booleanOrNull == true
        LogUtils.i(LogUtils.ROUTE_TAG, "身份 · Cloudflare identity-bind #$userId（via=$via，derived=$derived）")
        return UserProfile(
            token = token,
            userId = userId,
            name = (o["displayName"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
            hasAvatar = false,
            tokenAdopted = (o["tokenAdopted"] as? JsonPrimitive)?.booleanOrNull,
        )
    }

    /**
     * 问后端「这台机器 / 这个 token 被封了吗」（`ban_status`）。
     *
     * 答案要落到本机（见 `util/BanRecord.kt`）：封号是**离线也要生效**的，客户端下次启动先拿本机
     * 档案比对，命中就停在封禁页，不必等网络。
     *
     * null 表示这次没问到（断网、或者后端还没有这个函数）：调用方**必须保留**本地已有的档案，
     * 不能把"没问到"当成"没被封"——那正好等于给断网的人留了一条后门。
     */
    suspend fun banStatus(token: String, deviceKey: String = ""): BanStatus? {
        if (token.isEmpty() && deviceKey.isEmpty()) return null
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `ban_status` 现在整体 402，封禁名单拉不下来。
        // 仍走 `POST + body`（边缘 `/api/v1/ban-status` 两种形状都收），token 同时进请求头——它只认头里那一个。
        // 边缘按隐私口径不回 `token` / `device_key`，缺的两格用这次传进去的值补上：调用方
        // `status.token.ifEmpty { token }` 那一支因此拿不到空串，本机档案照样记得住凭据。
        if (EDGE_WRITE_ENABLED) {
            val edgePayload = buildJsonObject {
                put("p_token", token)
                put("p_device_key", deviceKey)
            }.toString()
            val edgeStatus = edgeWrite.postJson("/api/v1/ban-status", edgePayload, token)
                ?.let { text ->
                    runCatching {
                        val o = json.parseToJsonElement(text).jsonObject
                        BanStatus(
                            banned = o["banned"]?.jsonPrimitive?.booleanOrNull == true,
                            token = o["token"]?.jsonPrimitive?.contentOrNull.orEmpty().ifEmpty { token },
                            deviceKey = o["device_key"]?.jsonPrimitive?.contentOrNull.orEmpty().ifEmpty { deviceKey },
                            userId = o["user_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            reason = o["reason"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            at = o["at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        )
                    }.getOrNull()
                }
            if (edgeStatus != null) return edgeStatus
        }
        val body = buildJsonObject {
            put("p_token", token)
            put("p_device_key", deviceKey)
        }.toString()
        val text = rpc("ban_status", body) ?: return null
        return runCatching {
            val o = json.parseToJsonElement(text).jsonObject
            BanStatus(
                banned = o["banned"]?.jsonPrimitive?.booleanOrNull == true,
                token = o["token"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                deviceKey = o["device_key"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                userId = o["user_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                reason = o["reason"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                at = o["at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }.getOrNull()
    }

    /**
     * 社区里被封的身份号（`public.banned_identities()`）。
     *
     * 只回答"谁的社区内容该被码住"，与 [banStatus] 那份本机封禁档案是两回事：那份拦的是写入与
     * 登录，这份只让别人的界面不显示他写的东西。名单里没有名字、没有 token、没有设备指纹。
     *
     * null = 没问到（断网、老后端没有这个函数）：调用方必须当作"名单没变"，别把满屏的封禁标记
     * 撤掉再挂回来。
     */
    suspend fun bannedIdentities(): Set<String>? {
        // 先试边缘（`GET /api/v1/banned-identities`）：Supabase 的 `banned_identities` 现在整体 402，
        // 这份名单拉不下来时「全站头像画红圈 + 评论/方案码住」整个失效，只剩本机那份封禁可见。
        // D1 里 `identity_ban`（0005）就是它的数据源（`edge/scripts/import-identity.mjs` 从
        // `private.canta_bans` 搬过来），隐私口径与原文一致：只有身份号、理由、时间。
        if (EDGE_WRITE_ENABLED) {
            val fromEdge = edgeReadJson(path = "/api/v1/banned-identities", query = emptyList())
                ?.let(::parseBannedIdentities)
            if (fromEdge != null) return fromEdge
        }
        val text = rpc("banned_identities", "{}") ?: return null
        return parseBannedIdentities(text)
    }

    /**
     * 一段正文 → 被封的身份号集合；读不懂（不是 JSON 数组）答 null。
     *
     * 两套形状都要认：RPC `banned_identities()` 的键是 `id`（原文 `{id,reason,at}`），边缘那篇投影
     * 按 D1 的列名给 `user_id`（`{user_id,reason,created_at}`）。**不**因为多一个键就换一套解析：
     * 这里只认「哪一个键是身份号」，别的列（理由、时间）客户端本来就不用。
     */
    private fun parseBannedIdentities(text: String): Set<String>? = runCatching {
        json.parseToJsonElement(text).jsonArray.mapNotNull { row ->
            val o = row.jsonObject
            (o["id"] ?: o["user_id"])?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        }.toSet()
    }.getOrNull()

    /**
     * This install's number and display name, creating the row on first use. The name is the one
     * the user picked in Settings; it is empty until they do, and the install code shows instead.
     * Null when the backend cannot be reached.
     */
    suspend fun profile(token: String): UserProfile? {
        if (token.isEmpty()) return null
        // 先试边缘（`POST /api/v1/profile`，首见建号）：回包与 RPC 同形（`id` 是 JSON **数字**，
        // [parseProfile] 认的就是 `id.longOrNull`）。边缘**不回 token**（「不回显凭据」是硬红线），
        // 所以像 [setName] 那样把手里这把补上，别让调用方拿到一个没有凭据的 [UserProfile]。
        if (EDGE_WRITE_ENABLED) {
            val edgeProfile = edgeWrite.postJson(
                "/api/v1/profile",
                buildJsonObject { put("p_token", token) }.toString(),
                token,
            )
                ?.let(::parseProfile)
                ?.let { parsed -> if (parsed.token.isEmpty()) parsed.copy(token = token) else parsed }
            if (edgeProfile != null) return edgeProfile
        }
        val text = rpc("profile_get", buildJsonObject { put("p_token", token) }.toString()) ?: return null
        return parseProfile(text)
    }

    /** Stores [name] for [token] and answers what the backend kept; null on failure. */
    suspend fun setName(token: String, name: String): UserProfile? {
        if (token.isEmpty()) return null
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `profile_set_name` 现在整体 402，改不动名字。
        // 回包 `{id, name}` 正是 [parseProfile] 认的那两个键，所以照原样读；边缘不回 `token`，
        // 用这次传进去的补上，别让调用方拿到一个没有凭据的 [UserProfile]。
        if (EDGE_WRITE_ENABLED) {
            val edgePayload = buildJsonObject { put("p_name", name) }.toString()
            val renamed = edgeWrite.postJson("/api/v1/profile-name", edgePayload, token)
                ?.let { text -> parseProfile(text) }
                ?.let { profile -> if (profile.token.isEmpty()) profile.copy(token = token) else profile }
            if (renamed != null) return renamed
        }
        val body = buildJsonObject {
            put("p_token", token)
            put("p_name", name)
        }.toString()
        val text = rpc("profile_set_name", body) ?: return null
        return parseProfile(text)
    }

    private fun parseProfile(text: String): UserProfile? = runCatching {
        val o = Json.parseToJsonElement(text).jsonObject
        val id = o["id"]?.jsonPrimitive?.longOrNull ?: return null
        if (id <= 0) return null
        UserProfile(
            token = o["token"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            userId = id,
            name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            hasAvatar = o["has_avatar"]?.jsonPrimitive?.booleanOrNull ?: false,
        )
    }.getOrNull()

    /**
     * 把这台手机的身份绑到一个恢复码上（`identity_code_set`）。
     *
     * 恢复码是「不靠本机文件也能找回身份」的那条路：token 随卸载消失、公共目录里的设备锚点
     * 被删掉之后，认这个口令就能认回原来的号。后端只存口令的 bcrypt 哈希，口令本身不落库。
     *
     * null = 没设成（口令太短、口令已被别的身份占用、断网）；调用方不要把恢复码写进本机。
     */
    suspend fun setRecoveryCode(code: String, token: String, deviceKey: String = ""): UserProfile? {
        if (code.length < DeviceIdentity.RECOVERY_CODE_MIN || token.isEmpty()) return null
        val body = buildJsonObject {
            put("p_code", code)
            put("p_token", token)
            put("p_device_key", deviceKey)
        }.toString()
        // 先试边缘（`POST /api/v1/identity-code`）：那个端点只认这几个键，多余的一个都会 400，
        // 所以照发同一份 body。回包里有 `id`（数字）与 `name`，**没有** token —— 补上手里这把。
        if (EDGE_WRITE_ENABLED) {
            val edgeProfile = edgeWrite.postJson("/api/v1/identity-code", body, token)
                ?.let(::parseProfile)
                ?.let { parsed -> if (parsed.token.isEmpty()) parsed.copy(token = token) else parsed }
            if (edgeProfile != null) return edgeProfile
        }
        return rpc("identity_code_set", body)?.let { parseProfile(it) }
    }

    /**
     * 用恢复码认回身份（`identity_code_recover`）。
     *
     * 认出来之后后端会把当前设备的 device_key 重新指到这个身份上，所以那台手机下次启动
     * 直接就是本人，不必每次输口令。null = 没认出来（口令错、口令还没设过、断网）。
     */
    suspend fun restoreWithCode(code: String, deviceKey: String = "", token: String = ""): UserProfile? {
        if (code.length < DeviceIdentity.RECOVERY_CODE_MIN) return null
        val body = buildJsonObject {
            put("p_code", code)
            put("p_device_key", deviceKey)
        }.toString()
        // 先试边缘（`POST /api/v1/identity-code/recover`）：口令就是钥匙（body 不带 token，
        // Supabase 回退分支的签名只收 code + deviceKey），但边缘这一支要带上本机 token 请求头：
        // 启动时 syncName 已把本机 token 绑到派生影子号上，只有把 token 一起发来，边缘才能在认回
        // 旧身份时 `adoptToken(move = true)` 把它改指过去；否则恢复回包是旧号、按 token 读写却仍是影子号。
        // 回包同样没有 token：本机那把 token 原样留着是对的，别编一个出来。
        if (EDGE_WRITE_ENABLED) {
            val edgeProfile = edgeWrite.postJson("/api/v1/identity-code/recover", body, token)
                ?.let { parseProfile(it) }
            if (edgeProfile != null) return edgeProfile
        }
        return rpc("identity_code_recover", body)?.let { parseProfile(it) }
    }

    /**
     * The number this [token] owns, creating it on first use: 10000 for the first install, then
     * one up. Returns null when the backend cannot be reached. The token is created locally and
     * never leaves the device except in these calls.
     */
    suspend fun signIn(token: String, profile: DeviceProfile? = null): Long? {
        if (token.isEmpty()) return null
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `user_login` 现在整体 402，新装机拿不到号码。
        // 回的是**裸数字**身份号，与 RPC 同一个读法（`longOrNull`），所以 `Long?` 的语义一个字没变；
        // 拿不到 / 不是正数 / 解析不动就往下走原来那条。
        if (EDGE_WRITE_ENABLED) {
            val edgePayload = buildJsonObject {
                put("p_model", profile?.model.orEmpty())
                put("p_codename", profile?.device.orEmpty())
                profile?.let { p ->
                    p.brand.trim().takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
                        ?.let { put("p_brand", it) }
                    p.rom.trim().takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
                        ?.let { put("p_rom", it) }
                    if (p.romVersion > 0) put("p_rom_version", p.romVersion)
                    p.romBuild.trim().takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
                        ?.let { put("p_rom_build", it) }
                    p.marketName.trim().takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
                        ?.let { put("p_market_name", it) }
                }
            }.toString()
            val edgeId = edgeWrite.postJson("/api/v1/user-login", edgePayload, token)
                ?.let { text -> runCatching { json.parseToJsonElement(text).jsonPrimitive.longOrNull }.getOrNull() }
                ?.takeIf { it > 0 }
            if (edgeId != null) return edgeId
        }
        val body = buildJsonObject {
            put("p_token", token)
            put("p_model", profile?.model.orEmpty())
            put("p_codename", profile?.device.orEmpty())
        }.toString()
        return rpc("user_login", body)
            ?.let { runCatching { json.parseToJsonElement(it).jsonPrimitive.longOrNull }.getOrNull() }
            ?.takeIf { it > 0 }
    }

    /**
     * 这台机器在**同一个系统版本**上已经传过的方案，最新的在前。
     *
     * 用户的话就是口径：「同一个系统版本再传一次，应该更新那一条，不是又长出一条」——
     * 票数与评论都挂在原来那条上，新建一条等于把它们留在旧行，同一个版本还会在列表里并列
     * 两份。所以上传前先问这里：命中就拿最新那条的 id 去 `plan_submit`（`p_id` 分支原地更新），
     * 多余的旧行由调用方按「这个版本只留一条」处理。
     *
     * 尺子：`owner` 是自己、机型与 ROM 系列相同（[plansFor] 已经这么筛过），这里再收到
     * **版本号 + build 字符串都相同**。双方都没报 build（老客户端 / 老方案）时按主版本认 ——
     * 那时区分不出点更新，硬分开只会把同一台机器的历史拆成两条。
     */
    suspend fun ownPlansForBuild(profile: DeviceProfile, owner: String): List<CommunityPlan> {
        if (owner.isEmpty()) return emptyList()
        return plansFor(profile)
            .filter { it.owner == owner && it.sameRomBuildAs(profile) }
            .sortedByDescending { it.id }
    }

    /**
     * Deletes the plans this install already uploaded with exactly the same package set.
     *
     * Uploading the same set twice is a retry, not a second plan: without this the list ends up
     * with two identical rows and the ranking counts the same removal twice.
     */
    suspend fun deleteOwnDuplicates(
        profile: DeviceProfile,
        owner: String,
        token: String,
        packages: List<String>,
    ): Int {
        if (owner.isEmpty() || token.isEmpty() || packages.isEmpty()) return 0
        val wanted = packages.toSet()
        val duplicates = plansFor(profile).filter { it.owner == owner && it.packages.toSet() == wanted }
        var removed = 0
        duplicates.forEach { if (delete(it.id, owner, token)) removed++ }
        return removed
    }

    suspend fun vote(planId: Long, voter: String): Int? {
        val proof = callerToken()
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `plan_vote` 现在整体 402，票写不进去。
        // 回包是**裸数字**票数，与 RPC 同一个读法（`longOrNull`），所以 `Int?` 的语义一个字没变；
        // `p_voter` 不用发——边缘按请求头里的 token 认人。拿不到 / 解析不动就往下走原来那条。
        if (EDGE_WRITE_ENABLED) {
            val edgePayload = buildJsonObject { put("p_id", planId) }.toString()
            val edgeVotes = edgeWrite.postJson("/api/v1/plan-votes", edgePayload, proof)
                ?.let { text -> runCatching { json.parseToJsonElement(text).jsonPrimitive.longOrNull?.toInt() }.getOrNull() }
            if (edgeVotes != null) {
                dropSnapshotCaches()
                return edgeVotes
            }
        }
        val body = buildJsonObject {
            put("p_id", planId)
            put("p_voter", voter)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val votes = rpc("plan_vote", body)?.let { runCatching { json.parseToJsonElement(it).jsonPrimitive.longOrNull?.toInt() }.getOrNull() }
        // 票数变了，快照里那一行的 votes 也就旧了；后端拒了（null）就别清，白拉一次 878 KB。
        if (votes != null) dropSnapshotCaches()
        return votes
    }

    /**
     * 撤回这一票：把本机写进 [plan_votes] 的那一行删掉，返回删完之后的票数。
     *
     * 与 [vote] 对称的一条 RPC（`plan_unvote`，见 `20261129160000_plan_unvote.sql`）。
     * 后端没有这个函数时返回 null，调用方据此把界面退回「已点赞」——宁可显示旧状态，
     * 也不要显示一个只在本机成立、别人的票数里并不存在的「已取消」。
     */
    suspend fun unvote(planId: Long, voter: String): Int? {
        val proof = callerToken()
        // 先试边缘：撤票走**同一个**端点，多一个 `p_unvote=true`（见 `edge/src/vote-write.js`），
        // 回包仍是裸数字票数。拿不到就往下走 `plan_unvote`。
        if (EDGE_WRITE_ENABLED) {
            val edgePayload = buildJsonObject {
                put("p_id", planId)
                put("p_unvote", true)
            }.toString()
            val edgeVotes = edgeWrite.postJson("/api/v1/plan-votes", edgePayload, proof)
                ?.let { text -> runCatching { json.parseToJsonElement(text).jsonPrimitive.longOrNull?.toInt() }.getOrNull() }
            if (edgeVotes != null) {
                dropSnapshotCaches()
                return edgeVotes
            }
        }
        val body = buildJsonObject {
            put("p_id", planId)
            put("p_voter", voter)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val votes = rpc("plan_unvote", body)?.let { runCatching { json.parseToJsonElement(it).jsonPrimitive.longOrNull?.toInt() }.getOrNull() }
        // 与 [vote] 一样：票数变了，快照里那一行也旧了。
        if (votes != null) dropSnapshotCaches()
        return votes
    }

    /**
     * What people say about removing [pkg]: this device's votes and everybody's, in one call.
     * Null when the backend cannot be reached (or the table is not there yet).
     *
     * **先读边缘，再读 Supabase**（[PACKAGE_VOTES_SNAPSHOT_READ_ENABLED]）：`package_vote_counts`
     * 在 Supabase 402 之后一条都答不上来，这一块于是永远是空的 —— 应用详情页那个「可以删 / 不可以删」
     * 的计数加载就是失败。D1 里本来就有同样这三个数（0003 的投影 + 0010 的本机票，0033 之后由
     * `package_votes_visible` 并集起来）。
     *
     * 三条口径差异，都写在这里以免以后被当成 bug：
     *  * 投影**没有设备列**（0003 有意不收，连 token 都没有），所以设备作用域那三格
     *    （[PackageVotes.canRemove] / [PackageVotes.cannotRemove] / [PackageVotes.unknown]）只能
     *    按全机型合计填 —— 页面上「本机同型」与「全部机型」会显示同一个数。这比「一个数都没有」
     *    更接近真话：机器上确实有这么多票，只是拆不出「跟你同机型的那几票」；
     *  * [PackageVotes.bySystem] 是空表（投影没有按系统版本拆开的明细）；
     *  * 「我投过哪一档」不在这里，走 [myPackageVote]（带 token 的 `my_choice`）。
     */
    suspend fun packageVotes(pkg: String, profile: DeviceProfile?): PackageVotes? {
        // 拿不到（开关关着 / 超时 / 400 / 503 / 正文形状不对）就落回下面那条 RPC。
        if (PACKAGE_VOTES_SNAPSHOT_READ_ENABLED && pkg.isNotEmpty()) {
            packageVotesFromEdge(pkg)?.let { return it }
        }
        val body = buildJsonObject {
            put("p_pkg", pkg)
            put("p_model", profile?.model.orEmpty())
            put("p_codename", profile?.device.orEmpty())
            put("p_rom", profile?.rom.orEmpty())
            put("p_rom_version", profile?.romVersion ?: 0)
        }.toString()
        val text = rpc("package_vote_counts", body) ?: return null
        return parseVotes(text)
    }

    /**
     * 边缘那条 `GET /api/v1/package-votes?package=…` → [PackageVotes]；拿不到答 null。
     *
     * 两种「没有那一行」要分开：
     *  * 正文根本读不动（超时 / 400 / 503 / 形状不对）→ `null`，调用方回落 RPC；
     *  * 正文是一份合法的空列表 → 这个包**还没人投过**，就是 0 票（[PackageVotes.EMPTY]），
     *    不再回落：那边只会再慢一趟问出同一个「零票」。
     */
    private suspend fun packageVotesFromEdge(pkg: String): PackageVotes? {
        val text = edgeGet(
            path = "/api/v1/package-votes",
            query = listOf("package" to pkg),
            token = "",
        ) ?: return null
        val items = snapshotItems(text) ?: return null
        // 边缘答了话 = 这台手机到社区服务是通的：顺手把「Supabase 402 → 社区暂停」那张卡片清掉，
        // 并且清掉上一次调用留下的错误状态（见 [markAnswered]）。
        BackendHealth.reportReachable()
        markAnswered()
        // `?package=` 已经在服务端筛过，所以这里筛出来的就是唯一那一行。
        val row = items.firstOrNull { it.snapshotText("pkg") == pkg } ?: return PackageVotes.EMPTY
        val yes = row.snapshotInt("yes_votes")
        val no = row.snapshotInt("no_votes")
        val unknown = row.snapshotInt("unknown_votes")
        return PackageVotes(
            canRemove = yes,
            cannotRemove = no,
            allCanRemove = yes,
            allCannotRemove = no,
            unknown = unknown,
            allUnknown = unknown,
        )
    }

    /**
     * Records that [voter] says [verdict] about [pkg] on this device, and answers the fresh
     * counts. Voting again replaces the earlier vote, so the same call changes someone's mind —
     * 包括改成「不知道」（`can_remove` 存 null，yes/no 计数自然把它排除）。
     */
    suspend fun votePackage(
        pkg: String,
        voter: String,
        verdict: PackageVerdict,
        profile: DeviceProfile?,
    ): PackageVotes? {
        if (voter.isEmpty()) return null
        // 凭据要在 buildJsonObject 之前取：那个 lambda 不是 suspend，里面调不了 callerToken()。
        val proof = callerToken()
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `package_vote_choice` 整体 402。
        // 回包 `{yes,no,all_yes,all_no,unknown,all_unknown,systems{系统:{yes,no,unknown}}}`
        // 与 RPC 同一形状，所以**复用 [parseVotes]**，调用方拿到的 [PackageVotes] 语义不变。
        if (EDGE_WRITE_ENABLED) {
            val edgePayload = buildJsonObject {
                put("p_pkg", pkg)
                put("p_choice", verdict.wire)
                put("p_brand", profile?.brand.orEmpty())
                put("p_model", profile?.model.orEmpty())
                put("p_codename", profile?.device.orEmpty())
                put("p_rom", profile?.rom.orEmpty())
                put("p_rom_version", profile?.romVersion ?: 0)
                put("p_sdk", profile?.sdk ?: 0)
            }.toString()
            val edgeVotes = edgeWrite.postJson("/api/v1/package-votes", edgePayload, proof)
                ?.let(::parseVotes)
            if (edgeVotes != null) return edgeVotes
        }
        val body = buildJsonObject {
            put("p_pkg", pkg)
            put("p_voter", voter)
            put("p_choice", verdict.wire)
            put("p_brand", profile?.brand.orEmpty())
            put("p_model", profile?.model.orEmpty())
            put("p_codename", profile?.device.orEmpty())
            put("p_rom", profile?.rom.orEmpty())
            put("p_rom_version", profile?.romVersion ?: 0)
            put("p_sdk", profile?.sdk ?: 0)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = rpc("package_vote_choice", body) ?: return null
        return parseVotes(text)
    }

    private fun parseVotes(text: String): PackageVotes? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        val systems = o["systems"]?.jsonObject.orEmpty().mapValues { (_, value) ->
            val counts = value.jsonObject
            (counts["yes"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0) to
                (counts["no"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0)
        }
        val systemsUnknown = o["systems"]?.jsonObject.orEmpty().mapValues { (_, value) ->
            value.jsonObject["unknown"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0
        }.filterValues { it > 0 }
        PackageVotes(
            canRemove = o["yes"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            cannotRemove = o["no"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            allCanRemove = o["all_yes"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            allCannotRemove = o["all_no"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            bySystem = systems,
            unknown = o["unknown"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            allUnknown = o["all_unknown"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            bySystemUnknown = systemsUnknown,
        )
    }.getOrNull()

    // ---------------------------------------------------------------- 总库上报（新增包）

    /**
     * 上报一个总库里没有的包（`package_addition_add`）。
     *
     * [body] 由 [PackageAdditionsRepository] 拼，这里只转发：那一路的参数（包名、名字、档位、
     * 说明、机型、署名、凭据）与别处不同，塞进这个仓储签名只会更长。
     *
     * 写成功后读路径仍优先走边缘投影（`package_additions_visible` 已即时并集本机写入），
     * 不再用写窗口绕开投影去问 402 的 RPC。
     */
    suspend fun addPackageAddition(body: String): String? =
        rpc("package_addition_add", body)?.also { invalidatePackageAdditionSnapshot() }

    /** 给一条新增包上报投票（`package_addition_vote`），返回投完之后的整份状态。读路径同 [addPackageAddition]。 */
    suspend fun votePackageAddition(body: String): String? =
        rpc("package_addition_vote", body)?.also { invalidatePackageAdditionSnapshot() }

    /** 这个包在总库里有没有档案（`package_addition_get`）；null 表示没有，或者这次没问到。 */
    suspend fun packageAddition(body: String): String? = rpc("package_addition_get", body)

    // ------------------------------------------- public snapshot reads (package additions)

    /**
     * 上一次**从 CF 真读到**包新增投影的时刻，配合 [SNAPSHOT_READ_FRESH_MS] 判要不要再刷一次。
     */
    private var packageAdditionSnapshotReadAt: Long = 0L

    /** 包新增上报域写成功后作废本机有效标记与落盘快照缓存，下一次读必须重新问 D1。 */
    internal fun invalidatePackageAdditionSnapshot() {
        packageAdditionSnapshotReadAt = 0L
        invalidateSnapshotCache(PACKAGE_ADDITIONS_SNAPSHOT_CACHE_KEY)
    }

    /**
     * 包新增上报的公开快照快源：Pages 上的 D1 投影（`GET /api/v1/package-additions`）。
     *
     * 与 [edgeSnapshot] 同一个类、同一个规矩：惰性构造、复用本仓储的 [client]，开关
     * [PACKAGE_ADDITIONS_SNAPSHOT_READ_ENABLED] 关着时一次请求都不发，[packageAdditionSnapshot]
     * 直接答 null，读这一路的行为与没有这段代码完全一致。
     */
    private val edgePackageAdditionSnapshot: PublicSnapshotAdapter<PackageAddition> by lazy {
        PublicSnapshotAdapter(
            client = client,
            baseUrl = COMMUNITY_SNAPSHOT_BASE_URL,
            route = "/api/v1/package-additions",
            enabled = { PACKAGE_ADDITIONS_SNAPSHOT_READ_ENABLED },
            readCache = { seg -> ScreenCache.get(snapshotCacheKeyForSegment(PACKAGE_ADDITIONS_SNAPSHOT_CACHE_KEY, seg)) },
            writeCache = { seg, rows -> ScreenCache.put(snapshotCacheKeyForSegment(PACKAGE_ADDITIONS_SNAPSHOT_CACHE_KEY, seg), rows) },
            decodePage = ::decodePackageAdditionSnapshotPage,
            combine = { older, newer -> mergeById(older, newer) { it.id.toString() } },
            token = { callerToken() },
            viewer = { viewerKey() },
        )
    }

    /**
     * 这个包在公开投影里的档案；null = 这一层没答上来（或者本来就没开、筛不出这个包），
     * 调用方接着问 `package_addition_get`。写后也优先读投影：`package_additions_visible`
     * 已把本机写入即时并集进来，不再用写窗口绕开它。
     *
     * 一次读整张表再在本机按 `pkg` 筛：边缘那条路由支持 `?package=`，但那样就得给每个包分一个
     * 落盘键（[ScreenCache] 没有淘汰），而这张表是几十行的量级。
     */
    suspend fun packageAdditionSnapshot(pkg: String, viewer: String = ""): PackageAddition? {
        if (!PACKAGE_ADDITIONS_SNAPSHOT_READ_ENABLED) return null
        if (pkg.isEmpty()) return null
        val rows = packageAdditionSnapshotRows(viewer) ?: return null
        return rows.firstOrNull { it.pkg == pkg }?.also {
            // 这条路一个请求都不发，残留的错误状态会把「查到了」判成「没查到」（见 [markAnswered]）。
            markAnswered()
        }
    }

    /** 投影整表读：本机那份（刚读过才直接用）→ CF 刷新 → 刷不到就退回本机那份。 */
    private suspend fun packageAdditionSnapshotRows(viewer: String = ""): List<PackageAddition>? {
        val override = viewer.ifBlank { null }
        if (snapshotReadIsFresh(packageAdditionSnapshotReadAt)) {
            edgePackageAdditionSnapshot.cached(viewerOverride = override)?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        edgePackageAdditionSnapshot.refresh(limit = SNAPSHOT_ROWS_PER_PAGE, viewerOverride = override)
            ?.takeIf { it.isNotEmpty() }
            ?.let { loaded ->
                packageAdditionSnapshotReadAt = currentTimeMillis()
                return loaded
            }
        return edgePackageAdditionSnapshot.cached(viewerOverride = override)?.takeIf { it.isNotEmpty() }
    }

    /**
     * 一行 `package_additions` 投影 → [PackageAddition]。
     *
     * 投影（`edge/src/snapshot-read.js` 的 `ROUTES.packageAdditions`）带的是
     * `id,pkg,name,removal,notes,author,author_id,applied,published,applied_at,published_at,agrees,
     * disagrees,created_at,updated_at`，与 `package_addition_get` 的行对齐；落不进模型的三格
     * **不编造**：
     *
     *  - `device`：投影**有意不收**（提交人手输的自由文本，可能带个人信息，见
     *    `edge/scripts/refresh-snapshots.mjs` 那段注释），这里留空串 —— 页面上那一格不显示机型。
     *  - `needed`：投影里没有门槛那一格，用 [PackageAddition.VOTES_NEEDED]（后端此刻就是 3）。
     *  - `mine`：投影里没有，也推不出来 —— 它答的是「这台手机投过哪一票」，只有后端按身份现算。
     *    这里留 `null`（= 「不知道」），按钮不点亮，而不是画成「投了反对」。
     *
     * `author_id` / `applied_at` / `published_at` / `updated_at` 模型里没有对位字段，丢掉。
     * 没有 id 的行既不能合并也不能投票，跳过；`items: []` 是合法的空页，返回空列表（区别于解析失败）。
     */
    private fun decodePackageAdditionSnapshotPage(text: String): List<PackageAddition>? = runCatching {
        val items = snapshotItems(text) ?: return@runCatching null
        val rows = items.mapNotNull { row ->
            val id = row.snapshotLong("id")
            if (id <= 0L) return@mapNotNull null
            val mineElement = row["mine"]
            PackageAddition(
                id = id,
                pkg = row.snapshotText("pkg"),
                name = row.snapshotText("name"),
                removal = row.snapshotText("removal"),
                notes = row.snapshotText("notes"),
                author = row.snapshotText("author"),
                device = "",
                agrees = row.snapshotInt("agrees"),
                disagrees = row.snapshotInt("disagrees"),
                applied = row.snapshotBool("applied"),
                published = row.snapshotBool("published"),
                needed = PackageAddition.VOTES_NEEDED,
                mine = (mineElement as? JsonPrimitive)?.booleanOrNull,
                mineKnown = mineElement != null,
            )
        }
        if (items.isEmpty()) emptyList() else rows.ifEmpty { null }
    }.getOrNull()

    // ---------------------------------------------------------------- public snapshot reads (plans)

    /**
     * 「我的方案」的公开快照快源：同一条 `GET /api/v1/plans`，只多带一个 `?owner=<十进制 id>`。
     *
     * 为什么**另起一个实例**而不是复用 [edgeSnapshot]：那个实例的 `Mutex` 是「同一个同时只允许一次
     * `refresh`」，而「我的」那一页会同时算方案数与「我的方案」；撞在一起的那一次直接答 null 并退回
     * Supabase —— 可这条路存在的唯一理由就是 Supabase 不通，撞一下等于没修。
     *
     * 落盘键也另立（[PLANS_BY_OWNER_SNAPSHOT_CACHE_KEY]）：那个键装的是整表投影（[plansFor] /
     * [plansAll] 用来筛「这台机器的方案」），这个键装的是按 owner 取回来的那几行，合成一个键会让
     * 两边互相截断。
     *
     * `combine` 是**整份替换**而不是 [mergeById]：这一趟读到的就是「这个人现在的方案」的全部行，
     * 合并会把已经删掉的那条永远留在盘上（[mergeById] 只按 id 覆盖，从不删行），删完再打开这一页
     * 又会看见它。
     */
    private val edgePlansByOwnerSnapshot: PublicSnapshotAdapter<CommunityPlan> by lazy {
        PublicSnapshotAdapter(
            client = client,
            baseUrl = COMMUNITY_SNAPSHOT_BASE_URL,
            route = "/api/v1/plans",
            enabled = { PLAN_SNAPSHOT_READ_ENABLED },
            readCache = { seg -> ScreenCache.get(snapshotCacheKeyForSegment(PLANS_BY_OWNER_SNAPSHOT_CACHE_KEY, seg)) },
            writeCache = { seg, plans -> ScreenCache.put(snapshotCacheKeyForSegment(PLANS_BY_OWNER_SNAPSHOT_CACHE_KEY, seg), plans) },
            decodePage = ::decodePlanSnapshotPage,
            combine = { _, newer -> newer },
            token = { callerToken() },
            viewer = { viewerKey() },
        )
    }

    /**
     * 「这台机器的方案」的公开快照快源：Cloudflare Pages 上的 D1 投影（`GET /api/v1/plans`）。
     *
     * 惰性构造、复用本仓储已有的 [client]。开关 [PLAN_SNAPSHOT_READ_ENABLED] 关着时一次请求都不发，
     * 读方案的行为与没有这段代码完全一致。
     */
    private val edgeSnapshot: PublicSnapshotAdapter<CommunityPlan> by lazy {
        PublicSnapshotAdapter(
            client = client,
            baseUrl = COMMUNITY_SNAPSHOT_BASE_URL,
            route = "/api/v1/plans",
            enabled = { PLAN_SNAPSHOT_READ_ENABLED },
            readCache = { seg -> ScreenCache.get(snapshotCacheKeyForSegment(PLAN_SNAPSHOT_CACHE_KEY, seg)) },
            writeCache = { seg, plans -> ScreenCache.put(snapshotCacheKeyForSegment(PLAN_SNAPSHOT_CACHE_KEY, seg), plans) },
            decodePage = ::decodePlanSnapshotPage,
            // 整表刷新是翻完所有页拿到的完整按服务端顺序排列的结果：整份替换，保留服务端排序。
            // 以前用 mergeById 把旧缓存排在前面、新行追加到尾巴，带 limit 的调用（plansAll /
            // plansForPackage）会把新方案截掉，看起来就是「刚上传的没同步」。
            combine = { _, newer -> newer },
            token = { callerToken() },
            viewer = { viewerKey() },
        )
    }

    /**
     * 「某台机型的方案」的公开快照快源：同一条 `GET /api/v1/plans`，多带
     * `brand` / `model` / `rom` / `romVersion` 四个过滤（`edge/src/snapshot-read.js` 的 `plans` 分支）。
     *
     * 为什么又另起一个实例（[edgeSnapshot] / [edgePlansByOwnerSnapshot] 之外）：三个用途各自的
     * `Mutex` 与落盘键。`plansForModel` 在「换机型范围」时会与「我的方案」同时算，撞在一起的那次
     * 直接答 null 并退回 Supabase —— 而这条路存在的理由正是 Supabase 不通。
     *
     * `combine` 是**整份替换**：这一趟读到的就是「这个范围现在的全部行」，与已有的整表缓存合并只会
     * 把别的机型的行带进来（[decodePlanSnapshotPage] 不带身份，看不出哪些是这次的）。落盘键见
     * [PLANS_FOR_MODEL_SNAPSHOT_CACHE_KEY]：绝不能写进整表那个键。
     */
    private val edgePlansForModelSnapshot: PublicSnapshotAdapter<CommunityPlan> by lazy {
        PublicSnapshotAdapter(
            client = client,
            baseUrl = COMMUNITY_SNAPSHOT_BASE_URL,
            route = "/api/v1/plans",
            enabled = { PLAN_SNAPSHOT_READ_ENABLED },
            readCache = { seg -> ScreenCache.get(snapshotCacheKeyForSegment(PLANS_FOR_MODEL_SNAPSHOT_CACHE_KEY, seg)) },
            writeCache = { seg, plans -> ScreenCache.put(snapshotCacheKeyForSegment(PLANS_FOR_MODEL_SNAPSHOT_CACHE_KEY, seg), plans) },
            decodePage = ::decodePlanSnapshotPage,
            combine = { _, newer -> newer },
            token = { callerToken() },
            viewer = { viewerKey() },
        )
    }

    private fun decodePlanSnapshotPage(text: String): List<CommunityPlan>? = runCatching {
        snapshotItems(text)?.map { row ->
            val id = row.snapshotLong("id")
            if (id <= 0L) throw IllegalArgumentException("invalid plan id")
            CommunityPlan(
                id = id,
                title = row.snapshotText("title"),
                note = row.snapshotText("note"),
                brand = row.snapshotText("brand"),
                model = row.snapshotText("model"),
                rom = row.snapshotText("rom"),
                romVersion = row.snapshotInt("rom_version"),
                romBuild = row.snapshotText("rom_build"),
                sdk = row.snapshotInt("sdk"),
                marketName = row.snapshotText("market_name"),
                packages = row["packages"]?.jsonArray?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
                owner = row.snapshotText("owner"),
                uploader = row.snapshotText("owner_name"),
                createdAt = row.snapshotText("created_at"),
                rebootedAt = row.snapshotText("rebooted_at"),
                votes = row.snapshotInt("votes"),
                comments = row.snapshotInt("comments"),
                isTest = row.snapshotBool("isTest"),
                myVote = row["my_vote"]?.let { (it as? JsonPrimitive)?.booleanOrNull },
            )
        }
    }.getOrNull()

    // ------------------------------------------------- public snapshot reads (airports / crowd)

    /**
     * 机场 / 众筹两份快照上一次**从 CF 真读到**的时间，0 = 这次运行还没读到过。
     *
     * 为什么不「有缓存就一直用」：这两片投影也是静态导入的，票数、认筹人数、新分享的条目都要等下一次
     * 导入才变；只要缓存命中有内容就返回，机场票数就会永远停在第一次读到的那份上。所以只有
     * [SNAPSHOT_CACHE_TTL_MS] 之内算「刚读过」，过了就重新刷一次（刷不到再用本机那份）。
     */
    private var airportSnapshotReadAt: Long = 0L

    private var crowdSnapshotReadAt: Long = 0L

    /** 机场域写成功后作废本机有效标记与落盘快照缓存，下一次读必须重新问 D1。 */
    private fun invalidateAirportSnapshot() {
        airportSnapshotReadAt = 0L
        invalidateSnapshotCache(AIRPORT_SNAPSHOT_CACHE_KEY)
    }

    /** 众筹域写成功后作废本机有效标记与落盘快照缓存，下一次读必须重新问 D1。 */
    private fun invalidateCrowdSnapshot() {
        crowdSnapshotReadAt = 0L
        invalidateSnapshotCache(CROWD_AIRPORT_SNAPSHOT_CACHE_KEY)
    }

    /**
     * 机场列表的公开快照快源：Pages 上的 D1 投影（`GET /api/v1/airport-entries`）。
     *
     * 与 [edgeSnapshot] 同一个类、同一个规矩：惰性构造、复用本仓储的 [client]，开关
     * [AIRPORT_SNAPSHOT_READ_ENABLED] 关着时一次请求都不发，[airports] 的行为与没有这段代码一致。
     *
     * 读到的行**覆盖不了**「我投过什么 / 我打了几星」这两格：投影里没有它们（这两格本来就只有后端
     * 按 token 现算得出来），所以走这条路时它们退回模型默认值，见 [decodeAirportSnapshotPage]。
     * 「这条有没有订阅」在投影里有一列（`hasSubscription`），别把它也算进退回默认值的那一类。
     */
    private val edgeAirportSnapshot: PublicSnapshotAdapter<CommunityAirport> by lazy {
        PublicSnapshotAdapter(
            client = client,
            baseUrl = COMMUNITY_SNAPSHOT_BASE_URL,
            route = "/api/v1/airport-entries",
            enabled = { AIRPORT_SNAPSHOT_READ_ENABLED },
            // 带身份读：边缘会按 token 把每条机场的 `mine`（认同 / 不认同 / 没投过）补回来，
            // 这样换设备、清缓存之后打开机场页也能看到自己点过/赞过哪些机场。
            token = { callerToken() },
            viewer = { rememberedViewerKey() },
            readCache = { seg -> ScreenCache.get(snapshotCacheKeyForSegment(AIRPORT_SNAPSHOT_CACHE_KEY, seg)) },
            writeCache = { seg, rows -> ScreenCache.put(snapshotCacheKeyForSegment(AIRPORT_SNAPSHOT_CACHE_KEY, seg), rows) },
            decodePage = ::decodeAirportSnapshotPage,
            combine = { older, newer -> mergeById(older, newer) { it.id.toString() } },
        )
    }

    /** 众筹机场的公开快照快源（`GET /api/v1/crowd-airports`）；规矩与 [edgeAirportSnapshot] 一致。 */
    private val edgeCrowdAirportSnapshot: PublicSnapshotAdapter<CrowdAirport> by lazy {
        PublicSnapshotAdapter(
            client = client,
            baseUrl = COMMUNITY_SNAPSHOT_BASE_URL,
            route = "/api/v1/crowd-airports",
            enabled = { CROWD_AIRPORT_SNAPSHOT_READ_ENABLED },
            readCache = { _ -> ScreenCache.get(CROWD_AIRPORT_SNAPSHOT_CACHE_KEY) },
            writeCache = { _, rows -> ScreenCache.put(CROWD_AIRPORT_SNAPSHOT_CACHE_KEY, rows) },
            decodePage = ::decodeCrowdAirportSnapshotPage,
            combine = { older, newer -> mergeById(older, newer) { it.id.toString() } },
        )
    }

    /**
     * 一行 `airport-entries` 投影 → [CommunityAirport]。
     *
     * 只读投影里真有的那几列（`id,name,url,summary,kind,author,author_id,created_at,approved,
     * has_subscription,agrees,disagrees,stars,rating_count,detail`）；投影里没有 `mine` / `my_stars`，
     * 这两格留模型默认值，**不编造**。
     *
     * `has_subscription` 在线上是 `btrim(airport_entries.subscribe_url) <> ''`，投影把它存成 0/1、
     * 回包成布尔 `hasSubscription`（与 `approved` 同一套），所以详情页的「获取订阅」在快照路径
     * 上也拿得到结论。链接本身仍然只在 [airportSubscription] 那边、要投过票或打过分才给。
     *
     * `id` 在投影里是 JSON 字符串，[snapshotLong] 两种形状都吃得下。
     */
    private fun decodeAirportSnapshotPage(text: String): List<CommunityAirport>? = runCatching {
        snapshotItems(text)?.map { row ->
            val id = row.snapshotLong("id")
            if (id <= 0L) throw IllegalArgumentException("invalid airport id")
            CommunityAirport(
                id = id,
                name = row.snapshotText("name"),
                // 与 [parseAirport] 同一把尺子：认不出的 kind 按机场画。
                kind = row.snapshotText("kind").ifBlank { "airport" },
                url = row.snapshotText("url"),
                summary = row.snapshotText("summary"),
                author = row.snapshotText("author"),
                authorId = row.snapshotText("author_id"),
                createdAt = row.snapshotText("created_at"),
                agrees = row.snapshotInt("agrees"),
                disagrees = row.snapshotInt("disagrees"),
                mine = row["mine"]?.jsonPrimitive?.booleanOrNull,
                stars = row.snapshotDouble("stars").toFloat(),
                ratingCount = row.snapshotInt("rating_count"),
                approved = row.snapshotBool("approved"),
                hasSubscription = row.snapshotBool("hasSubscription"),
                detail = decodeAirportDetailSnapshot(row["detail"]),
            )
        }
    }.getOrNull()

    /** 投影里那一格 `detail` 已经是解析好的对象；缺格、是 null 就是空详情（卡片照样画得出来）。 */
    private fun decodeAirportDetailSnapshot(element: kotlinx.serialization.json.JsonElement?): AirportDetail {
        val o = element as? JsonObject ?: return AirportDetail()
        return AirportDetail(
            price = o.snapshotText("price"),
            traffic = o.snapshotText("traffic"),
            speed = o.snapshotText("speed"),
            devices = o.snapshotText("devices"),
            protocols = o.snapshotText("protocols"),
            note = o.snapshotText("note"),
        )
    }

    /**
     * 一行 `crowd-airports` 投影 → [CrowdAirport]。
     *
     * 投影里有的列都能落进模型（`total_price`→[CrowdAirport.groupTotal]、`group_id`→
     * [CrowdAirport.groupId]）；没有的是 `pledged` / `mine` 两格「这个身份认过没有」，与机场那边
     * `mine` 同理，留模型默认值（`false`，界面上就是「还没认过」）——快照路收回来的那两格由
     * [overlayMyCrowdVotes] 用本机记录补。`updated_at` 在模型里没有对位，丢掉。
     */
    private fun decodeCrowdAirportSnapshotPage(text: String): List<CrowdAirport>? = runCatching {
        snapshotItems(text)?.map { row ->
            val id = row.snapshotLong("id")
            if (id <= 0L) throw IllegalArgumentException("invalid crowd airport id")
            CrowdAirport(
                id = id,
                name = row.snapshotText("name"),
                url = row.snapshotText("url"),
                share = row.snapshotText("share"),
                summary = row.snapshotText("summary"),
                author = row.snapshotText("author"),
                authorId = row.snapshotText("author_id"),
                createdAt = row.snapshotText("created_at"),
                // 缺 `target` 时用模型默认值（10 人成团），不写成 0——0 在界面上会读成「人数够了」。
                target = row.optionalSnapshotLong("target")?.toInt() ?: 10,
                joined = row.snapshotInt("joined"),
                status = row.snapshotText("status").ifBlank { "open" },
                period = row.snapshotText("period"),
                groupTotal = row.optionalSnapshotDouble("total_price"),
                details = row.snapshotText("details"),
                groupId = row.optionalSnapshotLong("group_id"),
            )
        }
    }.getOrNull()

    // --------------------------------------- 把「我自己投过什么」叠到匿名投影上（本机记录）

    /*
     * 下面三个函数只做一件事：把 [MySnapshotVotes] 里**这台设备**记过的那几笔贴到快照的每一行上。
     *
     * 三条规矩，三条都不能破：
     *
     *  1. **只覆盖有记录的那一格**。没记录 = 「不知道」，保留投影原样（机场 / 推荐是 `null`，众筹
     *     是 `false`），所以界面显示的是「还没投」，不是「投了反对」——后者只有真的投过反对、
     *     而且那一票当场写成功时才会出现。
     *  2. **没有身份就整份返回**（`viewer` 空）：没有「我」，叠什么都只是猜；那时沿用投影原样。
     *  3. **不动票数与星的平均值**。本机记忆只回答「我这一票是什么」，票数、评分仍是服务端算的，
     *     一个数字都不在这里改。
     */

    /**
     * 机场那两格（[CommunityAirport.mine] / [CommunityAirport.myStars]）。
     *
     * 这两格决定投票按钮亮哪一边、订阅卡算不算「参与过」（[CommunityAirport.unlocked]）。
     * 本机记录只在服务端真值缺位时才有内容，所以顺序是「记录优先于投影」——投影这一路本来就没有，
     * 唯一的例外是离线那份盘上快照：它可能是上一次 `airport_entries` 的答案，带着真值，这时记录
     * 与真值一致（同一台设备、同一个人投的），谁在前都一样。
     */
    private fun overlayMyAirportVotes(
        viewer: String,
        rows: List<CommunityAirport>,
    ): List<CommunityAirport> {
        if (viewer.isBlank() || rows.isEmpty()) return rows
        return rows.map { row ->
            val mine = MySnapshotVotes.airportMine(viewer, row.id)
            val stars = MySnapshotVotes.airportMyStars(viewer, row.id)
            when {
                mine == null && stars <= 0 -> row
                else -> row.copy(
                    mine = mine ?: row.mine,
                    myStars = if (stars > 0) stars else row.myStars,
                )
            }
        }
    }

    /**
     * 众筹那两格（[CrowdAirport.pledged] / [CrowdAirport.mine]）。
     *
     * `mine` 那一格管的是「还给不给认筹按钮」（[CrowdAirport.joinable] = 还开着、没凑够、
     * **也不是我发起的**），所以「我发起的」这一笔在快照路径上必须有，否则点下去必然被后端拒。
     */
    private fun overlayMyCrowdVotes(
        viewer: String,
        rows: List<CrowdAirport>,
    ): List<CrowdAirport> {
        if (viewer.isBlank() || rows.isEmpty()) return rows
        return rows.map { row ->
            val pledged = MySnapshotVotes.crowdPledged(viewer, row.id) == true
            val created = MySnapshotVotes.crowdMine(viewer, row.id) == true
            if (!pledged && !created) row else row.copy(
                pledged = row.pledged || pledged,
                mine = row.mine || created,
            )
        }
    }

    /**
     * 推荐条目那一格（[SuggestedApp.mine]）。
     *
     * 页面靠它把「认同 / 不认同」点亮，红点里「与我有关」（[SuggestedApp.concernsMe]）也要看它；
     * 本机没记录的行仍然是 `null`，于是不亮、也不算「关我事」——与自己无关的条目上了榜本来就不该
     * 亮红点。
     */
    private fun overlayMyRecommendVotes(
        viewer: String,
        rows: List<SuggestedApp>,
    ): List<SuggestedApp> {
        if (viewer.isBlank() || rows.isEmpty()) return rows
        return rows.map { row ->
            // 边缘带 token 认出了查看者、明确给出了 mine（包括明确的 null = 没投）就以服务端为准；
            // 只有旧边缘 / 公开快照缺这一格时才退回本机记忆，保持老回到路的叠加行为。
            if (row.mineKnown) return@map row
            val mine = MySnapshotVotes.recommendMine(viewer, row.id) ?: return@map row
            if (row.mine == mine) row else row.copy(mine = mine)
        }
    }

    private val commentEdgeRead: CommentEdgeRead by lazy {
        CommentEdgeRead(client, COMMENT_EDGE_BASE_URL)
    }

    /**
     * 写路径的 Cloudflare 备胎（见 [EdgeWrite] / [EDGE_WRITE_ENABLED]）。
     *
     * 凡是「先试边缘、失败原样退回 Supabase」的调用点都走它：身份、评论、方案 / 包 / 级别 / 推荐的
     * 投票、机场与众筹七条写、账号资料（改名 / 登录 / 封禁查询）。`lazy` 是为了让不开边缘的那些
     * 页面（快照、列表）一行都不碰它。
     */
    private val edgeWrite: EdgeWrite by lazy {
        EdgeWrite(client, EDGE_API_BASE_URL)
    }

    /**
     * The thread of one plan, newest first.
     *
     * A backend that predates the shared comment table only knows `plan_comments_for`: falling back
     * to it keeps an older deployment readable instead of showing an empty thread.
     */
    suspend fun comments(planId: Long, viewer: String = ""): List<PlanComment> =
        commentsFor(COMMENT_KIND_PLAN, planId.toString(), viewer)

    /** The thread of one app's page, newest first. [viewer] is whose hearts are marked. */
    suspend fun appComments(packageName: String, viewer: String = ""): List<PlanComment> =
        commentsFor(COMMENT_KIND_APP, packageName, viewer)

    /** One app-comment read with a result flag independent of other parallel repository calls. */
    internal suspend fun appCommentsResult(packageName: String, viewer: String = ""): CommentReadResult =
        commentsForResult(COMMENT_KIND_APP, packageName, viewer, fastFallback = true)

    /**
     * 应用评论总数（收藏更新检测用）：读不到返回 null，空线程才是 0。
     *
     * 自己按「边缘 → comments_for（带 viewer）→ comments_for（不带 viewer）」读，返回 null 就
     * 判失败；**不**在调用结束后去看共享的 `lastError`（那一次读里可能已经跑过好几趟 RPC，
     * 别的并发调用也会改写它，读到的未必属于这一趟）。
     */
    suspend fun appCommentCount(
        packageName: String,
        viewer: String = "",
        /** 收藏更新检查要绕过 CommentEdgeRead 的进程缓存，避免只看第一次打开详情的旧评论数。 */
        fresh: Boolean = false,
    ): Int? {
        if (packageName.isBlank()) return null
        if (COMMENT_EDGE_READ_ENABLED) {
            val proof = callerToken()
            commentEdgeRead.comments(
                kind = COMMENT_KIND_APP,
                target = packageName,
                limit = COMMENT_EDGE_READ_LIMIT,
                viewer = viewer,
                token = proof,
                fresh = fresh,
            )?.let { edge ->
                markAnswered()
                return edge.size
            }
        }
        val body = buildJsonObject {
            put("p_kind", COMMENT_KIND_APP)
            put("p_target", packageName)
            put("p_voter", viewer)
        }.toString()
        rpc("comments_for", body)?.let { text -> return parseComments(text).size }
        if (viewer.isNotEmpty()) {
            val plain = buildJsonObject {
                put("p_kind", COMMENT_KIND_APP)
                put("p_target", packageName)
            }.toString()
            rpc("comments_for", plain)?.let { text -> return parseComments(text).size }
        }
        return null
    }

    /**
     * 任意 kind 的评论线程（`kind` / `target` 在后端都是自由文本）。
     *
     * 加一种页面不必动库：推荐页的条目就是 `recommend` + 项目地址。机场那条不走这里——它另有
     * [airportComments]，先试专用函数、再退回通用那条。
     */
    suspend fun commentsOf(kind: String, target: String, viewer: String = ""): List<PlanComment> =
        commentsFor(kind, target, viewer)

    private suspend fun commentsFor(kind: String, target: String, viewer: String = ""): List<PlanComment> =
        commentsForResult(kind, target, viewer).comments

    private suspend fun commentsForResult(
        kind: String,
        target: String,
        viewer: String = "",
        fastFallback: Boolean = false,
    ): CommentReadResult {
        if (target.isEmpty()) return CommentReadResult(emptyList(), answered = true)
        // 评论**读**的可选快源：Cloudflare 边缘（见 [CommentEdgeRead]）。默认关闭——
        // [COMMENT_EDGE_READ_ENABLED] 为 false 时这一支一行都不执行，下面 Supabase 的那条路
        // （含两段回退、legacy `plan_comments_for`、[parseComments]）原样跑。
        //
        // 只有「开关开 + 边缘给的是一份完整列表」才用它。null（503 not_ready / 400 / 超时 /
        // 网络错 / 只有半页）一律继续往下走：把「没拿到」当成「没有评论」会让人以为线程被清空了。
        if (COMMENT_EDGE_READ_ENABLED) {
            // 请求头 token 让边缘按当前身份算 liked；viewer 进内存缓存键，避免把一个人的
            // 点赞状态复用给另一个人（见 [CommentEdgeRead.comments]）。
            val proof = callerToken()
            commentEdgeRead.comments(kind, target, COMMENT_EDGE_READ_LIMIT, viewer = viewer, token = proof)?.let { edge ->
                // 缓存命中也要清掉页面上次留下的 Supabase 402 状态：网络成功路径调用 markAnswered，
                // 但 CommentEdgeRead 自己的内存缓存会直接返回，不会发请求也不会触发别的状态更新。
                // 统一在仓储出口标记本次评论读取成功，调用方才能接受这份有效列表。
                markAnswered()
                // 列表页/详情页的 ScreenCache 在首帧就会先读到磁盘；把这个刚成功取到的源列表
                // 也持久化，下一次启动即使断网，也有最近一次看到的评论，不需要重新问 Supabase。
                //
                // 键按查看者隔离（匿名单独一格）：`liked` / 作者态是按身份算的，只按 kind + target
                // 落盘会让换号后的首帧画出上一个人的红心。带着 token 却不知道 viewer 时不落盘。
                //
                // **空列表不落盘，并把旧的那份丢掉**：一次空的 200 可能只是「这一屏确实还没有评论」，
                // 也可能是恰好撞上中间状态；存下来之后冷启动首帧就会先画这份空，看起来就是
                // 「评论没了」而且重进也不恢复。真空的代价只是下次再问一次。
                commentDiskCacheKeyFor(kind, target, viewer, proof)?.let { cacheKey ->
                    if (edge.isEmpty()) {
                        ScreenCache.remove(cacheKey)
                    } else {
                        ScreenCache.put(cacheKey, edge)
                    }
                }
                // 边缘带回了 replies 与 liked（liked 按请求头 token 认出的当前查看者算）；
                // 仍然没有作者身份号（authorId 保持空白，不在读口暴露）。
                return CommentReadResult(edge, answered = true)
            }
        }
        suspend fun readRpc(body: String): Call =
            if (fastFallback) {
                rpcShortCall("comments_for", body, timeoutMs = 4_000L)
            } else {
                backendCallWithRetry("comments_for", body).also(::recordCall)
            }

        fun Call.isMissingFunction(): Boolean =
            this is Call.Refused && (reason.contains("PGRST202") || reason.contains("Could not find the function"))

        val body = buildJsonObject {
            put("p_kind", kind)
            put("p_target", target)
            put("p_voter", viewer)
        }.toString()
        val first = readRpc(body)
        if (first is Call.Ok) return CommentReadResult(parseComments(first.text), answered = true)
        // A backend older than the hearts reads `comments_for` with two arguments only. Retry only
        // when this call itself proved the function signature was missing.
        if (viewer.isNotEmpty() && (!fastFallback || first.isMissingFunction())) {
            val plain = buildJsonObject {
                put("p_kind", kind)
                put("p_target", target)
            }.toString()
            val second = readRpc(plain)
            if (second is Call.Ok) return CommentReadResult(parseComments(second.text), answered = true)
        }
        if (kind != COMMENT_KIND_PLAN) return CommentReadResult(emptyList(), answered = false)
        val planId = target.toLongOrNull() ?: return CommentReadResult(emptyList(), answered = false)
        val legacy = rpc("plan_comments_for", buildJsonObject { put("p_id", planId) }.toString())
            ?: return CommentReadResult(emptyList(), answered = false)
        return CommentReadResult(parseComments(legacy), answered = true)
    }

    private fun parseComments(text: String): List<PlanComment> = runCatching {
        json.parseToJsonElement(text).jsonArray.map { element ->
            val o = element.jsonObject
            PlanComment(
                author = o["author"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                body = o["body"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                createdAt = o["created_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
                replyTo = o["parent_id"]?.jsonPrimitive?.longOrNull ?: 0L,
                // Absent on a backend older than the thread table: an empty id simply matches
                // nobody, which is the right answer when the server does not say who wrote it.
                authorId = o["author_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                replies = o["replies"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                // Absent on a backend older than the hearts: no hearts is the right answer there.
                likes = o["likes"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                liked = o["liked"]?.jsonPrimitive?.booleanOrNull == true,
                deviceModel = o["device_model"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                systemName = o["system_name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                // 后端比客户端旧的部署没有这一列：null = 没有这一格，行照常画。
                authorRemoved = o["author_removed"]?.jsonPrimitive?.booleanOrNull,
                // 评分 / 点踩 / 等级同样按"有就读、没有就是 0"读：这三列后端还没上（见 [PlanComment]
                // 上的 TODO），缺列时界面整块不画，接口一落地就自动生效。
                rating = (o["rating"]?.jsonPrimitive?.longOrNull ?: 0L).toInt().coerceIn(0, 5),
                dislikes = o["dislikes"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                disliked = o["disliked"]?.jsonPrimitive?.booleanOrNull == true,
                level = o["level"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                reportId = o["reportId"]?.jsonPrimitive?.longOrNull ?: 0L,
                reportStatus = o["reportStatus"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                reportAgree = o["reportAgree"]?.jsonPrimitive?.intOrNull ?: 0,
                reportDisagree = o["reportDisagree"]?.jsonPrimitive?.intOrNull ?: 0,
            )
        }
    }.getOrElse { emptyList() }

    /**
     * Posts one comment, or one answer to [replyTo], and answers its id — null when the backend did
     * not take it.
     *
     * [author] is the name the page shows next to the avatar; [authorId] is the identity number
     * behind it, which is what keeps the comment deleteable after the user renames themselves.
     */
    suspend fun comment(
        kind: String,
        target: String,
        body: String,
        author: String,
        authorId: String = "",
        replyTo: Long = 0L,
        deviceModel: String = "",
        systemName: String = "",
        /** Who wrote the comment being answered; only the old, flat backend needs the name. */
        replyToName: String = "",
    ): Long? {
        if (target.isEmpty() || body.isBlank()) return null
        val proof = callerToken()
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `comment_add` 现在整体 402，写不进去。
        // 参数名就用客户端本来在发的 `p_*`，后端一份不用改；`p_author` / `p_author_id` 不发——
        // 边缘按请求头里的 token 认作者，自报的名字它不看。返回的是**裸数字 id**，与 `comment_add`
        // 一样，所以 `longOrNull` 两边通用。拿不到（超时 / 4xx / 5xx / 解析不动）就往下面那条走。
        if (EDGE_WRITE_ENABLED) {
            val edgePayload = buildJsonObject {
                put("p_kind", kind)
                put("p_target", target)
                put("p_body", body)
                put("p_model", deviceModel)
                put("p_system", systemName)
                if (replyTo > 0L) put("p_parent", replyTo)
            }.toString()
            val added = edgeWrite.postJson("/api/v1/comments", edgePayload, proof)
                ?.let { text -> runCatching { json.parseToJsonElement(text).jsonPrimitive.longOrNull }.getOrNull() }
            if (added != null && added > 0L) {
                dropSnapshotCaches()
                // 刚写进去的这一行必须让下面那次「重新读」看得见：不清就是读回旧列表，
                // 自己发的评论不出现（见 [CommentEdgeRead.invalidate]）。
                commentEdgeRead.invalidate(kind, target)
                return added
            }
        }
        val payload = buildJsonObject {
            put("p_kind", kind)
            put("p_target", target)
            put("p_body", body)
            put("p_author", author)
            put("p_author_id", authorId)
            put("p_model", deviceModel)
            put("p_system", systemName)
            if (replyTo > 0L) put("p_parent", replyTo)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        rpc("comment_add", payload)?.let { text ->
            val id = runCatching { json.parseToJsonElement(text).jsonPrimitive.longOrNull }.getOrNull()
            // 评论数进了快照，写完要让它旧掉。
            if (id != null) {
                dropSnapshotCaches()
                commentEdgeRead.invalidate(kind, target)
            }
            return id
        }
        // 走到这里说明这次被拒了。后端的两种新拒绝是英文原文（限速、原样重复），
        // 直接显示会让人以为坏了；在这里换成人话，页面读 lastError 的那个位置不用改。
        lastError = when {
            lastError.orEmpty().contains("comment limit") ->
                "评价发得太快：一小时最多 10 条，歇一会儿再来"
            lastError.orEmpty().contains("duplicate comment") ->
                "这句话已经在这个页面发过了，换一句再发"
            else -> lastError
        }
        // A deployment that predates the thread table has no `comment_add`, but it still has the
        // old plan writer. Posting there keeps the thread readable instead of showing "发送失败" on
        // a comment the old page would have taken; a reply carries its "回复 @name" in the text,
        // because the old table has no parent column to put it in.
        if (kind == COMMENT_KIND_PLAN && functionMissing) {
            val planId = target.toLongOrNull() ?: return null
            val text = if (replyTo > 0L && replyToName.isNotEmpty()) "回复 @$replyToName：$body" else body
            val legacyBody = buildJsonObject {
                put("p_id", planId)
                put("p_body", text)
                put("p_author", author)
            }.toString()
            val added = rpc("plan_comment", legacyBody)
                ?.let { text -> runCatching { json.parseToJsonElement(text).jsonPrimitive.longOrNull }.getOrNull() }
            if (added != null) dropSnapshotCaches()
            return added
        }
        return null
    }

    /** A comment on plan [planId]. */
    suspend fun commentOnPlan(
        planId: Long,
        body: String,
        author: String,
        authorId: String = "",
        replyTo: Long = 0L,
        deviceModel: String = "",
        systemName: String = "",
        replyToName: String = "",
    ): Long? = comment(
        kind = COMMENT_KIND_PLAN,
        target = planId.toString(),
        body = body,
        author = author,
        authorId = authorId,
        replyTo = replyTo,
        deviceModel = deviceModel,
        systemName = systemName,
        replyToName = replyToName,
    )

    /** A comment on the page of [pkg]. */
    suspend fun commentOnApp(
        pkg: String,
        body: String,
        author: String,
        authorId: String = "",
        replyTo: Long = 0L,
        deviceModel: String = "",
        systemName: String = "",
        replyToName: String = "",
    ): Long? = comment(
        kind = COMMENT_KIND_APP,
        target = pkg,
        body = body,
        author = author,
        authorId = authorId,
        replyTo = replyTo,
        deviceModel = deviceModel,
        systemName = systemName,
        replyToName = replyToName,
    )

    /**
     * Deletes one comment this install wrote. [owner] is the identity number and [token] the
     * secret that proves it, exactly like [delete]: somebody else's comment — or a guessed number —
     * deletes nothing.
     */
    suspend fun deleteComment(id: Long, owner: String, token: String): Boolean {
        // The token is the proof; the number only narrows the match. A comment written before the
        // number arrived is signed with the token, and must still be deletable.
        if (id <= 0L || token.isEmpty()) return false
        // 先试边缘（`DELETE /api/v1/comments`，id 放正文里的 `p_id`）。它认的是请求头里的 token，
        // 所以 `p_owner` 不用发。返回 `true` 才算删掉；`false` / 拿不到都继续走 Supabase 那条，
        // 于是「这次删不动」的语义与以前一模一样（调用方只看这个 Boolean）。
        if (EDGE_WRITE_ENABLED) {
            val edgePayload = buildJsonObject { put("p_id", id.toString()) }.toString()
            val removed = edgeWrite.deleteJson("/api/v1/comments", edgePayload, token)
                ?.let { runCatching { json.parseToJsonElement(it).jsonPrimitive.booleanOrNull }.getOrNull() }
            if (removed == true) {
                // 删完同样要让下一次读拿到新的：那条路只有 id，所以整份丢。
                commentEdgeRead.invalidateAll()
                dropSnapshotCaches()
                return true
            }
        }
        val body = buildJsonObject {
            put("p_id", id)
            put("p_owner", owner)
            put("p_token", token)
        }.toString()
        val removed = rpc("comment_delete", body)
            ?.let { runCatching { json.parseToJsonElement(it).jsonPrimitive.booleanOrNull }.getOrNull() } == true
        if (removed) {
            commentEdgeRead.invalidateAll()
            dropSnapshotCaches()
        }
        return removed
    }

    /**
     * Taps the heart on comment [id]: [liked] true adds it, false takes it back.
     *
     * Answers the count and the state the server now holds — the page shows that rather than the
     * number it guessed, so two devices watching the same comment cannot drift apart. Null when the
     * heart did not reach the backend, in which case the page keeps what it already showed.
     *
     * [voter] is the identity number, the same one the comment was written under.
     */
    suspend fun likeComment(id: Long, voter: String, liked: Boolean): CommentLikes? {
        if (id <= 0L || voter.isEmpty()) return null
        val proof = callerToken()
        if (proof.isEmpty()) return null
        val edgePayload = buildJsonObject {
            put("p_id", id.toString())
            put("p_liked", liked)
        }.toString()
        val result = edgeWrite.postJson("/api/v1/comments/like", edgePayload, proof)
            ?.let(::parseCommentLikes)
            ?: return null
        commentEdgeRead.invalidateAll()
        servedSinceCount = emptyMap()
        return result
    }

    /**
     * 举报一条评论：后端按 [commentId] 找评论并快照内容，举报人算第一张赞成票。
     * 返回 null 时看 [lastError]；网络或参数问题不伪装成成功。
     */
    suspend fun reportComment(kind: String, target: String, commentId: Long): CommentReportSubmit? {
        if (commentId <= 0L || kind.isBlank() || target.isBlank()) return null
        val proof = callerToken()
        if (proof.isEmpty()) {
            lastError = "身份未识别，请重启应用后再试"
            return null
        }
        val payload = buildJsonObject {
            put("comment_id", commentId)
            put("kind", kind)
            put("target", target)
        }.toString()
        val response = edgeWrite.postJsonResponse("/api/v1/comment-reports", payload, proof)
            ?: run {
                lastError = "网络未连接，请稍后再试"
                return null
            }
        if (response.statusCode !in 200..299) {
            lastError = commentReportError(response.body)
            return null
        }
        val root = runCatching { json.parseToJsonElement(response.body).jsonObject }.getOrNull() ?: return null
        return CommentReportSubmit(
            id = root["id"]?.jsonPrimitive?.longOrNull ?: 0L,
            status = root["status"]?.jsonPrimitive?.contentOrNull.orEmpty().ifEmpty { "pending" },
            agree = root["agree"]?.jsonPrimitive?.intOrNull ?: 0,
            disagree = root["disagree"]?.jsonPrimitive?.intOrNull ?: 0,
            duplicate = root["duplicate"]?.jsonPrimitive?.booleanOrNull == true,
        )
    }

    /** 判官队列：pending = 待评审（按举报时间），processed = 已处理（含封禁结果）。 */
    suspend fun commentReports(status: String = "pending"): List<CommentReportCase>? {
        val proof = callerToken()
        if (proof.isEmpty()) return null
        val text = edgeGet(
            path = "/api/v1/comment-reports",
            query = listOf("status" to status),
            token = proof,
        ) ?: return null
        return parseCommentReportList(text)
    }

    /** 对一条被举报评论投赞成 / 不赞成；后端满 10 张赞成票时自动封禁作者。 */
    suspend fun voteCommentReport(reportId: Long, agree: Boolean): CommentReportVoteResult? {
        if (reportId <= 0L) return null
        val proof = callerToken()
        if (proof.isEmpty()) {
            lastError = "身份未识别，请重启应用后再试"
            return null
        }
        val payload = buildJsonObject {
            put("report_id", reportId)
            put("vote", if (agree) "agree" else "disagree")
        }.toString()
        val response = edgeWrite.postJsonResponse("/api/v1/comment-reports/vote", payload, proof)
            ?: run {
                lastError = "网络未连接，请稍后再试"
                return null
            }
        if (response.statusCode !in 200..299) {
            lastError = commentReportError(response.body)
            return null
        }
        val root = runCatching { json.parseToJsonElement(response.body).jsonObject }.getOrNull() ?: return null
        return CommentReportVoteResult(
            id = root["id"]?.jsonPrimitive?.longOrNull ?: reportId,
            status = root["status"]?.jsonPrimitive?.contentOrNull.orEmpty().ifEmpty { "pending" },
            agree = root["agree"]?.jsonPrimitive?.intOrNull ?: 0,
            disagree = root["disagree"]?.jsonPrimitive?.intOrNull ?: 0,
            myVote = root["myVote"]?.jsonPrimitive?.intOrNull ?: 0,
            resolvedAt = root["resolvedAt"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            resolvedUserId = root["resolvedUserId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }

    private fun commentReportError(text: String): String {
        val code = runCatching {
            json.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.contentOrNull
        }.getOrNull().orEmpty()
        return when (code) {
            "comment_not_found" -> "评论不存在或已删除"
            "cannot_report_own" -> "不能举报自己的评论"
            "author_unavailable" -> "这条评论的作者无法确认，暂时不能举报"
            "author_already_banned" -> "该用户已经被封禁"
            "already_resolved" -> "这条举报已经处理完了"
            "author_cannot_vote" -> "不能给自己的评论投票"
            "rate_limited" -> "操作太频繁，稍后再试"
            "identity_required" -> "身份未识别，请重启应用后再试"
            "not_found" -> "举报单不存在"
            "banned" -> "账号已被封禁"
            else -> "操作失败，请稍后再试"
        }
    }

    /**
     * 评论配图上传：把已经压好的图片传到图床，返回直链；失败返回 null。
     * 图片地址随后以 markdown 图片语法拼进评论正文，这样边缘 / Supabase 两条读写路径都无需改表。
     */
    suspend fun uploadCommentImage(bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        val extension = when (ImageBed.contentTypeOf(bytes)) {
            "image/png" -> "png"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val id = "${ImageBed.COMMENT_FOLDER}/${currentTimeMillis()}-${Random.nextInt(1, Int.MAX_VALUE)}.$extension"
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
        return withTimeoutOrNull(120_000L) {
            runCatching {
                val response = client.post(ImageBed.UPLOAD_URL) {
                    header(HttpHeaders.ContentType, "multipart/form-data; boundary=$boundary")
                    setBody(body)
                }
                val text = response.bodyAsText()
                val root = json.parseToJsonElement(text).jsonObject
                val code = root["code"]?.jsonPrimitive?.intOrNull
                if (response.status.isSuccess() && (code == null || code == 0)) {
                    root["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("http") }
                        ?: ImageBed.fileUrl(id)
                } else {
                    null
                }
            }.getOrNull()
        }
    }

    private fun parseCommentLikes(text: String): CommentLikes? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        CommentLikes(
            likes = o["likes"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            liked = o["liked"]?.jsonPrimitive?.booleanOrNull == true,
        )
    }.getOrNull()

    /**
     * What this install said about [pkg]: can remove, cannot remove, unknown, or null when it never
     * voted / the call did not get through.
     *
     * Asked of the backend rather than remembered locally, so the page agrees with the count after a
     * reinstall or a second device. Null also comes back when the call fails; the page keeps its
     * local memory in that case instead of clearing a vote it knows about.
     *
     * **先读边缘，再回 RPC**（[PACKAGE_VOTES_SNAPSHOT_READ_ENABLED]）：`package_my_vote_choice` 也
     * 在 Supabase，402 之后这一格永远拿不到 —— 应用详情页那个投票按钮于是永远不点亮。边缘那条路
     * （`GET /api/v1/package-votes?package=…`）带 token 时每行多一个 `my_choice`
     * （`yes` / `no` / `unknown` / `null`），正是这一格要的答案。
     *
     * 三条边界：
     *  * **只认请求头 token**：没有凭据（或边缘认不出这个 token）时那一格**缺席**，这里照旧问 RPC，
     *    而不是把「没问到」读成「你还没投」；
     *  * `my_choice = null` 是**真答案**（这个身份在本机票表里没有这一票），不再回 RPC ——
     *    那边只会再慢一趟问出同一个「没投过」；
     *  * 边缘票表只装边缘收下的票：Supabase 时代投的那一票没有逐人记录（投影里连 voter 都没有），
     *    所以它在边缘也是 `null`。那正是「重装/换设备后要点一次」的那一类，界面上的待办一样。
     */
    suspend fun myPackageVote(pkg: String, voter: String): PackageVerdict? {
        if (pkg.isEmpty()) return null
        if (PACKAGE_VOTES_SNAPSHOT_READ_ENABLED) {
            myPackageVoteFromEdge(pkg)?.let { return it.verdict }
        }
        if (voter.isEmpty()) return null
        val body = buildJsonObject {
            put("p_pkg", pkg)
            put("p_voter", voter)
        }.toString()
        val text = rpc("package_my_vote_choice", body) ?: return null
        return PackageVerdict.ofWire(runCatching {
            json.parseToJsonElement(text).jsonPrimitive.contentOrNull
        }.getOrNull())
    }

    /**
     * 边缘带 token 的那条读 → 「我投过哪一档」。
     *
     * 返回值有两层含义，别混：`null` = 这一趟没答上来（没凭据 / 开关关着 / 超时 / 那一格缺席），
     * 调用方该回落 RPC；而「答上来了、就是没投过」是 [MyVoteAnswer.verdict] 的 `null` ——
     * 用那个包装把「没答上来」与「答上来了但没投」分开，否则两种都会变成界面上同一个「没投过」。
     */
    private suspend fun myPackageVoteFromEdge(pkg: String): MyVoteAnswer? {
        val proof = callerToken()
        if (proof.isEmpty()) return null
        val text = edgeGet(
            path = "/api/v1/package-votes",
            query = listOf("package" to pkg),
            token = proof,
        ) ?: return null
        val items = snapshotItems(text) ?: return null
        BackendHealth.reportReachable()
        markAnswered()
        // 一份合法的空列表 = 这个包一条票都没有，那当然也没有「我的那一票」。
        val row = items.firstOrNull { it.snapshotText("pkg") == pkg } ?: return MyVoteAnswer(null)
        // 有这一行但没有 `my_choice` 这一格 = 边缘比这一版旧（或这一趟没认出身份）：
        // 交给 RPC，别把「没问到」当成「没投过」。
        if (!row.containsKey("my_choice")) return null
        return MyVoteAnswer(PackageVerdict.ofWire(row.snapshotText("my_choice")))
    }

    /**
     * [myPackageVoteFromEdge] 的答案：`verdict = null` 是「答上来了，没投过」，
     * 与「这次没答上来」（那个函数自己返回 null）是两件事。
     */
    private class MyVoteAnswer(val verdict: PackageVerdict?)

    /**
     * Everything [owner] wrote — comments and answers alike — newest first, one page at a time.
     *
     * [owner] is the identity number, not the display name: renaming yourself must not lose the
     * list. [token] is sent as well, because a comment written before the backend handed out that
     * number was signed with the token instead; the backend matches either.
     *
     * [offset] is how far the list has already been read: the reader asks for the next page when it
     * scrolls to the end, so a person with a year of comments still draws the first screen at once.
     * A backend older than the paging simply ignores the limit and answers with everything it has,
     * which is why the app keeps its own page size rather than trusting the server's.
     *
     * **先问边缘，再问 Supabase**（`GET /api/v1/comments?author=<id>&limit=…`）：边缘那一支的行与
     * `comments_by_author` 逐列同名（`id, kind, target, title, body, created_at, replies, likes, ref`），
     * 所以下面同一段解析两边的正文都吃，只差一个信封（边缘是 `{items:[…]}`，RPC 是裸数组）。
     * 拿不到（503 `not_ready` / 400 `invalid_query` / 超时 / 连不上 / 形状不对）就是 `null`，原样落到
     * 今天那句 `rpc`，[lastError] / [lastFailureWasNetwork] 的语义一点没动。
     *
     * **分页只有第一页走边缘**：RPC 按 `p_offset`（已经读过多少行）翻页，边缘只有 `before`
     * （微秒序 + 补零 id 的 keyset 游标），两者不是同一个东西 —— 手上只有一个 `offset` 时算不出
     * `before`，硬换会把「第 2 页」悄悄读成「第一页」。所以 `offset > 0` 一律走 RPC；边缘那一页读满
     * （`hasMore`）时下一页也落回那边，两页不会互相盖。
     */
    suspend fun myCommentsPage(
        owner: String,
        token: String = "",
        offset: Int = 0,
        limit: Int = INBOX_PAGE_SIZE,
    ): Page<MyComment> {
        if (owner.isEmpty() && token.isEmpty()) return Page.EMPTY
        val body = buildJsonObject {
            put("p_owner", owner)
            put("p_token", token)
            put("p_limit", limit)
            put("p_offset", offset)
        }.toString()
        // `?author=` 只收十进制身份号：owner 空着（只有 token）时边缘必答 400，干脆不发那趟。
        val edgeRows = if (offset == 0 && owner.isNotEmpty()) {
            identityCommentsFromEdge("author", owner, token, limit)
        } else {
            null
        }
        val rows = edgeRows ?: run {
            val text = rpc("comments_by_author", body) ?: return Page.EMPTY
            runCatching {
                json.parseToJsonElement(text).jsonArray.map { it.jsonObject }
            }.getOrElse { emptyList() }
        }
        val items = runCatching {
            rows.map { o ->
                MyComment(
                    id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
                    kind = o["kind"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    target = o["target"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    title = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    author = "",
                    body = o["body"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    createdAt = o["created_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    replies = o["replies"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                    likes = o["likes"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                    // 落点：老后端没有这一列，退 0，页面按 kind + target 自己拼（推荐那一种会拼不出来）。
                    ref = o["ref"]?.jsonPrimitive?.longOrNull ?: 0L,
                )
            }
        }.getOrElse { emptyList() }
        return Page(items, hasMore = items.size >= limit)
    }

    /** The answers other people left under [owner]'s comments, newest first; [token] proves it too. */
    suspend fun repliesToMe(
        owner: String,
        token: String = "",
        offset: Int = 0,
        limit: Int = INBOX_PAGE_SIZE,
    ): List<MyComment> = repliesToMePage(owner, token, offset, limit).items

    /**
     * The same, with "is there another page" alongside.
     *
     * 边缘那一支（`GET /api/v1/comments?repliesTo=<id>&limit=…`）与 `comments_replies_to` 逐列同名
     * （多出来的 `parent_id` / `author` / `parent_body` 本来就在下面这段解析里读），而且边缘**已经
     * 排除我自己回自己**的那几条，所以它答上来时不用再筛一遍。分页与「我的评论」同一条规矩：
     * `p_offset` 与 `before` 不等价，只有第一页走边缘，`offset > 0` 一律 RPC。
     */
    suspend fun repliesToMePage(
        owner: String,
        token: String = "",
        offset: Int = 0,
        limit: Int = INBOX_PAGE_SIZE,
    ): Page<MyComment> {
        if (owner.isEmpty() && token.isEmpty()) return Page.EMPTY
        val body = buildJsonObject {
            put("p_owner", owner)
            put("p_token", token)
            put("p_limit", limit)
            put("p_offset", offset)
        }.toString()
        val edgeRows = if (offset == 0 && owner.isNotEmpty()) {
            identityCommentsFromEdge("repliesTo", owner, token, limit)
        } else {
            null
        }
        val rows = edgeRows ?: run {
            val text = rpc("comments_replies_to", body) ?: return Page.EMPTY
            runCatching {
                json.parseToJsonElement(text).jsonArray.map { it.jsonObject }
            }.getOrElse { emptyList() }
        }
        val items = runCatching {
            rows.map { o ->
                MyComment(
                    id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
                    kind = o["kind"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    target = o["target"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    title = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    author = o["author"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    body = o["body"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    createdAt = o["created_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    parentBody = o["parent_body"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    parentId = o["parent_id"]?.jsonPrimitive?.longOrNull ?: 0L,
                )
            }
        }.getOrElse { emptyList() }
        return Page(items, hasMore = items.size >= limit)
    }

    /**
     * 边缘那条身份读的一页：`?author=`（我的评论）与 `?repliesTo=`（回复我的），拿不到答 `null`。
     *
     * 两条都过同一道 readiness 闸门，参数不合法一律 400；这里**不预判**这些边界，凡是非 2xx、
     * 超时、连不上、正文不是 `{items:[…]}` 都当「这一趟没拿到」，由调用方原样回落到今天那句
     * `rpc` —— 于是 [lastError] / [lastFailureWasNetwork] 只由那一趟写，语义与没有边缘时一致。
     *
     * 边缘答了话 = 这台手机到社区服务是通的：顺手清掉「Supabase 402 → 社区暂停」那张卡片和上一次
     * 调用残留的错误状态（与 [packageVotesFromEdge] / [inboxPage] 同一手法，见 [markAnswered]）。
     */
    private suspend fun identityCommentsFromEdge(
        mode: String,
        owner: String,
        token: String,
        limit: Int,
    ): List<JsonObject>? {
        val text = edgeGet(
            path = "/api/v1/comments",
            query = listOf(mode to owner, "limit" to limit.toString()),
            token = token,
        ) ?: return null
        // 信封是 `{items:[…]}`，不是裸数组：把数组取出来之后，行本身照 RPC 那套解析。
        val items = snapshotItems(text) ?: return null
        BackendHealth.reportReachable()
        markAnswered()
        return items
    }

    // ---------------------------------------------------------------- the inbox feed

    /**
     * 边缘的一次 `GET`：`Authorization: Bearer` + `X-Canta-Token` 两个头，与 [EdgeWrite] 同一套鉴权。
     *
     * **2xx 才答正文**；401 / 400 / 405 / 503、超时、连不上、读正文出错一律答 null。null 只有一个
     * 含义：这次没拿到，请走原来那条 Supabase RPC —— 所以调用方的回落分支可以原样保留。
     *
     * 为什么不放在 [EdgeWrite] 里：那个文件被别的东西依赖，这一轮不动它；这里是同一套头、同一套
     * 「拿不到就是 null」的约定，只是动词换成 GET、参数走查询串。
     */
    private suspend fun edgeGet(
        path: String,
        query: List<Pair<String, String>>,
        token: String,
    ): String? = try {
        // 超时（TimeoutCancellationException）由 withTimeoutOrNull 自己收掉，这里拿到 null。
        withTimeoutOrNull(EDGE_INBOX_TIMEOUT_MS) {
            val response = client.get(EDGE_API_BASE_URL + path) {
                // 用 `parameter()` 让 Ktor 自己编码：游标里有 `:` 和 `.`，手拼查询串容易被判成
                // invalid_query。
                query.forEach { (key, value) -> parameter(key, value) }
                val proof = token.trim()
                // token 为空就干脆不带：那种请求边缘必然 401，正好落回 Supabase 那趟。
                if (proof.isNotEmpty()) {
                    header(HttpHeaders.Authorization, "Bearer $proof")
                    header("X-Canta-Token", proof)
                }
            }
            if (response.status.isSuccess()) response.bodyAsText() else null
        }
    } catch (e: CancellationException) {
        // 调用方被取消（页面关掉、协程被替掉）不是「边缘没答」，得照原样往上传。
        throw e
    } catch (_: Exception) {
        // 连不上、被挡、读响应体出错：都算「这次没拿到」。
        null
    }

    /** 互动列表与未读摘要只读 CF。null 表示这次没取到，成功的空数组才表示没有互动。 */
    suspend fun inboxPage(
        owner: String,
        token: String = "",
        offset: Int = 0,
        perSource: Int = INBOX_PAGE_SIZE / 2,
    ): Page<InboxItem>? {
        if (owner.isEmpty() && token.isEmpty()) return null
        if (perSource !in 1..INBOX_EDGE_MAX_PER_SOURCE || offset !in 0..INBOX_EDGE_MAX_OFFSET) return null
        val proof = token.trim().ifEmpty { callerToken() }
        if (proof.isEmpty()) return null
        val text = edgeGet(
            path = "/api/v1/inbox",
            query = listOf(
                "kind" to INBOX_EDGE_KINDS,
                "per_source" to perSource.toString(),
                "offset" to offset.toString(),
                "meta" to "1",
            ),
            token = proof,
        ) ?: return null
        val parsed = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return null
        val pageObject = parsed as? JsonObject
        val itemsElement = if (parsed is JsonArray) parsed else pageObject?.get("items") as? JsonArray
        if (itemsElement == null) return null
        val sourceCounts = pageObject?.get("source_counts") as? JsonObject
        val sourceCountsValid = sourceCounts != null && InboxKind.entries.all { kind ->
            sourceCounts[kind.wire]?.jsonPrimitive?.intOrNull?.let { it >= 0 } == true
        }
        val items = runCatching {
            itemsElement.map { element ->
                val o = element.jsonObject
                val src = o["src"]?.jsonPrimitive?.contentOrNull.orEmpty()
                // A heart says "小张 等 3 人赞了你的评论": the name the voter uses today is what it
                // has to read, and an unnamed voter falls back to the identity string beside it.
                val actorName = o["actor_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                InboxItem(
                    kind = InboxKind.of(src),
                    id = o["src_id"]?.jsonPrimitive?.longOrNull ?: 0L,
                    targetKind = o["kind"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        .ifEmpty { COMMENT_KIND_PLAN },
                    target = o["target"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    title = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    body = o["body"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    parentBody = o["parent_body"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    actor = actorName.ifEmpty { o["actor"]?.jsonPrimitive?.contentOrNull.orEmpty() },
                    actorId = o["actor"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    createdAt = o["created_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    likes = o["likes"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                    // 落点：老后端没有这一列，退 0，页面按 kind + target 自己拼（推荐那一种会拼不出来）。
                    ref = o["ref"]?.jsonPrimitive?.longOrNull ?: 0L,
                )
            }
        }.getOrNull() ?: return null
        markAnswered()
        if (owner != servedOwner) {
            servedSinceCount = emptyMap()
            servedOwner = owner
        }
        servedSinceCount = mergeNewest(servedSinceCount, items.newestPerKind())
        val hasMore = if (sourceCountsValid) {
            sourceCounts!!.values.any { it.jsonPrimitive.intOrNull?.let { count -> count >= perSource } == true }
        } else {
            items.groupingBy { it.kind }.eachCount().values.any { it >= perSource }
        }
        return Page(items.sortedByDescending { it.createdAt }, hasMore = hasMore)
    }

    // ---------------------------------------------------------------- corrected descriptions

    /**
     * Every rewrite of [packageName]'s description, the accepted one first — null when the backend
     * cannot be reached (or does not carry the function yet, where the page shows the published
     * line and says nothing about corrections).
     *
     * [viewer] is the identity whose votes are marked, so the page can light up the side this
     * install already picked.
     *
     * **先读边缘，再读 Supabase**（[DESCRIPTION_FIX_SNAPSHOT_READ_ENABLED]）：`description_fixes_for`
     * 也在 402 那一侧，修正列表因此在应用详情页加载不出来。D1 里那份投影（0023 起带并集视图，
     * 本机刚提交的也在里面）字段与这个模型逐项对得上，所以直接复用 [parseDescriptionFix]。
     *
     * [viewer] 那一格（`mine`）边缘答不出来（公开投影里没有投票人），走这条路时它保持 `null` ——
     * 与 [DescriptionFix.mine] 的「不知道」同义，按钮不点亮，而不是画成「投了反对」。
     */
    suspend fun descriptionFixes(packageName: String, viewer: String = ""): List<DescriptionFix>? {
        if (packageName.isEmpty()) return emptyList()
        if (DESCRIPTION_FIX_SNAPSHOT_READ_ENABLED) {
            descriptionFixesFromEdge(packageName)?.let { return it.distinctBy { fix -> fix.id } }
        }
        val body = buildJsonObject {
            put("p_pkg", packageName)
            put("p_voter", viewer)
        }.toString()
        val text = rpc("description_fixes_for", body) ?: return null
        return runCatching {
            json.parseToJsonElement(text).jsonArray.map(::parseDescriptionFix).distinctBy { fix -> fix.id }
        }.getOrNull()
    }

    /**
     * 边缘那条 `GET /api/v1/description-fixes?package=…` → 修正列表；拿不到答 null。
     *
     * 空列表是**真答案**（这个包还没有人提修正），所以它照样返回 `emptyList()`，不回落 RPC：
     * 回落只会再问一趟 402，然后把「还没有人提」变成「读不到」。只有「这一趟没拿到」（超时 /
     * 400 / 503 / 正文形状不对）才是 null。
     */
    private suspend fun descriptionFixesFromEdge(packageName: String): List<DescriptionFix>? {
        val text = edgeGet(
            path = "/api/v1/description-fixes",
            query = listOf("package" to packageName),
            // 0050 起票表有历史逐人记录：带 token 时每行多一个 `mine`（旧票也能点亮）。
            token = callerToken(),
        ) ?: return null
        val items = snapshotItems(text) ?: return null
        // 服务端按 `?package=` 筛选过了；这里再比一次，免得把另一条修正行的 `pkg` 当成这个包的。
        val rows = items
            .filter { it.snapshotText("pkg") == packageName }
            .map(::parseDescriptionFix)
        BackendHealth.reportReachable()
        markAnswered()
        return rows
    }

    /**
     * The rewrite that currently stands in for [packageName]'s published description, or null while
     * the published one still does.
     */
    suspend fun appliedDescriptionFix(packageName: String): DescriptionFix? {
        if (packageName.isEmpty()) return null
        val body = buildJsonObject { put("p_pkg", packageName) }.toString()
        val text = rpc("description_fix_current", body) ?: return null
        return runCatching {
            val element = json.parseToJsonElement(text)
            if (element is kotlinx.serialization.json.JsonNull) null else parseDescriptionFix(element)
        }.getOrNull()
    }

    /**
     * Files [body] as a corrected description of [packageName], signed with [author] and owned by
     * [authorId]. Writing again replaces the pending rewrite this identity already filed, so this
     * is also how one's own suggestion is edited.
     *
     * Answers the rewrite's id; null when the backend refused it (text too long, no identity).
     */
    suspend fun addDescriptionFix(
        packageName: String,
        body: String,
        note: String = "",
        author: String = "",
        authorId: String = "",
    ): Long? {
        if (packageName.isEmpty() || body.isBlank()) return null
        val proof = callerToken()
        val payload = buildJsonObject {
            put("p_pkg", packageName)
            put("p_body", body)
            put("p_note", note)
            put("p_author", author)
            put("p_author_id", authorId)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        // 先试边缘（`POST /api/v1/description-fixes`，回 `{id}`）：Supabase 那条整体 402。
        // 代价与形状与 `description_fix_vote` 同一个口径：拿不到就落回下面那一行。
        val edgeText = if (EDGE_WRITE_ENABLED) {
            edgeWrite.postJson("/api/v1/description-fixes", payload, proof)
        } else {
            null
        }
        val text = edgeText ?: rpc("description_fix_add", payload) ?: return null
        val id = runCatching {
            json.parseToJsonElement(text).jsonObject["id"]?.jsonPrimitive?.longOrNull
        }.getOrNull()
        // 修正历史会进快照，写完让自己下次读新的。
        if (id != null) dropSnapshotCaches()
        return id
    }

    /**
     * 撤回 / 删除我提交的一处描述修正（[id] 来自 [descriptionFixes] 的行）。只有作者本人的
     * token 才能删；别人的 id 会得到 403。成功后本机行的票一起清掉，投影行靠边缘墓碑隐藏，
     * 下一次读不会再出现。
     *
     * 返回 `true` 表示删掉了（重复删同一条也算成功）。失败时 [lastError] 是边缘给的原因，
     * 例如「只有作者本人能撤回或删除」。
     */
    suspend fun deleteDescriptionFix(id: Long): Boolean {
        if (id <= 0L) return false
        val proof = callerToken()
        if (proof.isEmpty()) {
            lastFailureWasNetwork = false
            lastError = null
            return false
        }
        val body = buildJsonObject { put("p_id", id) }.toString()
        if (EDGE_WRITE_ENABLED) {
            when (val edge = client.edgePostChecked("/api/v1/description-fix-deletes", body, proof)) {
                is EdgePostResult.Ok -> {
                    val answer = runCatching { json.parseToJsonElement(edge.text).jsonObject }.getOrNull()
                    val ok = answer?.get("ok")?.jsonPrimitive?.booleanOrNull
                    if (ok != null) {
                        if (ok) {
                            lastFailureWasNetwork = false
                            lastError = null
                            dropSnapshotCaches()
                        } else {
                            lastFailureWasNetwork = false
                            lastError = answer["error"]?.jsonPrimitive?.contentOrNull
                        }
                        return ok
                    }
                }
                is EdgePostResult.Refused -> {
                    lastFailureWasNetwork = false
                    lastError = edge.error
                    return false
                }
                EdgePostResult.Miss -> {
                    lastFailureWasNetwork = true
                    lastError = null
                    return false
                }
            }
        }
        lastFailureWasNetwork = true
        lastError = null
        return false
    }

    /**
     * Votes [agree] on rewrite [id] as [voter], and answers the fresh counts.
     *
     * The backend re-settles the package after every vote, so [DescriptionFixVote.applied] can turn
     * true here: that is the moment the rewrite replaces the published description.
     */
    suspend fun voteDescriptionFix(id: Long, voter: String, agree: Boolean): DescriptionFixVote? {
        if (id <= 0L || voter.isEmpty()) return null
        val proof = callerToken()
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `description_fix_vote` 整体 402。
        // 回包 `{agrees,disagrees,applied}` 与 RPC 同一形状；修正不在投影里时边缘回 JSON `null`，
        // [parseDescriptionFixVote] 读不出来就是 null，正好落回下面那条 RPC。
        if (EDGE_WRITE_ENABLED) {
            val edgePayload = buildJsonObject {
                put("p_id", id)
                put("p_agree", agree)
            }.toString()
            val edgeVote = edgeWrite.postJson("/api/v1/description-fixes/vote", edgePayload, proof)
                ?.let(::parseDescriptionFixVote)
            if (edgeVote != null) return edgeVote
        }
        val payload = buildJsonObject {
            put("p_id", id)
            put("p_voter", voter)
            put("p_agree", agree)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = rpc("description_fix_vote", payload) ?: return null
        return parseDescriptionFixVote(text)
    }

    /** `description_fix_vote` 与边缘 `/api/v1/description-fixes/vote` 是同一个回包，所以共用一份解析。 */
    private fun parseDescriptionFixVote(text: String): DescriptionFixVote? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        DescriptionFixVote(
            agrees = o["agrees"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            disagrees = o["disagrees"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            applied = o["applied"]?.jsonPrimitive?.booleanOrNull == true,
        )
    }.getOrNull()

    /** One row of [descriptionFixes], with every field optional: an old answer stays readable. */
    private fun parseDescriptionFix(element: kotlinx.serialization.json.JsonElement): DescriptionFix {
        val o = element.jsonObject
        return DescriptionFix(
            id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
            body = o["body"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            note = o["note"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            author = o["author"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            authorId = o["author_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            createdAt = o["created_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            agrees = o["agrees"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            disagrees = o["disagrees"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            mine = o["mine"]?.jsonPrimitive?.booleanOrNull,
            applied = o["applied"]?.jsonPrimitive?.booleanOrNull == true,
            needed = o["needed"]?.jsonPrimitive?.longOrNull?.toInt() ?: DescriptionFix.VOTES_NEEDED,
            shareNeeded = o["share"]?.jsonPrimitive?.doubleOrNull?.toFloat() ?: DescriptionFix.SHARE_NEEDED,
        )
    }

    // --------------------------------------------- public snapshot reads (recommendations)

    /**
     * 推荐条目的公开快照快源：Pages 上的 D1 投影（`GET /api/v1/recommendations`）。
     *
     * 与 [edgeSnapshot] 同一个类、同一个规矩：惰性构造、复用本仓储的 [client]，开关
     * [RECOMMENDATION_SNAPSHOT_READ_ENABLED] 关着时一次请求都不发，[suggestedApps] 的行为与没有
     * 这段代码完全一致。投影的字段与模型的差异见 [decodeRecommendationSnapshotPage]。
     */
    /** 最近一次 CF 推荐快照读取失败的时间；用于短暂熔断，避免每次点详情都等满总预算。 */
    private var edgeSuggestionFailedAt = 0L

    private val edgeSuggestionSnapshot: PublicSnapshotAdapter<SuggestedApp> by lazy {
        PublicSnapshotAdapter(
            client = client,
            baseUrl = COMMUNITY_SNAPSHOT_BASE_URL,
            route = "/api/v1/recommendations",
            enabled = { RECOMMENDATION_SNAPSHOT_READ_ENABLED },
            readCache = { seg -> ScreenCache.get(snapshotCacheKeyForSegment(RECOMMENDATION_SNAPSHOT_CACHE_KEY, seg)) },
            writeCache = { seg, rows -> ScreenCache.put(snapshotCacheKeyForSegment(RECOMMENDATION_SNAPSHOT_CACHE_KEY, seg), rows) },
            decodePage = ::decodeRecommendationSnapshotPage,
            combine = { older, newer -> mergeById(older, newer) { it.id.toString() } },
            token = { callerToken() },
            viewer = { viewerKey() },
            totalBudgetMs = RECOMMEND_SNAPSHOT_TOTAL_BUDGET_MS,
        )
    }

    /**
     * 一行 `recommendations` 投影 → [SuggestedApp]。
     *
     * 投影（`edge/src/snapshot-read.js` 的 `ROUTES.recommendations`）带的是
     * `id,name,url,category,summary,license,author,author_id,icon,applied,created_at,updated_at,
     * agrees,disagrees`。逐格核对过，能落进模型的落进去，落不进的**不编造**：
     *
     *  - `mine`：投影里没有，这里留 `null`（= 「不知道」）。它答的是「这台手机投过什么」，
     *    只有后端按 token 才算得出来；快照这一路的那一格由 [overlayMyRecommendVotes] 用本机记录
     *    （[MySnapshotVotes]）补上，补不到就继续是 `null`，按钮不点亮。
     *  - `needed` / `share`：投影里没有这两格，用模型自带的常量（10 / 0.8）。这与后端
     *    `private.recommend_votes_needed()` = 10 一致；门槛哪天变了，要么改 [SuggestedApp] 的常量，
     *    要么让投影把这两格带出来。
     *  - `updated_at`：模型里没有对位字段，丢掉。
     *
     * `id` 在投影里是 JSON 字符串（边缘把大整数当字符串发），[snapshotLong] 两种形状都吃得下；
     * 没有 id 的行既不能按 id 合并也不能投票，直接跳过。`items: []` 是合法的空页，返回空列表
     * （区别于解析失败）。
     */
    private fun decodeRecommendationSnapshotPage(text: String): List<SuggestedApp>? = runCatching {
        val items = snapshotItems(text) ?: return@runCatching null
        val rows = items.mapNotNull { row ->
            val id = row.snapshotLong("id")
            if (id <= 0L) return@mapNotNull null
            SuggestedApp(
                id = id,
                name = row.snapshotText("name"),
                url = row.snapshotText("url"),
                category = row.snapshotText("category"),
                summary = row.snapshotText("summary"),
                license = row.snapshotText("license"),
                icon = row.snapshotText("icon"),
                author = row.snapshotText("author"),
                authorId = row.snapshotText("author_id"),
                createdAt = row.snapshotText("created_at"),
                agrees = row.snapshotInt("agrees"),
                disagrees = row.snapshotInt("disagrees"),
                mine = row["mine"]?.let { (it as? JsonPrimitive)?.booleanOrNull },
                mineKnown = row.containsKey("mine"),
                applied = row.snapshotBool("applied"),
            )
        }
        if (items.isEmpty()) emptyList() else rows.ifEmpty { null }
    }.getOrNull()

    /**
     * Every app the community proposed for the recommendations page, accepted ones first — null
     * when nothing could be read (no snapshot yet **and** the backend is unreachable).
     *
     * [viewer] is the identity whose votes are marked, so the page lights up the side this install
     * already picked.
     *
     * ## 2026-11-26：内容走快照，`mine` 仍然只有后端能回答
     *
     * 这个接口实测 81,858 个数据块 / 524 次调用。它的 SQL 里 `p_voter` **只影响 `mine`
     * 一个字段** —— 条目内容、`agrees`、`disagrees`、`applied` 对所有人一样。
     *
     * 但 `mine` **不能**省：页面靠它把「认同 / 不认同」点亮（`RecommendationsScreen` 直接读
     * `app.mine`），而它取决于这台手机投过什么，快照里没有、也不该有。
     *
     * 现在内容与 `mine` 都由 CF Pages 上的 D1 投影提供；Supabase RPC 只作为旧版本兼容，
     * 客户端推荐路径不再回退调用它。读不到时保留本机磁盘缓存，缓存也没有才返回空。
     *
     * 开关 [RECOMMENDATION_SNAPSHOT_READ_ENABLED]（现在**打开**）之后，先读 Pages 上那份 D1 投影：
     * 每次调用都刷新一次（不吃本机缓存，新提交要立刻能看到）→ 服务器读不到就用本机磁盘缓存。
     * **不再读随包 JSON，也不读图床/Pages/GitHub raw 上的 recommendations.json。**
     *
     * 投影里没有 `mine`，所以快照路径上那一格**由本机记录补**（[overlayMyRecommendVotes]，数据在
     * [MySnapshotVotes]）：那是「这台手机投过什么」，不是服务端真值——换设备 / 清数据之后就没了，
     * 那时按钮显示成「还没投」，而不是「投了反对」。补不到的行仍然是 `null`。
     */
    suspend fun suggestedApps(viewer: String = ""): List<SuggestedApp>? {
        // 写后仍优先读边缘：D1 投影已把本机写入并集进来，写窗口若绕开它只会去问旧 RPC。
        // 只有边缘确定不可用（Unavailable）才落回磁盘缓存。
        if (RECOMMENDATION_SNAPSHOT_READ_ENABLED) {
            val cacheViewer = viewer.ifBlank { null }
            val now = currentTimeMillis()
            val edgeRetryAllowed = edgeSuggestionFailedAt == 0L ||
                now - edgeSuggestionFailedAt >= RECOMMEND_EDGE_RETRY_BACKOFF_MS
            if (edgeRetryAllowed) {
                when (val edge = edgeSuggestionSnapshot.refreshDetailed(limit = SNAPSHOT_PAGE_LIMIT, viewerOverride = cacheViewer)) {
                    is SnapshotRefreshDetailed.Success -> {
                        // 边缘整轮成功（包括空列表）就是答案，不再回落离线快照 / Supabase。
                        edgeSuggestionFailedAt = 0L
                        markAnswered()
                        return rememberSuggestedApps(overlayMyRecommendVotes(viewer, edge.rows))
                    }
                    SnapshotRefreshDetailed.Busy -> {
                        // 另一趟刷新正在跑：短暂等它把缓存写出来，避免并发打开详情时直接报空。
                        val cached = withTimeoutOrNull(3_000L) {
                            var hit = edgeSuggestionSnapshot.cached(viewerOverride = cacheViewer)
                            while (hit == null) {
                                delay(100L)
                                hit = edgeSuggestionSnapshot.cached(viewerOverride = cacheViewer)
                            }
                            hit
                        }
                        if (cached != null) {
                            markAnswered()
                            return rememberSuggestedApps(overlayMyRecommendVotes(viewer, cached))
                        }
                    }
                    SnapshotRefreshDetailed.Unavailable -> {
                        edgeSuggestionFailedAt = currentTimeMillis()
                    }
                }
            }
            // 服务器读不到（或刚失败还在退避）：用本机磁盘上最后一次成功的缓存。
            edgeSuggestionSnapshot.cached(viewerOverride = cacheViewer)?.let { cached ->
                markAnswered()
                return rememberSuggestedApps(overlayMyRecommendVotes(viewer, cached))
            }
        }
        // CF/D1 是推荐数据的当前来源；Supabase 只保留旧版本兼容，不再作为客户端回退。
        return null
    }

    /**
     * 只读本机磁盘/内存里的推荐条目缓存（不发网络请求），给详情页首帧秒开用。
     * 需要最新数据时再调 [suggestedApps]。
     */
    suspend fun suggestedAppsCached(viewer: String = ""): List<SuggestedApp>? {
        if (!RECOMMENDATION_SNAPSHOT_READ_ENABLED) return null
        val cacheViewer = viewer.ifBlank { null }
        val cached = edgeSuggestionSnapshot.cached(viewerOverride = cacheViewer) ?: return null
        return overlayMyRecommendVotes(viewer, cached)
    }

    /**
     * Files an app of this install's own as a recommendation, signed with [author] and owned by
     * [authorId]. The backend keeps one pending entry per identity and project, so filing again is
     * editing what was filed.
     *
     * [url] must be a GitHub project page — the server refuses anything else and answers with its
     * reason, which the form shows. Answers the entry's id; null when the backend refused it.
     */
    suspend fun addSuggestedApp(
        name: String,
        url: String,
        summary: String = "",
        category: String = "tools",
        license: String = "",
        author: String = "",
        authorId: String = "",
    ): Long? {
        if (name.isBlank() || url.isBlank()) return null
        val proof = callerToken()
        val payload = buildJsonObject {
            put("p_name", name)
            put("p_url", url)
            put("p_summary", summary)
            put("p_category", category)
            put("p_license", license)
            put("p_author", author)
            put("p_author_id", authorId)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        // 推荐提交只走当前 CF/D1；Supabase 是旧版本兼容，不再作为客户端回退。
        val edgeText = if (EDGE_WRITE_ENABLED) {
            edgeWrite.postJson("/api/v1/recommendations", payload, proof, timeoutMs = 15_000L)
        } else {
            null
        }
        val text = edgeText ?: return null
        val id = runCatching {
            json.parseToJsonElement(text).jsonObject["id"]?.jsonPrimitive?.longOrNull
        }.getOrNull()
        // 推荐条目是另外那一份 D1 投影缓存，一起作废。
        if (id != null) {
            invalidateRecommendationSnapshot()
        }
        return id
    }

    /**
     * Votes [agree] on proposed app [id] as [voter], and answers the fresh counts.
     *
     * The backend re-settles the project after every vote, so [SuggestedAppVote.applied] can turn
     * true here: that is the moment the app joins the page.
     */
    suspend fun voteSuggestedApp(id: Long, voter: String, agree: Boolean): SuggestedAppVote? {
        if (id <= 0L || voter.isEmpty()) return null
        val proof = callerToken()
        // 推荐投票只走当前 CF/D1；Supabase 的 `recommend_suggestion_vote` 是旧版本兼容，不再回退。
        // 回包 `{agrees,disagrees,applied}` 与旧 RPC 同一形状，共用 [parseSuggestedAppVote]。
        // 成功的那一支会作废快照缓存并记一笔本机记录；读路径不再靠写窗口，
        // 边缘投影与 recommendations_visible 已即时包含本机写入。
        if (EDGE_WRITE_ENABLED) {
            val edgePayload = buildJsonObject {
                put("p_id", id)
                put("p_agree", agree)
            }.toString()
            val edgeVote = edgeWrite.postJson(
                "/api/v1/recommendations/vote",
                edgePayload,
                proof,
                timeoutMs = 6_000L,
            )?.let(::parseSuggestedAppVote)
            if (edgeVote != null) {
                invalidateRecommendationSnapshot()
                // 边缘成功也记本机一笔：旧边缘/离线回退时仍能靠本机记录点亮这一票。
                MySnapshotVotes.markRecommendVote(voter, id, agree)
                return edgeVote
            }
        }
        return null
    }

    /** `recommend_suggestion_vote` 与边缘 `/api/v1/recommendations/vote` 是同一个回包，共用一份解析。 */
    private fun parseSuggestedAppVote(text: String): SuggestedAppVote? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        SuggestedAppVote(
            agrees = o["agrees"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            disagrees = o["disagrees"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            applied = o["applied"]?.jsonPrimitive?.booleanOrNull == true,
        )
    }.getOrNull()

    // --------------------------------------------- recommend app metadata (version / downloads)

    /** 推荐应用元数据的内存缓存；按规范化项目地址分开计时，失败时旧值原样保留。 */
    private val recommendMetadataLock = Mutex()
    private val recommendMetadataCache = mutableMapOf<String, RecommendAppMetadata>()
    private val recommendMetadataCachedAt = mutableMapOf<String, Long>()

    /**
     * 匿名批量读取推荐应用的版本/下载计数元数据（`GET /api/v1/recommend-app-meta`）。
     *
     * [projectUrls] 先经 [recommendProjectKey] 规范化并去重；超过 30 个会自动拆批。60 秒内的
     * 缓存直接返回；网络失败或缺项不会清掉旧值。null 只表示"这次没拿到，也没有任何旧缓存"。
     */
    suspend fun recommendAppMetadata(projectUrls: List<String>): Map<String, RecommendAppMetadata>? {
        val requested = projectUrls.asSequence()
            .map(::recommendProjectKey)
            .filter { it.isNotBlank() }
            .distinct()
            .toList()
        if (requested.isEmpty()) return emptyMap()

        val now = currentTimeMillis()
        val stale = mutableListOf<String>()
        recommendMetadataLock.withLock {
            for (key in requested) {
                val cached = recommendMetadataCache[key]
                val cachedAt = recommendMetadataCachedAt[key] ?: 0L
                if (cached == null || now - cachedAt >= RECOMMEND_APP_META_CACHE_TTL_MS) {
                    stale += key
                }
            }
        }
        if (stale.isEmpty()) {
            return recommendMetadataLock.withLock { cachedRecommendMetadata(requested) }
        }

        var fetchedAny = false
        for (chunk in stale.chunked(RECOMMEND_APP_META_BATCH_SIZE)) {
            val text = edgeGet(
                path = RECOMMEND_APP_META_PATH,
                query = listOf("projects" to chunk.joinToString(",")),
                token = "",
            ) ?: continue
            val fresh = parseRecommendAppMetadata(text) ?: continue
            fetchedAny = true
            val stamp = currentTimeMillis()
            recommendMetadataLock.withLock {
                for ((key, metadata) in fresh) {
                    recommendMetadataCache[key] = metadata
                    recommendMetadataCachedAt[key] = stamp
                }
            }
        }
        return recommendMetadataLock.withLock {
            val cached = cachedRecommendMetadata(requested)
            if (!fetchedAny && cached.isEmpty()) null else cached
        }
    }

    private fun cachedRecommendMetadata(projectKeys: List<String>): Map<String, RecommendAppMetadata> =
        projectKeys.mapNotNull { key ->
            recommendMetadataCache[key]?.let { key to it }
        }.toMap()

    /**
     * 记录一次 APK 下载事件（`POST /api/v1/recommend-app-meta`，带 callerToken 鉴权）。
     * 服务端返回新的 `download_count`；成功时同步更新已经缓存的那一项计数。
     */
    suspend fun recordRecommendAppDownload(projectUrl: String, eventId: String): Long? {
        val project = recommendProjectKey(projectUrl)
        if (project.isBlank() || eventId.isBlank()) return null
        val token = callerToken()
        if (token.isEmpty()) return null
        val payload = buildJsonObject {
            put("project", project)
            put("event_id", eventId)
        }.toString()
        val text = edgeWrite.postJson(RECOMMEND_APP_META_PATH, payload, token) ?: return null
        val count = runCatching {
            when (val root = json.parseToJsonElement(text)) {
                is JsonPrimitive -> root.longOrNull
                is JsonObject -> (root["download_count"] as? JsonPrimitive)?.longOrNull
                    ?: (root["downloadCount"] as? JsonPrimitive)?.longOrNull
                else -> null
            }
        }.getOrNull() ?: return null
        recommendMetadataLock.withLock {
            val existing = recommendMetadataCache[project]
            recommendMetadataCache[project] = if (existing != null) {
                recommendMetadataCachedAt[project] = currentTimeMillis()
                existing.copy(downloadCount = count)
            } else {
                // 还没有版本信息时只记下刚确认的计数；缺少时间戳，下次读仍会补拉完整元数据。
                RecommendAppMetadata(project = project, downloadCount = count)
            }
        }
        return count
    }

    private fun parseRecommendAppMetadata(text: String): Map<String, RecommendAppMetadata>? {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val projects = root["projects"] as? JsonObject ?: return null
        val parsed = mutableMapOf<String, RecommendAppMetadata>()
        for ((rawKey, value) in projects) {
            val entry = value as? JsonObject ?: continue
            val key = recommendProjectKey(rawKey)
            if (key.isBlank()) continue
            val project = (entry["project"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() } ?: key
            val latestVersion = ((entry["latest_version"] ?: entry["latestVersion"]) as? JsonPrimitive)
                ?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            val prerelease = (entry["prerelease"] as? JsonPrimitive)?.booleanOrNull ?: false
            val downloadCount = ((entry["download_count"] ?: entry["downloadCount"]) as? JsonPrimitive)
                ?.longOrNull ?: 0L
            parsed[key] = RecommendAppMetadata(
                project = project,
                latestVersion = latestVersion,
                prerelease = prerelease,
                downloadCount = downloadCount,
            )
        }
        return parsed
    }

    // ---------------------------------------------------------------- 推荐条目的 GitHub 直装包

    /**
     * 某个 GitHub 项目按 [channel] 挑出来的一个可直接安装的 APK；没有就是 null。
     *
     * 走 GitHub 的 REST API，**不走 [rpc]**：那边发的是 Supabase 的地址、带 apikey，这里要的是
     * `api.github.com` 和 `Accept: application/vnd.github+json`。所以错误状态由这里自己写，
     * 但规矩与 [rpc] 一致（答得上 = [lastFailureWasNetwork] 为 false）。
     *
     * 返回 null 的含义，调用方靠 [lastError] 分辨：
     *   - 地址不是 `owner/repo`、仓库 404（开发版那条 404 才是仓库不存在，稳定版的 404 只是
     *     "没有正式发布"）→ 有一句中文错误，页面可以原样读出来；
     *   - 403 / 429 → 限流，换句「过几分钟再试」；
     *   - 200 但没挑到资产（这条通道没有 release、或者 release 里没有安装包）→ **不写**
     *     [lastError]：那不是故障，页面说「没有可直装的 APK」就够，不必编一个错误出来。
     *
     * [abis] 是这台设备的 ABI（最优先的在前，Android 上就是 `Build.SUPPORTED_ABIS`）：
     * 挑包要用它排除装不上的架构，界面上那句"为你选的 arm64-v8a 包"也来自同一个判断。
     * 留空表示调用方不知道（桌面 / 网页 / 测试），那时按资产名猜档位，不会因为缺这个参数少挑出一个包。
     *
     * 回来的 [GithubApk] 除了"挑中的那一个"，还带 [GithubApk.assets]：这条 release 里全部可下载
     * APK，本机能装的在前，第一条恒等于挑中的那个。缓存存的就是这个对象本身，清单跟着一起命中，
     * 不必为了让详情页列出所有架构再跑一趟 GitHub（匿名额度每小时只有 60 次）。
     */
    suspend fun githubApk(
        projectUrl: String,
        channel: ApkChannel,
        abis: List<String> = emptyList(),
    ): GithubApk? {
        // 这一趟不发 rpc，两个错误字段是上一次调用留下来的；先清掉（见 markAnswered 的注释）。
        markAnswered()
        val owner = githubOwnerOf(projectUrl)
        val repo = githubRepoOf(projectUrl)
        // 认不出 `owner/repo` 就无从发起请求：和「404」是同一个结论，只是不必走一趟网络。
        if (owner.isEmpty() || repo.isEmpty()) return null

        // 短缓存：进详情页读"最新版本是多少"和点下载会各问一次，同一个仓库在两分钟内问两遍没有意义，
        // 而 anonymously 的额度是每小时 60 次——连续点几个条目就能打满，那时所有条目都变成"限流了"。
        val cacheKey = "$owner/$repo|${channel.name}|${abis.joinToString(",")}"
        val now = currentTimeMillis()
        githubApkCache[cacheKey]?.let { (at, cached) ->
            if (now - at < GITHUB_APK_CACHE_MILLIS) return cached
        }

        // 两条通道打不同的端点，不是一个端点筛两遍：
        //  - 稳定版走 `/releases/latest`。GitHub 保证这条**只**回最新的非预发布、非草稿的 release，
        //    所以它不会被一个每夜发版的仓库用二十条预发布挤到后面去——用 `?per_page=N` 列表筛
        //    `prerelease = false` 就会踩这个坑，热门仓库的正式版能被挤出前 N 条。
        //  - 开发版反过来，列表里筛 `prerelease = true`，取最新的那条。
        val base = "https://api.github.com/repos/$owner/$repo/releases"
        // 冷却窗口里一律不打 API：上一次 403/429 已经证明这个出口 IP 的额度被用完了，再问只是
        // 用同一本账上的次数换回同一个 403。网页通道答得出"哪一版、哪个包、下载地址"，够下载了。
        if (currentTimeMillis() < githubApiBlockedUntil) {
            return answerFromWeb(owner, repo, channel, abis, cacheKey)
        }
        val answer = fetchGithub(
            when (channel) {
                ApkChannel.STABLE -> "$base/latest"
                ApkChannel.DEVELOPMENT -> "$base?per_page=20"
            },
        )
        // 一句都没答上：没网、超时、被代理吞掉。与 rpc 的 Unreachable 同一种处理，但这里要多写
        // 一句 lastError——[lastFailureWasNetwork] 是给 rpc 那套调用方看的约定，详情页只看 lastError，
        // 只置标志位会让"没网"在页面上显示成"这个仓库没有可直装的 APK"。
        if (answer == null) {
            lastFailureWasNetwork = true
            lastError = "连不上 GitHub（网络或代理），稍后再试"
            return null
        }
        val (status, text) = answer
        val picked = when {
            status in 200..299 -> parseReleases(text, channel, abis)

            // `/releases/latest` 在没有正式发布时就是 404。以前这里让用户自己切「开发版」，
            // 那是一个多余的步骤：有些项目从不在 GitHub 发正式版，只把 beta/dev 打成预发布
            // （VLC 的每个 tag 都是 `3.7.2-beta03`），而它们的预发布里确实挂着能装的 APK。
            // 所以这里直接退一步，找"最新一条真的挂了 APK 的 release"，挑到的 `prerelease`
            // 是真实值，界面上照实标"预发布"。
            status == 404 && channel == ApkChannel.STABLE -> {
                val list = fetchGithub("$base?per_page=20")
                if (list == null) {
                    lastFailureWasNetwork = true
                    lastError = "连不上 GitHub（网络或代理），稍后再试"
                    return null
                }
                when (list.first) {
                    in 200..299 -> parseNewestWithApk(list.second, abis)
                    // 列表也 404：这个仓库一条 release 都没有。
                    404 -> ReleasePick.NoRelease
                    403, 429 -> {
                        githubApiBlockedUntil = currentTimeMillis() + GITHUB_API_COOLDOWN_MILLIS
                        return answerFromWeb(owner, repo, channel, abis, cacheKey)
                    }
                    else -> {
                        lastError = "GitHub 回了 HTTP ${list.first}"
                        return null
                    }
                }
            }

            status == 404 -> {
                lastError = "这个仓库在 GitHub 上查不到（可能已改名，或者根本没发过 Release）"
                return null
            }
            status == 403 || status == 429 -> {
                // 匿名额度（按出口 IP，每小时 60 次）被别人用完了：不动声色地改走网页通道，
                // 用户要的是"能装"，不是"知道哪条通道被限流了"。
                githubApiBlockedUntil = currentTimeMillis() + GITHUB_API_COOLDOWN_MILLIS
                return answerFromWeb(owner, repo, channel, abis, cacheKey)
            }
            else -> {
                lastError = "GitHub 回了 HTTP $status"
                return null
            }
        }
        // 四种"没挑到包"要分开说：没有该通道的 release / 有 release 但没挂 APK / 挂了但架构都不
        // 适配 / 回答认不出来。一句通用文案盖住全部，就是上一版最容易被问「咋回事」的地方。
        val resolved = when (picked) {
            is ReleasePick.Found -> picked.apk
            ReleasePick.NoRelease -> {
                lastError = when (channel) {
                    ApkChannel.STABLE -> "这个项目没有正式版，也没有挂着 APK 的预发布版"
                    ApkChannel.DEVELOPMENT -> "这个项目还没有预发布版（开发版）"
                }
                null
            }
            ReleasePick.NoApk -> {
                lastError = "这个 release 没挂 APK 附件，只发了源码或校验文件"
                null
            }
            ReleasePick.WrongAbi -> {
                // 有包，但没有一个给这台机器的：值得去 Release 页面看一眼，所以说清是架构问题。
                lastError = "这个 release 的 APK 都不适配这台设备的架构"
                null
            }
            ReleasePick.BadAnswer -> {
                lastError = "GitHub 的回答认不出来（可能被代理改写了）"
                null
            }
        }
        rememberApk(cacheKey, resolved)
        return resolved
    }

    /**
     * 这个项目的版本列表（新在前）。null 表示这一次没查到（网络 / 限流 / 404），与"查到了但一个版本
     * 都没有"（空表）是两件事。
     *
     * 错误照 [githubApk] 的规矩写进 [lastError]；命中缓存时不写。
     *
     * 与 [githubApk] 的分工：那条回答"按这个通道挑一个包"，这条回答"一共有哪些版本、各能不能装"。
     * 详情页要的是后者——把正式版 / 预发布 / 测试版一次列全，再说默认该选哪个；按通道各问一遍
     * 既列不全（同一通道里还有更老的版本），又白白多花两次匿名额度。
     *
     * 端点固定 `?per_page=20`，不带通道参数：GitHub 的每个 tag 都在这一个数组里，
     * `prerelease` 字段自己就说明了它属于哪个通道。
     *
     * [abis] 与 [githubApk] 同义（本机 ABI，最优先的在前）：每条的 [GithubRelease.assets] 用它
     * 决定哪些包排在前面、哪些标成装不上。
     */
    suspend fun githubReleases(
        projectUrl: String,
        abis: List<String> = emptyList(),
    ): List<GithubRelease>? {
        // 与 [githubApk] 一样：这一趟不发 rpc，错误字段是上一次调用留下来的。
        markAnswered()
        val owner = githubOwnerOf(projectUrl)
        val repo = githubRepoOf(projectUrl)
        // 认不出 `owner/repo` 就无从发起请求：与"404"同一个结论，只是不必走一趟网络。
        if (owner.isEmpty() || repo.isEmpty()) return null

        // key 里带 abis：同一条 release 对本机和另一台机器的排序不同（谁能装在前），
        // 所以不同 ABI 的答案不能互相命中。不带通道，见 [githubReleasesCache]。
        val cacheKey = "$owner/$repo|${abis.joinToString(",")}"
        val now = currentTimeMillis()
        githubReleasesCache[cacheKey]?.let { (at, cached) ->
            if (now - at < GITHUB_APK_CACHE_MILLIS) return cached
        }

        // 冷却窗口里不打 API，直接读网页（理由见 [githubApiBlockedUntil]）。
        if (currentTimeMillis() < githubApiBlockedUntil) {
            return releasesFromWeb(owner, repo, abis, cacheKey)
        }
        val answer = fetchGithub("https://api.github.com/repos/$owner/$repo/releases?per_page=20")
        // 一句都没答上：没网、超时、被代理吞掉。与 [githubApk] 同一种处理，并且必须把
        // lastError 一起写上——详情页只看 lastError，只置标志位会让"没网"显示成"这个项目没有版本"。
        if (answer == null) {
            lastFailureWasNetwork = true
            lastError = "连不上 GitHub（网络或代理），稍后再试"
            return null
        }
        val (status, text) = answer
        val rows = when {
            status in 200..299 -> parseReleaseList(text, abis)
            status == 403 || status == 429 -> {
                githubApiBlockedUntil = currentTimeMillis() + GITHUB_API_COOLDOWN_MILLIS
                return releasesFromWeb(owner, repo, abis, cacheKey)
            }
            status == 404 -> {
                lastError = "这个仓库在 GitHub 上查不到（可能已改名）"
                return null
            }
            else -> {
                lastError = "GitHub 回了 HTTP $status"
                return null
            }
        }
        // 失败不进缓存（表里存不下 null）：下一轮该再问一次，而不是把"限流了"钉在页面上。
        rememberReleases(cacheKey, rows)
        return rows
    }

    /**
     * 一趟 GitHub API：`状态码 to 正文`；没答上（超时 / 断网 / 代理吞掉）是 null。
     *
     * **改名仓库的 301 由 ktor 自己跟，这里不手写重试**：ktor 3.6 的 `HttpRedirect` 插件默认就是开的
     * （`HttpClientConfig.followRedirects` 默认 `true`，会自动跟到最终地址），而 [client] 是调用方传进来的
     * 共享客户端（`CantaAppDependencies.httpClient`，同样是没关重定向的裸 `HttpClient()`），所以 `owner/repo`
     * 改名后 GitHub 回的 301 会被跟到新地址，这边拿到的直接是 200 + 正文。
     *
     * 不自己读 `Location` 再请求一次的两个理由：① 插件已经跟过了，再手写一遍只是重复同一件事；
     * ② 要换 client 就得改构造，那是这个类里 `rpc` / 快照 / HEAD 探测共用的同一个 client，
     * 为了一条 GitHub 请求去动它，会把别的请求一起改掉。
     *
     * 唯一要留意的退化情形：如果将来 `followRedirects` 被关掉，301 会落进调用方的
     * `else -> "GitHub 回了 HTTP $status"` 分支（见 [githubApk] / [githubReleases]），屏幕上就是
     * 「GitHub 回了 HTTP 301」——那时才需要在这里补一次 `Location` 重试（最多 3 跳）。
     */
    /**
     * 社区条目（不在打包目录里的那些）的 README 原文：按仓库地址现场抓一份。
     * 先走 gh-proxy 再直连；拿不到或拿回的其实是 JSON（不是纯文本）都回答 null。
     */
    suspend fun githubReadme(repoUrl: String): String? {
        val owner = githubOwnerOf(repoUrl)
        val repo = githubRepoOf(repoUrl)
        if (owner.isEmpty() || repo.isEmpty()) return null
        val api = "https://api.github.com/repos/$owner/$repo/readme"
        for (target in listOfNotNull(githubProxyUrl(api), api).distinct()) {
            val body = runCatching {
                withTimeoutOrNull(RELEASES_TIMEOUT_MS) {
                    val response = client.get(target) {
                        header(HttpHeaders.UserAgent, GITHUB_USER_AGENT)
                        header(HttpHeaders.Accept, "application/vnd.github.raw")
                    }
                    if (response.status.value in 200..299) response.bodyAsText() else null
                }
            }.getOrNull()
            if (!body.isNullOrBlank() && !body.trimStart().startsWith("{")) return body
        }
        return null
    }

    /**
     * 按仓库内路径抓一个文本文件（README 的其他语言版本、docs 里的 markdown 等）。
     * 先走 gh-proxy 再直连 raw.githubusercontent.com（HEAD = 默认分支）。
     */
    suspend fun githubRawFile(repoUrl: String, path: String): String? {
        val owner = githubOwnerOf(repoUrl)
        val repo = githubRepoOf(repoUrl)
        if (owner.isEmpty() || repo.isEmpty()) return null
        val clean = path.trim().trimStart('/')
        if (clean.isEmpty()) return null
        val encoded = clean.split('/').joinToString("/") { it.encodeURLPathPart() }
        val raw = "https://raw.githubusercontent.com/$owner/$repo/HEAD/$encoded"
        for (target in listOfNotNull(githubProxyUrl(raw), raw).distinct()) {
            val body = runCatching {
                withTimeoutOrNull(RELEASES_TIMEOUT_MS) {
                    val response = client.get(target) {
                        header(HttpHeaders.UserAgent, GITHUB_USER_AGENT)
                        header(HttpHeaders.Accept, "text/plain, */*")
                    }
                    if (response.status.value in 200..299) response.bodyAsText() else null
                }
            }.getOrNull()
            if (!body.isNullOrBlank()) return body
        }
        return null
    }

    private suspend fun fetchGithub(url: String): Pair<Int, String>? {
        // 先走 gh-proxy 加速（它的 API 资源池帮匿名请求避开 60 次/小时的限流），不通或非 2xx 再
        // 直连 GitHub 原地址兜底；两条都不通返回 null。
        var last: Pair<Int, String>? = null
        for (target in listOfNotNull(githubProxyUrl(url), url).distinct()) {
            val answer = runCatching {
                withTimeoutOrNull(RELEASES_TIMEOUT_MS) {
                    val response = client.get(target) {
                        // 没有 User-Agent 的匿名请求会被 GitHub 直接 403。
                        header(HttpHeaders.UserAgent, GITHUB_USER_AGENT)
                        header(HttpHeaders.Accept, "application/vnd.github+json")
                    }
                    response.status.value to response.bodyAsText()
                }
            }.getOrNull()
            if (answer == null) continue
            if (answer.first in 200..299) return answer
            last = answer
        }
        return last
    }

    // ---------------------------------------------------------------- GitHub 网页通道（限流兜底）

    /**
     * 一趟 `github.com` 的网页请求；200 之外的什么都不算答上（null）。
     *
     * 与 [fetchGithub] 的区别只有两处：Accept 是 HTML / atom 而不是 GitHub 的 JSON 媒体类型，
     * User-Agent 换成浏览器式的（[GITHUB_WEB_USER_AGENT]）。**这一趟不消耗匿名 API 额度**——
     * 额度那本账只记 `api.github.com`，网页是普通 HTTP 请求。
     */
    private suspend fun fetchWebText(url: String): String? {
        for (target in listOfNotNull(githubProxyUrl(url), url).distinct()) {
            val body = runCatching {
                withTimeoutOrNull(RELEASES_TIMEOUT_MS) {
                    val response = client.get(target) {
                        header(HttpHeaders.UserAgent, GITHUB_WEB_USER_AGENT)
                        header(HttpHeaders.Accept, "text/html,application/xhtml+xml,application/atom+xml")
                    }
                    if (response.status.value in 200..299) response.bodyAsText() else null
                }
            }.getOrNull()
            if (body != null) return body
        }
        return null
    }

    /** 这个仓库的 tag 列表（来自 `releases.atom`，新在前）；null = 连网页都没答上。 */
    private suspend fun webAtom(owner: String, repo: String): List<AtomRelease>? =
        fetchWebText("https://github.com/$owner/$repo/releases.atom")?.let(::parseReleaseAtom)

    /** 这个 tag 挂的资产（来自 `expanded_assets` 片段）；null = 那一段没拿到。 */
    private suspend fun webAssets(
        owner: String,
        repo: String,
        tag: String,
        abis: List<String>,
    ): List<GithubAsset>? =
        fetchWebText("https://github.com/$owner/$repo/releases/expanded_assets/${encodeTagPath(tag)}")
            ?.let { parseExpandedAssets(it, abis) }

    /**
     * 网页通道的「按通道挑一个包」：与 API 那条路同一个结论类型，也给同一个 [lastError] 文案。
     *
     * 通道的偏好靠**排序**而不是筛选：atom 里没有真的 `prerelease` 字段（只有
     * [looksLikePrerelease] 的猜测），硬筛会把猜错的那一版整个丢掉；排到后面去则不影响
     * "这条通道没有包时退而求其次"——那正是 API 那条路在 404 之后做的事。
     */
    private suspend fun pickFromWeb(
        owner: String,
        repo: String,
        channel: ApkChannel,
        abis: List<String>,
    ): ReleasePick? {
        val entries = webAtom(owner, repo) ?: return null
        if (entries.isEmpty()) return ReleasePick.NoRelease
        val preferred = when (channel) {
            ApkChannel.STABLE -> entries.filter { !it.prerelease } + entries.filter { it.prerelease }
            ApkChannel.DEVELOPMENT -> entries.filter { it.prerelease } + entries.filter { !it.prerelease }
        }
        var sawApk = false
        for (entry in preferred.take(GITHUB_WEB_LOOKUPS)) {
            val assets = webAssets(owner, repo, entry.tag, abis) ?: continue
            // 网页通道解析完只留能装的 APK（见 parseExpandedAssets）：非空就说明这条挂了包，
            // 挑不出可装的只能是架构不对——这正是 [ReleasePick.WrongAbi] 与 NoApk 的分界。
            if (assets.isEmpty()) continue
            sawApk = true
            val pick = releasePickFromAssets(entry.tag, entry.updatedAt, entry.prerelease, assets, abis)
            if (pick is ReleasePick.Found) return pick
        }
        return if (sawApk) ReleasePick.WrongAbi else ReleasePick.NoApk
    }

    /** [githubApk] 的限流分支：走网页通道，写完 [lastError] 与缓存后返回。 */
    private suspend fun answerFromWeb(
        owner: String,
        repo: String,
        channel: ApkChannel,
        abis: List<String>,
        cacheKey: String,
    ): GithubApk? {
        // 网页通道**根本没答上**（断网 / 超时 / 被代理吞掉）时直接返回、不进缓存：
        // 那不是"这个项目没有包"，缓存它等于把一次瞬时网络故障钉死 10 分钟，而 [lastError]
        // 又会被下一次 [markAnswered] 清掉——页面于是显示成"没有可直装的 APK"。
        val pick = pickFromWeb(owner, repo, channel, abis) ?: run {
            lastError = "GitHub 限流了（匿名每小时 60 次），网页通道也没答上，过几分钟再试"
            return null
        }
        val resolved = when (pick) {
            is ReleasePick.Found -> pick.apk
            ReleasePick.NoRelease -> {
                lastError = when (channel) {
                    ApkChannel.STABLE -> "这个项目没有正式版，也没有挂着 APK 的预发布版"
                    ApkChannel.DEVELOPMENT -> "这个项目还没有预发布版（开发版）"
                }
                null
            }
            ReleasePick.NoApk -> {
                lastError = "这个 release 没挂 APK 附件，只发了源码或校验文件"
                null
            }
            ReleasePick.WrongAbi -> {
                lastError = "这个 release 的 APK 都不适配这台设备的架构"
                null
            }
            ReleasePick.BadAnswer -> {
                lastError = "GitHub 的网页回答认不出来"
                null
            }
        }
        rememberApk(cacheKey, resolved)
        return resolved
    }

    /**
     * [githubReleases] 的限流分支：atom 给 tag、`expanded_assets` 给资产，拼出同样的版本列表。
     *
     * 两块内容是网页通道拿不到的，这里按"少说"处理：[GithubRelease.summary] 空串（正文在
     * Release 页上，折叠的那一两行宁可空着也不编），[GithubRelease.imageUrls] 空表。
     */
    private suspend fun releasesFromWeb(
        owner: String,
        repo: String,
        abis: List<String>,
        cacheKey: String,
    ): List<GithubRelease>? {
        val entries = webAtom(owner, repo)
        if (entries == null) {
            lastError = "GitHub 限流了（匿名每小时 60 次），网页通道也没答上，过几分钟再试"
            return null
        }
        val rows = entries.take(GITHUB_WEB_LOOKUPS).map { entry ->
            val assets = webAssets(owner, repo, entry.tag, abis).orEmpty()
            GithubRelease(
                tag = entry.tag,
                title = entry.title,
                prerelease = entry.prerelease,
                publishedAt = entry.updatedAt,
                assets = sortGithubAssets(assets, abis),
                imageUrls = emptyList(),
                summary = "",
            )
        }
        rememberReleases(cacheKey, rows)
        return rows
    }

    private fun rememberApk(cacheKey: String, apk: GithubApk?) {
        val now = currentTimeMillis()
        githubApkCache[cacheKey] = now to apk
        // 缓存不无限长：条目就那么多，超过 64 条时先把过期的清掉（过期的本来也不会命中）。
        if (githubApkCache.size > 64) {
            githubApkCache.entries.removeAll { (_, v) -> now - v.first >= GITHUB_APK_CACHE_MILLIS }
        }
    }

    private fun rememberReleases(cacheKey: String, rows: List<GithubRelease>) {
        val now = currentTimeMillis()
        githubReleasesCache[cacheKey] = now to rows
        if (githubReleasesCache.size > 64) {
            githubReleasesCache.entries.removeAll { (_, v) -> now - v.first >= GITHUB_APK_CACHE_MILLIS }
        }
    }

    /**
     * tag 放进 URL 路径时的转义：`v1.2.3` 原样，`feature/x` → `feature%2Fx`，空格 → `%20`。
     *
     * 手写而不是借 ktor 的路径编码：这里只认一条规则——非 unreserved 一律按字节转义。ktor 的
     * `encodeURLPath` / `encodeURLPathPart` 对 `/` 的处理正好相反，选错一个就把 tag 里的斜杠变成
     * 路径分隔符，`expanded_assets/{tag}` 于是 404。
     */
    private fun encodeTagPath(tag: String): String = buildString {
        for (byte in tag.encodeToByteArray()) {
            val code = byte.toInt() and 0xFF
            val ch = code.toChar()
            if (code < 0x80 && (ch.isLetterOrDigit() || ch == '-' || ch == '.' || ch == '_' || ch == '~')) {
                append(ch)
            } else {
                append('%')
                append(code.toString(16).uppercase().padStart(2, '0'))
            }
        }
    }

    // ---------------------------------------------------------------- 机场（订阅分享 + 投票 + 打分）

    /**
     * 机场列表，认同最多的在前。每一条带自己的票、星和「我投过什么」，但**不带订阅链接**——
     * 链接要单独调 [airportSubscription]，而且只有投过票或打过分才拿得到。
     *
     * null 表示这一次没拿到（网络没通，或后端还没这个函数）：页面据此说「还没拉到」，而不是
     * 说「一条都没有」。
     *
     * 「我投过什么」有两个来源：后端 `airport_entries` 按 token 现算（有它就以它为准），
     * 以及**本机**记的那几笔（[MySnapshotVotes]，快照 / 离线那几条路只有它）。本机没有记录的行
     * 保持 `mine = null`、`myStars = 0`——那是「不知道」，不是「投了反对」。
     */
    suspend fun airports(viewer: String = ""): List<CommunityAirport>? {
        val rows = airportsWithoutTags(viewer) ?: return null
        val tags = airportTagVotes(viewer) ?: return rows
        return rows.map { row ->
            val voted = tags[row.id] ?: return@map row
            row.copy(tagVotes = voted.counts, myTags = voted.mine)
        }
    }

    /** 拉所有机场的标签票数；边缘没有这张表或请求失败就返回 null，调用方保持原列表。 */
    suspend fun airportTagVotes(viewer: String = "", targetId: Long = 0L): Map<Long, AirportTagVoteResult>? {
        val proof = callerToken()
        val text = try {
            withTimeoutOrNull(12_000L) {
                val response = client.get(EDGE_API_BASE_URL + "/api/v1/airport-tags") {
                    if (targetId > 0L) parameter("target", targetId)
                    if (proof.isNotEmpty()) {
                        header("Authorization", "Bearer $proof")
                        header("X-Canta-Token", proof)
                    }
                }
                if (response.status.isSuccess()) response.bodyAsText() else null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return null
        return runCatching {
            val root = json.parseToJsonElement(text).jsonObject
            val items = root["items"]?.jsonArray ?: return null
            items.mapNotNull { element ->
                val o = element.jsonObject
                val id = o["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
                val counts = o["counts"]?.jsonObject
                    ?.mapValues { it.value.jsonPrimitive.intOrNull ?: 0 }
                    .orEmpty()
                val mine = o["mine"]?.jsonArray
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                    ?.toSet()
                    .orEmpty()
                id to AirportTagVoteResult(counts, mine)
            }.toMap()
        }.getOrNull()
    }

    /** 给机场的某个标签投票 / 撤票；返回服务端当前计数和本人投过的标签。 */
    suspend fun voteAirportTag(airportId: Long, tag: String, voted: Boolean): AirportTagVoteResult? {
        if (airportId <= 0L || tag.isBlank()) return null
        val proof = callerToken()
        val payload = buildJsonObject {
            put("p_id", airportId.toString())
            put("p_tag", tag)
            put("p_voted", voted)
        }.toString()
        val text = edgeWrite.postJson("/api/v1/airport-tags", payload, proof) ?: return null
        return runCatching {
            val o = json.parseToJsonElement(text).jsonObject
            val counts = o["counts"]?.jsonObject
                ?.mapValues { it.value.jsonPrimitive.intOrNull ?: 0 }
                .orEmpty()
            val mine = o["mine"]?.jsonArray
                ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                ?.toSet()
                .orEmpty()
            AirportTagVoteResult(counts, mine)
        }.getOrNull()
    }

    private suspend fun airportsWithoutTags(viewer: String = ""): List<CommunityAirport>? {
        // 公开快照快源（开关 [AIRPORT_SNAPSHOT_READ_ENABLED] 打开）：本机 ScreenCache 上那份 →
        // CF 刷新 → 都拿不到才走原来的 `airport_entries`。
        //
        // **拿不到 ≠ 没有机场**：`cached()` / `refresh()` 在超时、非 200、太旧、解析不动时都答 null，
        // 空表也一律放行不下去，于是这一趟继续问后端/快照链——页面不会因为这一层而变成空的。
        // 本机那份只在「刚读过」（[SNAPSHOT_CACHE_TTL_MS]）时直接用，否则先刷一次：见
        // [airportSnapshotReadAt]。
        // 写后仍优先读边缘：`airports_visible` 已把本机写入并集进来，写窗口若绕开它只会去问 402 的 RPC。
        // 只有边缘确定不可用（Unavailable 且无可用本机缓存）才落回后端 / 离线快照链。
        if (AIRPORT_SNAPSHOT_READ_ENABLED) {
            // 这一路拿到的行里没有「我投过什么 / 我打了几星」（投影是匿名公开的），所以每一条出口
            // 都先过 [overlayMyAirportVotes]：本机记过的那几笔贴上去，没记过的保持投影原样。
            // 机场列表以 CF/D1 为准：每次都先问边缘，5 分钟缓存只在边缘不可用时兜底。
            // 这样邀请链接/价格在后台改完后，用户下次打开就能拿到最新一版，不被旧缓存拖住。
            val viewerOverride = viewer.takeIf { it.isNotBlank() }
            when (val edge = edgeAirportSnapshot.refreshResult(limit = SNAPSHOT_PAGE_LIMIT, viewerOverride = viewerOverride)) {
                is SnapshotRefreshResult.Success -> {
                    // 边缘整轮成功（包括空列表）就是答案，不再回落后端 / 离线快照链。
                    airportSnapshotReadAt = currentTimeMillis()
                    markAnswered()
                    return overlayMyAirportVotes(viewer, edge.rows)
                }
                SnapshotRefreshResult.Unavailable -> Unit
            }
            // 刷新没成功（这条路不报错，只答 null）仍然退回本机那份：它不是空的，比让这一趟白跑好。
            edgeAirportSnapshot.cached(viewer.takeIf { it.isNotBlank() })?.takeIf { it.isNotEmpty() }?.let { cached ->
                markAnswered()
                return overlayMyAirportVotes(viewer, cached)
            }
        }
        // token 一起发：列表里的「我投过什么」要和投票时写的身份对得上，否则自己投过的
        // 显示成没投过，明明评过还取不出订阅。
        val proof = callerToken()
        val body = buildJsonObject {
            put("p_voter", viewer)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = rpc("airport_entries", body)
        if (text != null) {
            return runCatching {
                json.parseToJsonElement(text).jsonArray.map(::parseAirport)
            }.getOrNull()
        }
        // 后端没答（断网 / 老后端）：与方案快照同一条兜底链 —— 图床 → Pages → raw → 盘上 → 随包。
        // 链条上那几份 JSON 也没有「我投过什么」：同样由本机记的那几笔叠上去（见 [MySnapshotVotes]），
        // 所以离线时自己的票也还亮着，而不是一断网就退回「什么都没投」。
        return overlayMyAirportVotes(viewer, airportSnapshot(viewer))
    }

    /**
     * 分享一个机场。同一个身份、同一个名字再提交一次是改，不是又挂一条（后端保证）。
     *
     * [subscribeUrl] 可以是 http(s) 订阅，也可以是单个节点链接；后端两样都收，别的会拒绝并
     * 把理由放进 [lastError]，表单照着显示。
     */
    suspend fun addAirport(
        name: String,
        url: String = "",
        subscribeUrl: String = "",
        kind: String = "airport",
        summary: String = "",
        author: String = "",
        authorId: String = "",
    ): Long? {
        if (name.isBlank()) return null
        val proof = callerToken()
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `airport_add` 现在整体 402，一条也发不出去。
        // 参数名就是客户端本来在发的 `p_*`，后端一份不用改；`p_token` 不发——边缘按请求头里的 token 认人。
        // 回 `{id}`，与 RPC 同一个读法。拿不到（超时 / 4xx / 5xx / 解析不动）就往下走原来那条。
        if (EDGE_WRITE_ENABLED) {
            val edgePayload = buildJsonObject {
                put("p_name", name)
                put("p_url", url)
                put("p_subscribe_url", subscribeUrl)
                put("p_kind", kind)
                put("p_summary", summary)
                put("p_author", author)
                put("p_author_id", authorId)
            }.toString()
            val edgeId = edgeWrite.postJson("/api/v1/airport-entries", edgePayload, proof)
                ?.let { text ->
                    runCatching {
                        json.parseToJsonElement(text).jsonObject["id"]?.jsonPrimitive?.longOrNull
                    }.getOrNull()
                }
            if (edgeId != null && edgeId > 0L) {
                invalidateAirportSnapshot()
                return edgeId
            }
        }
        val payload = buildJsonObject {
            put("p_name", name)
            put("p_url", url)
            put("p_subscribe_url", subscribeUrl)
            put("p_kind", kind)
            put("p_summary", summary)
            put("p_author", author)
            put("p_author_id", authorId)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = rpc("airport_add", payload) ?: return null
        val newId = runCatching {
            json.parseToJsonElement(text).jsonObject["id"]?.jsonPrimitive?.longOrNull
        }.getOrNull()
        // 刚提交的机场立刻在 `airports_visible` 里，读路径仍优先走边缘投影；写后作废旧缓存。
        if (newId != null) invalidateAirportSnapshot()
        return newId
    }

    /** 认同 / 不认同一条机场，回答投完之后的三个数。 */
    suspend fun voteAirport(id: Long, voter: String, agree: Boolean): AirportVoteResult? {
        if (id <= 0L) return null
        val proof = callerToken()
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `airport_vote` 现在整体 402，票写不进去。
        // 只发 `p_id` / `p_agree`——`p_voter` / `p_token` 边缘不看，人按请求头认。回包
        // `{agrees,disagrees,mine,approved}` 与 RPC 同一形状，所以读法与下面那支一样。
        if (EDGE_WRITE_ENABLED) {
            val edgePayload = buildJsonObject {
                put("p_id", id)
                put("p_agree", agree)
            }.toString()
            val edgeAnswer = edgeWrite.postJson("/api/v1/airport-votes", edgePayload, proof)
                ?.let { text ->
                    runCatching {
                        val o = json.parseToJsonElement(text).jsonObject
                        AirportVoteResult(
                            agrees = o["agrees"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                            disagrees = o["disagrees"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                            mine = o["mine"]?.jsonPrimitive?.booleanOrNull,
                            approved = o["approved"]?.jsonPrimitive?.booleanOrNull == true,
                        )
                    }.getOrNull()
                }
            if (edgeAnswer != null) {
                // 与下面成功那一支同一个副作用：机场快照里没有 `mine`，按钮亮不亮全靠它。
                MySnapshotVotes.markAirportVote(voter, id, edgeAnswer.mine ?: agree)
                invalidateAirportSnapshot()
                return edgeAnswer
            }
        }
        val payload = buildJsonObject {
            put("p_id", id)
            put("p_voter", voter)
            put("p_agree", agree)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = rpc("airport_vote", payload) ?: return null
        val answer = runCatching {
            val o = json.parseToJsonElement(text).jsonObject
            AirportVoteResult(
                agrees = o["agrees"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                disagrees = o["disagrees"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                mine = o["mine"]?.jsonPrimitive?.booleanOrNull,
                // 老后端没有这个键：false 就是"没结算"，与它现在的行为一致。
                approved = o["approved"]?.jsonPrimitive?.booleanOrNull == true,
            )
        }.getOrNull() ?: return null
        // 服务端真的收下了这一票，才在本机记一笔：机场快照里没有 `mine`，按钮亮不亮全靠它
        // （[MySnapshotVotes]）。失败（text 为 null、或者回包解析不动）一个字节都不写——把没投上的
        // 一票记成投过，比不记更糟。
        MySnapshotVotes.markAirportVote(voter, id, answer.mine ?: agree)
        invalidateAirportSnapshot()
        return answer
    }

    /** 给一条机场打 1–5 星，回答新的平均分。重复打分是改分。 */
    suspend fun rateAirport(id: Long, voter: String, stars: Int): AirportRatingResult? {
        if (id <= 0L) return null
        val proof = callerToken()
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `airport_rate` 现在整体 402，分打不进去。
        // 只发 `p_id` / `p_stars`；回包 `{stars,rating_count,my_stars}` 与 RPC 同一形状，读法照抄下面那支。
        if (EDGE_WRITE_ENABLED) {
            val edgePayload = buildJsonObject {
                put("p_id", id)
                put("p_stars", stars)
            }.toString()
            val edgeAnswer = edgeWrite.postJson("/api/v1/airport-ratings", edgePayload, proof)
                ?.let { text ->
                    runCatching {
                        val o = json.parseToJsonElement(text).jsonObject
                        AirportRatingResult(
                            stars = o["stars"]?.jsonPrimitive?.doubleOrNull?.toFloat() ?: 0f,
                            ratingCount = o["rating_count"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                            myStars = o["my_stars"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                        )
                    }.getOrNull()
                }
            if (edgeAnswer != null) {
                // 与下面成功那一支同一个副作用：本机记一笔，快照路径上星数才亮着。
                MySnapshotVotes.markAirportStars(voter, id, edgeAnswer.myStars.takeIf { it in 1..5 } ?: stars)
                invalidateAirportSnapshot()
                return edgeAnswer
            }
        }
        val payload = buildJsonObject {
            put("p_id", id)
            put("p_voter", voter)
            put("p_stars", stars)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = rpc("airport_rate", payload) ?: return null
        val answer = runCatching {
            val o = json.parseToJsonElement(text).jsonObject
            AirportRatingResult(
                stars = o["stars"]?.jsonPrimitive?.doubleOrNull?.toFloat() ?: 0f,
                ratingCount = o["rating_count"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                myStars = o["my_stars"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            )
        }.getOrNull() ?: return null
        // 同 [voteAirport]：服务端收下了才记。`my_stars` 缺格（老后端）时用这次提交的星数，
        // 那正是服务端刚接受的值；越界的星数 [MySnapshotVotes.markAirportStars] 自己会丢掉。
        MySnapshotVotes.markAirportStars(voter, id, answer.myStars.takeIf { it in 1..5 } ?: stars)
        invalidateAirportSnapshot()
        return answer
    }

    /**
     * 一条机场的订阅链接。没投过票也没打过分的身份拿不到：答案里 `unlocked` 是 false，链接是空串。
     *
     * 后端还没这个函数时同样返回 null，页面就说「暂时取不到」。
     */
    suspend fun airportSubscription(id: Long, voter: String): AirportSubscription? {
        if (id <= 0L) return null
        val proof = callerToken()
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `airport_subscription` 现在整体 402，取不出链接。
        // 回包 `{unlocked, subscribe_url}`。**`subscribe_url` 是空串也算成功**：投影里没有这一列的老条目
        // 边缘就回空串，那不是失败——为了一个空串退回 402 的 Supabase，只会多等一次超时。
        if (EDGE_WRITE_ENABLED) {
            val edgePayload = buildJsonObject { put("p_id", id) }.toString()
            val edgeAnswer = edgeWrite.postJson("/api/v1/airport-subscriptions", edgePayload, proof)
                ?.let { text ->
                    runCatching {
                        val o = json.parseToJsonElement(text).jsonObject
                        AirportSubscription(
                            unlocked = o["unlocked"]?.jsonPrimitive?.booleanOrNull == true,
                            subscribeUrl = o["subscribe_url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        )
                    }.getOrNull()
                }
            if (edgeAnswer != null) return edgeAnswer
        }
        val payload = buildJsonObject {
            put("p_id", id)
            put("p_voter", voter)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = rpc("airport_subscription", payload) ?: return null
        return runCatching {
            val o = json.parseToJsonElement(text).jsonObject
            AirportSubscription(
                unlocked = o["unlocked"]?.jsonPrimitive?.booleanOrNull == true,
                subscribeUrl = o["subscribe_url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }.getOrNull()
    }

    // ---------------------------------------------------------------- 众筹机场（合买）

    /**
     * 众筹列表，征集中、快凑够的在前。
     *
     * null 表示这一次没拿到（网络没通，或后端还没这张表）：页面说「还没拉到」，而不是
     * 「一条都没有」——后者会让人以为这个功能坏了。
     *
     * 「这一团我认过没有 / 是不是我发起的」同样两个来源：后端 `crowd_airports` 按 token 现算
     * （有答案就以它为准），本机记的那几笔（[MySnapshotVotes]）补快照与离线那几条路。没有记录时
     * 保持 `pledged = false`、`mine = false`（= 不知道，界面上就是没认过、按钮还在），
     * **不**编一个「我明确没认过」出来。
     */
    suspend fun crowdAirports(viewer: String = ""): List<CrowdAirport>? {
        // 与 [airports] 同一套顺序与同一套「拿不到就退原路」：快照给不出任何一条时照旧问后端。
        // 写后仍优先读边缘：`crowd_airports_visible` 已把本机写入并集进来，写窗口不再绕开投影。
        if (CROWD_AIRPORT_SNAPSHOT_READ_ENABLED) {
            // 众筹列表以 CF/D1 为准：每次都先问边缘，5 分钟缓存只在边缘不可用时兜底。
            // 以前这里会直接返回本机缓存，后台清理了探针/示例后客户端仍会继续显示旧的。
            // 出口同样先过 [overlayMyCrowdVotes]：投影里没有「认没认过、是不是我发起的」。
            when (val edge = edgeCrowdAirportSnapshot.refreshResult(limit = SNAPSHOT_PAGE_LIMIT)) {
                is SnapshotRefreshResult.Success -> {
                    // 边缘整轮成功（包括空列表）就是答案，不再回落后端 / 离线快照链。
                    crowdSnapshotReadAt = currentTimeMillis()
                    markAnswered()
                    return overlayMyCrowdVotes(viewer, edge.rows)
                }
                SnapshotRefreshResult.Unavailable -> Unit
            }
            edgeCrowdAirportSnapshot.cached()?.takeIf { it.isNotEmpty() }?.let { cached ->
                markAnswered()
                return overlayMyCrowdVotes(viewer, cached)
            }
        }
        val proof = callerToken()
        val body = buildJsonObject {
            put("p_viewer", viewer)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = rpc("crowd_airports", body)
        if (text != null) {
            return runCatching {
                json.parseToJsonElement(text).jsonArray.map { element -> parseCrowdAirport(element) }
            }.getOrNull()
        }
        // 离线那几份快照也没有这两格：本机记过的照样叠上去，自己认过的团还在。
        return overlayMyCrowdVotes(viewer, crowdAirportSnapshot(viewer))
    }

    /**
     * 发起一团众筹：同一家、同一个发起人再发一次是改，不是又挂一团（后端保证）。
     *
     * [share] 是原文（`¥18 / 人 / 季`），后端只截长度、不算汇率；[target] 是凑够几个人开团。
     */
    suspend fun addCrowdAirport(
        name: String,
        url: String = "",
        share: String = "",
        summary: String = "",
        target: Int = 10,
        author: String = "",
        authorId: String = "",
        /** 周期：`month` / `quarter` / `half` / `year` / `once`；空串 = 不填。 */
        period: String = "",
        /** 整单总价；null = 只贴人均。 */
        total: Double? = null,
        /** 发车细节：几号开、怎么分、谁收钱。 */
        details: String = "",
        /** 顺手在我们这边建一个合买群（发起人自动在群里，认筹的人后端会拉进来）。 */
        makeGroup: Boolean = true,
    ): Long? {
        if (name.isBlank()) return null
        val proof = callerToken()
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `crowd_airport_add` 现在整体 402，一团也发不出去。
        // 参数名照客户端本来在发的 `p_*`。回包 `{"id":n,"group_id":null}`——`group_id` 恒为 null 是**如实**
        // 的：合买群在聊天域，不在 D1，这里不编一个出来，客户端原本就只读 `id`。
        if (EDGE_WRITE_ENABLED) {
            val edgePayload = buildJsonObject {
                put("p_name", name)
                put("p_url", url)
                put("p_share", share)
                put("p_summary", summary)
                put("p_target", target.coerceIn(1, 999))
                put("p_author", author)
                put("p_author_id", authorId)
                put("p_period", period)
                if (total != null) put("p_total", total)
                put("p_details", details)
                put("p_make_group", makeGroup)
            }.toString()
            val edgeId = edgeWrite.postJson("/api/v1/crowd-airports", edgePayload, proof)
                ?.let { text ->
                    runCatching {
                        json.parseToJsonElement(text).jsonObject["id"]?.jsonPrimitive?.longOrNull
                    }.getOrNull()
                }
            if (edgeId != null && edgeId > 0L) {
                // 与下面成功那一支同样的本机记录：投影里没有「这团是我发起的」。
                MySnapshotVotes.markCrowdCreated(authorId, edgeId)
                invalidateCrowdSnapshot()
                return edgeId
            }
        }
        val payload = buildJsonObject {
            put("p_name", name)
            put("p_url", url)
            put("p_share", share)
            put("p_summary", summary)
            put("p_target", target.coerceIn(1, 999))
            put("p_author", author)
            put("p_author_id", authorId)
            put("p_period", period)
            if (total != null) put("p_total", total)
            put("p_details", details)
            put("p_make_group", makeGroup)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = rpc("crowd_airport_add", payload) ?: return null
        val newId = runCatching {
            json.parseToJsonElement(text).jsonObject["id"]?.jsonPrimitive?.longOrNull
        }.getOrNull()
        // 发起成功才记「这团是我发起的」：众筹投影里 `mine` 那一格决定还给不给认筹按钮
        // （`CrowdAirport.joinable`），少了它，自己发的团在快照路径上会显示成可以认筹。
        if (newId != null) {
            MySnapshotVotes.markCrowdCreated(authorId, newId)
            // 新团立刻在 `crowd_airports_visible` 里，读路径仍优先走边缘投影；写后作废旧缓存。
            invalidateCrowdSnapshot()
        }
        return newId
    }

    /**
     * 认筹一团：同一个身份重复点是一次，不是叠加（后端主键保证）。
     *
     * 拒绝（已关闭、自己发起的、不存在）不是网络失败，后端把理由写在 [lastError] 里。
     */
    suspend fun pledgeCrowdAirport(id: Long, owner: String = ""): CrowdPledgeResult? {
        if (id <= 0L) return null
        val proof = callerToken()
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `crowd_airport_pledge` 现在整体 402，认不了筹。
        // 只发 `p_id`。回包 `{joined,target,status,pledged,group_id}`，读法与下面那支一样；
        // 被拒（已关闭 / 自己发起的 / 不存在）答案是 `pledged: false`，那不是网络失败，照样返回。
        if (EDGE_WRITE_ENABLED) {
            val edgePayload = buildJsonObject { put("p_id", id) }.toString()
            val edgeAnswer = edgeWrite.postJson("/api/v1/crowd-airport-pledges", edgePayload, proof)
                ?.let { text ->
                    runCatching {
                        val o = json.parseToJsonElement(text).jsonObject
                        CrowdPledgeResult(
                            joined = o["joined"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                            target = o["target"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                            status = o["status"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "open" },
                            pledged = o["pledged"]?.jsonPrimitive?.booleanOrNull == true,
                            groupId = o["group_id"]?.jsonPrimitive?.longOrNull,
                        )
                    }.getOrNull()
                }
            if (edgeAnswer != null) {
                // 与下面成功那一支一样：只记「认上了」，被拒的那一笔不写成本机认过。
                if (edgeAnswer.pledged) {
                    MySnapshotVotes.markCrowdPledge(owner, id)
                    invalidateCrowdSnapshot()
                }
                return edgeAnswer
            }
        }
        val payload = buildJsonObject {
            put("p_id", id)
            put("p_owner", owner)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = rpc("crowd_airport_pledge", payload) ?: return null
        val answer = runCatching {
            val o = json.parseToJsonElement(text).jsonObject
            CrowdPledgeResult(
                joined = o["joined"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                target = o["target"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                status = o["status"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "open" },
                pledged = o["pledged"]?.jsonPrimitive?.booleanOrNull == true,
                groupId = o["group_id"]?.jsonPrimitive?.longOrNull,
            )
        }.getOrNull() ?: return null
        // 后端明确答了「认上了」才记：被拒（已关闭 / 自己发起的 / 不存在）时它答 pledged = false，
        // 那一笔不能写成本机认过（[MySnapshotVotes] 只有「认过」一种值）。
        if (answer.pledged) {
            MySnapshotVotes.markCrowdPledge(owner, id)
            invalidateCrowdSnapshot()
        }
        return answer
    }

    /** 一行众筹；字段缺了就退回默认值，老回答仍然画得出来。 */
    private fun parseCrowdAirport(element: kotlinx.serialization.json.JsonElement): CrowdAirport {
        val o = element.jsonObject
        return CrowdAirport(
            id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
            name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            url = o["url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            share = o["share"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            summary = o["summary"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            author = o["author"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            authorId = o["author_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            createdAt = o["created_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            target = o["target"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            joined = o["joined"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            status = o["status"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "open" },
            pledged = o["pledged"]?.jsonPrimitive?.booleanOrNull == true,
            mine = o["mine"]?.jsonPrimitive?.booleanOrNull == true,
            period = o["period"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            groupTotal = o["total_price"]?.jsonPrimitive?.doubleOrNull,
            details = o["details"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            groupId = o["group_id"]?.jsonPrimitive?.longOrNull,
        )
    }

    /**
     * 一条机场下面的评论，最新在前。[viewer] 决定哪些心是点亮的。
     *
     * **先读边缘**（`GET /api/v1/comments?kind=airport&target=<id>`，见 [CommentEdgeRead]）：机场
     * 评论以前只走 `airport_comments_for`，Supabase 402 之后那一条答不上来，机场详情页的评论区
     * 于是永远是空的。边缘那份影子表一直是同一张 `comments` 表的拷贝，读回来的字段与
     * [parseComments] 吃的完全一样，所以不再分叉。
     *
     * 后面那两条回退原样保留：边缘没答（503 not_ready / 超时 / 连不上）时仍先问机场专用的
     * `airport_comments_for`（它只收一个 id，客户端不必拼 `kind`），后端还没有这个函数时退回通用的
     * `comments_for('airport', id)`。三条都没有才给空表 —— 一个老后端 / 边缘没就绪的机场页面因此是
     * 「还没有人评论」，而不是报错。
     */
    suspend fun airportComments(airportId: Long, viewer: String = ""): List<PlanComment> {
        if (airportId <= 0L) return emptyList()
        // 边缘那一支的缓存键与 `commentsFor` 同一套（按 kind + target + viewer 隔离），
        // 空列表不落盘：一次空的 200 可能只是「这一屏确实还没有评论」。
        if (COMMENT_EDGE_READ_ENABLED) {
            val proof = callerToken()
            commentEdgeRead.comments(
                COMMENT_KIND_AIRPORT, airportId.toString(), COMMENT_EDGE_READ_LIMIT, viewer = viewer, token = proof,
            )
                ?.let { edge ->
                    markAnswered()
                    commentDiskCacheKeyFor(COMMENT_KIND_AIRPORT, airportId.toString(), viewer, proof)?.let { cacheKey ->
                        if (edge.isEmpty()) {
                            ScreenCache.remove(cacheKey)
                        } else {
                            ScreenCache.put(cacheKey, edge)
                        }
                    }
                    return edge
                }
        }
        rpc("airport_comments_for", buildJsonObject { put("p_id", airportId) }.toString())
            ?.let { text -> return parseComments(text) }
        if (!functionMissing) return emptyList()
        return commentsFor(COMMENT_KIND_AIRPORT, airportId.toString(), viewer)
    }

    /**
     * 机场评论总数（收藏更新检测用）：读不到返回 null，空线程才是 0。
     *
     * 与 [appCommentCount] 同一个思路：自己按「边缘 → airport_comments_for → comments_for」
     * 读，返回 null 就判失败，不去看调用结束后的共享 lastError。
     */
    suspend fun airportCommentCount(airportId: Long, viewer: String = "", fresh: Boolean = false): Int? {
        if (airportId <= 0L) return null
        if (COMMENT_EDGE_READ_ENABLED) {
            val proof = callerToken()
            commentEdgeRead.comments(
                kind = COMMENT_KIND_AIRPORT,
                target = airportId.toString(),
                limit = COMMENT_EDGE_READ_LIMIT,
                viewer = viewer,
                token = proof,
                fresh = fresh,
            )?.let { edge ->
                markAnswered()
                return edge.size
            }
        }
        rpc("airport_comments_for", buildJsonObject { put("p_id", airportId) }.toString())
            ?.let { text -> return parseComments(text).size }
        if (!functionMissing) return null
        val body = buildJsonObject {
            put("p_kind", COMMENT_KIND_AIRPORT)
            put("p_target", airportId.toString())
            put("p_voter", viewer)
        }.toString()
        rpc("comments_for", body)?.let { text -> return parseComments(text).size }
        return null
    }

    /**
     * 在一条机场下面发一条评论 / 一条回复，回答它的 id；null 表示后端没接。
     *
     * 身份与其它写函数一致：认出来的身份优先，认不出来才用自报号码；名字空着时后端按 `#编号`
     * 补一个，读的人至少看得出这是两个人。
     */
    suspend fun commentOnAirport(
        airportId: Long,
        body: String,
        author: String,
        authorId: String = "",
        replyTo: Long = 0L,
        deviceModel: String = "",
        systemName: String = "",
    ): Long? {
        if (airportId <= 0L || body.isBlank()) return null
        val proof = callerToken()
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `airport_comment_add` 现在整体 402，评论发不出去。
        // `p_target` 照旧发字符串 id，`p_author` 只是署名（认人仍看请求头 token）。回**裸数字**评论 id，
        // 与 RPC 同一个读法；解析不动 / 不是正数就往下面那条走。`p_author_id` 不发——边缘忽略它。
        if (EDGE_WRITE_ENABLED) {
            val edgePayload = buildJsonObject {
                put("p_target", airportId.toString())
                put("p_body", body)
                put("p_author", author)
                put("p_model", deviceModel)
                put("p_system", systemName)
                if (replyTo > 0L) put("p_parent", replyTo)
            }.toString()
            val edgeId = edgeWrite.postJson("/api/v1/airport-comments", edgePayload, proof)
                ?.let { text -> runCatching { json.parseToJsonElement(text).jsonPrimitive.longOrNull }.getOrNull() }
                ?.takeIf { it > 0L }
            if (edgeId != null) {
                // 刚发的评论只在 D1 本地行里；不清内存/磁盘缓存，重读还是旧列表，界面上就像没发出去。
                commentEdgeRead.invalidate(COMMENT_KIND_AIRPORT, airportId.toString())
                dropSnapshotCaches()
                return edgeId
            }
        }
        val payload = buildJsonObject {
            put("p_target", airportId.toString())
            put("p_body", body)
            put("p_author", author)
            put("p_author_id", authorId)
            put("p_model", deviceModel)
            put("p_system", systemName)
            if (replyTo > 0L) put("p_parent", replyTo)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        rpc("airport_comment_add", payload)?.let { text ->
            val id = runCatching { json.parseToJsonElement(text).jsonPrimitive.longOrNull }.getOrNull()
            if (id != null) {
                commentEdgeRead.invalidate(COMMENT_KIND_AIRPORT, airportId.toString())
                dropSnapshotCaches()
            }
            return id
        }
        if (!functionMissing) return null
        // 后端还没有机场专用的写函数：走通用的那条，kind 由这里写死，机场页面因此照样能发。
        return comment(
            kind = COMMENT_KIND_AIRPORT,
            target = airportId.toString(),
            body = body,
            author = author,
            authorId = authorId,
            replyTo = replyTo,
            deviceModel = deviceModel,
            systemName = systemName,
        )
    }

    // ---------------------------------------------------------------- 积分（签到 + 商城）

    /** 这个身份的钱包：余额、今天签到了没有、连签几天。 */
    suspend fun pointsAccount(owner: String = ""): PointsAccount? {
        val proof = callerToken()
        val payload = buildJsonObject {
            put("p_owner", owner)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = rpc("points_account", payload) ?: return null
        return runCatching {
            val o = json.parseToJsonElement(text).jsonObject
            PointsAccount(
                owner = o["owner"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                balance = o["balance"]?.jsonPrimitive?.longOrNull ?: 0L,
                earned = o["earned"]?.jsonPrimitive?.longOrNull ?: 0L,
                spent = o["spent"]?.jsonPrimitive?.longOrNull ?: 0L,
                day = o["day"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                reward = o["reward"]?.jsonPrimitive?.longOrNull?.toInt()
                    ?: PointsAccount.DEFAULT_CHECK_IN_REWARD,
                checkedInToday = o["checked_in_today"]?.jsonPrimitive?.booleanOrNull == true,
                streak = o["streak"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                todayPoints = o["today_points"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            )
        }.getOrNull()
    }

    /**
     * 今天的签到。一天只加一次分：同一天再调只回答 `already` = true，页面刷新不会刷分。
     * 认不出身份时后端返回 null，这里也返回 null。
     */
    suspend fun checkIn(owner: String = ""): CheckInResult? {
        val proof = callerToken()
        val payload = buildJsonObject {
            put("p_owner", owner)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = rpc("points_check_in", payload) ?: return null
        return runCatching {
            val o = json.parseToJsonElement(text).jsonObject
            CheckInResult(
                awarded = o["awarded"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                balance = o["balance"]?.jsonPrimitive?.longOrNull ?: 0L,
                already = o["already"]?.jsonPrimitive?.booleanOrNull == true,
                reward = o["reward"]?.jsonPrimitive?.longOrNull?.toInt()
                    ?: PointsAccount.DEFAULT_CHECK_IN_REWARD,
                day = o["day"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }.getOrNull()
    }

    /** 货架 + 我的余额。交付内容不在这份答案里，只有兑换成功那一次才给。 */
    suspend fun pointShelf(owner: String = ""): PointShelf? {
        val proof = callerToken()
        val payload = buildJsonObject {
            put("p_owner", owner)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = rpc("point_offers", payload) ?: return null
        return runCatching {
            val o = json.parseToJsonElement(text).jsonObject
            PointShelf(
                balance = o["balance"]?.jsonPrimitive?.longOrNull ?: 0L,
                offers = o["offers"]?.jsonArray?.map(::parsePointOffer).orEmpty(),
            )
        }.getOrNull()
    }

    /**
     * 挂一件商品。发布不花分，花分的是兑换它的人——这样「发东西赚分」不用先有本钱。
     *
     * [deliverable] 是兑换成功后交给买家的东西（邀请码、订阅链接、一段配置），列表和别人的
     * 查询都看不到它。
     */
    suspend fun publishPointOffer(
        title: String,
        detail: String = "",
        price: Int = 10,
        stock: Int = 1,
        kind: String = "airport",
        deliverable: String = "",
        owner: String = "",
        ownerId: String = "",
    ): Long? {
        if (title.isBlank()) return null
        val proof = callerToken()
        val payload = buildJsonObject {
            put("p_title", title)
            put("p_detail", detail)
            put("p_price", price)
            put("p_stock", stock)
            put("p_kind", kind)
            put("p_deliverable", deliverable)
            put("p_owner", owner)
            put("p_owner_id", ownerId)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = rpc("point_offer_publish", payload) ?: return null
        return runCatching {
            json.parseToJsonElement(text).jsonObject["id"]?.jsonPrimitive?.longOrNull
        }.getOrNull()
    }

    /**
     * 用积分换一件商品：买家的分当场扣、卖家的分当场到账、库存减一。
     *
     * 拒绝（分不够、卖完了、自己挂的、已下架）不是网络失败，后端把理由写在 `error` 里，这里
     * 原样带回来给页面显示。
     */
    suspend fun redeemPointOffer(id: Long, owner: String = ""): PointRedeemResult? {
        if (id <= 0L) return null
        val proof = callerToken()
        val payload = buildJsonObject {
            put("p_offer_id", id)
            put("p_owner", owner)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = rpc("point_offer_redeem", payload) ?: return null
        return runCatching {
            val o = json.parseToJsonElement(text).jsonObject
            PointRedeemResult(
                ok = o["ok"]?.jsonPrimitive?.booleanOrNull == true,
                balance = o["balance"]?.jsonPrimitive?.longOrNull ?: 0L,
                deliverable = o["deliverable"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                title = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                price = o["price"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                orderId = o["order_id"]?.jsonPrimitive?.longOrNull ?: 0L,
                error = o["error"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }.getOrNull()
    }

    /** 我兑换过的东西，交付内容只发给买的人。失败时是空表，不是 null：这一块没有东西也是答案。 */
    suspend fun myPointOrders(owner: String = ""): List<PointOrder> {
        val proof = callerToken()
        val payload = buildJsonObject {
            put("p_owner", owner)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = rpc("point_orders", payload) ?: return emptyList()
        return runCatching {
            json.parseToJsonElement(text).jsonArray.map { element ->
                val o = element.jsonObject
                PointOrder(
                    id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
                    offerId = o["offer_id"]?.jsonPrimitive?.longOrNull ?: 0L,
                    title = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    price = o["price"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                    sellerId = o["seller_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    seller = o["seller"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    deliverable = o["deliverable"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    createdAt = o["created_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
            }
        }.getOrDefault(emptyList())
    }

    /** 我的积分流水，最近的在前。 */
    suspend fun pointsLedger(owner: String = ""): List<PointLedgerEntry> {
        val proof = callerToken()
        val payload = buildJsonObject {
            put("p_owner", owner)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = rpc("points_ledger", payload) ?: return emptyList()
        return runCatching {
            json.parseToJsonElement(text).jsonArray.map { element ->
                val o = element.jsonObject
                PointLedgerEntry(
                    id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
                    delta = o["delta"]?.jsonPrimitive?.longOrNull ?: 0L,
                    reason = o["reason"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    ref = o["ref"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    createdAt = o["created_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
            }
        }.getOrDefault(emptyList())
    }

    /** 一行机场；字段缺了就退回默认值，老回答仍然画得出来。 */
    private fun parseAirport(element: kotlinx.serialization.json.JsonElement): CommunityAirport {
        val o = element.jsonObject
        return CommunityAirport(
            id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
            name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            kind = o["kind"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "airport" },
            url = o["url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            summary = o["summary"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            author = o["author"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            authorId = o["author_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            createdAt = o["created_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            agrees = o["agrees"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            disagrees = o["disagrees"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            mine = o["mine"]?.jsonPrimitive?.booleanOrNull,
            stars = o["stars"]?.jsonPrimitive?.doubleOrNull?.toFloat() ?: 0f,
            ratingCount = o["rating_count"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            myStars = o["my_stars"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            hasSubscription = o["has_subscription"]?.jsonPrimitive?.booleanOrNull == true,
            // 老后端没有这一格：false = 还在候选池里，正好是它当时的样子（两格画的是同一份）。
            approved = o["approved"]?.jsonPrimitive?.booleanOrNull == true,
            detail = parseAirportDetail(o["detail"]),
        )
    }

    /** 列表回答里那一格 `detail`；老回答没有它，就是空详情（卡片照样画得出来）。 */
    private fun parseAirportDetail(element: kotlinx.serialization.json.JsonElement?): AirportDetail {
        if (element == null) return AirportDetail()
        val o = runCatching { element.jsonObject }.getOrNull() ?: return AirportDetail()
        fun text(key: String): String = o[key]?.jsonPrimitive?.contentOrNull.orEmpty()
        return AirportDetail(
            price = text("price"),
            traffic = text("traffic"),
            speed = text("speed"),
            devices = text("devices"),
            protocols = text("protocols"),
            note = text("note"),
        )
    }

    /** 货架上的一件商品。 */
    private fun parsePointOffer(element: kotlinx.serialization.json.JsonElement): PointOffer {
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
            createdAt = o["created_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }

    /**
     * 服务端按账号存着的互动已读游标（GET /api/v1/inbox-seen）。
     *
     * 卸载重装 / 清应用数据 / 换设备后本机那份游标没了，靠这里把四栏读到的位置接回来，
     * 历史通知不再重新算成未读。返回编码后的四栏位置；没读过或这次没取到都答 null。
     */
    suspend fun inboxSeen(token: String = ""): String? {
        val proof = token.trim().ifEmpty { callerToken() }
        if (proof.isEmpty()) return null
        val text = edgeGet(
            path = "/api/v1/inbox-seen",
            query = emptyList(),
            token = proof,
        ) ?: return null
        val seen = runCatching {
            json.parseToJsonElement(text).jsonObject["seen"] as? JsonObject
        }.getOrNull() ?: return null
        val cursors = InboxCursors.ofMap(
            seen.mapNotNull { (kind, value) ->
                val stamp = value.jsonPrimitive.contentOrNull.orEmpty()
                kind.takeIf { stamp.isNotEmpty() }?.let { it to stamp }
            }.toMap(),
        )
        return cursors.encode().takeIf { it.isNotEmpty() }
    }

    /**
     * 把本机推进过的四栏游标写回服务端（POST `/api/v1/inbox-seen`）。
     *
     * 服务端只往前推（每栏取更晚的），所以重复写不会让位置倒退。写失败答 false，下次推进再写；
     * 这一步只备份已读位置，失败的后果只是下次重装还会把那些通知算成未读。
     */
    suspend fun inboxSeenMark(token: String, seenAt: String): Boolean {
        val proof = token.trim().ifEmpty { callerToken() }
        val cursors = InboxCursors.decode(seenAt)
        if (proof.isEmpty() || cursors.isBlank) return false
        val seen = buildJsonObject {
            InboxKind.entries.forEach { kind ->
                // 边缘只收 27 位规范戳（与 inboxSummary 发送的查询参数同一套归一化）。
                // 本机旧版本可能存着 24 位毫秒戳：不归一化会被 400 拒掉整单，四栏都写不进去。
                canonicalEdgeStamp(cursors[kind])?.let { put(kind.wire, it) }
            }
        }
        if (seen.isEmpty()) return false
        val body = buildJsonObject { put("seen", seen) }.toString()
        val text = edgeWrite.postJson("/api/v1/inbox-seen", body, proof) ?: return false
        return runCatching {
            json.parseToJsonElement(text).jsonObject["ok"]?.jsonPrimitive?.booleanOrNull == true
        }.getOrDefault(false)
    }

    /**
     * What is waiting for [owner] since [seenAt]: four counts, the newest comment id and the four
     * read positions this answer moved to, as one cheap call.
     *
     * This is what the red dot is drawn from, and it is counted **per tab**: [seenAt] is the four
     * positions in encoded form ([InboxCursors.encode] — a plain instant still reads as all four, so
     * an old stored value keeps working), and each count comes back as "newer than that tab's own
     * position". Empty = everything ever, for a tab that has never been read.
     *
     * [InboxSummary.checkedAt] carries the positions back in the same encoded form: the tabs whose
     * rows were served by [inboxPage] have moved to those rows, the tabs that answered 0 have moved
     * to the instant the backend counted at, and a tab that still has news the reader was not shown
     * stays exactly where it was. That is how reading one tab stops clearing the others.
     *
     * An older backend has no per-kind function at all, so this falls back to `inbox_summary` there:
     * four counts off one cursor, and all four positions move together — exactly today's behaviour.
     *
     * ## 「读到哪儿了」：本机一份 + 账号名下一份（2026-12-24 起）
     *
     * 以前游标只存在本机、完全不回写：卸载重装或清应用数据后本机那份没了，整段历史通知会被
     * 重新算成未读。现在边缘的 `inbox_seen_kinds` 按账号存四栏位置，摘要查询按
     * 「请求带来的 ∪ 服务端存着的」每栏取更晚的算；回写走 [inboxSeenMark]，只在真的读出新位置时
     * 发生（以及启动时对账一次）。
     *
     * **摘要查询本身仍然不写**：2026-11-26 那次 24 小时 44,941 次计数 → 40,932 次
     * `inbox_seen_mark` 的教训是「查未读」不能和「写游标」1:1。别把写回放回这里。
     */
    suspend fun inboxSummary(owner: String, token: String = "", seenAt: String = ""): InboxSummary? {
        if (owner.isEmpty() && token.isEmpty()) return null
        markAnswered()
        val proof = token.trim().ifEmpty { callerToken() }
        if (proof.isEmpty()) return null
        val held = InboxCursors.decode(seenAt)
        val edgeCursors = InboxKind.entries.mapNotNull { kind ->
            canonicalEdgeStamp(held[kind])?.let { "seen_${kind.wire}" to it }
        }
        val text = edgeGet(
            path = "/api/v1/inbox-summary",
            query = edgeCursors,
            token = proof,
        ) ?: return null
        val served = if (servedOwner == owner) servedSinceCount else emptyMap()
        val summary = parseKindSummary(text, held, served)?.first ?: return null
        markAnswered()
        return summary
    }

    /** One answer of `inbox_summary_kinds`, with the positions the four tabs now stand at. */
    private fun parseKindSummary(
        text: String,
        held: InboxCursors,
        served: Map<InboxKind, String>,
    ): Pair<InboxSummary, InboxCursors>? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        require(listOf("replies", "plan_comments", "comment_hearts", "plan_hearts").all {
            o[it]?.jsonPrimitive?.intOrNull?.let { count -> count >= 0 } == true
        })
        val counts = mapOf(
            InboxKind.REPLY to (o["replies"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0),
            InboxKind.PLAN_COMMENT to (o["plan_comments"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0),
            InboxKind.COMMENT_HEART to (o["comment_hearts"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0),
            InboxKind.PLAN_HEART to (o["plan_hearts"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0),
        )
        // The backend answers the position it actually counted from, which may be the one it has
        // stored for this identity rather than the one just sent — a reinstall gets the old phone's
        // positions that way, without asking for them separately.
        var base = held
        (o["seen"] as? JsonObject)?.forEach { (name, value) ->
            val kind = InboxKind.entries.firstOrNull { it.wire == name } ?: return@forEach
            base = base.with(kind, value.jsonPrimitive.contentOrNull.orEmpty())
        }
        val next = base.afterCounting(counts, served, o["checked_at"]?.jsonPrimitive?.contentOrNull.orEmpty())
        InboxSummary(
            replies = counts.getValue(InboxKind.REPLY),
            planComments = counts.getValue(InboxKind.PLAN_COMMENT),
            commentHearts = counts.getValue(InboxKind.COMMENT_HEART),
            planHearts = counts.getValue(InboxKind.PLAN_HEART),
            newestCommentId = o["newest_comment_id"]?.jsonPrimitive?.longOrNull ?: 0L,
            checkedAt = next.encode(),
        ) to next
    }.getOrNull()

    /** One answer of the old `inbox_summary`: one cursor for the lot, as that deployment means it. */
    private fun parseSummary(text: String): InboxSummary? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        InboxSummary(
            replies = o["replies"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            planComments = o["plan_comments"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            commentHearts = o["comment_hearts"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            planHearts = o["plan_hearts"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            newestCommentId = o["newest_comment_id"]?.jsonPrimitive?.longOrNull ?: 0L,
            // All four at one instant: an old backend has nothing finer to say, and its old app
            // cleared every tab at once anyway.
            checkedAt = InboxCursors.of(o["checked_at"]?.jsonPrimitive?.contentOrNull.orEmpty()).encode(),
        )
    }.getOrNull()
}

@Suppress("unused")
private fun JsonObject.text(key: String): String = this[key]?.jsonPrimitive?.contentOrNull.orEmpty()

/**
 * 两个 ROM 名算不算「一家人」——用于 [PlanRepository.plansFor] 的本地筛选。
 *
 * **为什么不要求字面相等**：OPPO / realme / 一加 那几个系统属性
 * （`ro.build.version.realmeui`、`ro.build.version.oplusrom`、`ro.build.version.opporom`）
 * 在同一台机器上**有时读得到、有时读不到**，读不到就落到下一个键。于是同一台真我 Neo8
 * 昨天上报 `realmeui 7`、今天上报 `coloros 17`（2026-11-27 实测，同一个人同一条方案列表）。
 * 拿 ROM 名做硬过滤，用户就会「今天提交的方案今天看不见」。
 *
 * 分组依据是**底座相同**（同一套系统属性、同一批系统包），不是营销名：
 *
 * - `realmeui` / `coloros` / `oxygenos`：都是 ColorOS 底座，OPPO / realme / 一加 三家共用
 * - `hyperos` / `miui`：小米，后者是前者的前身
 * - `oneui` / `magicos` / `emui` / `harmonyos`：华为系与三星各自独立
 * - 其余（`stock`、`funtouch`、`originos`、`flyme`、`myos`…）：只认同名
 *
 * `stock`（原生 Android）**不跟任何一家合并**：一台刷了原生系统的 realme，它的「能卸哪些」
 * 与 ColorOS 上的答案不是一回事。
 */
private fun sameRomFamily(a: String, b: String): Boolean {
    if (a.equals(b, ignoreCase = true)) return true
    fun group(rom: String): String? = when (rom.lowercase()) {
        "realmeui", "coloros", "oxygenos" -> "bbk"
        "hyperos", "miui" -> "xiaomi"
        else -> null
    }
    val ga = group(a) ?: return false
    return ga == group(b)
}

/**
 * 这一条方案是不是「这台机器、这个系统版本」上传的：ROM 同名、版本号相同、build 字符串相同。
 *
 * 双方都没报 build（老客户端 / 老方案）时只按主版本认：那时区分不出点更新，硬分开只会把
 * 同一台机器的历史拆成两条。一方报了、另一方没报就不算 —— 无法确认是同一个 build，
 * 拿它去覆盖会把旧行的 `rom_build` 改成新的，那是凭空改事实。
 */
private fun CommunityPlan.sameRomBuildAs(profile: DeviceProfile): Boolean {
    if (!rom.equals(profile.rom, ignoreCase = true)) return false
    if (romVersion != profile.romVersion) return false
    if (romBuild.isBlank() && profile.romBuild.isBlank()) return true
    return romBuild.equals(profile.romBuild, ignoreCase = true)
}

@Suppress("unused")
private fun JsonObject.num(key: String): Double = this[key]?.jsonPrimitive?.doubleOrNull ?: 0.0
