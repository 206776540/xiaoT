package com.xiaot.jizhang.util

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/** 一个谐波分量：频率 + 相对振幅 */
data class Partial(val freq: Double, val amp: Double)

/**
 * 音效合成（需求 1：清脆、舒适入耳）。
 *
 * 为什么不用系统的 ToneGenerator：它只会发出干巴巴的"哔"，刺耳且没有音色。
 * 这里用正弦谐波叠加 + 快起音 + 指数衰减包络，能做出清脆的"叮"声。
 *
 * 【为什么要有测试】包络写错会带来两个明显问题：
 *  - 起音不是从 0 开始 → 开头"啪"一声爆音
 *  - 结尾没收到 0 → 结束"咔"一下
 * 这两点都能用单元测试卡住，所以包络算法单独抽出来做成纯函数。
 */
object ToneSynth {

    const val SAMPLE_RATE = 44100

    /**
     * 生成一段 16bit PCM 单声道波形。
     *
     * @param partials  谐波列表（频率越高越"脆"）
     * @param durationMs 时长，毫秒
     * @param attackMs   起音时间，必须 > 0（否则开头爆音）
     * @param decay      衰减指数，越大衰减越快
     * @param gain       总音量 0~1
     */
    fun generate(
        partials: List<Partial>,
        durationMs: Int,
        attackMs: Int = 3,
        decay: Double = 5.0,
        gain: Double = 0.85
    ): ShortArray {
        require(durationMs > 0)
        val total = SAMPLE_RATE * durationMs / 1000
        val out = ShortArray(total)
        if (partials.isEmpty()) return out

        val attackSamples = (SAMPLE_RATE * attackMs / 1000).coerceAtLeast(1)
        val decaySamples = (total - attackSamples).coerceAtLeast(1)
        val releaseSamples = (total / 20).coerceAtLeast(2)   // 末尾 5% 强制收敛到 0

        // 归一化：各谐波振幅之和不能超过 1，否则会削波
        val ampSum = partials.sumOf { it.amp }.coerceAtLeast(1e-9)
        val norm = 1.0 / ampSum

        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE

            // ---- 包络 ----
            val env = when {
                i < attackSamples -> i.toDouble() / attackSamples          // 线性起音
                else -> {
                    val x = (i - attackSamples).toDouble() / decaySamples
                    exp(-decay * x).pow(1.0)                                // 指数衰减
                }
            }
            // 末尾淡出，保证最后一个采样正好是 0
            val tailStart = total - releaseSamples
            val release = if (i >= tailStart) {
                (total - 1 - i).toDouble() / (releaseSamples - 1).coerceAtLeast(1)
            } else 1.0

            // ---- 波形 ----
            var v = 0.0
            for (p in partials) {
                v += p.amp * sin(2.0 * PI * p.freq * t)
            }
            v *= norm * env * release * gain

            val s = (v * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767)
            out[i] = s.toShort()
        }
        return out
    }

    // ==================== 预置音色 ====================

    /**
     * 按键音：短促、清脆。
     * 用小字三组的高音（D7 = 2349Hz）做主音，叠一个八度上方谐波增加"脆"感。
     */
    fun keyClick(): ShortArray = generate(
        partials = listOf(
            Partial(2349.3, 1.0),    // D7 主音
            Partial(4698.6, 0.25),   // 高八度，增加清脆度
            Partial(1174.7, 0.30)    // 低八度，给一点厚度，不至于太尖
        ),
        durationMs = 45,
        attackMs = 1,
        decay = 9.0,
        gain = 0.55
    )

    /**
     * 记账成功音：两声上行"叮-铃"，让人听着舒服。
     * C6 (1046.5) → G6 (1568)，纯五度，是听感最舒服的音程之一。
     */
    fun recordSaved(): ShortArray {
        val first = generate(
            partials = listOf(
                Partial(1046.5, 1.0),   // C6
                Partial(2093.0, 0.35),
                Partial(3136.0, 0.12)
            ),
            durationMs = 90,
            attackMs = 2,
            decay = 7.0,
            gain = 0.7
        )
        val second = generate(
            partials = listOf(
                Partial(1568.0, 1.0),   // G6
                Partial(3136.0, 0.35),
                Partial(4698.6, 0.12)
            ),
            durationMs = 150,
            attackMs = 2,
            decay = 5.0,
            gain = 0.7
        )
        return first + second
    }

    /** 删除音：一声向下的短音，和成功音区分开 */
    fun deleted(): ShortArray = generate(
        partials = listOf(
            Partial(784.0, 1.0),    // G5
            Partial(1568.0, 0.2)
        ),
        durationMs = 110,
        attackMs = 2,
        decay = 6.0,
        gain = 0.55
    )

    /** 校验失败音：低而短，提示"不行" */
    fun error(): ShortArray = generate(
        partials = listOf(
            Partial(311.1, 1.0),    // Eb4
            Partial(415.3, 0.5)     // Ab4，小二度感，听着"不对劲"
        ),
        durationMs = 130,
        attackMs = 2,
        decay = 5.0,
        gain = 0.5
    )
}
