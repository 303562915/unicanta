package io.github.samolego.canta.ui.component

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import io.github.samolego.canta.data.stickerfx.StickerFx
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.data.imagebed.ImageBed
import io.github.samolego.canta.util.LogUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "StickerFx"

/** 缓存目录带版本号：素材换了就升一版。 */
private const val CACHE_DIR = "sticker-fx-v11"

/**
 * Android 侧：播 mp4——`MediaPlayer` 解码（**声音是素材自带的，照常出**），画面在
 * [AlphaVideoView] 里把黑底当透明画出来。
 *
 * 素材在**图床**上（`unicanta/fx/<id>.mp4`，原分辨率右半、H.264 + AAC）：第一次发那段时下载，
 * 下过的留在 `filesDir`（不是 cacheDir：系统清缓存时会把它扫掉，而这段素材本来就该"只下一次"）。
 * **没下回来就不播**（直接 [onFinished]，不留黑框）。
 */
@Composable
actual fun StickerFxLayer(fxId: String, modifier: Modifier, onFinished: () -> Unit) {
    val context = LocalContext.current
    var clip by remember(fxId) { mutableStateOf<File?>(null) }

    LaunchedEffect(fxId) {
        val file = withContext(Dispatchers.IO) { ensureVideo(context, fxId) }
        if (file == null) {
            LogUtils.w(TAG, "动效素材没就绪，这次不播：$fxId")
            onFinished()
        } else {
            clip = file
        }
    }

    val ready = clip ?: return
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            AlphaVideoView(ctx).apply {
                this.onFinished = onFinished
                play(ready.absolutePath)
            }
        },
        onRelease = { it.release() },
    )
}

/**
 * 这一段要播的文件。
 *
 * 顺序：`filesDir` 里已有 → 直接用；否则**包内有就读包**（那 6 段常用的随包，收到别人的消息
 * 立刻能播）；再没有才去图床下。下不回来就返回 null（不播、不留黑框）。
 */
private suspend fun ensureVideo(context: Context, fxId: String): File? {
    val target = File(File(context.filesDir, CACHE_DIR).apply { mkdirs() }, "$fxId.mp4")
    if (target.isFile && target.length() > 0L) return target

    // 随包的那几段：直接读出来落盘，零网络、零等待。
    if (fxId in StickerFx.bundled) {
        val local = runCatching { Res.readBytes(StickerFx.assetPath(fxId)) }.getOrNull()
        if (local != null && local.isNotEmpty()) {
            runCatching { target.writeBytes(local) }.onFailure { target.delete() }
            if (target.isFile && target.length() > 0L) return target
        }
    }

    val url = StickerFx.videoUrl(fxId)
    val bytes = runCatching {
        val connection = java.net.URL(url).openConnection()
        (connection as? java.net.HttpURLConnection)?.apply {
            connectTimeout = 8_000
            readTimeout = 30_000
            setRequestProperty("Referer", ImageBed.REFERER)
        }
        connection.getInputStream().use { it.readBytes() }
    }.onFailure { LogUtils.w(TAG, "动效下载失败：$url") }.getOrNull()

    if (bytes == null || bytes.isEmpty()) {
        target.delete()
        return null
    }
    runCatching { target.writeBytes(bytes) }.onFailure {
        target.delete()
        return null
    }
    LogUtils.i(TAG, "动效已下载：$fxId ${bytes.size / 1024} KB")
    return target
}
