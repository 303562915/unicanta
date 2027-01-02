package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.cache.ScreenCache
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 称号目录那一条边缘读最多等这么久（与 `CommentEdgeRead` 的读超时同值、同理由）。
 *
 * 边缘是**候选快源**：等不到就回 `titles_for` 那趟。反过来让它卡 30 秒，一个只是一屏目录的
 * 页面会白等半分钟。
 */
private const val TITLE_EDGE_TIMEOUT_MS = 12_000L
private fun leaderboardCacheKey(viewer: String) = "community:titles:leaderboard:v3:${viewer.trim()}"

private fun titleSheetCacheKey(owner: String): String =
    "community:titles:sheet:v2:${owner.trim().ifBlank { "_self" }}"

@Serializable
private data class TitleSeenState(val keys: List<String> = emptyList())

private fun titleSeenCacheKey(owner: String): String =
    "community:titles:seen:v1:${owner.trim()}"

/**
 * 对比上次看到的已获得称号，返回这次新解锁的称号并立刻记入已读。
 * 第一次没有记录时只建立基线，不把历史称号一次性全弹出来。
 */
fun consumeNewTitleUnlocks(owner: String, sheet: TitleSheet): List<TitleItem> {
    if (owner.isBlank()) return emptyList()
    val earned = sheet.earned
    val key = titleSeenCacheKey(owner)
    val previous = ScreenCache.get<TitleSeenState>(key)
    if (previous == null) {
        ScreenCache.put(key, TitleSeenState(earned.map { it.key }))
        return emptyList()
    }
    val seen = previous.keys.toMutableSet()
    val fresh = earned.filter { seen.add(it.key) }
    if (fresh.isNotEmpty()) ScreenCache.put(key, TitleSeenState(seen.toList()))
    return fresh
}

/**
 * 一枚称号：名字后面那枚小标签。
 *
 * [key] 是稳定的标识（`sponsor`、`reviewer_50` 这种），[label] 是画出来的两个字，
 * [variant] 决定配色（gold / red / cyan / green）。目录与判定都在后端
 * `public.titles_for()`，客户端不自己写条件——两边各写一份迟早会不一致。
 */
@Serializable
data class UserTitle(
    val key: String = "",
    val label: String = "",
    val variant: String = "",
)

/**
 * 称号页里的一行：目录项 + 这个身份的进度。
 *
 * [need] 是这一档要多少（评价类按条数，别的都是 1）；[value] 是当前值（已截到 [need]，
 * 画进度条用）；[unit] 是量词（条 / 笔 / 个，元老这类是空串）。
 */
@Serializable
data class TitleItem(
    val key: String,
    val label: String,
    val variant: String,
    val desc: String = "",
    val how: String = "",
    val need: Int = 0,
    val value: Int = 0,
    val unit: String = "",
    val have: Boolean = false,
)

/**
 * 称号页一次请求拿到的全部内容。
 *
 * [comments] / [targets] 是评价类称号的两个原始数：进度条只画条数，「已经覆盖多少个页面」
 * 要单独写一句，否则用户会以为凑满 50 条就有了。
 */
@Serializable
data class TitleSheet(
    val owner: String = "",
    val comments: Int = 0,
    val targets: Int = 0,
    val items: List<TitleItem> = emptyList(),
) {
    val earned: List<TitleItem> get() = items.filter { it.have }
}

/** 排行榜里的一位贡献者。 */
@Serializable
data class TitleLeaderboardEntry(
    val rank: Int = 0,
    val owner: String = "",
    val name: String = "",
    val avatarUrl: String = "",
    val bio: String = "",
    val score: Int = 0,
    val plans: Int = 0,
    val comments: Int = 0,
    val fixes: Int = 0,
    val posts: Int = 0,
    val sponsors: Int = 0,
    val titles: List<UserTitle> = emptyList(),
    val demo: Boolean = false,
    val feedback: Int = 0,
    val sharedPlans: Int = 0,
    val recommendations: Int = 0,
    val postReplies: Int = 0,
    val planComments: Int = 0,
    val appComments: Int = 0,
    val recommendComments: Int = 0,
    val airportComments: Int = 0,
    val descriptionFixes: Int = 0,
    val levelFixes: Int = 0,
    val packageAdditions: Int = 0,
)

/** 社区最近一次手工授予称号的记录。 */
@Serializable
data class TitleGrantRecord(
    val owner: String = "",
    val name: String = "",
    val title: String = "",
    val label: String = "",
    val variant: String = "",
    val grantedAt: String = "",
)

