package io.github.samolego.canta.util

import androidx.compose.runtime.Composable

/**
 * 桌面端与网页端没有这一个声音：Canta 在这两个平台上不是「手指点一下就点赞」的界面，
 * 而且网页端的音频要用户先交互解锁，凭空响一声反而像弹窗广告。
 *
 * 接口照样接上（返回 [SilentLikeSound]），调用方不用为平台分支写判断。
 */
@Composable
actual fun rememberLikeSound(): LikeSound = SilentLikeSound
