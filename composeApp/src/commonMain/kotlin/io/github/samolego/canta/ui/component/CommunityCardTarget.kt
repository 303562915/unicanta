package io.github.samolego.canta.ui.component

/**
 * 帖子正文里的分享卡片指向的应用内目标。
 *
 * 新卡片只写内部 URI（`canta://plan/12`、`canta://app/via`、
 * `canta://suggestion/123`、`canta://airport/7`），不再把 GitHub / Pages 的外链
 * 写进正文。老的 `#share/<id>` / `#airport/<id>` 链接继续识别成同一张卡片，
 * 这样历史帖里也不会再露出域名。
 */
sealed interface CommunityCardTarget {
    data class Plan(val id: Long) : CommunityCardTarget
    data class App(val source: String, val key: String) : CommunityCardTarget
    data class Airport(val id: Long) : CommunityCardTarget
}

private val LegacyShareUrl = Regex(
    "^https://303562915\\.github\\.io/unicanta/#share/([1-9][0-9]*)$",
    RegexOption.IGNORE_CASE,
)
private val LegacyAirportUrl = Regex(
    "^https://303562915\\.github\\.io/unicanta/#airport/([1-9][0-9]*)$",
    RegexOption.IGNORE_CASE,
)
private val PlanUri = Regex("^canta://plan/([1-9][0-9]*)$", RegexOption.IGNORE_CASE)
private val AppUri = Regex("^canta://(app|suggestion)/([A-Za-z0-9_.-]+)$", RegexOption.IGNORE_CASE)
private val AirportUri = Regex("^canta://airport/([1-9][0-9]*)$", RegexOption.IGNORE_CASE)

/** 内部 URI 或老的分享链接 → 卡片目标；其它地址返回 null，继续按普通链接处理。 */
fun communityCardTargetOf(uri: String): CommunityCardTarget? {
    val value = uri.trim()
    (LegacyShareUrl.matchEntire(value) ?: PlanUri.matchEntire(value))?.let { match ->
        return CommunityCardTarget.Plan(match.groupValues[1].toLongOrNull() ?: return null)
    }
    (LegacyAirportUrl.matchEntire(value) ?: AirportUri.matchEntire(value))?.let { match ->
        return CommunityCardTarget.Airport(match.groupValues[1].toLongOrNull() ?: return null)
    }
    AppUri.matchEntire(value)?.let { match ->
        val source = match.groupValues[1].lowercase()
        return CommunityCardTarget.App(source, match.groupValues[2])
    }
    return null
}

fun communityPlanUri(id: Long): String = "canta://plan/$id"

fun communityAppUri(source: String, key: String): String = "canta://$source/$key"

fun communityAirportUri(id: Long): String = "canta://airport/$id"
