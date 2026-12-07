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
import io.github.samolego.canta.data.stickerfx.StickerFx
import io.github.samolego.canta.util.LogUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.Res
import java.io.File

private const val TAG = "StickerFx"

/**
 * 缓存目录带版本号：素材换了就升一版，老缓存不拿来用。
 */
private const val CACHE_DIR = "sticker-fx-v6"

/**
 * Android 侧：把这一段 mp4 **直接播出来**，不抽帧、不抠像、不铺遮罩。
 *
 * 素材**随包发**（`composeResources/files/fx/<id>.mp4`，18 段一共 3.0MB）：用户实测「请求不到」
 * ——图床那条路要看网络、要看代理，发完表情什么都没有还不如不做。随包之后是把资源拷到 cache
 * 再交给播放器，**零网络**，任何环境下都能播。
 *
 * 用系统自带的 [VideoView]：一个依赖都不用加（这个仓库不能在本地构建，新增依赖只能靠 CI 试错），
 * 而素材是 H.264 + yuv420p + 无音轨，任何一台 Android 都硬解得了。
 *
 * 失败一律按「这段没配」处理：直接 [onFinished]，不弹红字——动效是锦上添花。
 */
@Composable
actual fun StickerFxLayer(fxId: String, modifier: Modifier, onFinished: () -> Unit) {
    val context = LocalContext.current
    var clip by remember(fxId) { mutableStateOf<File?>(null) }
    var view by remember(fxId) { mutableStateOf<VideoView?>(null) }

    LaunchedEffect(fxId) {
        val file = withContext(Dispatchers.IO) { ensureVideo(context, fxId) }
        if (file == null) {
            LogUtils.w(TAG, "动效素材没就绪：$fxId")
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
 * 这一段要播的文件：cacheDir 里有就直接用，没有就把**包内那一份**拷出来。
 *
 * 不碰网络：素材随包发，所以这里只有「解包 → 落盘」两步，链路里没有任何一次请求可以失败。
 * 写到一半断了就把那份删掉，下次重拷——半截 mp4 会让播放器每回都在同一个位置报错。
 */
@OptIn(ExperimentalResourceApi::class)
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
