package io.github.samolego.canta.data.community

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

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
data class TitleSheet(
    val owner: String = "",
    val comments: Int = 0,
    val targets: Int = 0,
    val items: List<TitleItem> = emptyList(),
) {
    val earned: List<TitleItem> get() = items.filter { it.have }
}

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

    /** 某人的称号目录与进度；[owner] 为空也照问（没身份的人也能看介绍）。 */
    suspend fun titlesFor(owner: String): TitleSheet? {
        val body = buildJsonObject { put("p_owner", owner) }.toString()
        val text = rpc.post("titles_for", body) ?: return null
        return runCatching {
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
    }

    /**
     * 某人的赞助明细（点「赞助者」那枚称号时用）。
     *
     * 失败返回 null，与 `titlesFor` 同一套语义；空对象（后端认不出这个人）也当 null。
     */
    suspend fun sponsorByOwner(owner: String): SponsorOwnerDetail? {
        val body = buildJsonObject { put("p_owner", owner) }.toString()
        val text = rpc.post("sponsor_by_owner", body) ?: return null
        return runCatching {
            val o = json.parseToJsonElement(text).jsonObject
            val who = o.str("owner")
            if (who.isEmpty()) return null
            SponsorOwnerDetail(
                owner = who,
                totalExact = o["total_exact"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: 0.0,
                count = o.num("count"),
                entries = o["entries"]?.jsonArray?.mapNotNull { el ->
                    runCatching {
                        val row = el.jsonObject
                        SponsorDetailEntry(
                            id = row["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
                            kind = row.str("kind").ifBlank { "money" },
                            amountExact = row["amount_exact"]?.jsonPrimitive?.contentOrNull
                                ?.toDoubleOrNull() ?: 0.0,
                            tokenCount = row.num("token_count"),
                            note = row.str("note"),
                            anonymous = row["anonymous"]?.jsonPrimitive?.booleanOrNull == true,
                            createdAt = row.str("created_at"),
                        )
                    }.getOrNull()
                }.orEmpty(),
            )
        }.getOrNull()
    }
}

/** 字符串字段；缺字段、类型不对、`null` 都算空串。 */
private fun kotlinx.serialization.json.JsonObject.str(key: String): String =
    runCatching { get(key)?.jsonPrimitive?.contentOrNull }.getOrNull().orEmpty()

/** 整数字段；数字写成字符串也认。 */
private fun kotlinx.serialization.json.JsonObject.num(key: String): Int =
    runCatching { get(key)?.jsonPrimitive?.intOrNull }.getOrNull()
        ?: runCatching { get(key)?.jsonPrimitive?.contentOrNull?.toIntOrNull() }.getOrNull()
        ?: 0
