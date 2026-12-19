package com.xiaot.jizhang.ui.ai

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.xiaot.jizhang.util.Haptics

/** 离线语音识别过程中后端发出来的事件（可能在后台线程发出） */
sealed interface VoiceEvent {
    /** 第一次使用：正在把模型解压到手机存储（要几秒） */
    data object Preparing : VoiceEvent

    /** 模型准备好了，正在录音识别 */
    data object Listening : VoiceEvent

    /** 说话途中识别到一半的文字 */
    data class Partial(val text: String) : VoiceEvent

    /** 一次识别正常结束（用户松开了麦克风，后端把听到的文字交回来）；text 可能是空串 = 没听清 */
    data class Done(val text: String) : VoiceEvent

    /** 出错了；message 是给用户看的中文提示 */
    data class Failed(val message: String) : VoiceEvent
}

/**
 * 语音识别的后端接口。真机上由 [VoskVoiceBackend] 实现（离线 Vosk + AudioRecord）；
 * 单元测试里换成假后端，就能在不碰真麦克风和原生库的情况下验证状态切换。
 */
interface VoiceBackend {
    /** 开始一次识别；事件通过 onEvent 发出，可能在任意线程 */
    fun start(onEvent: (VoiceEvent) -> Unit)

    /** 请后端尽快收尾，并把已经听到的文字通过 Done 交回来 */
    fun stop()

    /** 直接取消这次识别，之后不再回调任何结果 */
    fun cancel()

    /** 页面销毁时释放模型、录音器和线程 */
    fun release()
}

/**
 * 语音输入的状态机：包住离线语音后端，负责「空闲 → 准备模型 → 正在听 → 拿到文字」的切换。
 *
 * 从 v1.4.3 起是「按住说、松开停」：界面手指按下时调 [press]，抬起时调 [release]；
 * 识别结束后文字通过 onText 直接作为一条消息发给 AI（v1.4.2 起语音直发，不回填输入框），
 * 由 AI 拆成草稿卡片，用户确认后才入账。
 * 全程离线：不调用手机系统的语音识别服务，不需要网络，也不会上传录音。
 */
class VoiceInput internal constructor(
    private val backend: VoiceBackend,
    private val onText: (String) -> Unit,
    private val post: (() -> Unit) -> Unit,
    /** v1.5.2：真正开始一次识别时给一下轻震动（真机接 [Haptics.playVoiceStart]；测试里可不传） */
    private val onPressed: () -> Unit = {}
) {
    /** 第一次使用时正在解压离线模型（可能是几秒） */
    var preparing by mutableStateOf(false)
        private set

    /** 是否正在听 */
    var listening by mutableStateOf(false)
        private set

    /** 出错/没听清时的提示；null 表示没有要提示的 */
    var hint by mutableStateOf<String?>(null)
        private set

    /** 说话途中识别到一半的文字（只用于显示「正在听…」后面的字） */
    var partial by mutableStateOf("")
        private set

    /** 正在准备或者正在听：手指还按着麦克风（或者已经松开、等后端收尾） */
    val active: Boolean get() = preparing || listening

    /** 每次开始/取消都会 +1；只有属于「当前这一次」的事件才处理 */
    private var generation = 0
    private var destroyed = false

    /**
     * 手指按住麦克风：开始一次识别（麦克风权限已经拿到了才会走到这里）。
     * 已经按着（preparing / listening）时重复调用会被忽略，不会重复开始。
     */
    fun press() {
        if (destroyed || active) return
        generation++
        val my = generation
        hint = null
        partial = ""
        preparing = true
        listening = false
        try {
            backend.start { event -> post { deliver(my, event) } }
        } catch (e: Exception) {
            fail(VoiceErrors.MSG_UNEXPECTED)
            return
        }
        // 只在这一次按住真的被接受、麦克风开始工作时震一下；重复按住、已销毁、后端启动失败都不震
        runCatching { onPressed() }
    }

    /**
     * 手指松开麦克风：结束这次识别。
     * - 还在准备模型（还没开始听）：直接取消，安静地回到空闲（不留提示），不会有任何文字发出去；
     * - 正在听：请后端收尾，已经听到的文字会通过 Done 回调回来 → onText 直接发给 AI；
     * - 本来就没在听：什么都不做（比如权限弹窗被点掉时手指早就抬起了）。
     */
    fun release() {
        if (destroyed) return
        if (preparing) {
            generation++
            preparing = false
            listening = false
            partial = ""
            runCatching { backend.cancel() }
            return
        }
        if (listening) runCatching { backend.stop() }
    }

    /** 没给麦克风权限时调用：回到空闲并给提示 */
    fun onPermissionDenied() {
        if (destroyed) return
        preparing = false
        listening = false
        partial = ""
        hint = VoiceErrors.MSG_PERMISSION
    }

    /** 离开页面时释放离线模型、录音器和线程 */
    fun destroy() {
        if (destroyed) return
        destroyed = true
        generation++
        preparing = false
        listening = false
        partial = ""
        runCatching { backend.cancel() }
        runCatching { backend.release() }
    }

    private fun deliver(my: Int, event: VoiceEvent) {
        if (destroyed || my != generation) return
        when (event) {
            VoiceEvent.Preparing -> {
                preparing = true
                listening = false
            }
            VoiceEvent.Listening -> {
                preparing = false
                listening = true
            }
            is VoiceEvent.Partial -> if (listening) partial = event.text
            is VoiceEvent.Done -> {
                preparing = false
                listening = false
                partial = ""
                val text = event.text.trim()
                if (text.isEmpty()) {
                    hint = VoiceErrors.MSG_NOT_HEARD
                } else {
                    hint = null
                    onText(text)
                }
            }
            is VoiceEvent.Failed -> fail(event.message)
        }
    }

    private fun fail(message: String) {
        preparing = false
        listening = false
        partial = ""
        hint = message
    }
}

/** 在 Composable 里拿到一个随页面创建/销毁的语音输入对象；onText 总是调用最新的那个 lambda */
@Composable
fun rememberVoiceInput(onText: (String) -> Unit): VoiceInput {
    val context = LocalContext.current
    val latest = rememberUpdatedState(onText)
    val appContext = context.applicationContext
    val voice = remember {
        // 真正启动/停止离线识别；如果系统不支持或模型坏了，VoiceInput 会收到 Failed 并给出中文提示
        val main = Handler(Looper.getMainLooper())
        VoiceInput(
            backend = VoskVoiceBackend(appContext),
            onText = { text -> latest.value(text) },
            post = { block -> main.post(block) },
            onPressed = { Haptics.playVoiceStart() }
        )
    }
    DisposableEffect(voice) {
        onDispose { voice.destroy() }
    }
    return voice
}
