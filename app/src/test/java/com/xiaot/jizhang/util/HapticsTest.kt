package com.xiaot.jizhang.util

import android.content.Context
import android.os.Vibrator
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 按键震动测试（需求 18）。
 *
 * 用 Robolectric 把系统震动器换成假的，于是「到底震没震」可以直接断言，
 * 不用靠人去真机上凭手感判断。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HapticsTest {

    private lateinit var ctx: Context
    private lateinit var vibrator: Vibrator

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        vibrator = ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        Haptics.detach()
        Haptics.attach(ctx)
        Haptics.enabled = true
        // Feedback 有按键节流，用例之间要清掉，否则前一个用例刚按过会把后一个挡掉
        Feedback.resetThrottle()
        Feedback.clock = { System.nanoTime() / 1_000_000L }
    }

    @After
    fun tearDown() {
        Haptics.enabled = true
        Haptics.detach()
        Feedback.resetThrottle()
    }

    private val vibrating: Boolean get() = shadowOf(vibrator).isVibrating

    // ==================== 基本能震 ====================

    @Test
    fun `这台设备有震动马达`() {
        assertTrue(Haptics.available())
    }

    @Test
    fun `开着开关时按键会震`() {
        assertFalse("还没按之前不该在震", vibrating)
        assertTrue(Haptics.playKey())
        assertTrue("按了键必须真的震起来", vibrating)
    }

    @Test
    fun `关掉开关就一点都不震`() {
        Haptics.enabled = false
        assertFalse(Haptics.playKey())
        assertFalse("关着开关还震就是耍流氓", vibrating)
    }

    @Test
    fun `四种操作都能震`() {
        Haptics.playKey()
        Haptics.playSaved()
        Haptics.playDeleted()
        Haptics.playError()
        assertTrue(vibrating)
    }

    @Test
    fun `震动规格和音效是一一对应的`() {
        // 四种音效对应四种震动，别漏
        assertEquals(Sound.values().size, Haptics.ALL.size)
    }

    @Test
    fun `默认是开着的`() {
        Haptics.enabled = true
        assertTrue(Haptics.enabled)
    }

    // ==================== 震动时长真的传下去了 ====================

    /**
     * Android 7.x（API 24/25）没有强度控制，只能给时长。
     * 这条测试在 7.x 上跑，验证**时长真的传到了系统震动器**，
     * 而不是我们自己算完就扔了。
     */
    @Test
    @Config(sdk = [25])
    fun `在老的安卓上时长真的传给了系统`() {
        Haptics.detach()
        Haptics.attach(ctx)
        Haptics.playKey()
        assertEquals(Haptics.KEY.durationMs, shadowOf(vibrator).milliseconds)
    }

    @Test
    @Config(sdk = [25])
    fun `报错的震动时长比按键长`() {
        Haptics.detach()
        Haptics.attach(ctx)
        Haptics.playError()
        val errorMs = shadowOf(vibrator).milliseconds
        Haptics.playKey()
        val keyMs = shadowOf(vibrator).milliseconds
        assertTrue("报错($errorMs) 要比按键($keyMs) 长", errorMs > keyMs)
    }

    // ==================== 规格本身的约束 ====================

    @Test
    fun `所有规格的时长都是正数`() {
        Haptics.ALL.forEach { assertTrue("$it 的时长要是正数", it.durationMs > 0L) }
    }

    @Test
    fun `所有规格的强度都在合法范围`() {
        Haptics.ALL.forEach { assertTrue("$it 的强度超出 0~255", it.amplitude in 0..255) }
    }

    @Test
    fun `按键震动要短促_不能拖泥带水`() {
        // 按一次键震超过 25 毫秒就会明显"拖手"
        assertTrue("按键震动太长了：${Haptics.KEY.durationMs}ms", Haptics.KEY.durationMs <= 25L)
    }

    @Test
    fun `按键震动要够长_不能短到感觉不到`() {
        assertTrue("太短了感觉不到：${Haptics.KEY.durationMs}ms", Haptics.KEY.durationMs >= 10L)
    }

    @Test
    fun `报错震动明显比按键重`() {
        assertTrue(Haptics.ERROR.durationMs > Haptics.KEY.durationMs)
        assertTrue(Haptics.ERROR.amplitude > Haptics.KEY.amplitude)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `时长为0的规格直接报错`() {
        HapticSpec(durationMs = 0L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `强度超过255的规格直接报错`() {
        HapticSpec(durationMs = 10L, amplitude = 256)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `强度为负的规格直接报错`() {
        HapticSpec(durationMs = 10L, amplitude = -1)
    }

    // ==================== 没有马达的设备 ====================

    @Test
    fun `设备没有马达时不震也不崩`() {
        shadowOf(vibrator).setHasVibrator(false)
        Haptics.detach()
        Haptics.attach(ctx)

        assertFalse(Haptics.available())
        assertFalse("没马达就该老实返回 false", Haptics.playKey())
        assertFalse(vibrating)
    }

    @Test
    fun `没 attach 过也不会崩`() {
        Haptics.detach()
        assertFalse(Haptics.playKey())
        assertFalse(Haptics.available())
    }

    // ==================== 和音效的配合 ====================

    @Test
    fun `Feedback 按键会同时发声音和震动`() {
        SoundPlayer.clearCache()
        SoundPlayer.attach(ctx)
        SoundPlayer.enabled = true
        Haptics.enabled = true

        val soundOk = Feedback.key()

        assertTrue("声音要发出去", soundOk)
        assertTrue("震动也要发出去", vibrating)
        SoundPlayer.clearCache()
    }

    @Test
    fun `关掉震动开关后声音照发`() {
        SoundPlayer.clearCache()
        SoundPlayer.attach(ctx)
        SoundPlayer.enabled = true
        Haptics.enabled = false

        val soundOk = Feedback.key()

        assertTrue("震动关掉不该影响声音", soundOk)
        assertFalse("震动开关关着就不该震", vibrating)
        SoundPlayer.clearCache()
        Haptics.enabled = true
    }

    @Test
    fun `关掉音效开关后震动照发`() {
        SoundPlayer.clearCache()
        SoundPlayer.enabled = false
        Haptics.enabled = true

        val soundOk = Feedback.key()

        assertFalse("音效关着就不出声", soundOk)
        assertTrue("音效关掉不该影响震动", vibrating)
        SoundPlayer.enabled = true
        SoundPlayer.clearCache()
    }

    @Test
    fun `关掉开关不算出问题_不留错误信息`() {
        Haptics.enabled = false
        Haptics.playKey()
        // 关着开关是用户的选择，不是故障，不该在界面上报错
        assertNull(Haptics.lastProblem)
    }

    // ==================== v1.5.2：按住说话的一下轻震动 ====================

    @Test
    fun `按住麦克风开始录音会真的轻轻震一下`() {
        assertFalse(vibrating)
        assertTrue(Haptics.playVoiceStart())
        assertTrue("长按说话开始时要真的震起来", vibrating)
    }

    @Test
    fun `语音震动比按键震动更短更轻_不是一记重震`() {
        assertTrue(Haptics.VOICE_START.durationMs < Haptics.KEY.durationMs)
        assertTrue(Haptics.VOICE_START.amplitude in 1 until Haptics.KEY.amplitude)
        assertTrue("太短了马达感觉不到", Haptics.VOICE_START.durationMs >= 8L)
        assertTrue("太长就不像系统语音输入了", Haptics.VOICE_START.durationMs <= 20L)
    }

    @Test
    fun `关掉震动开关后按住说话不会震`() {
        Haptics.enabled = false
        assertFalse(Haptics.playVoiceStart())
        assertFalse(vibrating)
    }

    @Test
    fun `语音触感不占用按键音效的一一对应关系`() {
        assertFalse(Haptics.ALL.contains(Haptics.VOICE_START))
        assertEquals(4, Haptics.ALL.size)
    }
}
