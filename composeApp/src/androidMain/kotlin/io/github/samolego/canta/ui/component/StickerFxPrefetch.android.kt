package io.github.samolego.canta.ui.component

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import io.github.samolego.canta.data.imagebed.ImageBed
import io.github.samolego.canta.data.stickerfx.StickerFx
import io.github.samolego.canta.util.LogUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val PREFETCH_TAG = "StickerFx"

/**
 * 进聊天页就把这几段先下到 `filesDir`：等用户点了才下的话，第一次点击要等一两秒
 * （那一段有多大就等多久），先下完就点开即播。
 *
 * 已经在本地的一律跳过；下载按顺序一条一条来，不并发抢带宽——这段是后台准备，不着急。
 */
@Composable
actual fun StickerFxPrefetch(fxIds: List<String>) {
    val context = LocalContext.current
    LaunchedEffect(fxIds) {
        if (fxIds.isEmpty()) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            fxIds.filterNot { it in StickerFx.bundled }.forEach { id ->
                val target = File(File(context.filesDir, "sticker-fx-v11").apply { mkdirs() }, "$id.mp4")
                if (target.isFile && target.length() > 0L) return@forEach
                runCatching {
                    val connection = java.net.URL(StickerFx.videoUrl(id)).openConnection()
                    (connection as? java.net.HttpURLConnection)?.apply {
                        connectTimeout = 8_000
                        readTimeout = 30_000
                        setRequestProperty("Referer", ImageBed.REFERER)
                    }
                    val bytes = connection.getInputStream().use { it.readBytes() }
                    if (bytes.isNotEmpty()) {
                        target.writeBytes(bytes)
                        LogUtils.i(PREFETCH_TAG, "动效预取：$id ${bytes.size / 1024} KB")
                    }
                }.onFailure { LogUtils.w(PREFETCH_TAG, "动效预取失败：$id") }
            }
        }
    }
}

/** 预取和播放共用同一个目录和文件名，改一处就要改两处。 */
internal fun fxClipFile(context: Context, fxId: String): File =
    File(File(context.filesDir, "sticker-fx-v11").apply { mkdirs() }, "$fxId.mp4")
