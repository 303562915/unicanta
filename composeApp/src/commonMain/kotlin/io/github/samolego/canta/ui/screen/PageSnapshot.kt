package io.github.samolego.canta.ui.screen

import io.github.samolego.canta.util.currentTimeMillis

/** 只对成功获取的快照计时；未加载、时钟回拨或已满一分钟都重新取。 */
internal fun pageSnapshotFresh(at: Long, now: Long = currentTimeMillis()): Boolean =
    at > 0L && now - at in 0L until 60_000L

/** 身份未就绪时调用方可能以 token 或昵称代替账号。它们都不应作为落盘键。 */
internal fun pageCacheOwner(id: String): String? = id.toLongOrNull()?.takeIf { it > 0 }?.toString()
