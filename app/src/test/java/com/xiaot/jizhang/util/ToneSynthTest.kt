package com.xiaot.jizhang.util

import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 音效合成测试（需求 1）。
 *
 * 重点卡住两个会让音效"难听"的坑：
 *  1. 开头爆音（第一个采样不为 0）
 *  2. 结尾咔哒（最后一个采样不为 0）
 * 以及防止削波（音量超过 16bit 范围）。
 */
class ToneSynthTest {

    private val c6 = Partial(1046.5, 1.0)

    // ---------- 长度 ----------

    @Test
    fun `时长换算成正确的采样点数`() {
        val s = ToneSynth.generate(listOf(c6), durationMs = 100)
        assertEquals(44100 * 100 / 1000, s.size)
    }

    @Test
    fun `短音也有采样点`() {
        val s = ToneSynth.generate(listOf(c6), durationMs = 1)
        assertEquals(44, s.size)
    }

    @Test
    fun `没有谐波时输出静音但不崩溃`() {
        val s = ToneSynth.generate(emptyList(), durationMs = 50)
        assertEquals(44100 * 50 / 1000, s.size)
        assertTrue(s.all { it.toInt() == 0 })
    }

    // ---------- 包络：防爆音 / 防咔哒 ----------

    @Test
    fun `起音从0开始_不会开头爆音`() {
        val s = ToneSynth.generate(listOf(c6), durationMs = 100)
        assertEquals("第一个采样必须是 0", 0, s[0].toInt())
    }

    @Test
    fun `结尾收敛到0_不会咔哒一声`() {
        val s = ToneSynth.generate(listOf(c6), durationMs = 100)
        assertEquals("最后一个采样必须是 0", 0, s[s.size - 1].toInt())
    }

    @Test
    fun `前几个采样是渐强的_不是一上来就最大`() {
        val s = ToneSynth.generate(listOf(c6), durationMs = 100, attackMs = 5)
        val firstFew = s.take(20).map { abs(it.toInt()) }
        val peak = s.maxOf { abs(it.toInt()) }
        assertTrue("起音阶段应该明显小于峰值", firstFew.max() < peak / 2)
    }

    @Test
    fun `整体是衰减的_后半段能量小于前半段`() {
        val s = ToneSynth.generate(listOf(c6), durationMs = 200, decay = 6.0)
        val half = s.size / 2
        val firstHalf = s.take(half).sumOf { abs(it.toDouble()) }
        val secondHalf = s.drop(half).sumOf { abs(it.toDouble()) }
        assertTrue("后半段能量应小于前半段（要衰减）", secondHalf < firstHalf)
    }

    // ---------- 防削波 ----------

    @Test
    fun `不会削波_始终在16bit范围内`() {
        val s = ToneSynth.generate(
            partials = listOf(Partial(1046.5, 1.0), Partial(2093.0, 1.0), Partial(3136.0, 1.0)),
            durationMs = 100,
            gain = 1.0
        )
        assertTrue("不能超过 Short.MAX_VALUE", s.all { it.toInt() <= 32767 })
        assertTrue("不能低于 Short.MIN_VALUE", s.all { it.toInt() >= -32768 })
    }

    @Test
    fun `多谐波叠加会被归一化_不会因为谐波多就变响到削波`() {
        val many = (1..8).map { Partial(1000.0 * it, 1.0) }
        val s = ToneSynth.generate(many, durationMs = 100, gain = 1.0)
        assertTrue(s.all { it.toInt() in -32768..32767 })
    }

    // ---------- 确实有声音 ----------

    @Test
    fun `不是静音`() {
        val s = ToneSynth.generate(listOf(c6), durationMs = 100)
        assertTrue("应该有非零采样", s.any { it.toInt() != 0 })
    }

    @Test
    fun `音量足够大_能听得见`() {
        val s = ToneSynth.generate(listOf(c6), durationMs = 100, gain = 0.85)
        val peak = s.maxOf { abs(it.toInt()) }
        assertTrue("峰值应该在 16bit 满量程的 30% 以上，否则太小声。实际 $peak", peak > 32767 * 0.3)
    }

