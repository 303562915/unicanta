package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * 「这个包该改成什么级别」的提案与投票。
 *
 * 与 [PlanRepository.descriptionFixes] 一套骨架，但只在真的要看/要改级别时才发请求：应用列表页
 * 每进一次已经发四个请求了（见 `AppDetailScreen` 顶部那段注释），级别修正不能让它变五个——
 * 列表上那一行只读**本地缓存**（[cachedLevelFixes]），联网只在进「级别修正」页时发生。
 */
class LevelFixRepository(private val repository: PlanRepository) {

    /**
     * `Json.parseToJsonElement` 的接收者：序列化 1.6 起顶层扩展 `parseToJsonElement` 已移除，
     * 只能走实例（`PlanRepository` 里也是这么用的）。
     */
    private val JSON = Json { ignoreUnknownKeys = true }

    /**
     * 写路径的 Cloudflare 备胎（见 [EdgeWrite] / [EDGE_WRITE_ENABLED]）。
     *
     * 自己拿一份裸 [HttpClient]：`PlanRepository` 的 client 是 `private`，为了这里把它放开会让
     * 两个仓储缠在一起。纯 POST + 读正文，不需要那套 RPC 配置（与 `AppMirror` 同一写法）；
     * `lazy` 是为了不投票的页面一行都不碰它。
     */
    private val edgeWrite: EdgeWrite by lazy {
        EdgeWrite(HttpClient(), EDGE_API_BASE_URL)
    }

    /**
     * 这个包的级别修正，通过的排前面；null = 这次没问到（断网、后端还没有这个函数）。
     *
     * [viewer] 是本机身份号：答复里 `mine` 按它标出本机投过哪边。
     *
     * **先读边缘，再读 Supabase**（[LEVEL_FIX_SNAPSHOT_READ_ENABLED]）：`level_fixes_for` 也在 402
     * 那一侧，这一页因此加载不出来。D1 里那份投影（0033 起带并集视图，本机刚提的提案也在里面）
     * 有同一个模型的每一格 —— 只有 `mine`（投影没有投票人）、`needed` / `share`（投影不算门槛）
     * 三格答不出来，见 [parseSnapshotLevelFix]。
     */
    suspend fun fixes(packageName: String, viewer: String = ""): List<LevelFix>? {
        if (packageName.isEmpty()) return null
        if (LEVEL_FIX_SNAPSHOT_READ_ENABLED) {
            fixesFromEdge(packageName)?.let { return it }
        }
        val body = buildJsonObject {
            put("p_pkg", packageName)
            put("p_voter", viewer)
        }.toString()
        val text = repository.levelFixesFor(body) ?: return null
        return runCatching {
            val element = JSON.parseToJsonElement(text)
            if (element is JsonNull) emptyList()
            else element.jsonArray.map(::parseLevelFix)
        }.getOrNull()
    }

    /**
     * 边缘那条 `GET /api/v1/level-fixes?package=…` → 列表；拿不到答 null。
     *
     * 空列表是**真答案**（这个包还没有人提修正），所以照样返回 `emptyList()`，不回落 RPC ——
     * 回落只会再问一趟 402，把「还没有人提」变成「读不到」。
     */
    private suspend fun fixesFromEdge(packageName: String): List<LevelFix>? {
        val text = repository.edgeReadJson(
            path = "/api/v1/level-fixes",
            query = listOf("package" to packageName),
            // 0050 起带 token 时每行多一个 `mine`（导入的旧票也能答出来）。
            token = repository.callerTokenForLevelFix(),
        ) ?: return null
        val items = snapshotItems(text) ?: return null
        // 服务端已经按 `?package=` 筛过，这里再比一次 `pkg`：别把另一条提案当成这个包的。
        return items
            .filter { it.snapshotText("pkg") == packageName }
            .map(::parseSnapshotLevelFix)
    }

