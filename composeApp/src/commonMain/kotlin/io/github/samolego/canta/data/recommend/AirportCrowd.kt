package io.github.samolego.canta.data.recommend

import kotlinx.serialization.Serializable

/**
 * 「众筹机场」这一格的数据：一群人合买同一家的订阅，凑够人数就开团。
 *
 * 与 [CommunityAirport] 分开一条数据线，理由和「机场 ≠ 商城」一样：机场投票回答的是
 * 「这家的东西好不好」，众筹回答的是「这单谁一起出钱」。票数够不够决定它上不上推荐，
 * 人数够不够决定这一团成不成，两套门槛混在一张表里，改一边就会牵动另一边。
 *
 * 后端还没推这张表时列表是空的（见 `crowd_airports`），页面说明一句就够，不是报错。
 */
@Serializable
data class CrowdAirport(
    val id: Long = 0L,
    val name: String = "",
    /** 官网或邀请页，可能为空。 */
    val url: String = "",
    /** 每人分摊的原文：`¥18 / 人 / 季`。币种和周期都保留，客户端不算汇率。 */
    val share: String = "",
    val summary: String = "",
    val author: String = "",
    val authorId: String = "",
    val createdAt: String = "",
    /** 凑够几个人开团。 */
    val target: Int = 10,
    /** 已经认筹了几个人。 */
    val joined: Int = 0,
    /** `open` 征集 / `funded` 已凑够 / `closed` 已关闭，认不出的一律按 `open` 画。 */
    val status: String = "open",
    /** 这个身份认过没有。 */
    val pledged: Boolean = false,
    /** 是不是这个身份自己发起的：自己发起的可以看，但不再重复认筹。 */
    val mine: Boolean = false,
    /** 周期：`month` / `quarter` / `half` / `year` / `once`，空串 = 没填。 */
    val period: String = "",
    /** 整单总价；null = 只贴了人均。 */
    val groupTotal: Double? = null,
    /** 发车细节：几号开、怎么分、谁收钱、注意事项。 */
    val details: String = "",
    /** 我们这边的合买群（`conversations.id`）；null = 还没建群。 */
    val groupId: Long? = null,
) {
    /** 图标方块里的字，与机场条目一致。 */
    val tileMark: String get() = name.trim().take(1).ifBlank { "?" }

    /** 周期怎么说：`月付` / `季付` / `按量`；没填就给空串（那一行不画）。 */
    val periodLabel: String
        get() = when (period.lowercase()) {
            "month" -> "月付"
            "quarter" -> "季付"
            "half" -> "半年付"
            "year" -> "年付"
            "once" -> "按量"
            else -> ""
        }

    /** 「¥18/人 · 季付」：金额与周期拼一行；两样都没有就是空串。 */
    val amountLine: String
        get() = listOfNotNull(
            share.ifBlank { null }?.let { if (it.startsWith("¥")) "$it/人" else "¥$it/人" },
            periodLabel.ifBlank { null },
        ).joinToString(" · ")

    /** 总价那一格：`整单 ¥108`；没填就不画。 */
    val totalLine: String
        get() = groupTotal?.let { "整单 ¥${it.toString().removeSuffix(".0")}" }.orEmpty()

    /** 0f–1f；目标人数为 0 时按 0 算，不除以零。 */
    val progress: Float
        get() = if (target <= 0) 0f else (joined.toFloat() / target).coerceIn(0f, 1f)

    /** 一行小字：分摊 · 人数组。空的那几项不画。 */
    val metaLine: String
        get() = listOfNotNull(
            share.ifBlank { null },
            "已认筹 $joined / ${target.coerceAtLeast(1)} 人",
        ).joinToString(" · ")

    /** `open` / `funded` / `closed` 的中文说法。 */
    val statusLabel: String
        get() = when (status.lowercase()) {
            "funded" -> "已凑够"
            "closed" -> "已关闭"
            else -> "征集中"
        }

    /** 还能认筹：没关闭、没凑够、也不是自己发起的。 */
    val joinable: Boolean get() = status.lowercase() == "open" && !mine

    /**
     * 这一团筹够了没有：够人数才开群，也才让认筹的人进群（后端在满员那一刻把人拉进去）。
     *
     * 两个来源取其一：后端标了 `funded`，或者现场人数已经到目标（列表是上一次拉的，慢一拍）。
     */
    val isFunded: Boolean
        get() = status.equals("funded", ignoreCase = true) ||
            (target > 0 && joined >= target)

    /** 进度那一行：凑够了说成团，还差几个就说差几个。 */
    val progressLabel: String
        get() = when {
            status.equals("funded", ignoreCase = true) -> "人数够了，等发起人开团"
            target > joined -> "还差 ${target - joined} 人"
            else -> "人数够了，等结算"
        }
}

/** 一次认筹之后服务器回答的几个数。 */
data class CrowdPledgeResult(
    val joined: Int = 0,
    val target: Int = 0,
    val status: String = "open",
    val pledged: Boolean = false,
    /** 认筹之后被拉进的合买群；null = 这一条还没建群。 */
    val groupId: Long? = null,
) {
    /** 这一次认筹把这一团凑够了：页面据此说一句「凑够了」。 */
    val funded: Boolean get() = status.equals("funded", ignoreCase = true)
}
