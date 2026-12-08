package io.github.samolego.canta.ui.component

import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Animatable2
import android.graphics.drawable.Drawable
import android.widget.ImageView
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
import java.nio.ByteBuffer

private const val TAG = "StickerFx"

/**
 * Android 侧：把包内那一段**带动画的 WebP**播一遍。
 *
 * 为什么是 WebP 动画而不是 mp4：这 18 段素材是**黑底光效**，mp4 没有 alpha 通道，播出来就是
 * 一块黑（用户实测三次：「整页全黑」「还是黑色窗口」「还有一层灰黑色」）。手机上唯一**原生支持
 * 透明动画**的格式是 WebP 动画（`AnimatedImageDrawable`，API 28 起），而本仓库 minSdk 正好 28。
 * 所以离线把每段转成"黑底抠成透明"的 WebP 动画：它一帧帧自带 alpha，播放器不用做任何处理，
 * 也不会有黑框——因为透明的地方**根本没有像素**。
 *
 * 素材随包（`composeResources/files/fx/<id>.webp`），零网络。读不到就直接 [onFinished]，
 * 不播、不留任何遮挡（用户要求「没就绪不触发」）。
 */
@Composable
actual fun StickerFxLayer(fxId: String, modifier: Modifier, onFinished: () -> Unit) {
    val context = LocalContext.current
    var animation by remember(fxId) { mutableStateOf<AnimatedImageDrawable?>(null) }

    LaunchedEffect(fxId) {
        val loaded = withContext(Dispatchers.IO) { loadAnimation(fxId) }
        if (loaded == null) {
            LogUtils.w(TAG, "动效素材没就绪，这次不播：$fxId")
            onFinished()
        } else {
            animation = loaded
        }
    }

    val clip = animation ?: return
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            ImageView(ctx).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageDrawable(clip)
                // 1 = 播一次（0 是无限循环）。
                clip.repeatCount = 1
                clip.registerAnimationCallback(
                    object : Animatable2.AnimationCallback() {
                        override fun onAnimationEnd(drawable: Drawable) {
                            onFinished()
                        }
                    },
                )
                clip.start()
            }
        },
        onRelease = {
            runCatching { clip.stop() }
            runCatching { clip.clearAnimationCallbacks() }
        },
    )
}

/** 这一段动画：从包里读字节，交给 [android.graphics.ImageDecoder]。 */
private suspend fun loadAnimation(fxId: String): AnimatedImageDrawable? {
    val bytes = runCatching { Res.readBytes(StickerFx.assetPath(fxId)) }
        .onFailure { LogUtils.w(TAG, "动效素材读不到：${it.message}") }
        .getOrNull() ?: return null
    if (bytes.isEmpty()) return null
    return runCatching {
        val source = android.graphics.ImageDecoder.createSource(ByteBuffer.wrap(bytes))
        android.graphics.ImageDecoder.decodeDrawable(source) as? AnimatedImageDrawable
    }.onFailure {
        LogUtils.w(TAG, "动效解不开：${it.message}")
    }.getOrNull()
}
