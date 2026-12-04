package io.github.samolego.canta.ui.component

import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.da_just_now
import io.github.samolego.canta.generated.resources.da_minutes
import io.github.samolego.canta.generated.resources.da_hours
import io.github.samolego.canta.generated.resources.da_days
import io.github.samolego.canta.generated.resources.mp_updated

/**
 * 「刚刚 / N分钟前 / N小时前 / N天前」—— 本机时钟差，不联网、不解析时区。
 *
 * 只用来回答一个问题：**手上这份数据有多新。** 所以刻意不写「昨天 18:30」那种日历写法
 * （那套在 `relativeStamp` 里，服务的是「这条评论是什么时候发的」）。两处的用途不同，
 * 就别硬合成一个函数：数据新鲜度只关心「隔了多久」，越短越好读，超过一天就没什么可看的了。
 *
 * 调用方自己拼后缀（「更新」/空），因为两处的句子不一样：
 * 「共 3 个方案 · 4分钟前更新」 vs 「选择机型　　4分钟前」。
 */
internal fun dataAgeLabel(elapsedMillis: Long): String {
    if (elapsedMillis < 60_000L) return "刚刚"
    val minutes = elapsedMillis / 60_000L
    if (minutes < 60L) return "${minutes}分钟前"
    val hours = minutes / 60L
    if (hours < 24L) return "${hours}小时前"
    return "${hours / 24L}天前"
}

/** 界面用的数据新鲜度：与 [dataAgeLabel] 同一套判断，文案走资源。 */
@Composable
internal fun dataAgeText(elapsedMillis: Long): String {
    if (elapsedMillis < 60_000L) return stringResource(Res.string.da_just_now)
    val minutes = elapsedMillis / 60_000L
    if (minutes < 60L) return stringResource(Res.string.da_minutes, minutes)
    val hours = minutes / 60L
    if (hours < 24L) return stringResource(Res.string.da_hours, hours)
    return stringResource(Res.string.da_days, hours / 24L)
}
