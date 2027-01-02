package io.github.samolego.canta.ui.screen

import io.github.samolego.canta.core.UpdateDownload
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.TimeSource

private val probeClient by lazy { HttpClient() }

// 比较相同大小的有效 APK 首段，包含建连耗时。忽略 Range 的服务器仍保留作下载兜底。
private suspend fun probeApk(url: String): Boolean = try {
    probeClient.prepareGet(url) {
        header(HttpHeaders.UserAgent, "Canta-Android")
        header(HttpHeaders.Range, "bytes=0-65535")
    }.execute { response ->
        if (response.status.value != 206 || response.headers[HttpHeaders.ContentRange]?.startsWith("bytes 0-65535/") != true) {
            return@execute false
        }
        val body = response.bodyAsChannel()
        val bytes = ByteArray(65536)
        var count = 0
        while (count < bytes.size) {
            val n = body.readAvailable(bytes, count, bytes.size - count)
            if (n < 0) return@execute false
            count += n
        }
        bytes[0] == 0x50.toByte() && bytes[1] == 0x4b.toByte()
    }
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    false
}

internal fun prioritizeApkRoute(urls: List<String>, first: String?): List<String> =
    urls.sortedBy { it != first }

internal suspend fun raceApkRoutes(
    urls: List<String>,
    probe: suspend (String) -> Boolean = ::probeApk,
): List<String> {
    if (urls.size < 2) return urls
    var reachableBackup: String? = null
    val first = withTimeoutOrNull(3000L) {
        coroutineScope {
            val answers = Channel<String?>(urls.size)
            val jobs = urls.map { url ->
                async {
                    val reachable = probe(url)
                    answers.send(url.takeIf { reachable })
                    reachable
                }
            }
            try {
                repeat(urls.size) {
                    val reachable = answers.receive() ?: return@repeat
                    if (reachable == urls.first()) return@coroutineScope reachable
                    reachableBackup = reachable
                    // 备选源可用后，给网络状态决定的首选源最多 400 ms，仍受总预算约束。
                    return@coroutineScope if (withTimeoutOrNull(400L) { jobs.first().await() } == true) {
                        urls.first()
                    } else {
                        reachable
                    }
                }
                null
            } finally {
                jobs.forEach { it.cancel() }
            }
        }
    }
    return prioritizeApkRoute(urls, first ?: reachableBackup)
}

internal sealed interface ApkRoutePlan {
    data object Unsupported : ApkRoutePlan
    data class Ready(val urls: List<String>) : ApkRoutePlan
}

internal suspend fun prepareApkRoutes(
    supported: Boolean,
    urls: List<String>,
    race: suspend (List<String>) -> List<String> = { raceApkRoutes(it) },
): ApkRoutePlan = if (supported) ApkRoutePlan.Ready(race(urls)) else ApkRoutePlan.Unsupported

internal class ApkRouteWatch {
    private var last = 0L
    private var movedAt = 0L
    private var windowStart = 0L
    private var baseline = 0L

    fun shouldSwitch(now: Long, bytes: Long, total: Long): Boolean {
        if (total > 0 && bytes >= total) return false
        if (last != bytes) {
            if (last == 0L || bytes < last) {
                windowStart = now
                baseline = bytes
            }
            movedAt = now
            last = bytes
        }
        if (now - movedAt >= 3000L) return true
        val elapsed = now - windowStart
        if (elapsed < 5000L) return false
        val slow = (bytes - baseline) * 1000 < 200L * 1024 * elapsed
        baseline = bytes
        windowStart = now
        // 快下完时不要为了测速而重下整个文件。
        return slow && (total <= 0 || bytes < total / 2)
    }
}

internal enum class ApkRouteSwitch { MANUAL, AUTO }

internal data class ApkRouteAttempt(val url: String, val autoSwitch: Boolean)

/** Try unvisited sources first, then give each auto-skipped source a full download attempt. */
internal class ApkRouteQueue(urls: List<String>, manualOrder: List<String> = urls) {
    private val pending = ArrayDeque(urls.distinct())
    private val fallback = ArrayDeque<String>()
    private val manualUrls = manualOrder.distinct()

    fun next(): ApkRouteAttempt? {
        // A previously skipped source is still an alternative to the last new source.
        // Keep the first pass bounded before giving skipped sources their full retry.
        pending.removeFirstOrNull()?.let {
            return ApkRouteAttempt(it, pending.isNotEmpty() || fallback.isNotEmpty())
        }
        return fallback.removeFirstOrNull()?.let { ApkRouteAttempt(it, autoSwitch = false) }
    }

    fun switched(attempt: ApkRouteAttempt, cause: ApkRouteSwitch) {
        when (cause) {
            // Even a source that has not delivered its first byte might succeed with more time.
            ApkRouteSwitch.AUTO -> if (attempt.autoSwitch) fallback.addLast(attempt.url) else Unit
            // An explicit click may revisit a source after the queue is exhausted; these attempts
            // also use the platform timeout instead of starting another automatic cycle.
            ApkRouteSwitch.MANUAL -> if (pending.isEmpty() && fallback.isEmpty()) {
                fallback.addAll(manualUrls.filterNot { it == attempt.url })
            } else Unit
        }
    }
}

internal sealed interface ApkRouteResult {
    data class Finished(val download: UpdateDownload) : ApkRouteResult
    data class Switched(val cause: ApkRouteSwitch) : ApkRouteResult
}

// 切换信号只完成一次，原因随信号一起传递；迟到的点击不会改写自动切换。
// 只取消当前源的子任务，等待写入退出再换源。页面取消始终向外传播。
internal suspend fun runApkRoute(
    switch: CompletableDeferred<ApkRouteSwitch>?,
    progress: StateFlow<Pair<Long, Long>>,
    autoSwitch: Boolean,
    clock: TimeSource = TimeSource.Monotonic,
    transfer: suspend () -> UpdateDownload,
): ApkRouteResult = coroutineScope {
    if (switch == null) return@coroutineScope ApkRouteResult.Finished(transfer())
    val start = clock.markNow()
    val task = async { transfer() }
    val monitor = if (autoSwitch) launch {
        val watch = ApkRouteWatch()
        while (!switch.isCompleted) {
            delay(250)
            val (received, total) = progress.value
            if (watch.shouldSwitch(start.elapsedNow().inWholeMilliseconds, received, total)) {
                switch.complete(ApkRouteSwitch.AUTO)
            }
        }
    } else null
    try {
        select<ApkRouteResult> {
            task.onAwait { ApkRouteResult.Finished(it) }
            switch.onAwait { ApkRouteResult.Switched(it) }
        }
    } finally {
        monitor?.cancel()
        task.cancelAndJoin()
    }
}
