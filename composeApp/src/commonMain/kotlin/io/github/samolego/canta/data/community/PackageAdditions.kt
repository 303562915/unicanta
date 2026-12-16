package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * 一个「总库里本来没有的包」：用户把它上报进来，票够了就并入名单。
 *
 * 为什么需要它：应用列表只画这台手机装着的包，总库（`site/bloat/bloat_list.json`）只收上游
 * UAD 认得的包。于是「某个包被人删了、重启之后本机已经扫不到」这种情况在两边都查不到 ——
 * 列表里没有那一行（包不在机器上），总库里也没有那一条（上游没收）。要回答「它是什么、
 * 能不能删」，唯一的办法是有人能把它写进库里。
 *
 * 后端：`public.package_additions` / `package_addition_*`（见
 * `server/supabase/migrations/20261129200000_package_additions.sql`）。
 * 通过之后由 `bloat-corrections.yml` 合并进 `site/bloat/bloat_extra.json`，手机下一次核对名单时看到。
 *
 * `@Serializable`：这一份要进 `ScreenCache`（公开投影那条路把整张 `package_additions` 落盘），
 * 而 `ScreenCache.put` 是 reified 的、要靠生成的序列化器，没有它这里编不过。
 */
@Serializable
data class PackageAddition(
    val id: Long,
    val pkg: String,
    /** 人能认出的名字；空 = 提交的人也不知道，页面上退回包名。 */
    val name: String,
    /** 建议档位，与名单同一套写法：`Recommended` / `Advanced` / `Expert` / `Unsafe` / `System`。 */
    val removal: String,
    val notes: String,
    val author: String,
    val device: String,
    val agrees: Int,
    val disagrees: Int,
    /** 后端判定票够了，等下发。 */
    val applied: Boolean,
    /** 已经写进 `bloat_extra.json`：这时手机（下一次核对之后）就能在总库里搜到它。 */
    val published: Boolean,
    val needed: Int,
    /** 本机投的是哪一票；null = 还没投。 */
    val mine: Boolean?,
    /** `mine` 是否由服务端明确给出；false = 旧边缘 / 公开快照缺这一格，读口继续按本机记忆叠加。 */
    val mineKnown: Boolean = false,
) {
    companion object {
        /**
         * 与后端 `package_additions_pkg_check` 同一条正则：至少两段、只含字母数字下划线。
         *
         * 客户端先按它拦一次，用户打错的包名在开对话框时就灰掉提交键，而不是发一趟请求换回
         * 一句"后端没接受"。
         */
        private val PACKAGE_PATTERN = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

        fun looksLikePackage(value: String): Boolean = PACKAGE_PATTERN.matches(value.trim())

        /** 说明至少这么长：一两个字（"垃圾"）不算说明，后端也按这个门槛收。 */
        const val NOTES_MIN = 4

        /**
         * 通过门槛：几票认同就算收进库里。
         *
         * 与后端 `private.package_addition_needed()` 同步——线上那个函数体现在是 `select 1`
         * （2026-12-15 查 `pg_get_functiondef` 核过；此前这里写 3 是错的）。这一格
         * **后端每次回答都会带**（`package_addition_get` 的 `needed`），只有公开投影那条路
         * 没有它；那条路算「还差几票」时只能用这个常量，所以后端哪天改了门槛，这边要么跟着改，
         * 要么让投影把这一格一起下发。
         */
        const val VOTES_NEEDED = 1
    }
}

/**
 * 上报与投票。
 *
 * 与 [LevelFixRepository] 分开一个类而不是塞进 `PlanRepository`：这一路只在「搜不到这个包」
 * 那一屏才会用到，塞进那个已经两千多行的仓储里只会让它更难读。
 */
class PackageAdditionsRepository(private val repository: PlanRepository) {

    /**
     * `Json.parseToJsonElement` 的接收者：序列化 1.6 起顶层扩展已移除，只能走实例
     * （`PlanRepository` / `LevelFixRepository` 里也是这么用的）。
     */
    private val JSON = Json { ignoreUnknownKeys = true }

