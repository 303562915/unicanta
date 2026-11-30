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
 * 两个音的小铃铛，当场合成：E6 起、往 A6 滑一下，指数包络衰减干净。
 *
 * 用 [AudioTrack] 的静态模式而不是 `SoundPool` / `ToneGenerator`：前者要音频文件，
 * 后者只有蜂鸣器那种方波——方波就是「滴滴」的通知音，不是这里要的。静态模式一次写入、
 * 之后每次 [play] 只重放同一段样本，连分配都省了。
 */
private const val SAMPLE_RATE = 44_100
private const val BELL_SECONDS = 0.34f

private fun bellSamples(): ShortArray {
    val total = (SAMPLE_RATE * BELL_SECONDS).toInt()
    val out = ShortArray(total)
    val startHz = 1318.5f
    val endHz = 1760f
    var phase = 0.0
    for (i in 0 until total) {
        val t = i.toFloat() / SAMPLE_RATE
        val progress = i.toFloat() / total
        // 频率从 E6 往上滑到 A6：一声轻脆的「叮——」而不是平板的正弦。
        val hz = startHz + (endHz - startHz) * progress
        phase += 2.0 * PI * hz / SAMPLE_RATE
        // 起音 8ms 的短渐入，避免爆音；之后指数衰减。
        val attack = (t / 0.008f).coerceIn(0f, 1f)
        val decay = exp(-5.2 * progress.toDouble()).toFloat()
        val wave = sin(phase).toFloat() + 0.28f * sin(phase * 2.0).toFloat()
        out[i] = (wave * attack * decay * Short.MAX_VALUE * 0.16f).toInt()
            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            .toShort()
    }
    return out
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