    /**
     * 一行 `level-fixes` 投影 → [LevelFix]。
     *
     * 投影（`edge/src/snapshot-read.js` 的 `ROUTES.levelFixes`）给的是
     * `id,pkg,removal,impact,system_app,notes,author,author_id,applied,applied_at,superseded_at,
     * created_at,updated_at,agrees,disagrees`。落不进模型的三格**不编造**：
     *
     *  * `mine`：投影没有投票人（0003 有意不收），所以是 `null` = 「不知道」，按钮不点亮 ——
     *    不是「投了反对」；
     *  * `needed` / `shareNeeded`：投影不算门槛，用 [LevelFix.VOTES_NEEDED] / [LevelFix.SHARE_NEEDED]
     *    （与边缘一致：10 张有效票、最高选项 80%）；不再随已通过条数递增；
     *  * `superseded`：投影给的是时间列 `superseded_at`，非空即「被顶掉了」。
     */
    private fun parseSnapshotLevelFix(row: JsonObject): LevelFix {
        val notes = row["notes"]?.let { element ->
            runCatching {
                element.jsonObject.mapValues { (_, value) -> value.jsonPrimitive.contentOrNull.orEmpty() }
            }.getOrDefault(emptyMap())
        }.orEmpty()
        return LevelFix(
            id = row.snapshotLong("id"),
            removal = row.snapshotText("removal"),
            notes = notes,
            author = row.snapshotText("author"),
            authorId = row.snapshotText("author_id"),
            createdAt = row.snapshotText("created_at"),
            agrees = row.snapshotInt("agrees"),
            disagrees = row.snapshotInt("disagrees"),
            mine = row["mine"]?.jsonPrimitive?.booleanOrNull,
            applied = row.snapshotBool("applied"),
            appliedAt = row.snapshotText("applied_at"),
            superseded = row.snapshotText("superseded_at").isNotEmpty(),
            needed = LevelFix.VOTES_NEEDED,
            shareNeeded = LevelFix.SHARE_NEEDED,
        )
    }

    /**
     * 本机上一次拿到的这个包的那份列表（不联网）。
     *
     * 应用详情页用它画「级别有异议？」那一行的计数：没有缓存就按 0 画，绝不因为这一行而多一个请求。
     */
    fun cachedLevelFixes(packageName: String): List<LevelFix> =
        LevelFixCache.get(packageName)

    /** 把 [fixes] 存起来给详情页用；应用列表刷新时清不掉它，因为它是按包名的。 */
    fun remember(packageName: String, fixes: List<LevelFix>) {
        LevelFixCache.put(packageName, fixes)
    }

