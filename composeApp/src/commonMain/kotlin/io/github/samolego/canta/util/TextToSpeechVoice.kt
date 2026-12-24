package io.github.samolego.canta.util

import androidx.compose.runtime.Composable

/** Languages exposed to the cross-platform learning UI for pronunciation playback. */
enum class SpeechLocale(val languageTag: String) {
    ENGLISH("en"),
    JAPANESE("ja"),
    KOREAN("ko"),
    GERMAN("de"),
    RUSSIAN("ru"),
    CHINESE_SIMPLIFIED("zh-CN"),
}

/** Playback speeds presented by the learning UI. */
enum class SpeechRate(val value: Float) {
    NORMAL(1.0f),
    SLOW(0.5f),
}

/** Availability of a requested language in the platform's installed TTS engine. */
enum class SpeechLanguageStatus(val isAvailable: Boolean) {
    NOT_READY(false),
    AVAILABLE(true),
    COUNTRY_AVAILABLE(true),
    COUNTRY_VARIANT_AVAILABLE(true),
    MISSING_DATA(false),
    NOT_SUPPORTED(false),
    UNKNOWN(false),
}

/**
 * Platform-neutral controls for spoken pronunciation.
 *
 * Read [ready] from a composable to observe asynchronous engine initialization. Platforms without a
 * speech engine provide an inert implementation. Call [release] when the owning screen leaves.
 */
interface TextToSpeechVoice {
    val ready: Boolean
    val locale: SpeechLocale
    val rate: SpeechRate

    fun setLocale(locale: SpeechLocale): SpeechLanguageStatus
    fun checkLanguageData(locale: SpeechLocale): SpeechLanguageStatus

    /** Convenience check for enabling a pronunciation option in the UI. */
    fun isLanguageDataAvailable(locale: SpeechLocale): Boolean = checkLanguageData(locale).isAvailable

    fun setRate(rate: SpeechRate): Boolean
    fun speak(text: String, flush: Boolean = true): Boolean
    fun stop(): Boolean
    fun openInstallInterface(): Boolean
    fun release()
}

/** Remembers a platform speech helper and releases its resources with the composition. */
@Composable
expect fun rememberTextToSpeechVoice(): TextToSpeechVoice
