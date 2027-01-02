package io.github.samolego.canta.util

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/** Current epoch time in milliseconds, platform-independent (Kotlin 2.3 stdlib Clock). */
@OptIn(ExperimentalTime::class)
fun currentTimeMillis(): Long = Clock.System.now().toEpochMilliseconds()

/** 本机时区的钟点（0–23）：主题「跟随时间」按这个数决定白天还是晚上。 */
@OptIn(ExperimentalTime::class)
fun localHour(): Int =
    Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).hour

/** 晚上从 19 点开始，早上 7 点回到浅色。 */
const val NIGHT_START_HOUR = 19
const val DAY_START_HOUR = 7

/**
 * 此刻算不算"晚上"：19:00–06:59 算。
 *
 * 按钟点而不是按日出日落算：日出日落要经纬度，而 App 拿不到位置也不该为换个配色去要位置权限。
 * 19 点 / 7 点这两个数是照中文用户的作息取的，改这里就是改全应用的昼夜分界。
 */
fun isNightNow(): Boolean {
    val hour = localHour()
    return hour >= NIGHT_START_HOUR || hour < DAY_START_HOUR
}