    /**
     * 写路径的 Cloudflare 备胎（见 [EdgeWrite] / [EDGE_WRITE_ENABLED]）。
     *
     * 自己拿一份裸 [HttpClient]：`PlanRepository` 的 client 是 `private`，为此把它放开会让两个仓储
     * 缠在一起。纯 POST + 读正文，不需要那套 RPC 配置（与 `AppMirror` 同一写法）；`lazy` 是为了
     * 不进这一屏的页面一行都不碰它。
     */
    private val edgeWrite: EdgeWrite by lazy {
        EdgeWrite(HttpClient(), EDGE_API_BASE_URL)
    }

    /**
     * 这个包在总库里的档案；null = 没有，或者这次没问到。
     *
     * [viewer] 是本机身份号，答复里的 `mine` 按它标出本机投过哪一票。
     */
    suspend fun state(pkg: String, viewer: String = ""): PackageAddition? {
        if (pkg.isEmpty()) return null
        // 公开快照快源（开关 [PACKAGE_ADDITIONS_SNAPSHOT_READ_ENABLED] 打开）：本机 ScreenCache →
        // CF 刷新 → 拿不到才问原来的 `package_addition_get`。
        //
        // 拿不到 ≠ 没有这个包：那一层在超时、非 200、太旧、解析不动、空表、筛不出这个 pkg 时都答
        // null，于是这一趟继续问后端，页面不会因为这一层把「总库里有没有它」判成没有。
        //
        // 边缘带 token 时已按查看者给出 `mine`（含导入旧票）；旧边缘缺这一格时才由本机记忆补，
        // 没记过保持 `null`（=「不知道」，按钮不点亮，而不是画成投了反对）。
        repository.packageAdditionSnapshot(pkg, viewer)?.let { row ->
            // 服务端已明确给出 mine（包括 null = 没投）时以它为准；旧边缘缺格才退回本机记忆。
            if (row.mineKnown) return row
            val mine = MyPostVotes.packageAdditionMine(row.id, viewer)
            return if (mine == null) row else row.copy(mine = mine)
        }
        val body = buildJsonObject {
            put("p_pkg", pkg)
            put("p_voter", viewer)
        }.toString()
        val text = repository.packageAddition(body) ?: return null
        return runCatching {
            val element = JSON.parseToJsonElement(text)
            if (element is JsonNull) null else parse(element)
        }.getOrNull()
    }

