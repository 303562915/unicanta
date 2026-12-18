package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.util.currentTimeMillis
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.math.floor

/**
 * 榜上的一位赞助者。
 *
 * [owner] 是身份号（`#12345` 那种数字），**头像就靠它**：图床上的对象名固定是
 * `unicanta/头像/<owner>.jpg`（见 `ImageBed.avatarId`），所以这一行点了就能进那个人的主页
 * （`Screen.Uploader.routeFor(owner)`）。
 *
 * [name] 是榜上显示的名字；匿名的人默认后端下发空串、页面画「匿名」，但维护者给匿名的人起了署名
 * （如「微信匿名λ」）时照下发、页面照显示（头像仍是「匿」）。[anonymous] 用来决定画哪个头像。
 */
@Serializable
data class SponsorEntry(
    val id: Long,
    val owner: String,
    val name: String,
    val amountYuan: Int,
    /**
     * 带小数的金额（`amount_exact`）：8.8 这种扫码赞助记不进整数那一栏。
     * 老后端没有这个键时退回 [amountYuan]，页面行为与以前一致。
     */
    val amountExact: Double = 0.0,
    /** token 赞助的数量（[kind] = `ai`）；资金赞助恒为 0（金额走 [amountExact]）。 */
    val tokenCount: Int = 0,
    val kind: String,
    val anonymous: Boolean,
    val createdAt: String,
) {
    /** 页面上的形式标签。 */
    val kindLabel: String
        get() = when (kind) {
            "ai" -> "token 赞助"
            "other" -> "其它支持"
            else -> "打赏"
        }

    /**
     * 榜上那一格下面写什么：出钱的写金额，token 赞助写出数量，两者都没有才写赞助方式。
     *
     * 只写「token 赞助」看不出帮了多少，6000 和 6 万在同一格子里长得一样。
     */
    val badge: String
        get() = when {
            amountExact > 0.0 -> "¥${yuanText(amountExact)}"
            amountYuan > 0 -> "¥$amountYuan"
            tokenCount > 0 -> "$tokenCount token"
            else -> "token 赞助"
        }

    /** 这一格有没有具体数量（钱或 token）：有就用强调色，没有用次要色。 */
    val hasCount: Boolean
        get() = amountExact > 0.0 || amountYuan > 0 || tokenCount > 0

    /** 身份号能不能点（进主页）：空串、或者不是数字（老客户端的自报号码）都不给入口。 */
    val canOpenProfile: Boolean
        get() = owner.isNotEmpty() && owner.all { it.isDigit() }
}

/**
 * 一次排行榜：总额、人数、两种形式的条数，以及榜本身。
 *
 * 全部字段缺了就退回 0 / 空表：老后端没有这几个键时页面仍然画得出来（只是空榜）。
 */
@Serializable
data class SponsorWall(
    val totalYuan: Long = 0L,
    /** 带小数的总额（`total_exact`）；老后端没有这个键时退回 [totalYuan]。 */
    val totalExact: Double = 0.0,
    val count: Int = 0,
    val moneyCount: Int = 0,
    val aiCount: Int = 0,
    val entries: List<SponsorEntry> = emptyList(),
)

/** 我提交过的一笔（含已经撤掉的）。 */
data class SponsorMine(
    val id: Long,
    val amountYuan: Int,
    /** 带小数的金额（`amount_exact`）：8.8 这种记不进整数那一栏。 */
    val amountExact: Double = 0.0,
    val kind: String,
    val hidden: Boolean,
    val createdAt: String,
)

/**
 * 一次记账的结果。[duplicate] 为真表示"这一笔已经在榜上了"（24 小时内同身份同金额同形式）。
 */
data class SponsorAddResult(val id: Long, val duplicate: Boolean)

/**
 * 赞助榜的数据层：一个 [CommunityRpc] 加四个 RPC，没有本地缓存。
 *
 * 与 `CdkStore` 分开成两个文件是两个并行的改动互不撞车的唯一办法（`CommunityRpc` 的注释里
 * 也是这么说的）；失败语义也照它：写方法返回 null 并留下 [lastError]，读方法返回空榜。
 */
class SponsorStore(private val rpc: CommunityRpc) {
    private val json = Json { ignoreUnknownKeys = true }
  /** 边缘写口。`sponsor_add` 在边缘有落点（`POST /api/v1/sponsor-entries`），只是客户端一直没接。 */
  private val edgeWrite: EdgeWrite by lazy { EdgeWrite(rpc.httpClient, EDGE_API_BASE_URL) }


    /** 上一次调用为什么没成：后端的一句话（拒绝）或 null（网络没通）。 */
    val lastError: String?
        get() = rpc.lastError

