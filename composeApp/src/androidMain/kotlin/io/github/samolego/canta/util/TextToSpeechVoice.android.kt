package io.github.samolego.canta.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun rememberTextToSpeechVoice(): TextToSpeechVoice {
    val context = LocalContext.current
    val readyState = remember(context) { mutableStateOf(false) }
    val localeState = remember(context) { mutableStateOf(SpeechLocale.ENGLISH) }
    val rateState = remember(context) { mutableStateOf(SpeechRate.NORMAL) }

    val androidTts = remember(context) {
        AndroidTextToSpeech(context) { initialized -> readyState.value = initialized }
    }
    val voice = remember(context, androidTts) {
        object : TextToSpeechVoice {
            override val ready: Boolean get() = readyState.value
            override val locale: SpeechLocale get() = localeState.value
            override val rate: SpeechRate get() = rateState.value

            override fun setLocale(locale: SpeechLocale): SpeechLanguageStatus {
                localeState.value = locale
                return androidTts.setLocale(locale.toAndroidLocale()).toSpeechStatus()
            }

            override fun checkLanguageData(locale: SpeechLocale): SpeechLanguageStatus =
                androidTts.checkLanguageData(locale.toAndroidLocale()).toSpeechStatus()

            override fun setRate(rate: SpeechRate): Boolean {
                rateState.value = rate
                return androidTts.setRate(rate.toAndroidRate())
            }

            override fun speak(text: String, flush: Boolean): Boolean = androidTts.speak(text, flush)
            override fun stop(): Boolean = androidTts.stop()
            override fun openInstallInterface(): Boolean = androidTts.openInstallInterface()
            override fun release() = androidTts.shutdown()
        }
    }
    DisposableEffect(voice) {
        onDispose { voice.release() }
    }
    return voice
}

private fun SpeechLocale.toAndroidLocale(): TtsLocale = when (this) {
    SpeechLocale.ENGLISH -> TtsLocale.EN
    SpeechLocale.JAPANESE -> TtsLocale.JA
    SpeechLocale.KOREAN -> TtsLocale.KO
    SpeechLocale.GERMAN -> TtsLocale.DE
    SpeechLocale.RUSSIAN -> TtsLocale.RU
    SpeechLocale.CHINESE_SIMPLIFIED -> TtsLocale.ZH_CN
}

private fun SpeechRate.toAndroidRate(): TtsRate = when (this) {
    SpeechRate.NORMAL -> TtsRate.NORMAL
    SpeechRate.SLOW -> TtsRate.SLOW
}

private fun TtsLanguageStatus.toSpeechStatus(): SpeechLanguageStatus = when (this) {
    TtsLanguageStatus.NOT_READY -> SpeechLanguageStatus.NOT_READY
    TtsLanguageStatus.AVAILABLE -> SpeechLanguageStatus.AVAILABLE
    TtsLanguageStatus.COUNTRY_AVAILABLE -> SpeechLanguageStatus.COUNTRY_AVAILABLE
    TtsLanguageStatus.COUNTRY_VARIANT_AVAILABLE -> SpeechLanguageStatus.COUNTRY_VARIANT_AVAILABLE
    TtsLanguageStatus.MISSING_DATA -> SpeechLanguageStatus.MISSING_DATA
    TtsLanguageStatus.NOT_SUPPORTED -> SpeechLanguageStatus.NOT_SUPPORTED
    TtsLanguageStatus.UNKNOWN -> SpeechLanguageStatus.UNKNOWN
}