    /**
     * 提一条级别修正，签 [author]、算在 [authorId] 名下。同一个包同一个人已有一条悬空提案时是改写它。
     *
     * 失败时带原因（[LevelFixResult.Failed]）：网络没通、被限速、档位不合法、后端没有这个函数，
     * 这四种在页面上必须能分开说，否则只剩一句"没能提交"什么都查不出来。
     */
    suspend fun propose(
        packageName: String,
        removal: String,
        note: String = "",
        author: String = "",
        authorId: String = "",
    ): LevelFixResult<Long> {
        if (packageName.isEmpty()) return LevelFixResult.Failed("没有包名", network = false)
        if (removal.isEmpty()) return LevelFixResult.Failed("还没选档位", network = false)
        val proof = repository.callerTokenForLevelFix()
        val payload = buildJsonObject {
            put("p_pkg", packageName)
            put("p_removal", removal)
            put("p_note", note)
            put("p_author", author)
            put("p_author_id", authorId)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：`level_fix_add` 在 Supabase，402 之后提不上去 ——
        // 而这是用户能点的那颗按钮。回包 `{"id": …}` 与 RPC 同一形状，下面那段解析原样复用。
        //
        // 边缘照原函数对「包名为空 / 档位不在那五个词里」回**字面量 `null`**（读不出 id），
        // 于是它落回下面那条 RPC，再拿不到就是那句「后端没接受这条（档位不合法或被限速）」。
        if (EDGE_WRITE_ENABLED) {
            val edgeId = edgeWrite.postJson("/api/v1/level-fixes", payload, proof)
                ?.let { text ->
                    runCatching {
                        JSON.parseToJsonElement(text).jsonObject["id"]?.jsonPrimitive?.longOrNull
                    }.getOrNull()
                }
            if (edgeId != null && edgeId > 0L) return LevelFixResult.Ok(edgeId)
        }
        val text = repository.addLevelFix(payload) ?: return repository.failureReason()
        val id = runCatching {
            JSON.parseToJsonElement(text).jsonObject["id"]?.jsonPrimitive?.longOrNull
        }.getOrNull()
        // 后端对"档位不在名单那五个里"这类是**安静返回 null**，不是报错：这一句也要说清。
        return if (id == null) {
            LevelFixResult.Failed("后端没接受这条（档位不合法或被限速）", network = false)
        } else {
            LevelFixResult.Ok(id)
        }
    }

    /** 给提案 [id] 投 [agree]（true = 确实该这么改），返回投完之后的计数。 */
    suspend fun vote(id: Long, voter: String, agree: Boolean): LevelFixResult<LevelFixVote> {
        if (id <= 0L) return LevelFixResult.Failed("这条提案没有 id", network = false)
        if (voter.isEmpty()) return LevelFixResult.Failed("本机还没有身份", network = false)
        val proof = repository.callerTokenForLevelFix()
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `level_fix_vote` 整体 402。
        // 回包 `{agrees,disagrees,applied,needed}` 与 RPC 同一形状，所以复用 [parseVote]；
        // 提案不存在时边缘回 JSON `null`，读不出来就是 null，正好落回下面那条 RPC。
        if (EDGE_WRITE_ENABLED) {
            val edgePayload = buildJsonObject {
                put("p_id", id)
                put("p_agree", agree)
            }.toString()
            val edgeVote = edgeWrite.postJson("/api/v1/level-fixes/vote", edgePayload, proof)
                ?.let(::parseVote)
            if (edgeVote != null) return LevelFixResult.Ok(edgeVote)
        }
        val payload = buildJsonObject {
            put("p_id", id)
            put("p_voter", voter)
            put("p_agree", agree)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = repository.voteLevelFix(payload) ?: return repository.failureReason()
        val vote = parseVote(text)
        return if (vote == null) {
            LevelFixResult.Failed("后端没接受这一票", network = false)
        } else {
            LevelFixResult.Ok(vote)
        }
    }

    /**
     * 三个维度（级别 / 后果 / 系统应用）现在的票数与本人投的选项；null = 这次没问到。
     *
     * 与 [fixes] 分开一趟：那一趟是历史记录（谁提过什么），这一趟才是页面上百分比的数据。
     * 两者同样只在打开这一页时才请求。
     *
     * **先读边缘，再读 Supabase**（[LEVEL_FIX_SNAPSHOT_READ_ENABLED]）：`level_fix_ballots_for`
     * 也在 402 那一侧，三维度的百分比因此永远是 0。边缘那条 `GET /api/v1/level-fix-ballots?package=…`
     * 给的是「(包, 维度, 选项) → 票数」的平表（0033 起等于基线 + 本机票），本方法把它折成
     * `dimension → (choice → votes)`。
     */
    suspend fun ballots(packageName: String, viewer: String = ""): LevelBallots? {
        if (packageName.isEmpty()) return null
        if (LEVEL_FIX_SNAPSHOT_READ_ENABLED) {
            ballotsFromEdge(packageName)?.let { return it }
        }
        val body = buildJsonObject {
            put("p_pkg", packageName)
            put("p_voter", viewer)
        }.toString()
        val text = repository.levelFixBallotsFor(body) ?: return null
        return runCatching {
            val element = JSON.parseToJsonElement(text)
            if (element is JsonNull) null else parseBallots(element)
        }.getOrNull()
    }

    /**
     * 边缘那条 `GET /api/v1/level-fix-ballots?package=…` → [LevelBallots]；拿不到答 null。
     *
     * 投影**只给计数**，所以另外三格按下面的口径填，一个都不编造：
     *  * `mine`：空表。公开投影里没有「谁投了哪一档」，页面因此不点亮任何选项 ——
     *    这是「本机没记录」，不是「投了不知道」（后者在票数里能看见）；
     *  * `needed` / `shareNeeded`：模型默认值（后端此刻就是 10 与 80%）；
     *  * `applied`：从本机刚读到的那份 [cachedLevelFixes] 推（同一页先读 fixes 再读 ballots）——
     *    有 applied 行就是「已经通过」。还没读过 fixes 时是 `false`，只影响那句「已生效」的话。
     */
    private suspend fun ballotsFromEdge(packageName: String): LevelBallots? {
        val text = repository.edgeReadJson(
            path = "/api/v1/level-fix-ballots",
            query = listOf("package" to packageName),
            // 0050 起带 token 时每行多一个 `mine`（{dimension: choice}，导入的旧票也在内）。
            token = repository.callerTokenForLevelFix(),
        ) ?: return null
        val items = snapshotItems(text) ?: return null
        val votes = mutableMapOf<String, MutableMap<String, Int>>()
        var mine: Map<String, String> = emptyMap()
        for (row in items) {
            if (row.snapshotText("pkg") != packageName) continue
            val dimension = row.snapshotText("dimension")
            val choice = row.snapshotText("choice")
            // 维度 / 选项都是后端约束过的枚举；空串只可能是形状不对的行，跳过而不是画一格 0 票。
            if (dimension.isEmpty() || choice.isEmpty()) continue
            votes.getOrPut(dimension) { mutableMapOf() }[choice] = row.snapshotInt("votes")
            row["mine"]?.let { element ->
                runCatching {
                    element.jsonObject.mapValues { (_, value) -> value.jsonPrimitive.contentOrNull.orEmpty() }
                        .filterValues { it.isNotEmpty() }
                }.getOrNull()?.let { if (it.isNotEmpty()) mine = it }
            }
        }
        return LevelBallots(
            votes = votes,
            mine = mine,
            needed = LevelFix.VOTES_NEEDED,
            shareNeeded = LevelFix.SHARE_NEEDED,
            applied = cachedLevelFixes(packageName).any { it.applied },
        )
    }

    /**
     * 投一个维度的一票，返回投完之后三个维度的完整计数。
     *
     * [dimension] 是 `level` / `impact` / `system`，[choice] 是该维度的选项（后端有约束，只有
     * 那一套值接受）。每人每维度一票，重复投 = 改票；[note] 只有级别维度会存下来当下发依据。
     */
    suspend fun voteBallot(
        packageName: String,
        dimension: String,
        choice: String,
        note: String = "",
        voter: String = "",
        name: String = "",
    ): LevelFixResult<LevelBallots> {
        if (packageName.isEmpty()) return LevelFixResult.Failed("没有包名", network = false)
        if (dimension.isEmpty() || choice.isEmpty()) {
            return LevelFixResult.Failed("还没选选项", network = false)
        }
        if (voter.isEmpty()) return LevelFixResult.Failed("本机还没有身份", network = false)
        val proof = repository.callerTokenForLevelFix()
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `level_fix_ballot_vote_v2` 整体 402。
        // 回包 `{pkg,needed,share,applied,votes,mine}` 比 RPC 多一个 `pkg`，[parseBallots] 读的键
        // 一个不少，所以**复用**它，页面拿到的 [LevelBallots] 语义不变。
        if (EDGE_WRITE_ENABLED) {
            val edgePayload = buildJsonObject {
                put("p_pkg", packageName)
                put("p_dimension", dimension)
                put("p_choice", choice)
                put("p_note", note)
                put("p_name", name)
            }.toString()
            val edgeBallots = edgeWrite.postJson("/api/v1/level-fix-ballots", edgePayload, proof)
                ?.let(::parseBallotsText)
            if (edgeBallots != null) return LevelFixResult.Ok(edgeBallots)
        }
        val payload = buildJsonObject {
            put("p_pkg", packageName)
            put("p_dimension", dimension)
            put("p_choice", choice)
            put("p_note", note)
            put("p_voter", voter)
            // 显示名只为「修正历史」里能认出是谁；旧 APK 不带，历史里就是"匿名"。
            put("p_name", name)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = repository.voteLevelFixBallot(payload) ?: return repository.failureReason()
        val parsed = parseBallotsText(text)
        return if (parsed == null) {
            LevelFixResult.Failed("后端没接受这一票（选项不合法或被限速）", network = false)
        } else {
            LevelFixResult.Ok(parsed)
        }
    }

    /**
     * 这个包现在被盖了什么章（每枚几票、我投了哪一枚、已经盖上去的是哪一枚）。
     *
     * 先看 [StampCache]：详情页不该为了一枚章变成五个请求。**级别修正**那一页要拿准的，
     * 传 [force] = true 直接问后端。null = 没问到——断网，或者后端还没推这张表（那就什么都不画）。
     */
    suspend fun stamps(
        packageName: String,
        viewer: String = "",
        force: Boolean = false,
    ): StampSummary? {
        if (packageName.isEmpty()) return null
        if (!force) StampCache.get(packageName)?.let { return it }
        // **先读边缘**（`GET /api/v1/stamps?package=…`，`stamp_votes_for` 的 D1 版）：Supabase 那条 RPC
        // 现在整体 402，「这枚章几票、我投了哪一枚」于是永远是空的。回包与写侧 `stamp_vote` 是**同一份
        // 形状**（`{counts,applied,applied_votes,needed,share_needed,total}`），所以复用
        // [parseStampsReply]，页面拿到的 [StampSummary] 语义不变。
        //
        // 凭据要传：`mine` 那一格只有认得出身份才能算（边缘按 `package_stamp_votes.voter = <身份号>`
        // 现算，**没 token 一律 false**，不会把匿名读变成 401）。拿不到（401 / 400 / 超时 / 解析不动，
        // 含边缘答字面量 `null`）就往下走原来那条 RPC，行为与以前逐字相同。
        if (EDGE_WRITE_ENABLED) {
            val edgeSummary = repository.edgeReadJson(
                path = "/api/v1/stamps",
                query = listOf("package" to packageName),
                token = repository.callerTokenForLevelFix(),
            )
                ?.let(::parseStampsReply)
            if (edgeSummary != null) {
                // 与下面成功分支一样塞进缓存：详情页不用再问一趟。
                StampCache.put(packageName, edgeSummary)
                return edgeSummary
            }
        }
        val body = buildJsonObject {
            put("p_pkg", packageName)
            put("p_voter", viewer)
        }.toString()
        val text = repository.stampsFor(body) ?: return null
        return runCatching {
            val element = JSON.parseToJsonElement(text)
            if (element is JsonNull) null else parseStamps(element)
        }.getOrNull()?.also { StampCache.put(packageName, it) }
    }

    /**
     * 给这个包盖一枚章（[title] 必须是 [Stamps.TITLES] 里的两字词），返回盖完之后整份计数。
     *
     * 一人一包一票：换一枚就是改票，不会两枚同时挂着。
     */
    suspend fun voteStamp(
        packageName: String,
        title: String,
        voter: String = "",
        name: String = "",
    ): LevelFixResult<StampSummary> {
        if (packageName.isEmpty()) return LevelFixResult.Failed("没有包名", network = false)
        if (title.isEmpty()) return LevelFixResult.Failed("还没选印章", network = false)
        if (voter.isEmpty()) return LevelFixResult.Failed("本机还没有身份", network = false)
        val proof = repository.callerTokenForLevelFix()
        val payload = buildJsonObject {
            put("p_pkg", packageName)
            put("p_title", title)
            put("p_voter", voter)
            put("p_name", name)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `stamp_vote` 整体 402。
        // 与下面那条 RPC **同一份 body**——边缘只认请求头里的 token，`p_voter` / `p_token` 不读，
        // 所以一份串两处共用；回包 `{counts,applied,applied_votes,needed,share_needed,total}`
        // 比 RPC 多 `share` / `total`，[parseStamps] 读的键一个不少，直接复用它。
        // 拿不到 / 非 2xx / 解析不动（含边缘答字面量 `null`）都往下走原来那条。
        if (EDGE_WRITE_ENABLED) {
            val edgeSummary = edgeWrite.postJson("/api/v1/stamps", payload, proof)
                ?.let(::parseStampsReply)
            if (edgeSummary != null) {
                // 与下面成功分支一样塞进缓存：详情页不用再问一趟。
                StampCache.put(packageName, edgeSummary)
                return LevelFixResult.Ok(edgeSummary)
            }
        }
        val text = repository.voteStamp(payload) ?: return repository.failureReason()
        val parsed = runCatching {
            val element = JSON.parseToJsonElement(text)
            if (element is JsonNull) null else parseStamps(element)
        }.getOrNull()
        return if (parsed == null) {
            LevelFixResult.Failed("后端没接受这一票（印章不在名单里，或被限速）", network = false)
        } else {
            // 投完就把这一份塞进缓存：详情页不用再问一趟，点回去当场看到新的票数（和可能的新章）。
            StampCache.put(packageName, parsed)
            LevelFixResult.Ok(parsed)
        }
    }

    /** 一段正文 → [StampSummary]；`stamp_vote` 与边缘 `/api/v1/stamps` 共用（`null` 正文答 null）。 */
    private fun parseStampsReply(text: String): StampSummary? = runCatching {
        val element = JSON.parseToJsonElement(text)
        if (element is JsonNull) null else parseStamps(element)
    }.getOrNull()

    /**
     * 印章那一路的答复；字段都可缺省，后端还没推新表时页面就当「没人盖过」画。
     *
     * `counts` 里后端会把没被投过的章也带上一行 0 票，所以页面直接按 [Stamps.TITLES] 取就行，
     * 不必自己补空行。
     */
    private fun parseStamps(element: kotlinx.serialization.json.JsonElement): StampSummary? = runCatching {
        val o = element.jsonObject
        val counts = o["counts"]?.jsonArray?.map { row ->
            val c = row.jsonObject
            StampCount(
                title = c["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                votes = c["votes"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                share = c["share"]?.jsonPrimitive?.doubleOrNull?.toFloat() ?: 0f,
                mine = c["mine"]?.jsonPrimitive?.booleanOrNull == true,
            )
        }.orEmpty()
        StampSummary(
            counts = counts,
            applied = o["applied"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            appliedVotes = o["applied_votes"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            needed = o["needed"]?.jsonPrimitive?.longOrNull?.toInt() ?: Stamps.NEEDED,
            shareNeeded = o["share_needed"]?.jsonPrimitive?.doubleOrNull?.toFloat()
                ?: Stamps.SHARE_NEEDED,
        )
    }.getOrNull()

    /**
     * 最近的投票记录（谁、在哪个维度、投了什么、写了什么依据），用于「修正历史」。
     *
     * 与 [ballots] 分开一趟：那个给百分比与"我投了什么"，这个给人名、时间和依据。
     * null = 这次没问到（断网、后端还没这个函数）。
     *
     * **先读边缘，再读 Supabase**（[LEVEL_FIX_SNAPSHOT_READ_ENABLED]）：`level_fix_ballot_history`
     * 也在 402 那一侧，这一块因此永远是空的。边缘那条 `GET /api/v1/level-fix-history?package=…`
     * 读的是 0013 的三维选票明细（`level_fix_ballots`），逐人记录都在里面；两边字段名逐字相同
     * （`dimension / choice / name / note / at`），只有信封不同（RPC 裸数组 / 边缘 `{items}`），
     * 由 [parseHistoryRows] 一处兼容。
     *
     * 投影（0033 的 `level_fix_ballots_visible`）答不出这一条：它是「(包, 维度, 选项) → 票数」的
     * 聚合，没有逐人记录。所以历史只覆盖 **CF 时代之后**（票真的写进 D1 之后）的那些行，
     * Supabase 时代的历史票只剩合计、拆不回逐个人 —— 这也是本轮之前这块的实际内容（空）。
     */
    suspend fun history(packageName: String, limit: Int = 30): List<LevelBallotEntry>? {
        if (packageName.isEmpty()) return null
        // 空列表是**真答案**（这个包还没人投过），所以照样返回 `emptyList()`、不回落 RPC ——
        // 回落只会再问一趟 402，把「还没人投」变成「读不到」。边缘的 `limit` 收在 1..100
        // （服务端超过 100 答 400），RPC 那边仍用调用方原本这个数，行为不动。
        if (LEVEL_FIX_SNAPSHOT_READ_ENABLED) {
            historyFromEdge(packageName, limit)?.let { return it }
        }
        val body = buildJsonObject {
            put("p_pkg", packageName)
            put("p_limit", limit)
        }.toString()
        val text = repository.levelFixBallotHistory(body) ?: return null
        return runCatching { parseHistoryRows(JSON.parseToJsonElement(text)) }.getOrNull()
    }

    /** 边缘那条 `GET /api/v1/level-fix-history?package=…` → 历史列表；拿不到答 null。 */
    private suspend fun historyFromEdge(packageName: String, limit: Int): List<LevelBallotEntry>? {
        val text = repository.edgeReadJson(
            path = "/api/v1/level-fix-history",
            query = listOf(
                "package" to packageName,
                // 服务端 `limit` 只收 1..100，超了答 400（那样就白丢一趟、还得回落 RPC）。
                "limit" to limit.coerceIn(1, EDGE_HISTORY_MAX_LIMIT).toString(),
            ),
        ) ?: return null
        return runCatching { parseHistoryRows(JSON.parseToJsonElement(text)) }.getOrNull()
    }

    /**
     * 两种形状 → 历史列表：Supabase 那条 RPC（`level_fix_ballot_history`）答**裸数组**，边缘那条答
     * `{items: […]}`（本层读口的统一信封）。字段名两边逐字相同，所以只有信封这一处不同 ——
     * 在这里一次兼容掉，RPC 的期望一个字不改。
     *
     * 字面量 `null` 与「信封里没有数组」都答 null（调用方据此判「这次没问到」）；`items: []` 是
     * 空列表 = 真的还没有人投。维度 / 选项为空串的行跳过：那是形状不对，不该在历史里画一行空白。
     */
    private fun parseHistoryRows(element: kotlinx.serialization.json.JsonElement): List<LevelBallotEntry>? {
        val rows: JsonArray = when (element) {
            is JsonNull -> return emptyList()
            is JsonArray -> element
            is JsonObject -> when (val items = element["items"]) {
                null, is JsonNull -> return null
                is JsonArray -> items
                else -> return null
            }
            else -> return null
        }
        return rows.mapNotNull { row ->
            val o = row as? JsonObject ?: return@mapNotNull null
            val dimension = o.snapshotText("dimension")
            val choice = o.snapshotText("choice")
            if (dimension.isEmpty() || choice.isEmpty()) return@mapNotNull null
            LevelBallotEntry(
                dimension = dimension,
                choice = choice,
                name = o.snapshotText("name"),
                note = o.snapshotText("note"),
                at = o.snapshotText("at"),
            )
        }
    }

    /**
     * `level_fix_vote` 与边缘 `/api/v1/level-fixes/vote` 是同一个回包，所以共用一份解析。
     *
     * 边缘在「提案不存在」时回字面量 `null`：`jsonObject` 读不动它，这里就答 null，
     * 调用方据此回 Supabase（与改之前 `vote()` 里那段内联解析逐字一致）。
     */
    private fun parseVote(text: String): LevelFixVote? = runCatching {
        val o = JSON.parseToJsonElement(text).jsonObject
        LevelFixVote(
            agrees = o["agrees"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            disagrees = o["disagrees"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            applied = o["applied"]?.jsonPrimitive?.booleanOrNull == true,
            needed = o["needed"]?.jsonPrimitive?.longOrNull?.toInt() ?: LevelFix.VOTES_NEEDED,
        )
    }.getOrNull()

    /** 一段正文 → [LevelBallots]；`level_fix_ballot_vote_v2` 与边缘那条共用（`null` 正文答 null）。 */
    private fun parseBallotsText(text: String): LevelBallots? = runCatching {
        val element = JSON.parseToJsonElement(text)
        if (element is JsonNull) null else parseBallots(element)
    }.getOrNull()

    /** 三个维度的答复；字段都可缺省，后端没给就按 0 画。 */
    private fun parseBallots(element: kotlinx.serialization.json.JsonElement): LevelBallots? = runCatching {
        val o = element.jsonObject
        val votes = o["votes"]?.jsonObject?.mapValues { (_, dimension) ->
            dimension.jsonObject.mapValues { (_, count) -> count.jsonPrimitive.longOrNull?.toInt() ?: 0 }
        }.orEmpty()
        val mine = o["mine"]?.jsonObject?.mapValues { (_, choice) ->
            choice.jsonPrimitive.contentOrNull.orEmpty()
        }.orEmpty()
        LevelBallots(
            votes = votes,
            mine = mine,
            needed = o["needed"]?.jsonPrimitive?.longOrNull?.toInt() ?: LevelFix.VOTES_NEEDED,
            shareNeeded = o["share"]?.jsonPrimitive?.doubleOrNull?.toFloat() ?: LevelFix.SHARE_NEEDED,
            applied = o["applied"]?.jsonPrimitive?.booleanOrNull == true,
        )
    }.getOrNull()

    /** 一行 [fixes] 的答复；每个字段都可缺省，老答复照样读得懂。 */
    private fun parseLevelFix(element: kotlinx.serialization.json.JsonElement): LevelFix {
        val o = element.jsonObject
        val notes = o["notes"]?.let { notesElement ->
            runCatching {
                notesElement.jsonObject.mapValues { (_, value) -> value.jsonPrimitive.contentOrNull.orEmpty() }
            }.getOrDefault(emptyMap())
        }.orEmpty()
        return LevelFix(
            id = o["id"]?.jsonPrimitive?.longOrNull ?: 0L,
            removal = o["removal"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            notes = notes,
            author = o["author"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            authorId = o["author_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            createdAt = o["created_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            agrees = o["agrees"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            disagrees = o["disagrees"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            mine = o["mine"]?.jsonPrimitive?.booleanOrNull,
            applied = o["applied"]?.jsonPrimitive?.booleanOrNull == true,
            appliedAt = o["applied_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            superseded = o["superseded"]?.jsonPrimitive?.booleanOrNull == true,
            needed = o["needed"]?.jsonPrimitive?.longOrNull?.toInt() ?: LevelFix.VOTES_NEEDED,
            shareNeeded = o["share"]?.jsonPrimitive?.doubleOrNull?.toFloat() ?: LevelFix.SHARE_NEEDED,
        )
    }
}

/**
 * 按包名的「上次拿到的级别修正」，进程级。
 *
 * 放进程里而不是落盘：它只用来给应用详情页那一行画计数，掉了一次就从 0 开始，用户看不出来，
 * 也不该为此往磁盘上多写一个文件。上限按包名数截断——应用列表可能有几百个包，但真正点开看过的
 * 只有几十个。
 */
internal object LevelFixCache {
    private const val MAX_PACKAGES = 64

    private val entries = LinkedHashMap<String, List<LevelFix>>(MAX_PACKAGES, 0.75f, true)

    fun get(packageName: String): List<LevelFix> = synchronized(entries) {
        entries[packageName].orEmpty()
    }

    fun put(packageName: String, fixes: List<LevelFix>) = synchronized(entries) {
        entries[packageName] = fixes
        while (entries.size > MAX_PACKAGES) {
            val oldest = entries.keys.firstOrNull() ?: break
            entries.remove(oldest)
        }
    }

    /** 本机提交或投票之后立刻让缓存变成刚拿到的样子，详情页那一行不用等下一趟网络。 */
    fun patch(packageName: String, fixes: List<LevelFix>) = put(packageName, fixes)
}

/**
 * 边缘 `/api/v1/level-fix-history` 的 `limit` 上限（超过它服务端答 400）。
 *
 * 与 `edge/src/levelfix-history.js` 的 `MAX_LIMIT` / `snapshot-read.js` 的 `MAX_LIMIT` 是同一个数；
 * 超出去的那一趟会被判 `invalid_query`、客户端只能回落 RPC（那边 402），白丢一次请求。
 */
private const val EDGE_HISTORY_MAX_LIMIT: Int = 100