    /** 上一次失败是不是"根本没答"，而不是"答了但拒绝"。 */
    val lastFailureWasNetwork: Boolean
        get() = rpc.lastFailureWasNetwork

    /** 这个部署还没有赞助榜那几个函数（老后端）：页面据此藏起这一块，而不是弹红字。 */
    val functionMissing: Boolean
        get() = rpc.functionMissing

    // -------------------------------------------------- 公开快照（读）

    /** 上一次**从 CF 真读到**赞助墙的时刻，配合 [SNAPSHOT_READ_FRESH_MS] 判要不要再刷一次。 */
    private var sponsorSnapshotReadAt: Long = 0L

    /** 赞助域写成功后作废本机有效标记与落盘快照缓存，下一次读必须重新问 D1。 */
    private fun invalidateSponsorSnapshot() {
        sponsorSnapshotReadAt = 0L
        ScreenCache.remove(SPONSOR_SNAPSHOT_CACHE_KEY)
    }

    /**
     * 赞助墙的公开快照快源：Pages 上的 D1 投影（`GET /api/v1/sponsor-entries`）。
     *
     * 惰性构造、复用 [CommunityRpc.httpClient]，开关 [SPONSOR_SNAPSHOT_READ_ENABLED] 关着时一次请求
     * 都不发，[wall] 的行为与没有这段代码完全一致。
     */
    private val edgeSponsorSnapshot: PublicSnapshotAdapter<SponsorEntry> by lazy {
        PublicSnapshotAdapter(
            client = rpc.httpClient,
            baseUrl = COMMUNITY_SNAPSHOT_BASE_URL,
            route = "/api/v1/sponsor-entries",
            enabled = { SPONSOR_SNAPSHOT_READ_ENABLED },
            readCache = { _ -> ScreenCache.get(SPONSOR_SNAPSHOT_CACHE_KEY) },
            writeCache = { _, rows -> ScreenCache.put(SPONSOR_SNAPSHOT_CACHE_KEY, rows) },
            decodePage = ::decodeSponsorSnapshotPage,
            combine = { older, newer -> mergeById(older, newer) { it.id.toString() } },
        )
    }

    /**
     * 榜的快照：本机那份（刚读过才直接用）→ CF 刷新 → 刷新失败才退回本机那份（非空）。
     *
     * 边缘整轮成功（包括 200 空列表）会返回对应列表（可能为空），不再被当成 miss；
     * 只有刷新失败且没有可用的非空本机缓存时才答 null，让调用方继续问后端。
     */
    private suspend fun sponsorSnapshotRows(): List<SponsorEntry>? {
        if (snapshotReadIsFresh(sponsorSnapshotReadAt)) {
            edgeSponsorSnapshot.cached()?.let { return it }
        }
        when (val edge = edgeSponsorSnapshot.refreshResult(limit = SNAPSHOT_ROWS_PER_PAGE)) {
            is SnapshotRefreshResult.Success -> {
                sponsorSnapshotReadAt = currentTimeMillis()
                return edge.rows
            }
            SnapshotRefreshResult.Unavailable -> Unit
        }
        return edgeSponsorSnapshot.cached()?.takeIf { it.isNotEmpty() }
    }

    /**
     * 把投影里的行拼回一份 [SponsorWall]。
     *
     * 逐格核对过 `server/supabase/migrations/20261201234000_sponsor_wall_social_name.sql`：
     *
     *  - `entries`：投影每行就是 `entries` 里的一行（`name` 那边已经按榜上的规矩整过：匿名 → 空串、
     *    没署名的回退显示名再回退 `#<owner>`），所以**不需要**客户端再判一次匿名。
     *  - `total_yuan` / `total_exact`：后端是 `floor(sum(amount_yuan))` 与 `sum(amount_yuan)`，只算
     *    `kind = 'money'` 且未隐藏的行；投影里 `amount_exact` 就是 `amount_yuan` 的 float8 版、
     *    且已经排除隐藏行，所以在这里求和是同一件事。
     *  - `count` / `money_count` / `ai_count`：后端是三个 `count(*)`，等于投影里对应行的条数。
     *  - **条数上限**：后端 `entries` 有 `limit private.sponsor_wall_max()`。那个值已核过——
     *    线上函数体就是 `select 200`（2026-12-15 查 `pg_get_functiondef`），所以这里按同一个数
     *    截断，榜尾不会比后端多。总额与三个计数仍按全表算（它们本来就是全表算的）。
     */
    private fun wallFromSnapshot(rows: List<SponsorEntry>): SponsorWall {
        val money = rows.filter { it.kind == "money" }
        val totalExact = money.sumOf { it.amountExact }
        return SponsorWall(
            totalYuan = floor(totalExact).toLong(),
            totalExact = totalExact,
            count = rows.size,
            moneyCount = money.size,
            aiCount = rows.count { it.kind == "ai" },
            // 排序照后端那句 `order by (kind = 'money') desc, amount_yuan desc, token_count desc,
            // created_at desc`：投影按 id 倒序发，不重排的话榜会变成「谁先赞助谁在前」。
            entries = rows.sortedWith(SPONSOR_WALL_ORDER).take(SPONSOR_WALL_MAX),
        )
    }

