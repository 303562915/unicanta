package io.github.samolego.canta.ui.component

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import io.github.samolego.canta.data.imagebed.ImageBed
import io.github.samolego.canta.data.stickerfx.StickerFx
import io.github.samolego.canta.util.LogUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val TAG = "StickerFx"

/**
 * 缓存目录带版本号：素材换了就升一版，老缓存不拿来用——否则手机上的旧文件还在原地，
 * 改了多少遍都看不出来。
 */
private const val CACHE_DIR = "sticker-fx-v4"

/**
 * 把黑色当透明的滤镜：**alpha = 1.15 × (r + g + b)**。
 *
 * 这就是这 18 段素材唯一的处理。原片是**黑底光效**（四角纯黑），直接叠在消息上就是一块黑；
 * 把亮度当 alpha 之后，纯黑变成全透明，光效按自己有多亮出现在页面上——底下的表情和消息都还在，
 * 看起来就是"光在那颗表情上亮了一下"。系数 1.15 是试出来的：小于 1 暗部会糊成灰雾，
 * 大于 1.4 光效边缘会硬。
 */
private val BlackToAlpha = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            1.15f, 1.15f, 1.15f, 0f, 0f,
        ),
    ),
)

/**
 * Android 侧：下这一段 mp4，抽成帧，按 10fps 叠在消息上播一遍。
 *
 * 为什么不是 `VideoView`：它画出来的是**不透明的黑底视频**，而那 18 段素材正是黑底光效——
 * 播出来就是一块黑盖住聊天页（用户实测："发一个表情整页全黑"）。要抠掉黑底就得逐帧处理，
 * `MediaMetadataRetriever` + [BlackToAlpha] 正好把两件事一次做完：帧是视频自己的帧，
 * 黑色的地方是透明的。不需要播放器、不需要透明编码，任何机器上表现都一样。
 *
 * 边抽边播：第一帧抽出来就开始（约 200ms），后面的帧在播放过程中补齐。整套播完、或者一个
 * 可用的帧都没抽到，就 [onFinished] 让调用方把自己收掉。
 */
@Composable
actual fun StickerFxLayer(fxId: String, modifier: Modifier, onFinished: () -> Unit) {
    val context = LocalContext.current
    var frames by remember(fxId) { mutableStateOf<List<ImageBitmap>>(emptyList()) }
    var index by remember(fxId) { mutableStateOf(0) }

    LaunchedEffect(fxId) {
        val (video, count) = withContext(Dispatchers.IO) { prepare(context, fxId) }
        if (video == null || count <= 0) {
            LogUtils.w(TAG, "动效视频没拿到：$fxId")
            onFinished()
            return@LaunchedEffect
        }
        val extracting = launch(Dispatchers.IO) {
            extractFrames(video, count) { bitmap ->
                // 抽到一帧就追加一帧；播放那一路只认已经到手的。
                frames = frames + bitmap
            }
        }
        var shown = 0
        while (shown < count) {
            if (frames.size > shown) {
                index = shown
                delay(1000L / StickerFx.FPS)
                shown++
            } else if (extracting.isCompleted && frames.size <= shown) {
                break
            } else {
                delay(40)
            }
        }
        onFinished()
    }

    val frame = frames.getOrNull(index) ?: return
    Image(
        bitmap = frame,
        contentDescription = null,
        modifier = modifier,
        // 每一帧都是黑底光效：这张滤镜把黑变成透明，只剩光。
        colorFilter = BlackToAlpha,
        // 帧是方的、视图也是方的；Fit 只是保证比例不会因为布局被压扁。
        contentScale = ContentScale.Fit,
    )
}

/**
 * 下视频、读时长，返回（文件，帧数）。
 *
 * 帧数按 [StickerFx.FPS] 从时长算，不需要另存清单：视频本身就是唯一真相。
 */
private fun prepare(context: Context, fxId: String): Pair<File?, Int> {
    val dir = File(context.cacheDir, CACHE_DIR).apply { mkdirs() }
    val target = File(dir, "$fxId.mp4")
    if (!target.isFile || target.length() <= 0L) {
        val bytes = download(StickerFx.videoUrl(fxId)) ?: return null to 0
        runCatching { target.writeBytes(bytes) }.onFailure { return null to 0 }
    }
    val retriever = runCatching { MediaMetadataRetriever().apply { setDataSource(target.absolutePath) } }
        .getOrNull() ?: return null to 0
    val durationMs = runCatching {
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong()
    }.getOrNull() ?: 0L
    retriever.release()
    if (durationMs <= 0L) return null to 0
    val count = (durationMs * StickerFx.FPS / 1000L).toInt().coerceIn(1, 120)
    return target to count
}

/**
 * 把整段视频按 [StickerFx.FPS] 抽成帧，抽到一个交一个。
 *
 * 用 `getScaledFrameAtTime` 直接要 [StickerFx.FRAME_PX] 的成品：原片是 2K，整帧解码一次就是
 * 十几 MB，抽 30 帧足够把中端机拖垮；这个重载在解码时就缩放，省掉那一整份内存。
 */
private fun extractFrames(video: File, count: Int, onFrame: (ImageBitmap) -> Unit) {
    val retriever = runCatching { MediaMetadataRetriever().apply { setDataSource(video.absolutePath) } }
        .getOrNull() ?: return
    try {
        for (i in 0 until count) {
            val us = i * 1_000_000L / StickerFx.FPS
            val bitmap: Bitmap? = runCatching {
                retriever.getScaledFrameAtTime(
                    us,
                    MediaMetadataRetriever.OPTION_CLOSEST,
                    StickerFx.FRAME_PX,
                    StickerFx.FRAME_PX,
                )
            }.getOrNull()
            if (bitmap != null) onFrame(bitmap.asImageBitmap())
        }
    } finally {
        runCatching { retriever.release() }
    }
}

/** 下一份字节。失败返回 null：动效是锦上添花，不值得为它弹错误。 */
private fun download(url: String): ByteArray? = runCatching {
    val connection = URL(url).openConnection()
    (connection as? HttpURLConnection)?.apply {
        connectTimeout = 8_000
        readTimeout = 20_000
        setRequestProperty("Referer", ImageBed.REFERER)
    }
    connection.getInputStream().use { it.readBytes() }
}.onFailure { LogUtils.w(TAG, "动效视频下载失败：$url") }.getOrNull()
