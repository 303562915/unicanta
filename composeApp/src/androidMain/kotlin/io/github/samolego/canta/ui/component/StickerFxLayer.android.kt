package io.github.samolego.canta.ui.component

import android.content.Context
import android.graphics.Color as AndroidColor
import android.widget.VideoView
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
import io.github.samolego.canta.data.imagebed.ImageBed
import io.github.samolego.canta.data.stickerfx.StickerFx
import io.github.samolego.canta.util.LogUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val TAG = "StickerFx"

/**
 * 缓存目录带版本号：素材换了就升一版，老缓存不拿来用——否则手机上的旧文件还在原地，
 * 改了多少遍都看不出来。
 */
private const val CACHE_DIR = "sticker-fx-v5"

/**
 * Android 侧：把图床上那一段 mp4 **直接播出来**，不抽帧、不转码、不做任何逐帧处理。
 *
 * 用系统自带的 [VideoView]：一个依赖都不用加（这个仓库不能在本地构建，新增依赖只能靠 CI 试错），
 * 而图床上那 18 段是 H.264 + yuv420p + 无音轨，任何一台 Android 都硬解得了。
 *
 * 调用方给的是**整块聊天界面**的大小（见 ChatScreen 里那个全屏层）：视频按 Fit 居中铺进去，
 * 素材本身是黑底光效，四边留出来的黑和视频自己的黑连成一片，看起来就是"整页暗下去、光效在中间动"。
 *
 * 失败一律按「这段没配」处理：直接 [onFinished]，不弹红字——动效是锦上添花，不值得为它挡一条
 * 消息的发送提示。
 */
@Composable
actual fun StickerFxLayer(fxId: String, modifier: Modifier, onFinished: () -> Unit) {
    val context = LocalContext.current
    var clip by remember(fxId) { mutableStateOf<File?>(null) }
    var view by remember(fxId) { mutableStateOf<VideoView?>(null) }

    LaunchedEffect(fxId) {
        val file = withContext(Dispatchers.IO) { ensureVideo(context, fxId) }
        if (file == null) {
            LogUtils.w(TAG, "动效视频没拿到：$fxId")
            onFinished()
        } else {
            clip = file
        }
    }
    // 页面走了 / 换了一段：先停再丢，别让一个没人看的播放器继续占着解码器。
    DisposableEffect(fxId) {
        onDispose {
            runCatching { view?.stopPlayback() }
            view = null
        }
    }

    val ready = clip ?: return
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            VideoView(ctx).apply {
                setBackgroundColor(AndroidColor.BLACK)
                setOnPreparedListener { mp ->
                    mp.isLooping = false
                    start()
                }
                setOnCompletionListener { onFinished() }
                setOnErrorListener { _, _, _ ->
                    LogUtils.w(TAG, "动效播不了：$fxId")
                    onFinished()
                    true
                }
                runCatching { setVideoPath(ready.absolutePath) }
                    .onFailure {
                        LogUtils.w(TAG, "动效起不来：${it.message}")
                        onFinished()
                    }
                view = this
            }
        },
    )
}

/**
 * 这一段要播的文件：cacheDir 里有就直接用，没有就去图床下一份。
 *
 * 只留一条纪律：写到一半断了就把那份删掉，下次重下——半截 mp4 会让播放器每回都在同一个位置
 * 报错，而且永远不自己好。
 */
private fun ensureVideo(context: Context, fxId: String): File? {
    val dir = File(context.cacheDir, CACHE_DIR).apply { mkdirs() }
    val target = File(dir, "$fxId.mp4")
    if (target.isFile && target.length() > 0L) return target

    val url = StickerFx.videoUrl(fxId)
    val bytes = runCatching {
        val connection = URL(url).openConnection()
        (connection as? HttpURLConnection)?.apply {
            connectTimeout = 8_000
            readTimeout = 20_000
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
