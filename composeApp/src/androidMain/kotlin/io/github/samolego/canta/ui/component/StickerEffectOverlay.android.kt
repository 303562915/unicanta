package io.github.samolego.canta.ui.component

import android.content.Context
import android.graphics.Color as AndroidColor
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import kotlin.math.roundToInt

private const val TAG = "StickerFx"

/** 黑底的不透明度：留一点缝让下面的气泡还看得出轮廓，又不是一块实心黑板。 */
private const val SCRIM_ALPHA = 0.94f

/**
 * Android 侧：按需下这一段动效，然后用系统自带的 [VideoView] 播一遍。
 *
 * 为什么不是 Media3：这里只要「播一个本地 mp4、播完告诉我」这一件事，VideoView 是系统自带的，
 * 一个依赖都不用加（这个仓库不能在本地构建，新增依赖只能靠 CI 试错）。转码后的素材是
 * H.264 + yuv420p + 无音轨，任何一台 Android 都解得了；方块画布已经补过黑边，所以视图按
 * 1:1 摆就不会变形。
 *
 * 失败一律按「这段动效没配」处理：直接 [onFinished]，不弹红字——动效是锦上添花，为它挡一条
 * 消息的发送提示是本末倒置。
 */
@Composable
actual fun StickerEffectOverlay(fxId: String, onFinished: () -> Unit) {
    val context = LocalContext.current
    var clip by remember(fxId) { mutableStateOf<File?>(null) }
    var view by remember(fxId) { mutableStateOf<VideoView?>(null) }

    LaunchedEffect(fxId) {
        val file = ensureClip(context, fxId)
        if (file == null) {
            onFinished()
        } else {
            clip = file
        }
    }
    // 页面走了 / 换了一段：先停再丢，别让一个已经没人看的播放器继续占着解码器。
    DisposableEffect(fxId) {
        onDispose {
            runCatching { view?.stopPlayback() }
            view = null
        }
    }

    val ready = clip
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = SCRIM_ALPHA))
            // 点一下就跳过：动效再短，也总有人不想等这两秒。
            .clickable(onClick = onFinished),
        contentAlignment = Alignment.Center,
    ) {
        if (ready != null) {
            AndroidView(
                modifier = Modifier.fillMaxWidth(0.92f).aspectRatio(1f),
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setBackgroundColor(AndroidColor.BLACK)
                        setOnPreparedListener { mp -> mp.isLooping = false }
                        setOnCompletionListener { onFinished() }
                        setOnErrorListener { _, _, _ ->
                            LogUtils.w(TAG, "动效播不了：$fxId")
                            onFinished()
                            true
                        }
                        runCatching {
                            setVideoPath(ready.absolutePath)
                            start()
                        }.onFailure {
                            LogUtils.w(TAG, "动效起不来：${it.message}")
                            onFinished()
                        }
                        view = this
                    }
                },
            )
        }
    }
}

/**
 * 这一段要播的文件：cacheDir 里有就直接用，没有就去图床下一份。
 *
 * 只留失败时不落半截文件这一条纪律：写到一半断了就把那份删掉，下次重下——半截 mp4 会让
 * 播放器每回都在同一个位置报错，而且永远不自己好。
 */
private suspend fun ensureClip(context: Context, fxId: String): File? = withContext(Dispatchers.IO) {
    val dir = File(context.cacheDir, "sticker-fx").apply { mkdirs() }
    val target = File(dir, "$fxId.mp4")
    if (target.isFile && target.length() > 0L) return@withContext target

    val url = StickerFx.urlOf(fxId)
    val ok = runCatching {
        val connection = URL(url).openConnection()
        (connection as? HttpURLConnection)?.apply {
            connectTimeout = 8_000
            readTimeout = 20_000
            setRequestProperty("Referer", ImageBed.REFERER)
        }
        connection.getInputStream().use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
    }.isSuccess
    if (!ok) {
        target.delete()
        LogUtils.w(TAG, "动效下载失败：$url")
        return@withContext null
    }
    LogUtils.i(TAG, "动效已下载：$fxId ${(target.length() / 1024.0).roundToInt()} KB")
    target.takeIf { it.length() > 0L }
}
