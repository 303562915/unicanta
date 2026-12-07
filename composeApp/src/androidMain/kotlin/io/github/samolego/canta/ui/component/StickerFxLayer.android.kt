package io.github.samolego.canta.ui.component

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import io.github.samolego.canta.data.imagebed.ImageBed
import io.github.samolego.canta.data.stickerfx.StickerFx
import io.github.samolego.canta.util.LogUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.compose.resources.decodeToImageBitmap
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val TAG = "StickerFx"

/**
 * 缓存目录带版本号：素材换了（比如这次从黑底视频改成透明帧）就升一版，老缓存不拿来用——
 * 否则手机上的旧文件还在原地，改了多少遍都看不出来。
 */
private const val CACHE_DIR = "sticker-fx-v3"

/**
 * 光效画多大：贴着 72dp 的贴纸放大 1.95 倍（约 140dp）。
 *
 * 再小光晕就被压在贴纸里看不出是"外面在亮"，再大就会盖住上下两条消息。
 */
private const val FX_SCALE = 1.95f

/**
 * Android 侧：按需下这一套透明帧，按 10fps 叠在消息上播一遍。
 *
 * 为什么不做成"下完再播"：一套 25～44 帧，一帧一帧下要好几秒，发送之后那几秒什么都看不见。
 * 这里**边下边播**：第一帧到了就开始，后面的帧在播放过程中补上；某一帧实在没下到就停在上一帧，
 * 整套播完（或一帧都没拿到）就 [onFinished]。
 */
@Composable
actual fun StickerFxLayer(fxId: String, modifier: Modifier, onFinished: () -> Unit) {
    val context = LocalContext.current
    var frames by remember(fxId) { mutableStateOf<List<ImageBitmap>>(emptyList()) }
    var index by remember(fxId) { mutableStateOf(0) }

    LaunchedEffect(fxId) {
        val count = withContext(Dispatchers.IO) { ensureFrameCount(context, fxId) }
        if (count <= 0) {
            LogUtils.w(TAG, "动效帧清单没拿到：$fxId")
            onFinished()
            return@LaunchedEffect
        }
        // 后台按顺序下：下到一帧就追加一帧，播放那一路只认已经到手的。
        val fetching = launch(Dispatchers.IO) {
            for (i in 0 until count) {
                val bitmap = ensureFrame(context, fxId, i) ?: continue
                withContext(Dispatchers.Main) { frames = frames + bitmap }
            }
        }
        var shown = 0
        while (shown < count) {
            if (frames.size > shown) {
                index = shown
                delay(1000L / StickerFx.FPS)
                shown++
            } else if (fetching.isCompleted && frames.size <= shown) {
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
        // 这一层和贴纸一样大（调用方给的是 matchParentSize），光晕靠放大画到贴纸外面去：
        // graphicsLayer 只改绘制、不改布局，所以播放那几秒整行不会先变宽再缩回来。
        modifier = modifier.graphicsLayer {
            scaleX = FX_SCALE
            scaleY = FX_SCALE
        },
        // 帧是 160×160 的方图，视图也是方的；Fit 只是保证比例不会因为布局被压扁。
        contentScale = ContentScale.Fit,
    )
}

/** 这一套一共几帧。清单先落盘，第二回不走网络。 */
private fun ensureFrameCount(context: Context, fxId: String): Int {
    val dir = frameDir(context, fxId)
    val manifest = File(dir, "manifest.json")
    val cached = runCatching { manifest.readText() }.getOrNull()
    val count = cached?.let(::parseFrameCount) ?: 0
    if (count > 0) return count

    val bytes = download(StickerFx.manifestUrl(fxId)) ?: return 0
    manifest.writeBytes(bytes)
    return parseFrameCount(String(bytes))
}

/** `{"fps":10,"frames":25}` 里只关心帧数。 */
private fun parseFrameCount(json: String): Int = runCatching {
    Json.parseToJsonElement(json).jsonObject["frames"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
}.getOrDefault(0)

/** 第 [index] 帧：盘上有就用盘上的（第二回发同一颗是本地读），没有就下一份。 */
private fun ensureFrame(context: Context, fxId: String, index: Int): ImageBitmap? {
    val file = File(frameDir(context, fxId), "f" + index.toString().padStart(3, '0') + ".png")
    val bytes = if (file.isFile && file.length() > 0L) {
        runCatching { file.readBytes() }.getOrNull()
    } else {
        download(StickerFx.frameUrl(fxId, index))?.also { bytes ->
            runCatching { file.writeBytes(bytes) }
        }
    }
    return runCatching { bytes?.decodeToImageBitmap() }.getOrNull()
}

private fun frameDir(context: Context, fxId: String): File =
    File(context.cacheDir, "$CACHE_DIR/$fxId").apply { mkdirs() }

/** 下一份字节。失败返回 null：动效是锦上添花，不值得为它弹错误。 */
private fun download(url: String): ByteArray? = runCatching {
    val connection = URL(url).openConnection()
    (connection as? HttpURLConnection)?.apply {
        connectTimeout = 8_000
        readTimeout = 20_000
        setRequestProperty("Referer", ImageBed.REFERER)
    }
    connection.getInputStream().use { it.readBytes() }
}.onFailure { LogUtils.w(TAG, "动效素材下载失败：$url") }.getOrNull()