    /**
     * 上报（或改写）一个总库里没有的包，签 [author]、算在 [authorId] 名下。
     *
     * 提交人顺手算一票认同，所以还差 `needed - 1` 个人。后端对"包名/档位/说明不合格"是安静
     * 返回 null，不是报错，这一句也要说清（见 [LevelFixResult.Failed]）。
     */
    suspend fun report(
        pkg: String,
        name: String,
        removal: String,
        notes: String,
        device: String = "",
        author: String = "",
        authorId: String = "",
    ): LevelFixResult<PackageAddition> {
        if (!PackageAddition.looksLikePackage(pkg)) {
            return LevelFixResult.Failed("包名不像一个应用包名", network = false)
        }
        if (removal.isEmpty()) return LevelFixResult.Failed("还没选档位", network = false)
        if (name.isBlank()) return LevelFixResult.Failed("还没写名字", network = false)
        if (notes.trim().length < PackageAddition.NOTES_MIN) {
            return LevelFixResult.Failed("说明太短", network = false)
        }
        val proof = repository.callerTokenForLevelFix()
        val payload = buildJsonObject {
            put("p_pkg", pkg.trim())
            put("p_name", name.trim())
            put("p_removal", removal)
            put("p_notes", notes.trim())
            put("p_device", device.trim())
            put("p_author", author)
            put("p_author_id", authorId)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `package_addition_add` 整体 402。
        // 与下面那条 RPC **同一份 body**——边缘只认请求头里的 token，`p_token` 它不读，所以
        // 一份串两处共用；回包与 `package_addition_get` 同形（14 键），直接复用 [parseReply]。
        // 拿不到 / 非 2xx / 解析不动（含边缘答字面量 `null`）都往下走原来那条。
        if (EDGE_WRITE_ENABLED) {
            val edgeAddition = edgeWrite.postJson("/api/v1/package-additions", payload, proof)
                ?.let(::parseReply)
            if (edgeAddition != null) {
                // 与下面成功分支同一笔记忆：投影里没有 `mine`，不记的话提交完再看这一屏会是「还没投」。
                // 读路径同样优先走边缘投影：`package_additions_visible` 已即时并集本机写入。
                MyPostVotes.markPackageAdditionVote(edgeAddition.id, true)
                repository.invalidatePackageAdditionSnapshot()
                return LevelFixResult.Ok(edgeAddition)
            }
        }
        val text = repository.addPackageAddition(payload) ?: return repository.failureReason()
        val parsed = runCatching {
            val element = JSON.parseToJsonElement(text)
            if (element is JsonNull) null else parse(element)
        }.getOrNull()
        return if (parsed == null) {
            LevelFixResult.Failed("后端没接受这条（包名、档位或说明不合格，或被限速）", network = false)
        } else {
            // 后端把提交人顺手算成一票认同，所以这一笔也记进本机记忆：投影里没有 `mine` 那一格，
            // 不记的话提交完再看这一屏，按钮会显示成「还没投」。
            MyPostVotes.markPackageAdditionVote(parsed.id, true)
            LevelFixResult.Ok(parsed)
        }
    }

    /** 给上报 [id] 投 [agree]（true = 该收进库里），返回投完之后的整份状态。 */
    suspend fun vote(id: Long, voter: String, agree: Boolean = true): LevelFixResult<PackageAddition> {
        if (id <= 0L) return LevelFixResult.Failed("这条上报没有 id", network = false)
        if (voter.isEmpty()) return LevelFixResult.Failed("本机还没有身份", network = false)
        val proof = repository.callerTokenForLevelFix()
        // 先试边缘（见 [EDGE_WRITE_ENABLED]）：Supabase 的 `package_addition_vote` 整体 402。
        // 回包形状同 `package_addition_get`（多一个 `share`，模型里没有，[parse] 不读它），
        // 所以**复用** [parse]；上报不存在时边缘回字面量 `null`，读不动就落回下面那条 RPC。
        if (EDGE_WRITE_ENABLED) {
            val edgePayload = buildJsonObject {
                put("p_id", id)
                put("p_agree", agree)
            }.toString()
            val edgeAddition = edgeWrite.postJson("/api/v1/package-addition-votes", edgePayload, proof)
                ?.let(::parseReply)
            if (edgeAddition != null) {
                // 与下面成功分支同一笔记忆：投影里没有 `mine`，不记的话投完再看这一屏又变「还没投」。
                MyPostVotes.markPackageAdditionVote(edgeAddition.id, agree)
                repository.invalidatePackageAdditionSnapshot()
                return LevelFixResult.Ok(edgeAddition)
            }
        }
        val payload = buildJsonObject {
            put("p_id", id)
            put("p_voter", voter)
            put("p_agree", agree)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        val text = repository.votePackageAddition(payload) ?: return repository.failureReason()
        val parsed = parseReply(text)
        return if (parsed == null) {
            LevelFixResult.Failed("后端没接受这一票", network = false)
        } else {
            // 这一票真写进去了才记：投影里没有 `mine`，快照读回来时靠本机记忆补（见 [MyPostVotes]）。
            MyPostVotes.markPackageAdditionVote(parsed.id, agree)
            LevelFixResult.Ok(parsed)
        }
    }

    /** 一段正文 → [PackageAddition]；`package_addition_vote` 与边缘那条共用（`null` 正文答 null）。 */
    private fun parseReply(text: String): PackageAddition? = runCatching {
        val element = JSON.parseToJsonElement(text)
        if (element is JsonNull) null else parse(element)
    }.getOrNull()

    /** 一行答复；字段都可缺省，后端还没推这张表时页面按"没有"画。 */
    private fun parse(element: kotlinx.serialization.json.JsonElement): PackageAddition? = runCatching {
        val o = element.jsonObject
        val id = o["id"]?.jsonPrimitive?.longOrNull ?: return null
        PackageAddition(
            id = id,
            pkg = o["pkg"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            removal = o["removal"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            notes = o["notes"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            author = o["author"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            device = o["device"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            agrees = o["agrees"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            disagrees = o["disagrees"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
            applied = o["applied"]?.jsonPrimitive?.booleanOrNull == true,
            published = o["published"]?.jsonPrimitive?.booleanOrNull == true,
            needed = o["needed"]?.jsonPrimitive?.longOrNull?.toInt() ?: PackageAddition.VOTES_NEEDED,
            mine = o["mine"]?.jsonPrimitive?.booleanOrNull,
            mineKnown = o.containsKey("mine"),
        )
    }.getOrNull()
}
