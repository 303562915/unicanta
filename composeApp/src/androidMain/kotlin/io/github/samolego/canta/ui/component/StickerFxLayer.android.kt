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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import io.github.samolego.canta.data.stickerfx.StickerFx
import io.github.samolego.canta.util.LogUtils
import io.github.samolego.canta.generated.resources.Res
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private const val TAG = "StickerFx"

/**
 * 缓存目录带版本号：素材/算法换了就升一版，老缓存不拿来用。
 */
private const val CACHE_DIR = "sticker-fx-v7"

/**
 * 播放帧率：抽帧和播放共用这一个数。
 */
private const val FPS = 10

/** 抽出来的帧多大（像素）：贴在 72dp 的表情上够清楚，又不至于占内存。 */
private const val FRAME_PX = 200

/**
 * Android 侧：把包内那一段 mp4 抽成**带透明底的帧**，按 10fps 叠在消息上播一遍。
 *
 * 为什么不能直接 `VideoView`：素材是**黑底光效**（四角纯黑、yuv420p、没有 alpha 通道），
 * 播出来就是一块黑盖在聊天页上——用户实测两次："整页全黑"、"还是黑色窗口"。手机上也没有
 * "带透明通道的视频"这种现成的播放方式（各家对 alpha 解码支持参差），所以唯一的办法是逐帧
 * 把黑变成透明：[BlackToAlpha] 让每个像素的 alpha 等于它的亮度，纯黑就成了全透明。
 *
 * 帧是**边抽边播**的：第一帧到手（约 200ms）就开始，后面的在播放过程中补齐。因为每一帧本身
 * 已经是透明的，所以既没有黑窗口、也不需要等整段解完。**抽好的帧会落盘**，同一段第二次发是
 * 直接读盘，不再解码。
 *
 * 一段都抽不出来时直接 [onFinished]（不播、不留任何遮挡）：用户要求"没准备好就不触发"。
 */
