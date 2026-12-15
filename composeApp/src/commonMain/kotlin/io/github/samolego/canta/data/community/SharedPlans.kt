package io.github.samolego.canta.data.community

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import io.github.samolego.canta.data.app.AppInfo
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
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
 * 清单里 `icon` 的格式：`icon64:<边长>:<base64>`，内容是 `边长²` 个 ARGB 字节（每像素 4 字节：
 * A、R、G、B）。写在这里而不是 UI 里，是因为**写入端**（[SharedPlanStore.add]）与**读取端**
 * （方案卡上的拼图）必须用同一个约定，改一处忘了另一处就会静默崩成色块。
 */
const val SHARED_PLAN_ICON_PREFIX = "icon64:"

/** 图标边长（像素）：64 足够 30dp 的格子用，再大就是白白放大 RPC。 */
const val SHARED_PLAN_ICON_SIDE = 64

/**
 * 一份分享出去的方案里的一行：装的是什么。
 *
 * 只留包名与当时看到的显示名——读的人照着装，名字变了也不会认错包。
 */
@Serializable
data class SharedPlanApp(
    @SerialName("package") val packageName: String = "",
    val name: String = "",
    /**
     * 图标：`icon64:<边长>:<base64>`，内容是原始 ARGB 字节（见 [SHARED_PLAN_ICON_PREFIX]）。
     * 方案卡左边按这个拼成 2×2 小图；空串表示分享时没拿到图标，格子退回首字母。
     */
    val icon: String = "",
) {
    /** 界面上怎么叫它：有名字用名字，没有就退回包名。 */
    val label: String get() = name.ifBlank { packageName }

    /**
     * 图标解码后的 ARGB 像素（[SHARED_PLAN_ICON_SIDE]²，每像素一个 Int）；没有图标或格式不对时
     * 为 null，格子退回首字母。
     *
     * 解码放在这里而不是 composable 里：卡片每次重组都要用它，放在数据类上就能 `remember(icon)`
     * 只算一次。
     */
    @OptIn(ExperimentalEncodingApi::class)
    val iconPixels: IntArray?
        get() {
            if (!icon.startsWith(SHARED_PLAN_ICON_PREFIX)) return null
            val rest = icon.removePrefix(SHARED_PLAN_ICON_PREFIX)
            val side = rest.substringBefore(':').toIntOrNull() ?: return null
            if (side != SHARED_PLAN_ICON_SIDE) return null
            val bytes = runCatching { Base64.decode(rest.substringAfter(':')) }.getOrNull() ?: return null
            val expected = side * side * 4
            if (bytes.size != expected) return null
            return IntArray(side * side) { index ->
                val i = index * 4
                val a = bytes[i].toInt() and 0xff
                val r = bytes[i + 1].toInt() and 0xff
                val g = bytes[i + 2].toInt() and 0xff
                val b = bytes[i + 3].toInt() and 0xff
                (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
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

    /**
     * 把 `AppInfo.icon` 缩成 64×64 的 ARGB×4096 像素并 base64。
     *
     * 为什么自己定格式而不是 PNG：commonMain 里**没有**图片编码器（只有
     * `decodeToImageBitmap()` 解码），Android / desktop 各要一套 `expect/actual`；而这份数据只要
     * 自家客户端读得回来。64×64 ARGB 原始像素 16 KB，base64 后约 22 KB，一屏几份不算贵；后端
     * `shared_plan_add` 会把超过 24 KB 的 `icon` 丢掉（见迁移）。
     *
     * 采样是自己做的最近邻缩放：`toPixelMap()` 在 commonMain 可用，`drawImage` 缩放要按平台
     * 各写一遍，不值当。
     */
    @OptIn(ExperimentalEncodingApi::class)
    private fun iconPayload(bitmap: ImageBitmap?): String {
        if (bitmap == null) return ""
        val side = 64
        val pixels = bitmap.toPixelMap()
        val argb = ByteArray(side * side * 4)
        for (y in 0 until side) {
            val sy = (y * bitmap.height / side).coerceIn(0, bitmap.height - 1)
            for (x in 0 until side) {
                val sx = (x * bitmap.width / side).coerceIn(0, bitmap.width - 1)
                val color = pixels[sx, sy]
                val i = (y * side + x) * 4
                argb[i] = (color.alpha * 255).toInt().toByte()
                argb[i + 1] = (color.red * 255).toInt().toByte()
                argb[i + 2] = (color.green * 255).toInt().toByte()
                argb[i + 3] = (color.blue * 255).toInt().toByte()
            }
        }
        return "$SHARED_PLAN_ICON_PREFIX$side:${Base64.encode(argb)}"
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
                                put("icon", iconPayload(app.icon))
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