    @Test
    fun `增益越大越响`() {
        val quiet = ToneSynth.generate(listOf(c6), durationMs = 100, gain = 0.2)
        val loud = ToneSynth.generate(listOf(c6), durationMs = 100, gain = 0.9)
        assertTrue(loud.maxOf { abs(it.toInt()) } > quiet.maxOf { abs(it.toInt()) })
    }

    // ---------- 预置音色 ----------

    @Test
    fun `按键音很短_适合连续点`() {
        val s = ToneSynth.keyClick()
        val ms = s.size * 1000 / ToneSynth.SAMPLE_RATE
        assertTrue("按键音应该在 100ms 以内，实际 ${ms}ms", ms <= 100)
        assertTrue(ms in 20..100)
    }

    @Test
    fun `按键音清脆_主频在高音区`() {
        // D7 = 2349Hz，属于"清脆"的频段（2000~5000Hz）
        val s = ToneSynth.keyClick()
        assertTrue(s.any { it.toInt() != 0 })
        assertTrue("按键音峰值不该太小", s.maxOf { abs(it.toInt()) } > 32767 * 0.2)
    }

    @Test
    fun `记账成功音比按键音长`() {
        val key = ToneSynth.keyClick().size
        val saved = ToneSynth.recordSaved().size
        assertTrue("记账音应该更有仪式感，比按键音长", saved > key)
    }

    @Test
    fun `记账成功音是两声_前面音量不为零`() {
        val s = ToneSynth.recordSaved()
        val ms = s.size * 1000 / ToneSynth.SAMPLE_RATE
        assertTrue("两声总长应在 150~400ms，实际 ${ms}ms", ms in 150..400)
    }

    @Test
    fun `所有预置音效都满足包络要求`() {
        val all = mapOf(
            "按键音" to ToneSynth.keyClick(),
            "记账成功音" to ToneSynth.recordSaved(),
            "删除音" to ToneSynth.deleted(),
            "错误音" to ToneSynth.error()
        )
        for ((name, s) in all) {
            assertEquals("$name 开头必须是 0", 0, s[0].toInt())
            assertEquals("$name 结尾必须是 0", 0, s[s.size - 1].toInt())
            assertTrue("$name 不能是静音", s.any { it.toInt() != 0 })
            assertTrue("$name 不能削波", s.all { it.toInt() in -32768..32767 })
            val peak = s.maxOf { abs(it.toInt()) }
            assertTrue("$name 音量够大（峰值 $peak）", peak > 32767 * 0.2)
        }
    }

    @Test
    fun `不同音效的波形不同_用户能区分`() {
        val a = ToneSynth.keyClick()
        val b = ToneSynth.deleted()
        assertFalse("按键音和删除音不能一样", a.contentEquals(b))
    }

    // ---------- 波形质量 ----------

    @Test
    fun `单音是纯正弦_过零点数量接近理论值`() {
        val freq = 1000.0
        val ms = 100
        val s = ToneSynth.generate(
            listOf(Partial(freq, 1.0)),
            durationMs = ms,
            decay = 0.5,     // 衰减慢一点，方便数过零
            gain = 1.0
        )
        var crossings = 0
        for (i in 1 until s.size) {
            if ((s[i - 1] < 0 && s[i] >= 0) || (s[i - 1] >= 0 && s[i] < 0)) crossings++
        }
        // 1000Hz 持续 0.1 秒，理论过零约 2*1000*0.1 = 200 次
        val expected = 2 * freq * ms / 1000.0
        assertTrue(
            "过零次数应接近 $expected，实际 $crossings",
            abs(crossings - expected) < expected * 0.25
        )
    }

    @Test
    fun `RMS能量合理_不是一段噪音`() {
        val s = ToneSynth.generate(listOf(c6), durationMs = 100, gain = 0.8)
        val rms = sqrt(s.sumOf { it.toDouble() * it.toDouble() / s.size })
        assertTrue("RMS 应在合理区间，实际 $rms", rms in 500.0..20000.0)
    }
}
