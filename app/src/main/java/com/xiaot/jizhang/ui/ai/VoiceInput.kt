package com.xiaot.jizhang.ui.ai

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * 语音输入的小封装：包住手机系统自带的语音识别（SpeechRecognizer）。
 *
 * 为什么用它：不用申请第三方 SDK、不用额外付费，也不多装东西。
 * 它只负责「把说的话听成一段文字」，识别结果会填进输入框，之后和打字一样
 * 点「发送」——所以没说清或识别错了可以直接改字，不会直接记账。
 *
 * 注意：部分手机系统没有语音识别服务，这时给出中文提示并让用户用键盘输入；
 * 语音识别本身是否需要联网由手机系统决定，跟 AI 接口无关。
 */
class VoiceInput internal constructor(
    private val context: Context,
    private val onText: (String) -> Unit
) {
    /** 是否正在听 */
    var listening by mutableStateOf(false)
        private set

    /** 出错/没听清时的提示；null 表示没有要提示的 */
    var hint by mutableStateOf<String?>(null)
        private set

    /** 说话过程中系统给的临时结果（只用于显示「正在听…」后面的字） */
    var partial by mutableStateOf("")
        private set

    private var recognizer: SpeechRecognizer? = null

    fun toggle() {
        if (listening) stop() else start()
    }

    fun start() {
        if (listening) return
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            hint = VoiceErrors.MSG_UNAVAILABLE
            return
        }
        val r = recognizer ?: runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
        if (r == null) {
            hint = VoiceErrors.MSG_UNAVAILABLE
            return
        }
        recognizer = r
        r.setRecognitionListener(listener)
        hint = null
        partial = ""
        listening = true
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            r.startListening(intent)
        } catch (e: Exception) {
            listening = false
            partial = ""
            hint = VoiceErrors.MSG_GENERIC
        }
    }

    /** 用户点「停」或把输入发出去时调用：让系统结束收音（之后一般还会回调一次结果） */
    fun stop() {
        if (!listening) return
        runCatching { recognizer?.stopListening() }
    }

    /** 没给麦克风权限时调用：结束「正在听」并给提示 */
    fun onPermissionDenied() {
        listening = false
        partial = ""
        hint = VoiceErrors.MSG_PERMISSION
    }

    /** 离开页面时释放系统识别器 */
    fun destroy() {
        listening = false
        partial = ""
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            listening = false
            partial = ""
            hint = VoiceErrors.messageFor(error)
        }

        override fun onResults(results: Bundle?) {
            listening = false
            partial = ""
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull { !it.isNullOrBlank() }?.trim()
            if (text.isNullOrEmpty()) {
                hint = VoiceErrors.MSG_NOT_HEARD
            } else {
                hint = null
                onText(text)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull { !it.isNullOrBlank() }?.trim()
            if (!text.isNullOrEmpty()) partial = text
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }
}

/** 在 Composable 里拿到一个随页面创建/销毁的语音输入对象；onText 总是调用最新的那个 lambda */
@Composable
fun rememberVoiceInput(onText: (String) -> Unit): VoiceInput {
    val context = LocalContext.current
    val latest = rememberUpdatedState(onText)
    val voice = remember {
        VoiceInput(context.applicationContext) { text -> latest.value(text) }
    }
    DisposableEffect(voice) {
        onDispose { voice.destroy() }
    }
    return voice
}