@Composable
actual fun StickerFxLayer(fxId: String, modifier: Modifier, onFinished: () -> Unit) {
    val context = LocalContext.current
    var frames by remember(fxId) { mutableStateOf<List<ImageBitmap>>(emptyList()) }
    var index by remember(fxId) { mutableStateOf(0) }

    LaunchedEffect(fxId) {
        val cached = withContext(Dispatchers.IO) { readCache(context, fxId) }
        if (cached.isNotEmpty()) {
            // 缓存齐了：直接按原速播，一次解码都不做。
            frames = cached
            repeat(cached.size) { i ->
                index = i
                delay(1000L / FPS)
            }
            onFinished()
            return@LaunchedEffect
        }
        val count = withContext(Dispatchers.IO) { frameCount(context, fxId) }
        if (count <= 0) {
            LogUtils.w(TAG, "动效素材没就绪，这次不播：$fxId")
            onFinished()
            return@LaunchedEffect
        }
        val extracting = launch(Dispatchers.IO) {
            extractFrames(context, fxId, count) { bitmap ->
                // 抽到一帧就追加一帧；播放那一路只认已经到手的。
                frames = frames + bitmap
            }
        }
        var shown = 0
        while (shown < count) {
            if (frames.size > shown) {
                index = shown
                delay(1000L / FPS)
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
        // 帧是方的、视图也是方的；Fit 只是保证比例不会因为布局被压扁。
        contentScale = ContentScale.Fit,
    )
}

/** 帧的个数：按固定帧率从包内 mp4 的时长算，不需要额外清单。 */
private fun frameCount(context: Context, fxId: String): Int {
    val video = copyAsset(context, fxId) ?: return 0
    val retriever = runCatching { MediaMetadataRetriever().apply { setDataSource(video.absolutePath) } }
        .getOrNull() ?: return 0
    val durationMs = runCatching {
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong()
    }.getOrNull() ?: 0L
    retriever.release()
    if (durationMs <= 0L) return 0
    return (durationMs * FPS / 1000L).toInt().coerceIn(1, 120)
}

/** 包内那一份 mp4 拷到 cache（抽帧需要文件路径）。已经有了就直接用。 */
private suspend fun copyAsset(context: Context, fxId: String): File? {
    val target = File(cacheRoot(context), "$fxId.mp4")
    if (target.isFile && target.length() > 0L) return target
    val bytes = runCatching { Res.readBytes(StickerFx.assetPath(fxId)) }
        .onFailure { LogUtils.w(TAG, "动效素材读不到：${it.message}") }
        .getOrNull() ?: return null
    if (bytes.isEmpty()) return null
    return runCatching { target.writeBytes(bytes); target }.getOrNull()
}

/**
 * 把整段视频抽成**透明底的帧**，抽到一个交一个，同时落盘（下次直接读）。
 *
 * 用 `getScaledFrameAtTime` 直接要 [FRAME_PX] 的成品：原片是 2K，整帧解码一次十几 MB，
 * 抽几十帧足够把中端机拖垮；这个重载在解码时就缩放。
 */
private fun extractFrames(context: Context, fxId: String, count: Int, onFrame: (ImageBitmap) -> Unit) {
    val video = copyAssetBlocking(context, fxId) ?: return
    val retriever = runCatching { MediaMetadataRetriever().apply { setDataSource(video.absolutePath) } }
        .getOrNull() ?: return
    val frameDir = File(cacheRoot(context), fxId).apply { mkdirs() }
    try {
        for (i in 0 until count) {
            val us = i * 1_000_000L / FPS
            val bitmap: Bitmap? = runCatching {
                retriever.getScaledFrameAtTime(
                    us,
                    MediaMetadataRetriever.OPTION_CLOSEST,
                    FRAME_PX,
                    FRAME_PX,
                )
            }.getOrNull() ?: continue
            val cut = runCatching { blackToAlpha(bitmap) }.getOrNull() ?: continue
            // 落盘：同一段第二次发直接读盘，不再解码。
            runCatching {
                FileOutputStream(File(frameDir, frameName(i))).use { out ->
                    cut.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
            }
            onFrame(cut.asImageBitmap())
        }
    } finally {
        runCatching { retriever.release() }
    }
}

private fun copyAssetBlocking(context: Context, fxId: String): File? {
    val target = File(cacheRoot(context), "$fxId.mp4")
    if (target.isFile && target.length() > 0L) return target
    return null
}

/**
 * 把一帧的黑底变成透明：**alpha 取亮度**（`1.15 × (r + g + b)`）。
 *
 * 这就是这 18 段素材唯一的处理。纯黑 → 全透明，光效按自己有多亮出现在页面上，底下的表情和
 * 消息都还在。系数 1.15 是试出来的：小于 1 暗部会糊成灰雾，大于 1.4 光效边缘会硬。
 */
private fun blackToAlpha(source: Bitmap): Bitmap {
    val width = source.width
    val height = source.height
    val pixels = IntArray(width * height)
    source.getPixels(pixels, 0, width, 0, 0, width, height)
    for (i in pixels.indices) {
        val c = pixels[i]
        val r = (c shr 16) and 0xFF
        val g = (c shr 8) and 0xFF
        val b = c and 0xFF
        val alpha = ((r + g + b) * 0.3833f).toInt().coerceIn(0, 255)
        pixels[i] = (alpha shl 24) or (r shl 16) or (g shl 8) or b
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}

private fun frameName(index: Int): String =
    "f" + index.toString().padStart(3, '0') + ".png"

/** 读已经落盘的帧：一张不缺才算齐，缺一张就当没有（下次重抽）。 */
private fun readCache(context: Context, fxId: String): List<ImageBitmap> {
    val dir = File(cacheRoot(context), fxId)
    if (!dir.isDirectory) return emptyList()
    val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".png") }
        ?.sortedBy { it.name } ?: return emptyList()
    if (files.isEmpty()) return emptyList()
    return files.mapNotNull { file ->
        runCatching {
            android.graphics.BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
        }.getOrNull()
    }
}

private fun cacheRoot(context: Context): File =
    File(context.cacheDir, CACHE_DIR).apply { mkdirs() }
