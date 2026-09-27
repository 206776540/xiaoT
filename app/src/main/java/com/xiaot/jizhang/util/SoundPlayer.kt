package com.xiaot.jizhang.util

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log

/** 四种音效 */
enum class Sound { KEY, SAVED, DELETED, ERROR }

/**
 * 音效播放（需求 1）。
 *
 * ==================== bug 18：为什么按键一直没有声音 ====================
 *
 * 【真正的根因】老代码建完音轨之后有这么一句：
 *
 *     if (track.state != AudioTrack.STATE_INITIALIZED) { release(); return null }
 *
 * 看起来没问题，其实**必然失败**：静态模式（MODE_STATIC）的音轨刚建出来时，
 * 状态是 `STATE_NO_STATIC_DATA`(2)——因为数据还没写进去；
 * 要等你 `write()` 完，它才会变成 `STATE_INITIALIZED`(1)。
 *
 * 老代码在写数据**之前**就要求它是 INITIALIZED，于是每一次都直接返回 null，
 * **一条音轨都没建出来过**。用户按一辈子键也不会响一声，而且一句报错都没有。
 *
 * 这个结论不是猜的：仓库里的 `AudioTrackWiringTest` 把这条路径跑在 JVM 上，
 * 打出来就是 `state = 2`。老代码那句判断在真机和测试环境上一样是死的。
 *
 * 【顺手加固的几处】
 *  1. 状态检查改成"只要不是 STATE_UNINITIALIZED 就算建出来了"，写完数据再确认一次。
 *  2. 静态模式万一在这台设备上用不了（写不进去 / 状态不对），**自动退回流模式**。
 *     两条路都走不通才算失败 —— 不把用户的耳朵押在一种模式上。
 *  3. 音频用途用 `USAGE_MEDIA`（媒体音量）。老代码用的是 `USAGE_ASSISTANCE_SONIFICATION`，
 *     那一档走系统提示音通道，**手机在静音/振动模式下会被系统直接掐掉**，
 *     就算建出了音轨也一样听不见。
 *  4. `play()` 返回布尔值，并把失败原因留在 [lastProblem] 里。
 *     老版本返回 Unit，内部任何一个提前 `return` 外面都看不出来 ——
 *     测试全绿、用户全哑，就是这么来的。
 *
 * 播放失败**绝不会**让记账崩掉，这是底线。
 */
object SoundPlayer {

    private const val TAG = "SoundPlayer"

    /**
     * 音频用途。用媒体那一档，理由见类注释第 3 条。
     * 抽成常量是为了让测试能断言"真的用上了这一档"。
     */
    const val USAGE: Int = AudioAttributes.USAGE_MEDIA

    /** 音轨用的是哪种传输模式 */
    internal enum class Mode { STATIC, STREAM }

    private val buffers = HashMap<Sound, ShortArray>()
    private val tracks = HashMap<Sound, AudioTrack>()
    private val modes = HashMap<Sound, Mode>()

    /** 总开关，由设置页控制；关掉后所有音效静音 */
    @Volatile
    var enabled: Boolean = true

    /** 最近一次播放失败的原因；没失败过就是 null。设置页的「试一下」会显示它 */
    @Volatile
    var lastProblem: String? = null
        private set

    private var audioManager: AudioManager? = null

    /** 拿到 AudioManager，用来查媒体音量（诊断用）。没 attach 也能正常播放 */
    fun attach(context: Context) {
        if (audioManager == null) {
            audioManager = runCatching {
                context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            }.getOrNull()
        }
    }

    /**
     * 播放一个音效。
     *
     * @return 真的播出去了返回 true；被开关拦掉、音轨建不出来、或者播放失败返回 false
     */
    fun play(sound: Sound): Boolean {
        if (!enabled) return false

        val first = obtain(sound)
        if (first != null && start(sound, first)) {
            lastProblem = null
            return true
        }

        // 第一次没起来：把这条音轨彻底丢掉重建一次。
        // 有些机型在音频焦点被别的 App 抢走之后会一直 play() 失败，重建一般就好了。
        first?.let { runCatching { it.release() } }
        tracks.remove(sound)
        modes.remove(sound)

        val second = obtain(sound) ?: run {
            lastProblem = "音频设备打不开"
            return false
        }
        val ok = start(sound, second)
        lastProblem = if (ok) null else "音频播放失败，重启手机试试"
        return ok
    }

    fun playKey(): Boolean = play(Sound.KEY)
    fun playSaved(): Boolean = play(Sound.SAVED)
    fun playDeleted(): Boolean = play(Sound.DELETED)
    fun playError(): Boolean = play(Sound.ERROR)