/** 优先使用当次排行的计分规则；旧服务端只给前 20 名及计数，使用原权重。 */
@Serializable
data class TitleScoreWeights(
    val plans: Int = 4,
    val comments: Int = 1,
    val fixes: Int = 3,
    val posts: Int = 2,
    val sponsors: Int = 5,
    val feedback: Int = 5,
    @SerialName("shared_plans") val sharedPlans: Int = 4,
    val recommendations: Int = 3,
    @SerialName("post_replies") val postReplies: Int = 1,
)

/** 称号页排行榜一次返回的完整数据。 */
@Serializable
data class TitleLeaderboard(
    val total: Int = 0,
    val items: List<TitleLeaderboardEntry> = emptyList(),
    val recentGrants: List<TitleGrantRecord> = emptyList(),
    val me: TitleLeaderboardEntry? = null,
    val weights: TitleScoreWeights = TitleScoreWeights(),
)

/**
 * 一条赞助记录：点「赞助者」那枚称号要看到的东西。
 *
 * [amountExact] 是带小数的金额（8.8 这种扫码赞助记不进整数），[tokenCount] 是 token 赞助的
 * 数量，[note] 是提交时写的一句话（匿名的人这里也是空串——榜上不露的东西，明细里也不露）。
 */
data class SponsorDetailEntry(
    val id: Long = 0L,
    val kind: String = "money",
    val amountExact: Double = 0.0,
    val tokenCount: Int = 0,
    val note: String = "",
    val anonymous: Boolean = false,
    val createdAt: String = "",
)

/** 某人的赞助明细：总额、笔数、逐笔。 */
data class SponsorOwnerDetail(
    val owner: String = "",
    val totalExact: Double = 0.0,
    val count: Int = 0,
    val entries: List<SponsorDetailEntry> = emptyList(),
)

/**
 * 称号的数据层：一个 [CommunityRpc] 加一次只读调用。
 *
 * 与 `SponsorStore` 一样是薄壳：失败返回 null，原因留在 [lastError] /
 * [lastFailureWasNetwork]；后端还没上这一版函数时 [functionMissing] 为真，页面据此
 * 藏起这一块，而不是弹一句红字。
 */
class TitleStore(private val rpc: CommunityRpc) {
    private val json = Json { ignoreUnknownKeys = true }

    val lastError: String?
        get() = rpc.lastError

    val lastFailureWasNetwork: Boolean
        get() = rpc.lastFailureWasNetwork

    val functionMissing: Boolean
        get() = rpc.functionMissing

