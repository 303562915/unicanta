package io.github.samolego.canta.util

import androidx.compose.runtime.Composable

/** Desktop and web have no platform TTS implementation in this module. */
@Composable
actual fun rememberTextToSpeechVoice(): TextToSpeechVoice = SilentTextToSpeechVoice

private object SilentTextToSpeechVoice : TextToSpeechVoice {
    override val ready: Boolean = false
    override val locale: SpeechLocale = SpeechLocale.ENGLISH
    override val rate: SpeechRate = SpeechRate.NORMAL

    override fun setLocale(locale: SpeechLocale): SpeechLanguageStatus =
        SpeechLanguageStatus.NOT_SUPPORTED

    override fun checkLanguageData(locale: SpeechLocale): SpeechLanguageStatus =
        SpeechLanguageStatus.NOT_SUPPORTED

    override fun setRate(rate: SpeechRate): Boolean = false
    override fun speak(text: String, flush: Boolean): Boolean = false
    override fun stop(): Boolean = false
    override fun openInstallInterface(): Boolean = false
    override fun release() = Unit
}
