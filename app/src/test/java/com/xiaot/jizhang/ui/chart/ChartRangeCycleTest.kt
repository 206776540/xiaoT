package com.xiaot.jizhang.ui.chart

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图表页「月」视图配合自定义记账周期的测试（需求 6）。
 *
 * 周视图和年视图不受影响，只有月视图要认「每月开始日」。
 */
class ChartRangeCycleTest {

    private val sep27 = LocalDate.of(2026, 9, 27)

    // ---------- 自然月（默认）行为不变 ----------

    @Test
    fun `默认开始日时月视图还是自然月`() {
        val p = ChartRange.of(PeriodType.MONTH, sep27, monthStartDay = 1)
        assertEquals(LocalDate.of(2026, 9, 1), p.start)
        assertEquals(LocalDate.of(2026, 9, 30), p.end)
    }

    @Test
    fun `默认开始日时标题还是年月`() {
        val p = ChartRange.of(PeriodType.MONTH, sep27, 1)
        assertEquals("2026年9月", ChartRange.label(p, 1))
    }

    @Test
    fun `周视图完全不受开始日影响`() {
        val a = ChartRange.of(PeriodType.WEEK, sep27, monthStartDay = 1)
        val b = ChartRange.of(PeriodType.WEEK, sep27, monthStartDay = 5)
        assertEquals(a.start, b.start)
        assertEquals(a.end, b.end)
    }

    @Test
    fun `年视图完全不受开始日影响`() {
        val a = ChartRange.of(PeriodType.YEAR, sep27, monthStartDay = 1)
        val b = ChartRange.of(PeriodType.YEAR, sep27, monthStartDay = 5)
        assertEquals(a.start, b.start)
        assertEquals(a.end, b.end)
    }

    // ---------- 自定义开始日 ----------

    @Test
    fun `开始日为5时月视图变成周期`() {
        val p = ChartRange.of(PeriodType.MONTH, sep27, monthStartDay = 5)
        assertEquals(LocalDate.of(2026, 9, 5), p.start)
        assertEquals(LocalDate.of(2026, 10, 4), p.end)
        assertEquals(30, p.days)
    }

    @Test
    fun `开始日为5时标题显示起止日期`() {
        val p = ChartRange.of(PeriodType.MONTH, sep27, 5)
        // 用 Period 拼出来的标题要和 MonthCycle 说的一致
        assertEquals("2026年9月5日 - 10月4日", ChartRange.label(p, 5))
    }

    @Test
    fun `周期边界日期的归属`() {
        // 9月4日还没到5号，算上一个周期
        val p4 = ChartRange.of(PeriodType.MONTH, LocalDate.of(2026, 9, 4), 5)
        assertEquals(LocalDate.of(2026, 8, 5), p4.start)

        // 9月5日正好是周期第一天
        val p5 = ChartRange.of(PeriodType.MONTH, LocalDate.of(2026, 9, 5), 5)
        assertEquals(LocalDate.of(2026, 9, 5), p5.start)
    }

    @Test
    fun `自定义周期的上一个`() {
        val p = ChartRange.of(PeriodType.MONTH, sep27, 5)
        val prev = ChartRange.previous(p, 5)
        assertEquals(LocalDate.of(2026, 8, 5), prev.start)
        assertEquals(LocalDate.of(2026, 9, 4), prev.end)
    }

    @Test
    fun `自定义周期的下一个`() {
        val p = ChartRange.of(PeriodType.MONTH, LocalDate.of(2026, 8, 10), 5)
        val next = ChartRange.next(p, sep27, 5)
        assertEquals(LocalDate.of(2026, 9, 5), next.start)
        assertEquals(LocalDate.of(2026, 10, 4), next.end)
    }

    @Test
    fun `自定义周期_已经在当前周期时不能往后翻`() {
        val p = ChartRange.of(PeriodType.MONTH, sep27, 5)
        assertFalse(ChartRange.canGoNext(p, sep27, 5))
    }

    @Test
    fun `自定义周期_过去的能往后翻`() {
        val p = ChartRange.of(PeriodType.MONTH, LocalDate.of(2026, 6, 10), 5)
        assertTrue(ChartRange.canGoNext(p, sep27, 5))
    }

    @Test
    fun `前后翻页能对上`() {
        // 注意：用未来的「今天」，否则 next() 会因为「不许翻到未来」而原地不动
        val futureToday = LocalDate.of(2027, 1, 1)
        val p = ChartRange.of(PeriodType.MONTH, sep27, 5)
        val forward = ChartRange.next(p, futureToday, 5)
        val back = ChartRange.previous(forward, 5)
        assertEquals(p.start, back.start)
        assertEquals(p.end, back.end)
    }

    /** 补一条：当前周期确实不该被翻走（这是上一条测试踩到的行为，单独固化下来） */
    @Test
    fun `当前周期不会被翻到未来`() {
        val p = ChartRange.of(PeriodType.MONTH, sep27, 5)
        val attempted = ChartRange.next(p, sep27, 5)
        assertEquals("应该原地不动", p.start, attempted.start)
        assertEquals(p.end, attempted.end)
    }

    @Test
    fun `刻度数量等于周期天数`() {
        val p = ChartRange.of(PeriodType.MONTH, sep27, 5)
        assertEquals(30, ChartRange.trendSlots(p).size)
    }

    @Test
    fun `改了开始日周期区间真的不同`() {
        val a = ChartRange.of(PeriodType.MONTH, sep27, 1)
        val b = ChartRange.of(PeriodType.MONTH, sep27, 5)
        assertFalse(a.start == b.start)
        assertFalse(a.end == b.end)
    }
}
