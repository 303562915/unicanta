package io.github.samolego.canta.ui.component

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import io.github.samolego.canta.util.LogUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "StickerFx"

/** 缓存目录带版本号：素材/播放方式换了就升一版。 */
private const val CACHE_DIR = "sticker-fx-v8"

/**
 * Android 侧：把包内那一段 mp4 **直接播出来**（`MediaPlayer` 真在解码），只是每一帧在 GPU 上
 * 把黑色当透明——见 [AlphaVideoView]。
 *
 * 不是抽帧、不是图片序列：视频按自己的帧率走，`MediaPlayer` 负责解码，GL 只负责"黑的地方别画"。
 * 这样既有视频本身的动效（那 18 段光效），又没有黑底盖住聊天页。
 *
 * 素材随包（3.0MB，零网络）：解包失败就**什么都不播**，直接 [onFinished]，不留半截黑框——
 * 用户明确要求"没就绪不触发"。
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
 * 这一段要播的文件：cacheDir 里有就直接用，没有就把**包内那一份**拷出来。
 *
 * 不碰网络：素材随包发，所以这里只有「解包 → 落盘」两步，链路里没有任何一次请求可以失败。
 */
private suspend fun ensureVideo(context: Context, fxId: String): File? {
    val dir = File(context.cacheDir, CACHE_DIR).apply { mkdirs() }
    val target = File(dir, "$fxId.mp4")
    if (target.isFile && target.length() > 0L) return target

    val bytes = runCatching { Res.readBytes(StickerFx.assetPath(fxId)) }
        .onFailure { LogUtils.w(TAG, "动效素材读不到：${it.message}") }
        .getOrNull() ?: return null
    if (bytes.isEmpty()) return null
    runCatching { target.writeBytes(bytes) }.onFailure {
        target.delete()
        return null
    }
    return target
}
