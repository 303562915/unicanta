package io.github.samolego.canta.util

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.speech.tts.TextToSpeech
import java.util.Locale
import java.util.UUID

/** Locales exposed by the Android TextToSpeech helper. */
enum class TtsLocale(
    val languageTag: String,
    internal val locale: Locale,
) {
    EN("en", Locale.ENGLISH),
    JA("ja", Locale.JAPANESE),
    KO("ko", Locale.KOREAN),
    DE("de", Locale.GERMAN),
    RU("ru", Locale("ru")),
    ZH_CN("zh-CN", Locale.SIMPLIFIED_CHINESE),
}

/** Speech rates used by the UI. */
enum class TtsRate(val value: Float) {
    NORMAL(1.0f),
    SLOW(0.5f),
}

/** Result of Android's [TextToSpeech.isLanguageAvailable] check. */
enum class TtsLanguageStatus(val isAvailable: Boolean) {
    /** The TTS engine has not completed initialization yet. */
    NOT_READY(false),
    AVAILABLE(true),
    COUNTRY_AVAILABLE(true),
    COUNTRY_VARIANT_AVAILABLE(true),
    MISSING_DATA(false),
    NOT_SUPPORTED(false),
    UNKNOWN(false),
}

/**
 * Thin Android-only wrapper around the platform TextToSpeech engine.
 *
 * The instance owns the engine. Construct it on the UI thread, keep it for the screen/lifecycle
 * that uses it, and call [shutdown] (or [close]) when that lifecycle ends. No Android type is
 * required by commonMain callers because this class lives in androidMain.
 */
class AndroidTextToSpeech(
    context: Context,
    private val onReady: (Boolean) -> Unit = {},
) : AutoCloseable {
    private val appContext = context.applicationContext
    private var engine: TextToSpeech? = null
    private var released = false

    private var selectedLocale: TtsLocale = TtsLocale.EN
    private var selectedRate: Float = TtsRate.NORMAL.value
    private var selectedLanguageStatus: TtsLanguageStatus = TtsLanguageStatus.NOT_READY

    /** True after the platform engine has completed successful initialization. */
    val ready: Boolean
        get() = engine != null && !released && initialized

    /** Locale requested for the next utterance. */
    val locale: TtsLocale
        get() = selectedLocale

    /** Current speech rate; normal is 1.0 and slow is 0.5. */
    val speechRate: Float
        get() = selectedRate

    /** Result of applying [locale] to the engine. */
    val languageStatus: TtsLanguageStatus
        get() = selectedLanguageStatus

    private var initialized = false

    init {
        engine = TextToSpeech(appContext) { status ->
            if (released) return@TextToSpeech

            initialized = status == TextToSpeech.SUCCESS
            if (initialized) {
                selectedLanguageStatus = applyLocale()
                engine?.setSpeechRate(selectedRate)
            } else {
                selectedLanguageStatus = TtsLanguageStatus.NOT_READY
            }
            onReady(initialized)
        }
    }

    /** Selects a supported locale and applies it when the engine is ready. */
    fun setLocale(locale: TtsLocale): TtsLanguageStatus {
        selectedLocale = locale
        if (!ready) {
            selectedLanguageStatus = TtsLanguageStatus.NOT_READY
            return selectedLanguageStatus
        }
        selectedLanguageStatus = applyLocale()
        return selectedLanguageStatus
    }

    /** Checks whether the selected TTS engine has data for [locale]. */
    fun checkLanguageData(locale: TtsLocale): TtsLanguageStatus {
        val tts = engine ?: return TtsLanguageStatus.NOT_READY
        if (!initialized || released) return TtsLanguageStatus.NOT_READY
        return mapLanguageStatus(runCatching { tts.isLanguageAvailable(locale.locale) }.getOrDefault(Int.MIN_VALUE))
    }

    /** Convenience boolean for callers that only need to enable/disable a language option. */
    fun isLanguageDataAvailable(locale: TtsLocale): Boolean = checkLanguageData(locale).isAvailable

    /** Sets one of the two UI speech-rate presets. */
    fun setRate(rate: TtsRate): Boolean = setRate(rate.value)

    /** Sets a custom rate, clamped to the platform's useful range. */
    fun setRate(rate: Float): Boolean {
        selectedRate = rate.coerceIn(MIN_RATE, MAX_RATE)
        val tts = engine ?: return false
        if (!ready) return false
        return tts.setSpeechRate(selectedRate) == TextToSpeech.SUCCESS
    }

    /** Queues one utterance, returning false until initialization or for an empty string. */
    fun speak(text: CharSequence, flush: Boolean = true): Boolean {
        val utterance = text.toString().trim()
        val tts = engine ?: return false
        if (!ready || utterance.isEmpty()) return false
        val queueMode = if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        return tts.speak(utterance, queueMode, null, UUID.randomUUID().toString()) == TextToSpeech.SUCCESS
    }

    /** Stops the current utterance and clears queued speech. */
    fun stop(): Boolean {
        val tts = engine ?: return false
        if (!ready) return false
        return tts.stop() == TextToSpeech.SUCCESS
    }

    /**
     * Opens Android's standard TTS data installer. Some ROMs expose only the broader TTS settings
     * page, so that page is used as a fallback when no installer activity is registered.
     */
    fun openInstallInterface(): Boolean {
        if (released) return false
        val installIntent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
        return startActivity(installIntent) || startActivity(Intent(Settings.ACTION_TTS_SETTINGS))
    }

    /** Releases the platform engine; safe to call more than once. */
    fun shutdown() {
        if (released) return
        released = true
        initialized = false
        selectedLanguageStatus = TtsLanguageStatus.NOT_READY
        engine?.stop()
        engine?.shutdown()
        engine = null
    }

    override fun close() = shutdown()

    private fun applyLocale(): TtsLanguageStatus {
        val tts = engine ?: return TtsLanguageStatus.NOT_READY
        val availability = runCatching { tts.isLanguageAvailable(selectedLocale.locale) }
            .getOrDefault(Int.MIN_VALUE)
        val status = mapLanguageStatus(availability)
        if (status.isAvailable) {
            // setLanguage can reject a locale even when the data probe reports a partial match.
            return mapLanguageStatus(runCatching { tts.setLanguage(selectedLocale.locale) }
                .getOrDefault(Int.MIN_VALUE))
        }
        return status
    }

    private fun startActivity(intent: Intent): Boolean = runCatching {
        appContext.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    private fun mapLanguageStatus(status: Int): TtsLanguageStatus = when (status) {
        TextToSpeech.LANG_AVAILABLE -> TtsLanguageStatus.AVAILABLE
        TextToSpeech.LANG_COUNTRY_AVAILABLE -> TtsLanguageStatus.COUNTRY_AVAILABLE
        TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE -> TtsLanguageStatus.COUNTRY_VARIANT_AVAILABLE
        TextToSpeech.LANG_MISSING_DATA -> TtsLanguageStatus.MISSING_DATA
        TextToSpeech.LANG_NOT_SUPPORTED -> TtsLanguageStatus.NOT_SUPPORTED
        else -> TtsLanguageStatus.UNKNOWN
    }

    private companion object {
        const val MIN_RATE = 0.1f
        const val MAX_RATE = 2.0f
    }
}
