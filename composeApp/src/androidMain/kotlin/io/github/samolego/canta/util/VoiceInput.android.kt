package io.github.samolego.canta.util

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Locale

/** Request code of the microphone dialog; the answer is read back from the context again. */
private const val VOICE_REQUEST_CODE = 0x7A11

private fun Context.findActivityOrNull(): Activity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}

private fun Context.hasMicPermission(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

/**
 * 系统自带的语音识别：`SpeechRecognizer` 拿到的就是手机上装的那套引擎（Google 语音服务、
 * 各家 ROM 自带的输入法引擎都算），所以不加依赖、不涨包体，识别质量跟着系统走。
 *
 * 识别必须走主线程：Compose 里就是在主线程，别把它挪进协程。
 */
@Composable
actual fun rememberVoiceInput(): VoiceInput {
    val context = LocalContext.current
    val recognitionAvailable = remember(context) {
        runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
    }
    val voice = remember(context, recognitionAvailable) {
        object : VoiceInput {
            private val handler = Handler(Looper.getMainLooper())
            private val finishTimeout = Runnable {
                clearSession()
                messageState.value = "语音服务未返回结果，请再试一次"
            }
            private var engine: SpeechRecognizer? = null
            private var ready = false
            private var released = false
            private var ended = false
            private var finishSent = false
            override val available: Boolean = recognitionAvailable
            override val listening: Boolean get() = active.value
            private val active = mutableStateOf(false)
            private val messageState = mutableStateOf<String?>(null)
            override val message: String? get() = messageState.value

            private fun clearSession() {
                handler.removeCallbacks(finishTimeout)
                val previous = engine
                engine = null
                active.value = false
                runCatching { previous?.destroy() }
            }

            override fun start(onText: (String) -> Unit) {
                if (engine != null) return
                if (!available) {
                    messageState.value = "这台设备没有语音识别"
                    return
                }
                if (!context.hasMicPermission()) {
                    messageState.value = "需要麦克风权限，同意后再点一次"
                    context.findActivityOrNull()?.let { activity ->
                        ActivityCompat.requestPermissions(
                            activity,
                            arrayOf(Manifest.permission.RECORD_AUDIO),
                            VOICE_REQUEST_CODE,
                        )
                    }
                    return
                }
                val session = runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
                if (session == null) {
                    messageState.value = "启动语音识别失败，请再试一次"
                    return
                }
                engine = session
                ready = false
                released = false
                ended = false
                finishSent = false
                session.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        if (engine !== session) return
                        ready = true
                        if (released) finish() else messageState.value = "正在听…"
                    }

                    override fun onBeginningOfSpeech() {
                        if (engine !== session || ready) return
                        // Some speech engines begin without sending onReadyForSpeech first.
                        ready = true
                        if (released) finish() else messageState.value = "正在听…"
                    }

                    override fun onRmsChanged(rmsdB: Float) = Unit

                    override fun onBufferReceived(buffer: ByteArray?) = Unit

                    override fun onEndOfSpeech() {
                        if (engine === session) ended = true
                    }

                    override fun onError(error: Int) {
                        if (engine !== session) return
                        clearSession()
                        messageState.value = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH,
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                            -> "没听清，再说一次"

                            SpeechRecognizer.ERROR_AUDIO -> "麦克风被打断，再点一次"
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "需要麦克风权限"
                            SpeechRecognizer.ERROR_NETWORK,
                            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                            -> "识别服务连不上网"

                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "识别器还在忙，等一下再点"
                            SpeechRecognizer.ERROR_CLIENT -> "系统语音识别未完成，请重新按住说话"
                            else -> "语音识别失败（$error）"
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        if (engine !== session) return
                        clearSession()
                        val text = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            .orEmpty()
                            .trim()
                        if (text.isEmpty()) {
                            messageState.value = "没听清，再说一次"
                        } else {
                            messageState.value = null
                            onText(text)
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) = Unit

                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                    )
                    // 固定中文：这个界面全是中文，跟着系统语言走到英文引擎只会听不懂。
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.SIMPLIFIED_CHINESE.toLanguageTag())
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                }
                active.value = true
                messageState.value = "正在听…"
                val started = runCatching { session.startListening(intent) }.isSuccess
                if (!started) {
                    clearSession()
                    messageState.value = "启动语音识别失败，再点一次"
                }
            }

            override fun finish() {
                val session = engine ?: return
                if (!released) handler.postDelayed(finishTimeout, 12_000L)
                released = true
                messageState.value = "正在识别…"
                // 快速松手时服务可能还没就绪，等 onReadyForSpeech 再结束采集。
                if (!ready || ended || finishSent) return
                finishSent = true
                if (runCatching { session.stopListening() }.isFailure) {
                    clearSession()
                    messageState.value = "语音识别未完成，请再试一次"
                }
            }

            override fun stop() {
                clearSession()
                messageState.value = null
            }
        }
    }
    DisposableEffect(voice) {
        onDispose { voice.stop() }
    }
    return voice
}
