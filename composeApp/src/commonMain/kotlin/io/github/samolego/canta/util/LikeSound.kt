package io.github.samolego.canta.util

import androidx.compose.runtime.Composable

/**
 * 点赞成功那一下的「叮」。
 *
 * 只做一件事：响一声就走。它不下载音频、不在包里塞资源文件——声音是当场用正弦波合成的
 * （见各平台 actual），所以安装包一个字节都不涨，也不会因为解码器差异在有些机器上变成哑炮。
 *
 * 音量刻意压低（合成时振幅只有 0.1 出头，Android 端再乘一层 [LikeSound.VOLUME]）：
 * 这是个反馈，不是提示音。戴耳机时听得清，外放时不吵到旁边的人。
 */
interface LikeSound {
    /** 响一次。同一秒里叫很多次也只应该听到一声，实现自己负责。 */
    fun play()

    companion object {
        /** 合成振幅之外再乘的系数。0.35 左右是「听得到但不像通知」的位置。 */
        const val VOLUME = 0.35f
    }
}

/**
 * 这一页用的点赞音。没有音频可放的平台返回一个什么都不做的对象，
 * 调用方不用判断平台——[LikeSound.play] 永远可以调。
 */
@Composable
expect fun rememberLikeSound(): LikeSound

/** 什么都不做的实现：桌面端与网页端用它，也可以给测试用。 */
object SilentLikeSound : LikeSound {
    override fun play() = Unit
}

/**
 * 点赞提示音的开关，进程级一份。
 *
 * 为什么是一个全局闸门而不是参数：放礼花的有四处（方案详情、推荐方案、帖子、评论），
 * 它们都藏在很深的列表项里，把「设置里那个开关」一路当参数传下去要穿过十几层 Composable，
 * 而且以后每加一处点赞就得再穿一次。这里让**设置读一次**（`CantaApp` 里那个
 * `LaunchedEffect`），四处只管调 [LikeSound.play] —— 关着就什么都不响。
 *
 * 出厂 [enabled] = false：没进设置打开过的人，点一下就是安静的。
 */
object LikeSoundGate {
    @Volatile
    var enabled: Boolean = false
}
