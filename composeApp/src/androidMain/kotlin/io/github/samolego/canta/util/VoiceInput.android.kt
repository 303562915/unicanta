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
import android.provider.Settings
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

/** 系统设置里选中的识别服务；空串表示没选，这时 `startListening` 必得 `ERROR_CLIENT`。 */
private fun Context.selectedVoiceService(): String = runCatching {
    Settings.Secure.getString(contentResolver, "voice_recognition_service")
}.getOrNull().orEmpty()

/**
 * 系统自带的语音识别：`SpeechRecognizer` 拿到的就是手机上装的那套引擎（Google 语音服务、
 * 各家 ROM 自带的输入法引擎都算），所以不加依赖、不涨包体，识别质量跟着系统走。
 *
 * **一个页面只建一个识别器**：以前每次按住都 create + destroy，在部分 ROM（HyperOS/MIUI 的
 * 厂商引擎）上第二次按住就会拿到 `ERROR_CLIENT`，界面显示「系统语音识别未完成」。现在实例
 * 跟着页面活，`start` 只换监听器并自增代际；只有页面销毁时才 `release()`。
 *
 * **松手才收尾，而且要先确认真的在采音**：一帧音频都没采到就 `stopListening()`，引擎侧没有
 * 活动会话，AOSP 的 `handleStopMessage` 会 catch 成 `ERROR_CLIENT`——这正是用户看到的那句
 * 「系统语音识别未完成」。所以没采到音的一律 `cancel()`（按约定不产生回调），并提示按住久一点。
 *
 * **结果先到、手指后松**：有的引擎说完就回结果。这时不立刻插入文字，等松手再交出去，免得
 * 输入栏在手指还按着的时候被切走。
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
            private var engine: SpeechRecognizer? = null
            /** 每轮自增；回调里带着自己那一代，过期的直接丢掉。 */
            private var gen = 0
            private var live = false
            private var ready = false
            private var released = false
            private var stopSent = false
            /** 这一轮到底采到过声音没有：没采到就 cancel，不 stopListening。 */
            private var spoke = false
            private var lastPartial = ""
            private var pendingText = ""
            private var onText: (String) -> Unit = {}
            private val active = mutableStateOf(false)
            private val messageState = mutableStateOf<String?>(null)

            override val available: Boolean = recognitionAvailable
            override val listening: Boolean get() = active.value
            override val message: String? get() = messageState.value

            private val resultTimeout = Runnable { timeout() }
            private val endTimeout = Runnable {
                // 引擎说完很久却不回结果：别再让「正在识别…」挂着。
                if (!live) return@Runnable
                timeout()
            }

            private fun timeout() {
                if (!live) return
                val recovered = pendingText.ifBlank { lastPartial }.trim()
                val deliver = onText
                endSession()
                if (recovered.isNotEmpty()) deliver(recovered) else messageState.value = "没听清，再按住说一次"
            }

            private fun endSession() {
                handler.removeCallbacks(resultTimeout)
                handler.removeCallbacks(endTimeout)
                live = false
                active.value = false
                ready = false
                released = false
                stopSent = false
                spoke = false
                lastPartial = ""
                pendingText = ""
            }

            private fun ensureEngine(): SpeechRecognizer? {
                engine?.let { return it }
                val created = runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
                    ?: return null
                engine = created
                return created
            }

            private fun deliver(text: String) {
                val say = text.trim()
                val deliver = onText
                endSession()
                if (say.isEmpty()) {
                    messageState.value = "没听清，再按住说一次"
                } else {
                    messageState.value = null
                    deliver(say)
                }
            }

            private fun listener(mine: Int) = object : RecognitionListener {
                private fun alive() = live && mine == gen

                override fun onReadyForSpeech(params: Bundle?) {
                    if (!alive()) return
                    ready = true
                    if (released) completeRelease(mine) else messageState.value = null
                }

                override fun onBeginningOfSpeech() {
                    if (!alive()) return
                    spoke = true
                    ready = true
                    if (released) completeRelease(mine)
                }

                override fun onRmsChanged(rmsdB: Float) {
                    if (!alive()) return
                    // 有电平就说明真的采到音了：这决定松手时是 stopListening 还是 cancel。
                    if (rmsdB > 1f) spoke = true
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    if (!alive()) return
                    // 引擎认为说完了只是它自己的判断；是否结束仍由手指决定，
                    // 只是给一个短看门狗，免得它结束后一直不回结果。
                    handler.removeCallbacks(endTimeout)
                    handler.postDelayed(endTimeout, 3_000L)
                }

                override fun onError(error: Int) {
                    if (!alive()) return
                    LogUtils.w(VOICE_TAG, "语音识别错误 code=$error")
                    val recovered = pendingText.ifBlank { lastPartial }.trim()
                    endSession()
                    if (recovered.isNotEmpty() &&
                        (error == SpeechRecognizer.ERROR_NO_MATCH ||
                            error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                    ) {
                        onText(recovered)
                        return
                    }
                    messageState.value = when (error) {
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                        SpeechRecognizer.ERROR_NO_MATCH,
                        -> "没听清，再按住说一次"
                        SpeechRecognizer.ERROR_AUDIO -> "麦克风被别的应用占了，稍后再按"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "需要麦克风权限"
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                        -> "识别服务连不上网"
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "语音服务刚重启，再按一次"
                        // 自己 cancel / stop 后引擎常回 CLIENT：这不算失败，只说没听清。
                        SpeechRecognizer.ERROR_CLIENT -> if (context.selectedVoiceService().isBlank()) {
                            "系统没设置默认语音输入，去设置里选一个引擎"
                        } else {
                            "没听清，再按住说一次"
                        }
                        else -> "语音识别失败（$error），再试一次"
                    }
                }

                override fun onResults(results: Bundle?) {
                    if (!alive()) return
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                        .trim()
                        .ifBlank { lastPartial.trim() }
                    if (text.isEmpty()) {
                        deliver("")
                    } else if (released) {
                        deliver(text)
                    } else {
                        // 手指还按着：先记住，松手再插进输入框。
                        pendingText = text
                        messageState.value = "松开即可结束"
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (!alive()) return
                    // 有的引擎只回 partial：先记住，最终结果为空时还能用它落字。
                    lastPartial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            }

            /** 松手后真正收尾：说过话才要结果，没说就取消，别让引擎报 ERROR_CLIENT。 */
            private fun completeRelease(mine: Int) {
                if (!live || mine != gen) return
                val text = pendingText.trim()
                if (text.isNotEmpty()) {
                    deliver(text)
                    return
                }
                if (!spoke) {
                    runCatching { engine?.cancel() }
                    endSession()
                    messageState.value = "说话时间太短，按住多说一会儿"
                    return
                }
                stopListening(mine)
            }

            private fun stopListening(mine: Int) {
                if (!live || mine != gen || stopSent) return
                stopSent = true
                messageState.value = "正在识别…"
                val current = engine ?: run {
                    endSession()
                    messageState.value = "识别器不可用，再试一次"
                    return
                }
                val ok = runCatching { current.stopListening() }.isSuccess
                if (!ok) {
                    endSession()
                    messageState.value = "没听清，再按住说一次"
                    return
                }
                handler.removeCallbacks(resultTimeout)
                handler.postDelayed(resultTimeout, 8_000L)
            }

            override fun start(onText: (String) -> Unit) {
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
                val engine = ensureEngine() ?: run {
                    messageState.value = "启动语音识别失败，再试一次"
                    return
                }
                // 上一轮还没收尾：先取消，再开新一轮。
                handler.removeCallbacks(resultTimeout)
                handler.removeCallbacks(endTimeout)
                runCatching { engine.cancel() }
                this.onText = onText
                gen += 1
                live = true
                ready = false
                released = false
                stopSent = false
                spoke = false
                lastPartial = ""
                pendingText = ""
                active.value = true
                messageState.value = null
                engine.setRecognitionListener(listener(gen))

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                    )
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.SIMPLIFIED_CHINESE.toLanguageTag())
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                    // 结束由手指决定：静音判断只用来别在换气时截断，不用它结束会话。
                    putExtra(
                        RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                        10_000L,
                    )
                    putExtra(
                        RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                        1_500L,
                    )
                }
                val started = runCatching { engine.startListening(intent) }.isSuccess
                if (!started) {
                    endSession()
                    messageState.value = "启动语音识别失败，再试一次"
                } else {
                    // 会话级看门狗：任何回调都没来也能把状态放回去，按钮不会卡死。
                    handler.postDelayed(resultTimeout, 20_000L)
                }
            }

            override fun finish() {
                val mine = gen
                if (!live || released) return
                released = true
                completeRelease(mine)
            }

            override fun stop() {
                handler.removeCallbacks(resultTimeout)
                handler.removeCallbacks(endTimeout)
                runCatching { engine?.cancel() }
                endSession()
            }

            override fun release() {
                stop()
                val previous = engine
                engine = null
                runCatching { previous?.destroy() }
            }
        }
    }
    DisposableEffect(voice) {
        onDispose { voice.release() }
    }
    return voice
}

private const val VOICE_TAG = "Voice"