    /**
     * 一行 `sponsor_entries` 投影 → [SponsorEntry]。
     *
     * 投影带 `id,owner,name,amount_yuan,amount_exact,token_count,kind,anonymous,created_at`，
     * 与 `sponsor_wall()` 的行逐格对齐，没有落不进的格子。`kind` 空串按 `money` 画（与
     * [parseEntry] 同一把尺子），没有 id 的行跳过。
     */
    private fun decodeSponsorSnapshotPage(text: String): List<SponsorEntry>? = runCatching {
        val items = snapshotItems(text) ?: return@runCatching null
        val rows = items.mapNotNull { row ->
            val id = row.snapshotLong("id")
            if (id <= 0L) return@mapNotNull null
            val amountYuan = row.snapshotInt("amount_yuan")
            SponsorEntry(
                id = id,
                owner = row.snapshotText("owner"),
                name = row.snapshotText("name"),
                amountYuan = amountYuan,
                amountExact = row.snapshotDouble("amount_exact").takeIf { it > 0.0 } ?: amountYuan.toDouble(),
                tokenCount = row.snapshotInt("token_count"),
                kind = row.snapshotText("kind").ifBlank { "money" },
                anonymous = row.snapshotBool("anonymous"),
                createdAt = row.snapshotText("created_at"),
            )
        }
        if (items.isEmpty()) emptyList() else rows.ifEmpty { null }
    }.getOrNull()

    /**
     * 榜单。失败时返回 null，让页面分清"榜是空的"和"没拉到"——一个刚上线的榜很可能是真的空的。
     */
    suspend fun wall(): SponsorWall? {
        // 公开快照快源（开关 [SPONSOR_SNAPSHOT_READ_ENABLED] 打开）：本机 ScreenCache → CF 刷新 →
        // 都拿不到才走原来的 `sponsor_wall`。写后也优先走这一层：`sponsor_entries_visible`
        // 已即时并集本机写入，写窗口若绕开它只会去问 402 的 RPC。
        //
        // 拿不到 ≠ 还没人赞助：`sponsorSnapshotRows()` 只有在超时、非 200、太旧、解析不动（且没有可用
        // 的非空本机缓存）时才答 null；边缘 200 空列表是成功答案，返回空榜、不再回落 Supabase。
        if (SPONSOR_SNAPSHOT_READ_ENABLED) {
            val rows = sponsorSnapshotRows()
            if (rows != null) {
                // 快照路径不发 rpc：不主动清掉上一次的失败痕迹，页面会拿旧理由把这份榜判成
                // 「没拉到」（与 `PlanRepository.markAnswered()` 同一个理由）。
                rpc.clearFailure()
                return wallFromSnapshot(rows)
            }
        }
        val text = rpc.post("sponsor_wall", "{}") ?: return null
        return runCatching {
            val o = json.parseToJsonElement(text).jsonObject
            SponsorWall(
                totalYuan = o["total_yuan"]?.jsonPrimitive?.longOrNull ?: 0L,
                totalExact = o["total_exact"]?.jsonPrimitive?.doubleOrNull
                    ?: (o["total_yuan"]?.jsonPrimitive?.longOrNull?.toDouble() ?: 0.0),
                count = o["count"]?.jsonPrimitive?.intOrNull ?: 0,
                moneyCount = o["money_count"]?.jsonPrimitive?.intOrNull ?: 0,
                aiCount = o["ai_count"]?.jsonPrimitive?.intOrNull ?: 0,
                entries = o["entries"]?.jsonArray?.map(::parseEntry).orEmpty(),
            )
        }.getOrNull()
    }

