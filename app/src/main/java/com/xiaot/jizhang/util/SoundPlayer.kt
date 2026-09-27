package com.xiaot.jizhang.util

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log

/** 四种音效 */
enum class Sound { KEY, SAVED, DELETED, ERROR }

/**
 * 音效播放（需求 1）。
 *
 * 用 AudioTrack **静态模式**播放预先合成好的短音频：
 *  - 波形只合成一次，之后每次按键只是把播放位置拨回 0，延迟极低（按键才跟手）
 *  - 不用 SoundPool 是因为要打包音频资源；不用 ToneGenerator 是因为音色难听
 *
 * 任何播放失败都静默吞掉——**不能因为一声"叮"让记账崩掉**。
 */
object SoundPlayer {

    private const val TAG = "SoundPlayer"

    private val buffers = HashMap<Sound, ShortArray>()
    private val tracks = HashMap<Sound, AudioTrack>()

    /** 总开关，由设置页控制；关掉后所有音效静音 */
    @Volatile
    var enabled: Boolean = true

    fun play(sound: Sound) {
        if (!enabled) return
        try {
            val track = obtain(sound) ?: return
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                track.stop()
            }
            // 静态模式下把读指针拨回开头，无需重新写数据
            track.reloadStaticData()
            track.play()
        } catch (t: Throwable) {
            Log.d(TAG, "播放 $sound 失败: ${t.message}")
        }
    }

    fun playKey() = play(Sound.KEY)
    fun playSaved() = play(Sound.SAVED)
    fun playDeleted() = play(Sound.DELETED)
    fun playError() = play(Sound.ERROR)

    // ---------------- 内部 ----------------

    private fun obtain(sound: Sound): AudioTrack? {
        tracks[sound]?.let { if (it.state == AudioTrack.STATE_INITIALIZED) return it }

        val buffer = buffers.getOrPut(sound) { synthesize(sound) }
        if (buffer.isEmpty()) return null

        val bytes = buffer.size * 2
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(ToneSynth.SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val track = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setBufferSizeInBytes(bytes)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            return null
        }
        track.write(buffer, 0, buffer.size)
        tracks[sound] = track
        return track
    }

    /** 取波形（纯函数在 ToneSynth 里，已被测试覆盖） */
    internal fun synthesize(sound: Sound): ShortArray = when (sound) {
        Sound.KEY -> ToneSynth.keyClick()
        Sound.SAVED -> ToneSynth.recordSaved()
        Sound.DELETED -> ToneSynth.deleted()
        Sound.ERROR -> ToneSynth.error()
    }

    /** 预热：把波形都合成好，避免第一次按键卡一下 */
    fun warmUp() {
        runCatching { Sound.values().forEach { buffers.getOrPut(it) { synthesize(it) } } }
    }

    fun release() {
        runCatching {
            tracks.values.forEach { runCatching { it.release() } }
            tracks.clear()
        }
    }

    /** 测试用：清掉缓存 */
    internal fun clearCache() {
        release()
        buffers.clear()
    }
}
