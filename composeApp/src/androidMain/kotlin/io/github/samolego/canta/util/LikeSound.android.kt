package io.github.samolego.canta.util

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * 两声的木琴音，当场合成：C6 敲一下，70ms 后 G6 再敲一下，像风铃那样「叮—叮」。
 *
 * 为什么不沿用上一版（单音、E6 一路滑到 A6）：那是一个纯正弦滑音，听起来像设备自检的
 * "嘀——"，又尖又空。这里改成两个**固定的**音高、各带三层泛音、各自单独衰减：
 *  - 固定音高有声调（C-G 是干净的五度），耳朵会当成「一句」而不是「一声」；
 *  - 泛音让音色像木头/玻璃，而不是电子音；
 *  - 第二声晚 70ms、轻一些，是回响而不是第二个提示。
 *
 * 用 [AudioTrack] 的静态模式而不是 `SoundPool` / `ToneGenerator`：前者要音频文件，
 * 后者只有蜂鸣器那种方波——方波就是「滴滴」的通知音，不是这里要的。静态模式一次写入、
 * 之后每次 [play] 只重放同一段样本，连分配都省了。
 */
private const val SAMPLE_RATE = 44_100

/** 一声「叮—叮」的总长。第二声衰减完就结束，不必拖长。 */
private const val BELL_SECONDS = 0.55f

private fun bellSamples(): ShortArray {
    val total = (SAMPLE_RATE * BELL_SECONDS).toInt()
    val mix = FloatArray(total)

    fun strike(startSeconds: Float, hz: Float, gain: Float, decayRate: Double) {
        val start = (startSeconds * SAMPLE_RATE).toInt().coerceAtLeast(0)
        var phase = 0.0
        for (i in start until total) {
            val t = (i - start).toFloat() / SAMPLE_RATE
            // 起音 4ms：再短会「啪」一声，再长就没有敲击感了。
            val attack = (t / 0.004f).coerceIn(0f, 1f)
            val decay = exp(-decayRate * t).toFloat()
            phase += 2.0 * PI * hz / SAMPLE_RATE
            // 基音 + 八度 + 十二度，后两层很轻：只负责让音色不「电子」。
            val wave = sin(phase).toFloat() +
                0.22f * sin(phase * 2.0).toFloat() +
                0.07f * sin(phase * 3.0).toFloat()
            mix[i] += wave * attack * decay * gain
        }
    }

    // C6 与 G6：一个纯五度。第一声重、第二声轻，像敲两下木琴。
    strike(startSeconds = 0f, hz = 1046.5f, gain = 0.58f, decayRate = 5.2)
    strike(startSeconds = 0.075f, hz = 1568.0f, gain = 0.30f, decayRate = 6.6)

    // 归一化：两段叠起来可能超过 1，直接乘 32767 会削波——削波听着就是破音。
    // 峰值压到 0.8，剩下那一截留给 [LikeSound.VOLUME] 调。
    // 用循环求峰值而不是 `maxOf`：`FloatArray` 没有带 selector 的重载。
    var peak = 0f
    for (sample in mix) {
        val magnitude = kotlin.math.abs(sample)
        if (magnitude > peak) peak = magnitude
    }
    val scale = 0.8f / peak.coerceAtLeast(1e-4f)
    return ShortArray(total) { i ->
        (mix[i] * scale * Short.MAX_VALUE).toInt()
            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            .toShort()
    }
}
private class AndroidLikeSound : LikeSound {
    private var track: AudioTrack? = null
    private var unavailable = false
    private var lastPlayedAt = 0L

    override fun play() {
        // 设置里没打开（出厂就是关）就一声都不响：见 [LikeSoundGate]。
        if (!LikeSoundGate.enabled) return
        if (unavailable) return
        // 连点两下不该叠成两声：400ms 内只放第一次。
        val now = System.currentTimeMillis()
        if (now - lastPlayedAt < 400L) return
        lastPlayedAt = now
        val player = track ?: create().also { track = it } ?: return
        runCatching {
            if (player.playState == AudioTrack.PLAYSTATE_PLAYING) player.stop()
            player.reloadStaticData()
            player.play()
        }.onFailure { unavailable = true }
    }

    private fun create(): AudioTrack? = runCatching {
        val samples = bellSamples()
        val player = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 2)
            .build()
        player.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
        player.setVolume(LikeSound.VOLUME)
        player
    }.getOrNull()?.takeIf { it.state == AudioTrack.STATE_INITIALIZED }

    fun release() {
        runCatching { track?.release() }
        track = null
    }
}

@Composable
actual fun rememberLikeSound(): LikeSound {
    val sound = remember { AndroidLikeSound() }
    // 页面走了就把 AudioTrack 交还系统：它是全局音频资源，留着不放会被别的播放器抢走。
    DisposableEffect(sound) { onDispose { sound.release() } }
    return sound
}
