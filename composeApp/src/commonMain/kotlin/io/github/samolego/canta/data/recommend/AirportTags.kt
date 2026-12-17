package io.github.samolego.canta.data.recommend

import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.af_tag_ai
import io.github.samolego.canta.generated.resources.af_tag_backup
import io.github.samolego.canta.generated.resources.af_tag_cheap
import io.github.samolego.canta.generated.resources.af_tag_fast
import io.github.samolego.canta.generated.resources.af_tag_pure
import io.github.samolego.canta.generated.resources.af_tag_value
import org.jetbrains.compose.resources.StringResource

/** 机场详情里的多维标签：一人对每个标签可投一票，票数进排行榜和筛选。 */
data class AirportTag(val key: String, val labelRes: StringResource)

val AirportTags = listOf(
    AirportTag("pure", Res.string.af_tag_pure),
    AirportTag("value", Res.string.af_tag_value),
    AirportTag("cheap", Res.string.af_tag_cheap),
    AirportTag("fast", Res.string.af_tag_fast),
    AirportTag("backup", Res.string.af_tag_backup),
    AirportTag("ai", Res.string.af_tag_ai),
)

/** 一次标签投票后服务端返回的当前聚合与本人投过的标签。 */
data class AirportTagVoteResult(
    val counts: Map<String, Int> = emptyMap(),
    val mine: Set<String> = emptySet(),
)
