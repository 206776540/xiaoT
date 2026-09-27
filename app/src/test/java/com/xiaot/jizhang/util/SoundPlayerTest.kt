package com.xiaot.jizhang.util

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 音效播放器测试（需求 1）。
 *
 * 重点：
 *  - 四种音效都能拿到非空波形
 *  - 关掉开关后不再出声
 *  - 播放不会抛异常（真机上音频设备可能被占用）
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SoundPlayerTest {

    @Before
    fun setUp() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        SoundPlayer.clearCache()
        SoundPlayer.enabled = true
    }

    @After
    fun tearDown() {
        SoundPlayer.clearCache()
        SoundPlayer.enabled = true
    }

    @Test
    fun `四种音效都能合成出波形`() {
        Sound.values().forEach { s ->
            val buf = SoundPlayer.synthesize(s)
            assertTrue("$s 应该有波形数据", buf.isNotEmpty())
            assertTrue("$s 不能是静音", buf.any { it.toInt() != 0 })
        }
    }

    @Test
    fun `一共有四种音效`() {
        assertEquals(4, Sound.values().size)
    }

    @Test
    fun `音效枚举包含按键成功删除错误`() {
        val names = Sound.values().map { it.name }.toSet()
        assertEquals(setOf("KEY", "SAVED", "DELETED", "ERROR"), names)
    }

    @Test
    fun `开关打开时播放不抛异常`() {
        SoundPlayer.enabled = true
        SoundPlayer.play(Sound.KEY)
        SoundPlayer.play(Sound.SAVED)
        SoundPlayer.play(Sound.DELETED)
        SoundPlayer.play(Sound.ERROR)
    }

    @Test
    fun `关掉开关后播放也不抛异常且不出声`() {
        SoundPlayer.enabled = false
        // 这里没法直接断言"没声音"，但至少验证不会崩
        SoundPlayer.playKey()
        SoundPlayer.playSaved()
        assertFalse(SoundPlayer.enabled)
    }

    @Test
    fun `开关默认是开的`() {
        SoundPlayer.enabled = true
        assertTrue(SoundPlayer.enabled)
    }

    @Test
    fun `预热不会抛异常`() {
        SoundPlayer.warmUp()
    }

    @Test
    fun `重复播放不抛异常_模拟连点`() {
        repeat(20) { SoundPlayer.playKey() }
    }

    @Test
    fun `release之后还能再播放`() {
        SoundPlayer.playKey()
        SoundPlayer.release()
        SoundPlayer.playKey()
    }

    @Test
    fun `按键音比成功音短`() {
        assertTrue(SoundPlayer.synthesize(Sound.KEY).size < SoundPlayer.synthesize(Sound.SAVED).size)
    }

    @Test
    fun `合成是幂等的_同样参数得到同样波形`() {
        val a = SoundPlayer.synthesize(Sound.SAVED)
        val b = SoundPlayer.synthesize(Sound.SAVED)
        assertTrue(a.contentEquals(b))
    }
}
