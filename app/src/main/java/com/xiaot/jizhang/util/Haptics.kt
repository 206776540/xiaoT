package com.xiaot.jizhang.util

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log

/**
 * 一次震动的规格（时长 + 强度）。
 *
 * 纯数据、不碰系统 API，所以能直接拿去做单元测试。
 */
data class HapticSpec(
    /** 震多久，毫秒 */
    val durationMs: Long,
    /**
     * 强度 1~255。
     * 0 表示"交给系统默认强度"，在 Android 8.0 以下（没有强度控制）这个值会被忽略。
     */
    val amplitude: Int = 0
) {
    init {
        require(durationMs > 0) { "震动时长必须大于 0" }
        require(amplitude in 0..255) { "震动强度只能在 0~255 之间" }
    }
}

/**
 * 按键震动（需求 18）。
 *
 * 【为什么需要它】手机静音或者开振动的时候，音效是听不见的。
 * 光有声音的键盘，在这种场景下就是"按了没反应"。震动补上这一块：
 * 手指能感觉到按到了，不用看屏幕。
 *
 * 【为什么和音效分成两个开关】有人就是不喜欢手机震（尤其是开会时放在桌上震得响）。
 * 音效和震动各管各的，用户自己挑。
 *
 * 【强度怎么定的】按键音是 45ms 的清脆短音，震动配 18ms、强度 120——
 * 短促、干脆，跟音效"同一口气"，不是拖泥带水的一下长震。
 * 报错的震动故意做得更长更重（60ms / 255），跟按键区分得开。
 */
object Haptics {

    private const val TAG = "Haptics"

    /** 按键：短促干脆，跟按键音同步 */
    val KEY = HapticSpec(durationMs = 18L, amplitude = 120)

    /** 记账成功：比按键略重一点，像"落袋为安"的那一下 */
    val SAVED = HapticSpec(durationMs = 28L, amplitude = 180)

    /** 删除：中等力度 */
    val DELETED = HapticSpec(durationMs = 22L, amplitude = 150)

    /** 校验失败：明显更长更重，闭着眼也知道"不行" */
    val ERROR = HapticSpec(durationMs = 60L, amplitude = 255)

    /**
     * v1.5.2 · 按住麦克风开始说话：像手机自带语音输入那样，只给一下很轻的「哒」。
     *
     * 12ms、强度 80，比按键震动（18ms / 120）更短更轻——说话时手机通常贴在嘴边，
     * 太重会震手。它不是按键音效的搭档，所以不放进 [ALL]（[ALL] 与四种按键音一一对应）。
     */
    val VOICE_START = HapticSpec(durationMs = 12L, amplitude = 80)

    /** 全部按键音效的震动规格，测试用（与 Sound 一一对应） */
    val ALL: List<HapticSpec> get() = listOf(KEY, SAVED, DELETED, ERROR)

    /** 总开关，由设置页控制 */
    @Volatile
    var enabled: Boolean = true

    /** 最近一次失败原因；没失败过是 null */
    @Volatile
    var lastProblem: String? = null
        private set

    private var vibrator: Vibrator? = null

    /** 拿系统震动器。没 attach 或者设备没有震动马达，[available] 就是 false */
    fun attach(context: Context) {
        if (vibrator != null) return
        vibrator = runCatching {
            val app = context.applicationContext
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE)
                    as? VibratorManager
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        }.getOrNull()
    }

    /** 这台设备到底有没有震动马达 */
    fun available(): Boolean = runCatching { vibrator?.hasVibrator() == true }.getOrDefault(false)

    /**
     * 震一下。
     *
     * @return 真的震出去了返回 true；开关关着、没马达、或者系统拒绝返回 false
     */
    fun perform(spec: HapticSpec): Boolean {
        if (!enabled) return false
        val v = vibrator ?: run {
            lastProblem = "这台设备没有震动马达"
            return false
        }
        if (!available()) {
            lastProblem = "这台设备没有震动马达"
            return false
        }

        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                // Android 8.0 起才能控制强度。amplitude = 0 时用 DEFAULT_AMPLITUDE
                val amp = if (spec.amplitude > 0) spec.amplitude else VibrationEffect.DEFAULT_AMPLITUDE
                v.vibrate(VibrationEffect.createOneShot(spec.durationMs, amp))
            } else {
                // 7.x 只能给时长，强度交给系统
                @Suppress("DEPRECATION")
                v.vibrate(spec.durationMs)
            }
            true
        }.getOrElse { t ->
            Log.w(TAG, "震动失败: ${t.message}")
            false
        }

        lastProblem = if (ok) null else "系统不让震（可能在省电模式）"
        return ok
    }

    fun playKey(): Boolean = perform(KEY)
    fun playSaved(): Boolean = perform(SAVED)
    fun playDeleted(): Boolean = perform(DELETED)
    fun playError(): Boolean = perform(ERROR)

    /** 按住麦克风开始录音时轻轻震一下（v1.5.2）。关掉震动开关或手机没有马达时安静地跳过。 */
    fun playVoiceStart(): Boolean = perform(VOICE_START)

    /** 测试用 */
    internal fun detach() {
        vibrator = null
        lastProblem = null
    }
}