    /**
     * 边缘的一份称号目录（`GET /api/v1/titles`）：2xx 才答正文，别的都答 null。
     *
     * null 只有一个含义 —— 这次没拿到，请走原来那条 `titles_for` RPC。所以 `titlesFor` 的回落
     * 分支可以原样保留。鉴权与 `EdgeWrite` 同一套两个头；`owner` 为空就不带参数（那是「查自己」）。
     */
    private suspend fun edgeTitles(owner: String): String? = try {
        // 超时（TimeoutCancellationException）由 withTimeoutOrNull 自己收掉，这里拿到 null。
        withTimeoutOrNull(TITLE_EDGE_TIMEOUT_MS) {
            val proof = rpc.token()
            val response = rpc.httpClient.get("$EDGE_API_BASE_URL/api/v1/titles") {
                // 只发边缘认识的两个参数：多一个未知参数它整条判 400。
                if (owner.isNotBlank()) parameter("owner", owner)
                // token 为空就不带：那种请求边缘必然 401，正好落回 RPC 那趟。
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

    /** 某人的称号目录与进度；[owner] 为空也照问（没身份的人也能看介绍）。 */
    suspend fun titlesFor(owner: String): TitleSheet? {
        // 只走边缘（`GET /api/v1/titles`）：形状与旧 `titles_for` 逐键相同（`owner / comments /
        // targets / items[]`），所以下面那段解析一行不用改。Supabase 数据面 402，不再回落。
        //
        // `owner` 的处理与原文一致：**查别人以参数为准**，查自己（空串）就不带这个参数，让边缘按
        // 请求头里的身份答 —— 原文 `titles_for('')` 也是「看自己」。
        val edgeText = edgeTitles(owner) ?: return null
        // 边缘成功要清掉残留的失败痕迹：`TitleStore.lastError` / `functionMissing` 直接转发
        // `CommunityRpc` 的同名成员，留着旧值会让一个刚拿到手的目录被当成「后端还没这一版」。
        rpc.clearFailure()
        val text = edgeText
        val sheet = runCatching {
            val o = json.parseToJsonElement(text).jsonObject
            TitleSheet(
                owner = o.str("owner"),
                comments = o.num("comments"),
                targets = o.num("targets"),
                items = o["items"]?.jsonArray?.mapNotNull { el ->
                    runCatching {
                        val row = el.jsonObject
                        TitleItem(
                            key = row.str("key"),
                            label = row.str("label"),
                            variant = row.str("variant"),
                            desc = row.str("desc"),
                            how = row.str("how"),
                            need = row.num("need"),
                            value = row.num("value"),
                            unit = row.str("unit"),
                            have = row["have"]?.jsonPrimitive?.booleanOrNull == true,
                        )
                    }.getOrNull()?.takeIf { it.key.isNotEmpty() }
                }.orEmpty(),
            )
        }.getOrNull()
        if (sheet != null) ScreenCache.put(titleSheetCacheKey(owner), sheet)
        return sheet
    }

    /** 冷启动先画上一次的称号目录；没有缓存时返回 null。 */
    fun cachedTitles(owner: String): TitleSheet? = ScreenCache.get(titleSheetCacheKey(owner))

    private fun JsonObject.toTitleLeaderboardEntry(): TitleLeaderboardEntry {
        val titles = get("titles")?.let { element -> runCatching { element.jsonArray }.getOrNull() }.orEmpty().mapNotNull { element ->
            runCatching {
                val row = element.jsonObject
                UserTitle(key = row.str("key"), label = row.str("label"), variant = row.str("variant"))
            }.getOrNull()?.takeIf { it.label.isNotEmpty() }
        }
        return TitleLeaderboardEntry(
            rank = num("rank"), owner = str("owner"), name = str("name"), avatarUrl = str("avatar_url"),
            bio = str("bio"), score = num("score"), plans = num("plans"), comments = num("comments"),
            fixes = num("fixes"), posts = num("posts"), sponsors = num("sponsors"),
            feedback = num("feedback"), sharedPlans = num("shared_plans"),
            recommendations = num("recommendations"), postReplies = num("post_replies"),
            planComments = num("plan_comments"), appComments = num("app_comments"),
            recommendComments = num("recommend_comments"), airportComments = num("airport_comments"),
            descriptionFixes = num("description_fixes"), levelFixes = num("level_fixes"),
            packageAdditions = num("package_additions"),
            titles = titles, demo = flag("demo"),
        )
    }

    /** 服务端按凭据识别本人，viewer 仅用于隔离缓存和核对返回身份。 */
    suspend fun leaderboard(viewer: String): TitleLeaderboard? {
        val owner = viewer.trim()
        val text = try {
            withTimeoutOrNull(TITLE_EDGE_TIMEOUT_MS) {
                val proof = rpc.token()
                val response = rpc.httpClient.get("$EDGE_API_BASE_URL/api/v1/title-leaderboard") {
                    if (proof.isNotEmpty()) {
                        header(HttpHeaders.Authorization, "Bearer $proof")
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
        rpc.clearFailure()
        val board = runCatching {
            val root = json.parseToJsonElement(text).jsonObject
            val items = root["items"]?.jsonArray?.mapNotNull { element ->
                runCatching { element.jsonObject.toTitleLeaderboardEntry() }.getOrNull()
            }.orEmpty()
            val me = (root["me"] as? JsonObject)?.takeIf { owner.isNotEmpty() && it.str("owner") == owner }
                ?.toTitleLeaderboardEntry() ?: items.find { owner.isNotEmpty() && it.owner == owner }
            val weights = (root["weights"] as? JsonObject)?.let { json.decodeFromJsonElement<TitleScoreWeights>(it) }
                ?: TitleScoreWeights()
            val grants = root["recent_grants"]?.jsonArray?.mapNotNull { element ->
                runCatching {
                    val row = element.jsonObject
                    TitleGrantRecord(
                        owner = row.str("owner"),
                        name = row.str("name"),
                        title = row.str("title"),
                        label = row.str("label"),
                        variant = row.str("variant"),
                        grantedAt = row.str("granted_at"),
                    )
                }.getOrNull()
            }.orEmpty()
            TitleLeaderboard(total = root.num("total"), items = items, recentGrants = grants, me = me, weights = weights)
        }.getOrNull()
        if (board != null) ScreenCache.put(leaderboardCacheKey(owner), board)
        return board
    }

    /** 冷启动先画上一次、与当前身份匹配的贡献榜；不复用其他身份的本人名次。 */
    fun cachedLeaderboard(viewer: String): TitleLeaderboard? = ScreenCache.get(leaderboardCacheKey(viewer))

    /**
     * 边缘的一份赞助明细（`GET /api/v1/sponsor-owner?owner=…`）：2xx 才答正文，别的都答 null。
     *
     * null 只有一个含义 —— 这次没拿到，请走原来那条 `sponsor_by_owner`。所以 [sponsorByOwner] 的
     * 回落分支可以原样保留。鉴权与 [edgeTitles] 同一套两个头（边缘这条读口其实不认身份，带上无害：
     * 将来它若按身份收窄，客户端不用再改一次）。
     */
    private suspend fun edgeSponsorOwner(owner: String): String? {
        // owner 为空就别发了：边缘对「缺 owner」回 400，发出去只是白跑一趟。
        if (owner.isBlank()) return null
        return try {
            withTimeoutOrNull(TITLE_EDGE_TIMEOUT_MS) {
                val proof = rpc.token()
                val response = rpc.httpClient.get("$EDGE_API_BASE_URL/api/v1/sponsor-owner") {
                    // 只发这一个参数：边缘对未知 / 重复参数整条判 400。
                    parameter("owner", owner)
                    if (proof.isNotEmpty()) {
                        header(HttpHeaders.Authorization, "Bearer $proof")
                        header("X-Canta-Token", proof)
                    }
                }
                if (response.status.isSuccess()) response.bodyAsText() else null
            }
        } catch (e: CancellationException) {
            // 调用方被取消（页面关掉）不是「边缘没答」，照原样往上传。
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 某人的赞助明细（点「赞助者」那枚称号时用）。
     *
     * **只走边缘**（`GET /api/v1/sponsor-owner`）：与旧 `sponsor_by_owner` **逐键同形**（`owner /
     * total_exact / count / entries[]`），所以下面只有一份解析（见 [parseSponsorOwner]）。
     * Supabase 数据面 402，不再回落。
     *
     * 失败返回 null，与 `titlesFor` 同一套语义；空对象（后端认不出这个人）也当 null。
     */
    suspend fun sponsorByOwner(owner: String): SponsorOwnerDetail? {
        val edgeText = edgeSponsorOwner(owner) ?: return null
        // 边缘成功要清掉残留的失败痕迹（`functionMissing` / `lastError` 直接转发 `CommunityRpc`），
        // 否则一个刚拿到手的明细会被页面当成「后端还没这一版」。
        rpc.clearFailure()
        return parseSponsorOwner(edgeText)
    }

    /**
     * 一段正文 → [SponsorOwnerDetail]：`sponsor_by_owner` 与边缘那条读口共用。
     *
     * 两套形状的差别只有「数字是怎么来的」：
     *   * RPC 的 `id` / `amount_exact` 是 JSON 数字，边缘的 `id` 是**字符串**（本机 id 是 16 位十进制，
     *     超过 2^53，发成数字会被截）；两者都按「数字或数字字符串」读；
     *   * `anonymous` 认真布尔，也认 1 / 0 与 "true"（老答复里出现过这几种写法）。
     *
     * `owner` 为空（原文在 `p_owner` 为空时回 `{}`）当「没拿到」：返回 null。
     */
    private fun parseSponsorOwner(text: String): SponsorOwnerDetail? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        val who = o.str("owner")
        if (who.isEmpty()) return null
        val rows = o["entries"]?.let { element -> runCatching { element.jsonArray }.getOrNull() }.orEmpty()
        SponsorOwnerDetail(
            owner = who,
            totalExact = o["total_exact"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: 0.0,
            count = o.num("count"),
            entries = rows.mapNotNull { el ->
                runCatching {
                    val row = el.jsonObject
                    SponsorDetailEntry(
                        id = row["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
                        kind = row.str("kind").ifBlank { "money" },
                        amountExact = row["amount_exact"]?.jsonPrimitive?.contentOrNull
                            ?.toDoubleOrNull() ?: 0.0,
                        tokenCount = row.num("token_count"),
                        note = row.str("note"),
                        anonymous = row.flag("anonymous"),
                        createdAt = row.str("created_at"),
                    )
                }.getOrNull()
            },
        )
    }.getOrNull()
}

/** 字符串字段；缺字段、类型不对、`null` 都算空串。 */
private fun kotlinx.serialization.json.JsonObject.str(key: String): String =
    runCatching { get(key)?.jsonPrimitive?.contentOrNull }.getOrNull().orEmpty()

/** 整数字段；数字写成字符串也认。 */
private fun kotlinx.serialization.json.JsonObject.num(key: String): Int =
    runCatching { get(key)?.jsonPrimitive?.intOrNull }.getOrNull()
        ?: runCatching { get(key)?.jsonPrimitive?.contentOrNull?.toIntOrNull() }.getOrNull()
        ?: 0

/**
 * 布尔字段；真布尔之外还认 1 / 0 与 "true"/"false"。
 *
 * 两套后端写法不一样：`sponsor_by_owner` 的 jsonb 给的是真布尔，边缘那条读口给的也是布尔，但
 * D1 里那一列是 0/1 —— 多认两种写法，将来换一边发都不用再改一次解析。
 */
private fun kotlinx.serialization.json.JsonObject.flag(key: String): Boolean {
    val primitive = runCatching { get(key)?.jsonPrimitive }.getOrNull() ?: return false
    primitive.booleanOrNull?.let { return it }
    val text = primitive.contentOrNull?.trim()?.lowercase() ?: return false
    return text == "true" || text == "1"
}