    /**
     * 记一笔赞助。
     *
     * [amountYuan] 只在 [kind] 是 `money` 时生效（可以带小数，8.8 这种）；[anonymous] 为真时榜上显示「匿名」。
     * 后端认不出身份时返回 null（也拿不到署名），这里同样返回 null。
     */
    suspend fun add(
        amountYuan: Double,
        kind: String,
        name: String,
        note: String = "",
        anonymous: Boolean = false,
    ): SponsorAddResult? {
        val proof = rpc.token()
        val body = buildJsonObject {
            put("p_amount_yuan", amountYuan)
            put("p_kind", kind)
            put("p_name", name)
            put("p_note", note)
            put("p_anonymous", anonymous)
            put("p_owner", "")
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        // **先打边缘**（`POST /api/v1/sponsor-entries` ← `sponsor_add`）。
        //
        // 这条以前只有 `rpc.post("sponsor_add")`，而 Supabase 数据面整体 402 —— 也就是「打赏 / 挂名」
        // 这个动作一直是坏的，页面只会说"检查网络"。边缘侧的落点、限速（6/分）、`anonymous` 与
        // `p_amount_yuan` 的别名映射都在，只是客户端没接。
        if (EDGE_WRITE_ENABLED) {
            val edgeText = edgeWrite.postJson("/api/v1/sponsor-entries", body, proof)
            if (edgeText != null) {
                // 与原文同一套回包语义：认不出身份 / 金额记成 0 时正文是 JSON `null`。
                if (edgeText.trim() == "null") return null
                // 回包同形：`{"id":…,"duplicate":…}`（线上实测：重复提交回 `duplicate:true` + 同一个 id）。
                val edgeResult = runCatching {
                    val o = json.parseToJsonElement(edgeText).jsonObject
                    SponsorAddResult(
                        id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
                        duplicate = o["duplicate"]?.jsonPrimitive?.booleanOrNull ?: false,
                    )
                }.getOrNull()
                if (edgeResult != null) {
                    invalidateSponsorSnapshot()
                    return edgeResult
                }
            }
            // 边缘没答（网络 / 5xx）才回落老路；业务拒绝上面已经 return 了。
        }
        val text = rpc.post("sponsor_add", body) ?: return null
        // 后端认不出身份 / 打赏金额记成 0 时回的是 JSON `null`：那不是"网络没通"，
        // 让它落到 null 之后上层会拿 lastError（此时为空）说"检查网络"，把人指错方向。
        if (text.trim() == "null") return null
        val result = runCatching {
            val o = json.parseToJsonElement(text).jsonObject
            SponsorAddResult(
                id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
                duplicate = o["duplicate"]?.jsonPrimitive?.booleanOrNull == true,
            )
        }.getOrNull()
        // 写成功后读路径仍优先走边缘投影（立即包含这一笔）；作废旧缓存让下一次读真正去 D1。
        if (result != null) invalidateSponsorSnapshot()
        return result
    }

    /** 用户申报一笔扫码赞助；记录留在待核对队列，不直接进入公开赞助榜。 */
    suspend fun submitClaim(amountYuan: Double, name: String = "", anonymous: Boolean = false): Long? {
        if (!amountYuan.isFinite() || amountYuan <= 0.0 || amountYuan > 100_000.0) return null
        val proof = rpc.token()
        if (proof.isBlank()) return null
        val body = buildJsonObject {
            put("amount", amountYuan)
            put("name", name.trim().take(40))
            put("anonymous", anonymous)
        }.toString()
        val response = edgeWrite.postJson("/api/v1/sponsor-claims", body, proof) ?: return null
        return runCatching {
            json.parseToJsonElement(response).jsonObject["id"]?.jsonPrimitive?.longOrNull
                ?.takeIf { it > 0L }
        }.getOrNull()
    }

    /** 把一笔从榜上摘掉（只能摘自己的）。true = 摘掉了。 */
    suspend fun hide(id: Long): Boolean {
        if (id <= 0L) return false
        val proof = rpc.token()
        val body = buildJsonObject {
            put("p_id", id)
            put("p_owner", "")
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        // 先打边缘（`POST /api/v1/sponsor-entries/hide`）：本机那笔改 `hidden`，投影旧账写覆盖表。
        // 别人的 / 不存在的回 `false` —— 与原文的 `found` 语义一致，不是 403。
        if (EDGE_WRITE_ENABLED) {
            val edgeText = edgeWrite.postJson("/api/v1/sponsor-entries/hide", body, proof)
            if (edgeText != null) {
                val edgeOk = runCatching {
                    json.parseToJsonElement(edgeText).jsonPrimitive.booleanOrNull == true
                }.getOrDefault(false)
                if (edgeOk) invalidateSponsorSnapshot()
                return edgeOk
            }
        }
        val text = rpc.post("sponsor_hide", body) ?: return false
        val ok = runCatching {
            json.parseToJsonElement(text).jsonPrimitive.booleanOrNull == true
        }.getOrDefault(false)
        // 摘掉的那一笔在投影视图里立刻消失；作废旧缓存让下一次读真正去 D1。
        if (ok) invalidateSponsorSnapshot()
        return ok
    }

    /** 我提交过的（含撤掉的），最近的在前。 */
    suspend fun mine(): List<SponsorMine> {
        val proof = rpc.token()
        val body = buildJsonObject {
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        // 先打边缘（`POST /api/v1/sponsor-entries/mine`）：本机 + 投影里属于我的那些，同 id 只留本机那条。
        if (EDGE_WRITE_ENABLED) {
            val edgeText = edgeWrite.postJson("/api/v1/sponsor-entries/mine", body, proof)
            if (edgeText != null) {
                val rows = runCatching { parseSponsorMine(edgeText) }.getOrNull()
                if (rows != null) return rows
            }
        }
        val text = rpc.post("sponsor_mine", body) ?: return emptyList()
        return runCatching { parseSponsorMine(text) }.getOrDefault(emptyList())
    }

    /**
     * 「我的赞助」回包的解析：边缘那条与原文同形（`[{id, amount_yuan, amount_exact, kind, hidden, created_at}]`），
     * 两边共用这一份 —— 分成两份迟早会分叉。
     */
    private fun parseSponsorMine(text: String): List<SponsorMine> =
        json.parseToJsonElement(text).jsonArray.map { element ->
            val o = element.jsonObject
            SponsorMine(
                id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
                amountYuan = o["amount_yuan"]?.jsonPrimitive?.intOrNull ?: 0,
                amountExact = o["amount_exact"]?.jsonPrimitive?.doubleOrNull
                    ?: (o["amount_yuan"]?.jsonPrimitive?.intOrNull?.toDouble() ?: 0.0),
                kind = o["kind"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                hidden = o["hidden"]?.jsonPrimitive?.booleanOrNull == true,
                createdAt = o["created_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }

    /** 榜上的一行；字段缺了就退回默认值，老回答仍然画得出来。 */
    private fun parseEntry(element: kotlinx.serialization.json.JsonElement): SponsorEntry {
        val o = element.jsonObject
        val amountYuan = o["amount_yuan"]?.jsonPrimitive?.intOrNull ?: 0
        return SponsorEntry(
            id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
            owner = o["owner"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            amountYuan = amountYuan,
            amountExact = o["amount_exact"]?.jsonPrimitive?.doubleOrNull ?: amountYuan.toDouble(),
            tokenCount = o["token_count"]?.jsonPrimitive?.intOrNull ?: 0,
            kind = o["kind"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "money" },
            anonymous = o["anonymous"]?.jsonPrimitive?.booleanOrNull == true,
            createdAt = o["created_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }
}

/**
 * 榜上那几行的排序：与 `sponsor_wall()` 的 `order by (kind = 'money') desc, amount_yuan desc,
 * token_count desc, created_at desc` 逐项对齐。
 *
 * 为什么必须自己排：投影是按 `source_id_order DESC`（即 id 倒序）发的，直接照那个顺序画会变成
 * 「谁先赞助谁排前面」，与线上的榜完全不同。
 */
private val SPONSOR_WALL_ORDER: Comparator<SponsorEntry> =
    compareByDescending<SponsorEntry> { it.kind == "money" }
        .thenByDescending { it.amountExact }
        .thenByDescending { it.tokenCount }
        .thenByDescending { it.createdAt }

/**
 * 榜上最多几条。
 *
 * 后端那句是 `limit private.sponsor_wall_max()`，而线上那个函数体就是 `select 200`
 * （2026-12-15 查 `pg_get_functiondef('private.sponsor_wall_max()'::regprocedure)` 核过，
 * 迁移文件里没有它）。所以快照这条路按同一个数截断，榜尾不会比后端多出几行；后端哪天改了这个数，
 * 这边要么跟着改，要么让 `sponsor_wall` 把它一起下发。
 */
private const val SPONSOR_WALL_MAX = 200

/**
 * 金额写成页面上的样子：整数不带小数点（`¥10`），有角有分才补上（`¥8.8`、`¥8.85`）。
 *
 * 不用 `String.format`：commonMain 里没有它（那是 JVM 的），KMP 上要自己拼。
 */
private fun yuanText(value: Double): String {
    val cents = kotlin.math.round(value * 100).toLong()
    val whole = cents / 100
    val frac = (cents % 100).toInt()
    return when {
        frac == 0 -> whole.toString()
        frac % 10 == 0 -> "$whole.${frac / 10}"
        frac < 10 -> "$whole.0$frac"
        else -> "$whole.$frac"
    }
}
