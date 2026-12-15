package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.app.AppInfo
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * 一份分享出去的方案里的一行：装的是什么。
 *
 * 只留包名与当时看到的显示名——读的人照着装，名字变了也不会认错包。
 */
@Serializable
data class SharedPlanApp(
    @SerialName("package") val packageName: String = "",
    val name: String = "",
) {
    /** 界面上怎么叫它：有名字用名字，没有就退回包名。 */
    val label: String get() = name.ifBlank { packageName }
}

/**
 * 别人分享出来的一份「我这台手机装了哪些软件」。
 *
 * 和方案（`plans`，那是**要卸掉哪些**）不是一回事：这一份是**留着用哪些**，看的人照着装。
 * 后端那边是 `shared_plans` 一张表 + 三个函数（见 `server/supabase/migrations/20261215160000_shared_plans.sql`）。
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
    /** 有多少人点过「推荐」。 */
    val recommends: Int = 0,
    /** 这台手机投过没有：灯亮着的那一颗就是「推荐过了」。 */
    val mine: Boolean = false,
) {
    val appCount: Int get() = apps.size
}

/**
 * 「分享方案」那一页的后端：一份清单的读写。
 *
 * 与帖子/兑换那些一样走 [CommunityRpc]（同一个后台、同一份身份凭据），不再往 `PlanRepository`
 * 里挤——那个类已经四千多行，再加一块必然撞车。
 *
 * 三个调用各自对应一个 Postgres 函数：`shared_plans` / `shared_plan_add` / `shared_plan_vote`。
 * 老后端没有这几个函数时 [functionMissing] 为真，页面据此说「这个版本的服务端还不支持」而不是
 * 报一个红字。
 */
class SharedPlanStore(private val rpc: CommunityRpc) {

    private val json = Json { ignoreUnknownKeys = true }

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
    suspend fun list(viewer: String = ""): List<SharedPlan>? {
        val body = buildJsonObject { put("p_voter", viewer) }.toString()
        val text = rpc.post("shared_plans", body) ?: return null
        return runCatching {
            json.decodeFromString(ListSerializer(SharedPlan.serializer()), text)
        }.getOrNull()
    }

    /**
     * 分享一份清单：从这台手机装着的应用里挑出来的那些。
     *
     * 后端会再校验一遍（标题非空、清单非空、最多 300 项），并把这台机器记在 [authorId] 名下；
     * 答回来的是这一份的编号，没发出去就是 null。
     */
    suspend fun add(
        title: String,
        summary: String,
        apps: List<AppInfo>,
        author: String,
        authorId: String,
        model: String = "",
        rom: String = "",
    ): Long? {
        if (title.isBlank() || apps.isEmpty()) return null
        val token = rpc.token()
        val body = buildJsonObject {
            put("p_title", title)
            put("p_summary", summary)
            put(
                "p_apps",
                buildJsonArray {
                    apps.forEach { app ->
                        add(
                            buildJsonObject {
                                put("package", app.packageName)
                                put("name", app.name)
                            },
                        )
                    }
                },
            )
            put("p_author", author)
            put("p_author_id", authorId)
            put("p_model", model)
            put("p_rom", rom)
            if (token.isNotEmpty()) put("p_token", token)
        }.toString()
        val text = rpc.post("shared_plan_add", body) ?: return null
        return runCatching {
            json.parseToJsonElement(text).jsonObject["id"]?.jsonPrimitive?.longOrNull
        }.getOrNull()
    }

    /**
     * 给清单 [id] 投一票「推荐」，答回来的是它现在的推荐数；没投上就是 null。
     *
     * 一台机器一份清单只算一票（后端主键管住），重复点不会变成两票，所以这里不必先问「投过没」。
     */
    suspend fun vote(id: Long, voter: String): Int? {
        if (id <= 0L) return null
        val token = rpc.token()
        val body = buildJsonObject {
            put("p_id", id)
            put("p_voter", voter)
            if (token.isNotEmpty()) put("p_token", token)
        }.toString()
        val text = rpc.post("shared_plan_vote", body) ?: return null
        return runCatching {
            json.parseToJsonElement(text).jsonObject["recommends"]?.jsonPrimitive?.longOrNull?.toInt()
        }.getOrNull()
    }
}
