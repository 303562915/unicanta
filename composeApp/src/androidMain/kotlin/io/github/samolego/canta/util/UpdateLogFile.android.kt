package io.github.samolego.canta.util

import java.io.File

/** 截断后保留的行数：更新链路一天也就几十行，400 行够翻好几次更新。 */
private const val MAX_PERSISTED_LINES = 400

/** 超过这个体积才截断，避免每写一行都把整份文件读一遍。 */
private const val MAX_PERSISTED_BYTES = 256L * 1024L

private object UpdateLogFile {
    @Volatile
    var file: File? = null
}

private fun pendingInstallFile(): File? = UpdateLogFile.file?.let {
    File(it.parentFile, "pending-update-install.txt")
}

/** 在可能替换当前进程的安装调用前同步记下通道和开始时间。 */
internal fun recordPendingUpdateInstall(channel: String, startedAt: Long) {
    val target = pendingInstallFile() ?: return
    runCatching {
        target.parentFile?.mkdirs()
        target.writeText("$startedAt\n${channel.replace('\n', ' ')}\n")
    }
}

internal fun updatePendingUpdateInstallChannel(channel: String) {
    val target = pendingInstallFile() ?: return
    runCatching {
        val lines = target.readLines()
        val startedAt = lines.firstOrNull()?.toLongOrNull() ?: return
        target.writeText("$startedAt\n${channel.replace('\n', ' ')}\n")
    }
}

internal fun clearPendingUpdateInstall() {
    runCatching { pendingInstallFile()?.delete() }
}

/** 新进程启动后用 PackageManager 的真实安装时间补全被进程替换截断的日志。 */
internal fun reconcilePendingUpdateInstall(lastUpdateTime: Long, installedVersion: String) {
    val target = pendingInstallFile() ?: return
    val lines = runCatching { target.readLines() }.getOrNull() ?: return
    val startedAt = lines.firstOrNull()?.toLongOrNull() ?: return
    val channel = lines.getOrNull(1).orEmpty().ifBlank { "未知通道" }
    if (lastUpdateTime >= startedAt - 2_000L) {
        val elapsed = (lastUpdateTime - startedAt).coerceAtLeast(0L)
        LogUtils.i(
            LogUtils.UPDATE_TAG,
            "上次安装确认成功：$installedVersion；实际安装通道：$channel；实际耗时约 ${elapsed} ms（按系统安装时间）",
        )
    } else {
        LogUtils.w(
            LogUtils.UPDATE_TAG,
            "上次安装未确认成功：最后尝试通道 $channel；当前版本 $installedVersion",
        )
    }
    runCatching { target.delete() }
}

internal actual fun attachLogSink(path: String) {
    UpdateLogFile.file = File(path)
}

/**
 * 同步写：这几行存在的意义就是「进程马上要被 `pm install` 换掉」的那一刻还留在盘上，
 * 丢给后台线程就可能在替换时还没落盘。更新链路一次只有十几行，代价可以忽略。
 */
internal actual fun persistLogLine(level: LogUtils.LogLevel, tag: String, message: String) {
    val target = UpdateLogFile.file ?: return
    // 一行的格式：`epochMillis|LEVEL|tag|message`，换行转义成 `\n`（见 LogUtils.persistedUpdateEntries）。
    val line = buildString {
        append(System.currentTimeMillis()); append('|')
        append(level.name); append('|')
        append(tag); append('|')
        append(message.replace("\r", "").replace("\n", "\\n"))
    }
    runCatching {
        target.parentFile?.mkdirs()
        target.appendText(line + "\n")
        if (target.length() > MAX_PERSISTED_BYTES) {
            target.writeText(
                target.readLines().takeLast(MAX_PERSISTED_LINES).joinToString("\n", postfix = "\n")
            )
        }
    }
}

internal actual fun readPersistedLogLines(): List<String> =
    runCatching { UpdateLogFile.file?.takeIf { it.isFile }?.readLines().orEmpty() }.getOrDefault(emptyList())

/** 按分类删：把留下的行写回同一份文件；全删就清空文件，不留一堆空行。 */
internal actual fun rewritePersistedLogLines(keep: (line: String) -> Boolean) {
    val target = UpdateLogFile.file ?: return
    if (!target.isFile) return
    runCatching {
        val kept = target.readLines().filter(keep)
        target.writeText(if (kept.isEmpty()) "" else kept.joinToString("\n", postfix = "\n"))
    }
}