    /**
     * 媒体音量。
     *
     * 【为什么要查它】用户说"没声音"的时候，一半的情况就是媒体音量被调到了 0。
     * 这个值只用来**解释原因**，不用来拦截播放 ——
     * 万一系统报错了，宁可放一下试试，也不要凭一个返回值就把声音吞掉。
     */
    fun mediaVolume(): Int {
        val am = audioManager ?: return -1
        return runCatching { am.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(-1)
    }

    /** 媒体音量是不是 0（是的话一定听不到，跟 App 没关系） */
    fun isMediaMuted(): Boolean = mediaVolume() == 0

    // ---------------- 建音轨 ----------------

    private fun obtain(sound: Sound): AudioTrack? {
        // 状态不是"未初始化"就还能用（静态模式下 INITIALIZED 和 NO_STATIC_DATA 都算能用）
        tracks[sound]?.let {
            if (it.state != AudioTrack.STATE_UNINITIALIZED) return it
            runCatching { it.release() }
            tracks.remove(sound)
            modes.remove(sound)
        }

        val buffer = buffers.getOrPut(sound) { synthesize(sound) }
        if (buffer.isEmpty()) return null

        // 先试静态模式：波形只写一次，之后每次按键只拨读指针，延迟最低、最跟手
        buildStatic(buffer)?.let {
            tracks[sound] = it
            modes[sound] = Mode.STATIC
            return it
        }

        // 静态模式在这台设备上不可用就退回流模式：延迟略高，但能出声
        buildStream(buffer)?.let {
            tracks[sound] = it
            modes[sound] = Mode.STREAM
            return it
        }

        Log.w(TAG, "$sound 两种模式都建不出音轨")
        return null
    }

    private fun newTrack(buffer: ShortArray, transferMode: Int): AudioTrack? {
        val attrs = AudioAttributes.Builder()
            // 【bug 18 的关键之一】媒体档，不是系统提示音档
            .setUsage(USAGE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(ToneSynth.SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        return runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(buffer.size * 2)
                .setTransferMode(transferMode)
                .build()
        }.getOrNull()
    }

    /**
     * 静态模式：一次性把整段波形写进静态缓冲区。
     *
     * **注意状态检查的写法**：刚 build 出来时是 `STATE_NO_STATIC_DATA`（数据还没写），
     * 写完才变 `STATE_INITIALIZED`。老代码在写之前就要求 INITIALIZED，
     * 结果每次都返回 null —— 这就是"永远没声音"的根因。
     */
    private fun buildStatic(buffer: ShortArray): AudioTrack? {
        val track = newTrack(buffer, AudioTrack.MODE_STATIC) ?: return null
        if (track.state == AudioTrack.STATE_UNINITIALIZED) {
            runCatching { track.release() }
            return null
        }
        val written = writeAll(track, buffer)
        if (written < buffer.size || track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            return null
        }
        runCatching { track.setVolume(1f) }
        return track
    }

    /** 流模式：随便写，写完就 play */
    private fun buildStream(buffer: ShortArray): AudioTrack? {
        val track = newTrack(buffer, AudioTrack.MODE_STREAM) ?: return null
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            return null
        }
        writeAll(track, buffer)
        runCatching { track.setVolume(1f) }
        return track
    }

    /** 写数据，容忍"一次写不完"的实现（返回实际写进去的采样点数） */
    private fun writeAll(track: AudioTrack, buffer: ShortArray): Int {
        var offset = 0
        while (offset < buffer.size) {
            val n = runCatching { track.write(buffer, offset, buffer.size - offset) }.getOrDefault(-1)
            if (n <= 0) break
            offset += n
        }
        return offset
    }

    /**
     * 把音轨从头放一遍。
     *
     * 两种模式的"重播"做法完全不同：
     *  - 静态：`stop()` → `reloadStaticData()` → `play()`。
     *    静态模式下 `reloadStaticData()` 要求音轨处于停止状态，
     *    直接对正在播放的调用会抛 IllegalStateException。
     *  - 流：数据播完就没了，得**重新写一遍**再 play。
     */
    private fun start(sound: Sound, track: AudioTrack): Boolean = runCatching {
        when (modes[sound]) {
            Mode.STREAM -> {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.stop()
                }
                runCatching { track.flush() }
                val buffer = buffers[sound]
                if (buffer != null) writeAll(track, buffer)
            }
            Mode.STATIC, null -> {
                if (track.playState != AudioTrack.PLAYSTATE_STOPPED) {
                    track.stop()
                }
                track.reloadStaticData()
            }
        }
        track.play()
        true
    }.getOrElse { t ->
        Log.w(TAG, "音轨播放失败: ${t.message}")
        false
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
            modes.clear()
        }
    }

    /** 测试用：清掉缓存 */
    internal fun clearCache() {
        release()
        buffers.clear()
        lastProblem = null
    }

    /**
     * 测试用：拿到某个音效对应的音轨。
     *
     * 【为什么要开这个口子】原来这个类只暴露 `play()` 且返回 Unit，
     * 于是测试只能断言"调用没崩"——**音轨根本没建出来、play() 压根没执行到，
     * 测试照样是绿的**。这正是「按键没音效」能溜到用户手上的原因。
     * 现在把音轨暴露出来，测试可以真的去问一句：它到底建出来了吗？在放吗？
     */
    internal fun trackFor(sound: Sound): AudioTrack? = tracks[sound]

    /** 测试用：这条音轨用的是哪种模式 */
    internal fun modeOf(sound: Sound): Mode? = modes[sound]

    /** 测试用：这条音轨实际用的音频用途（从 AudioTrack 上读回来的） */
    internal fun usageOf(sound: Sound): Int? =
        runCatching { tracks[sound]?.audioAttributes?.usage }.getOrNull()
}
