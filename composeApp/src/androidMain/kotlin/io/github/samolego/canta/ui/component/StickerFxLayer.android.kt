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
import io.github.samolego.canta.util.LogUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "StickerFx"

/** 缓存目录带版本号：素材换了就升一版。 */
private const val CACHE_DIR = "sticker-fx-v10"

/**
 * Android 侧：播 mp4——`MediaPlayer` 解码（**声音是素材自带的，照常出**），画面在
 * [AlphaVideoView] 里把黑底当透明画出来。
 *
 * 素材随包（`composeResources/files/fx/<id>.mp4`，18 段共 4.4MB），解包到 cache 再交给播放器，
 * 零网络。视频已经转过：只取原片右半、9:16、720×1280、H.264 + AAC。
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

/** 包内那一份 mp4 解到 cache（播放器要文件路径）。 */
private suspend fun ensureVideo(context: Context, fxId: String): File? {
    val target = File(File(context.cacheDir, CACHE_DIR).apply { mkdirs() }, "$fxId.mp4")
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
