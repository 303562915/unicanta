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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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

/**
 * 整层只压淡一点点（不整页抹黑）：动效是"在这条消息上亮一下"，不是"开一页黑屏"。
 *
 * 第一版这里给了 0.94 的实心黑底，结果用户报「发一个表情整页全黑、看不到动效」：那段动效本身
 * 是**黑底光效**（原素材四角纯黑），再叠一层不透明的黑，等于把页面整个盖住；而且有些素材前
 * 半秒本来就是暗的（比如默认那段续火花，0.3 秒时整帧亮度只有 2/255），黑底上连"动"都看不出来。
 * 现在只压淡页面，动效放在一张深色卡片里播——卡片的底色跟转码时补的边同色，光效的四角跟卡片
 * 融为一体，看起来就是"卡片里在动"，而不是一块黑墙。
 */
private const val SCRIM_ALPHA = 0.30f

/**
 * 动效卡片的底色：`0xFF323431`。
 *
 * 转码时给素材加了 `eq=brightness=0.18`，纯黑补的边就变成了 (50, 52, 49)——卡片用同一个颜色，
 * 素材的四角跟卡片完全对上，看不出"补丁感"。改亮这个值就要同步改卡片的底色。
 */
private val ClipBackdrop = Color(0xFF323431)

/**
 * Android 侧：按需下这一段动效，然后用系统自带的 [VideoView] 播一遍。
 *
 * 为什么不是 Media3：这里只要「播一个本地 mp4、播完告诉我」这一件事，VideoView 是系统自带的，
 * 一个依赖都不用加（这个仓库不能在本地构建，新增依赖只能靠 CI 试错）。转码后的素材是
 * H.264 + yuv420p + 无音轨、720 的方图，任何一台 Android 都解得了，视图按 1:1 摆就不会变形。
 * 素材的底色是转码时压亮的灰（不是纯黑，见 [ClipBackdrop]），所以外面套一张同色的卡片，
 * 光效的四角跟卡片融为一体。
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
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.78f)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(ClipBackdrop),
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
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
}

/**
 * 缓存目录带版本号：素材换了（比如这次把整批压亮了）就升一个版本，老缓存不拿来用——
 * 否则手机上的旧文件还在原地，动效永远是没压亮那一版的样子，改了多少遍都看不出来。
 */
private const val CACHE_DIR = "sticker-fx-v2"

/**
 * 这一段要播的文件：cacheDir 里有就直接用，没有就去图床下一份。
 *
 * 只留失败时不落半截文件这一条纪律：写到一半断了就把那份删掉，下次重下——半截 mp4 会让
 * 播放器每回都在同一个位置报错，而且永远不自己好。
 */
private suspend fun ensureClip(context: Context, fxId: String): File? = withContext(Dispatchers.IO) {
    val dir = File(context.cacheDir, CACHE_DIR).apply { mkdirs() }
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
