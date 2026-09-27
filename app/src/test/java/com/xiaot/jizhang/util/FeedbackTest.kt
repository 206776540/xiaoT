package com.xiaot.jizhang.util

import android.content.Context
import android.os.Vibrator
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 统一按键反馈测试（需求 18：所有按键都要有音效和震动）。
 *
 * 这里盯的是 [Feedback] 这一层的行为：
 *  - 关掉声音时震动还在，关掉震动时声音还在（两个开关互不影响）
 *  - **节流**：同一瞬间被调用两次只响一声，不会"按一下响两下"
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FeedbackTest {

    private lateinit var ctx: Context
    private lateinit var vibrator: Vibrator
    private var fakeNow = 10_000L

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        vibrator = ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        SoundPlayer.clearCache()
        SoundPlayer.attach(ctx)
        Haptics.detach()
        Haptics.attach(ctx)
        SoundPlayer.enabled = true
        Haptics.enabled = true
        fakeNow = 10_000L
        Feedback.clock = { fakeNow }
        Feedback.resetThrottle()
    }

    @After
    fun tearDown() {
        Feedback.clock = { System.nanoTime() / 1_000_000L }
        Feedback.resetThrottle()
        SoundPlayer.enabled = true
        Haptics.enabled = true
        SoundPlayer.clearCache()
        Haptics.detach()
    }

    private val vibrating: Boolean get() = shadowOf(vibrator).isVibrating

    // ==================== 两个开关互不影响 ====================

    @Test
    fun `都开着的时候声音和震动都有`() {
        assertTrue(Feedback.key())
        assertTrue(vibrating)
    }

    @Test
    fun `只关声音_震动照旧`() {
        SoundPlayer.enabled = false
        assertFalse("声音关着就不该出声", Feedback.key())
        assertTrue("不能因为关了声音就不震", vibrating)
    }

    @Test
    fun `只关震动_声音照旧`() {
        Haptics.enabled = false
        assertTrue("震动关着不该影响声音", Feedback.key())
        assertFalse("震动关着就不该震", vibrating)
    }

    @Test
    fun `两个都关就什么都不发生`() {
        SoundPlayer.enabled = false
        Haptics.enabled = false
        assertFalse(Feedback.key())
        assertFalse(vibrating)
    }

    // ==================== 节流 ====================

    @Test
    fun `同一瞬间连调两次只算一次`() {
        assertTrue("第一次该给反馈", Feedback.key())
        assertFalse("同一毫秒的第二次应该被挡掉，不然会响两声", Feedback.key())
    }

    @Test
    fun `隔开足够久就能再次触发`() {
        assertTrue(Feedback.key())
        fakeNow += 100L
        assertTrue("隔了 100ms 应该能再响", Feedback.key())
    }

    @Test
    fun `刚好卡在边界上_不触发`() {
        assertTrue(Feedback.key())
        fakeNow += 24L
        assertFalse("没到 25ms 就该挡掉", Feedback.key())
    }

    @Test
    fun `到了边界就放行`() {
        assertTrue(Feedback.key())
        fakeNow += 25L
        assertTrue("到了 25ms 就该放行", Feedback.key())
    }

    @Test
    fun `被节流挡掉的第二次不会重复触发`() {
        assertTrue(Feedback.key())
        assertTrue("第一次之后应该在震", vibrating)
        assertFalse("第二次该被挡掉", Feedback.key())
        assertTrue("挡掉之后状态不该被搞乱", vibrating)
    }

    /**
     * 这一条是上面那个真 bug 的回归测试。
     *
     * 节流用的"上一次时间"如果用 Long.MIN_VALUE 当哨兵，
     * `now - MIN_VALUE` 会溢出成负数，于是**第一次按键反而被当成"刚按过"挡掉**，
     * 结果就是一点声音都没有 —— 和用户报的"按键没音效"一模一样。
     */
    @Test
    fun `第一次按键绝对不能被节流挡掉`() {
        Feedback.resetThrottle()
        // 故意用一个很大的时间戳，逼近溢出的边界
        fakeNow = Long.MAX_VALUE - 1_000L
        assertTrue("第一次按键必须能出声", Feedback.key())
    }

    @Test
    fun `时间戳很小的时候第一次也不会被挡`() {
        Feedback.resetThrottle()
        fakeNow = 0L
        assertTrue(Feedback.key())
    }

    // ==================== 别的三种反馈不受节流影响 ====================

    @Test
    fun `成功音和报错音不走按键音那套节流`() {
        Feedback.saved()
        Feedback.saved()
        Feedback.deleted()
        Feedback.error()
        // 只要不抛异常即可；这几种是低频动作，不存在连点问题
    }
}
