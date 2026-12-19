package com.xiaot.jizhang.ui.ai

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import org.vosk.Model
import org.vosk.Recognizer
import java.util.concurrent.Executors

/**
 * 真正干活的离线语音后端：从 assets 里的 zip 装好 Vosk 小中文模型，
 * 用 AudioRecord 录 16kHz 单声道 PCM，一小段一小段喂给 Vosk 的 Recognizer；
 * 它认出文字（或者判断一句话已经说完）就通过回调交出去。
 *
 * 全程不联网、不上传录音，也不依赖手机系统有没有语音识别服务。
 * 模型和识别器都在一根后台线程里创建、使用、释放；回调也从后台线程发出，
 * 界面那边（VoiceInput）负责切回主线程。
 */
internal class VoskVoiceBackend(private val context: Context) : VoiceBackend {

    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "xiaot-offline-voice").apply { isDaemon = true }
    }

    /** 第几次会话：取消/重新开始会让数字 +1，旧的会话发现数字变了就自己收手，不再回调 */
    @Volatile private var session = 0
    @Volatile private var stopRequested = false
    @Volatile private var released = false
    @Volatile private var callback: ((VoiceEvent) -> Unit)? = null

    /** 只在 worker 线程里用：模型加载一次后缓存着，直到页面销毁才释放 */
    private var model: Model? = null

    override fun start(onEvent: (VoiceEvent) -> Unit) {
        if (released) return
        val my = ++session
        callback = onEvent
        stopRequested = false
        worker.execute { runSession(my) }
    }

    override fun stop() {
        stopRequested = true
    }

    override fun cancel() {
        session++
        stopRequested = false
        callback = null
    }

    override fun release() {
        if (released) return
        released = true
        session++
        callback = null
        worker.execute { closeModel() }
        worker.shutdown()
    }

    private fun emit(my: Int, event: VoiceEvent) {
        if (my == session && !released) callback?.invoke(event)
    }

    private fun runSession(my: Int) {
        if (my != session || released) return
        var recognizer: Recognizer? = null
        var record: AudioRecord? = null
        try {
            val m = ensureModel(my) ?: return
            if (my != session || released) return
            if (!hasMicPermission()) {
                emit(my, VoiceEvent.Failed(VoiceErrors.MSG_PERMISSION))
                return
            }
            recognizer = Recognizer(m, VoskModel.SAMPLE_RATE.toFloat())
            record = openRecord()
            if (record == null) {
                emit(my, VoiceEvent.Failed(VoiceErrors.MSG_AUDIO))
                return
            }
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                emit(my, VoiceEvent.Failed(VoiceErrors.MSG_AUDIO))
                return
            }
            emit(my, VoiceEvent.Listening)

            val buf = ShortArray(BUFFER_SAMPLES)
            var lastPartial = ""
            while (my == session && !released) {
                val n = record.read(buf, 0, buf.size)
                if (n < 0) {
                    emit(my, VoiceEvent.Failed(VoiceErrors.MSG_AUDIO))
                    return
                }
                if (n == 0) continue
                if (recognizer.acceptWaveForm(buf, n)) {
                    // Vosk 觉得一句话说完了：取完整结果；是空的（比如只是咳嗽一声）就接着听
                    val text = VoskText.joinTokens(VoskText.textOf(recognizer.result))
                    lastPartial = ""
                    if (text.isNotEmpty()) {
                        emit(my, VoiceEvent.Done(text))
                        return
                    }
                } else {
                    val p = VoskText.joinTokens(VoskText.partialOf(recognizer.partialResult))
                    if (p != lastPartial) {
                        lastPartial = p
                        emit(my, VoiceEvent.Partial(p))
                    }
                }
                if (stopRequested) {
                    // 用户点了「停」：让 Vosk 把已经听到的半句话交出来
                    val text = VoskText.joinTokens(VoskText.textOf(recognizer.finalResult))
                    emit(my, VoiceEvent.Done(text))
                    return
                }
            }
        } catch (t: Throwable) {
            emit(my, VoiceEvent.Failed(VoiceErrors.forError(t)))
        } finally {
            runCatching { record?.stop() }
            runCatching { record?.release() }
            runCatching { recognizer?.close() }
        }
    }

    /** 模型已缓存就直接用；没装就先解压 zip，再加载。被取消/释放时返回 null */
    private fun ensureModel(my: Int): Model? {
        model?.let { return it }
        val dir = VoskModel.modelDir(context.filesDir)
        if (!VoskModel.isComplete(dir)) emit(my, VoiceEvent.Preparing)
        if (!VoskModel.isComplete(dir)) {
            context.assets.open(VoskModel.ASSET_ZIP).use { zip -> VoskModel.install(zip, context.filesDir) }
        }
        if (my != session || released) return null
        return Model(dir.absolutePath).also { model = it }
    }

    @SuppressLint("MissingPermission") // 调用前 hasMicPermission() 已经检查过
    @Suppress("DEPRECATION")
    private fun openRecord(): AudioRecord? {
        val sampleRate = VoskModel.SAMPLE_RATE
        val minBytes = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBytes <= 0) return null
        val bufBytes = maxOf(minBytes, BUFFER_SAMPLES * 2 * 4)
        val r = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufBytes
            )
        } catch (e: Exception) {
            return null
        }
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { r.release() }
            return null
        }
        return r
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun closeModel() {
        runCatching { model?.close() }
        model = null
    }

    private companion object {
        /** 每次读 1600 个采样点 = 16kHz 下的 0.1 秒 */
        const val BUFFER_SAMPLES = 1600
    }
}
