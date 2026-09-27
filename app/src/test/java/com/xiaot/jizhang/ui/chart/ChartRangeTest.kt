package com.xiaot.jizhang.ui.chart

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图表页周期计算测试。
 * 对应 PRD 5.3 / 验收 E2、E3。
 */
class ChartRangeTest {

    // 2026-09-27 是星期日
    private val sunday = LocalDate.of(2026, 9, 27)
    private val wednesday = LocalDate.of(2026, 9, 23)

    // ---------- 周 ----------

    /** 周必须是周一到周日，不是周日到周六 */
    @Test
    fun `周从周一开始到周日结束`() {
        val p = ChartRange.of(PeriodType.WEEK, wednesday)
        assertEquals(LocalDate.of(2026, 9, 21), p.start)
        assertEquals(LocalDate.of(2026, 9, 27), p.end)
        assertEquals(7, p.days)
    }

    @Test
    fun `周日属于当周而不是下一周`() {
        val p = ChartRange.of(PeriodType.WEEK, sunday)
        assertEquals(LocalDate.of(2026, 9, 21), p.start)
        assertEquals(LocalDate.of(2026, 9, 27), p.end)
    }

    @Test
    fun `周一属于当周`() {
        val p = ChartRange.of(PeriodType.WEEK, LocalDate.of(2026, 9, 21))
        assertEquals(LocalDate.of(2026, 9, 21), p.start)
    }

    // ---------- 月 ----------

    @Test
    fun `月从1号到月末`() {
        val p = ChartRange.of(PeriodType.MONTH, sunday)
        assertEquals(LocalDate.of(2026, 9, 1), p.start)
        assertEquals(LocalDate.of(2026, 9, 30), p.end)
        assertEquals(30, p.days)
    }

    @Test
    fun `2月平年28天`() {
        val p = ChartRange.of(PeriodType.MONTH, LocalDate.of(2026, 2, 15))
        assertEquals(28, p.days)
    }

    // ---------- 年 ----------

    @Test
    fun `年从1月1日到12月31日`() {
        val p = ChartRange.of(PeriodType.YEAR, sunday)
        assertEquals(LocalDate.of(2026, 1, 1), p.start)
        assertEquals(LocalDate.of(2026, 12, 31), p.end)
        assertEquals(365, p.days)
    }

    // ---------- 前后翻页 ----------

    @Test
    fun `上一个周期_周`() {
        val p = ChartRange.of(PeriodType.WEEK, sunday)
        val prev = ChartRange.previous(p)
        assertEquals(LocalDate.of(2026, 9, 14), prev.start)
        assertEquals(LocalDate.of(2026, 9, 20), prev.end)
    }

    @Test
    fun `上一个周期_月`() {
        val prev = ChartRange.previous(ChartRange.of(PeriodType.MONTH, sunday))
        assertEquals(LocalDate.of(2026, 8, 1), prev.start)
        assertEquals(LocalDate.of(2026, 8, 31), prev.end)
    }

    @Test
    fun `上一个周期_跨年`() {
        val prev = ChartRange.previous(ChartRange.of(PeriodType.YEAR, sunday))
        assertEquals(2025, prev.start.year)
        assertEquals(LocalDate.of(2025, 12, 31), prev.end)
    }

    @Test
    fun `上一个周期_一月往回翻要跨年`() {
        val jan = ChartRange.of(PeriodType.MONTH, LocalDate.of(2026, 1, 10))
        val prev = ChartRange.previous(jan)
        assertEquals(2025, prev.start.year)
        assertEquals(12, prev.start.monthValue)
    }

    @Test
    fun `下一个周期_月`() {
        val aug = ChartRange.of(PeriodType.MONTH, LocalDate.of(2026, 8, 10))
        val next = ChartRange.next(aug, sunday)
        assertEquals(LocalDate.of(2026, 9, 1), next.start)
        assertEquals(LocalDate.of(2026, 9, 30), next.end)
    }

    /** PRD：不能记未来的账，所以图表也不能翻到未来 */
    @Test
    fun `已经在当前周期时不能再往后翻`() {
        val now = ChartRange.of(PeriodType.MONTH, sunday)
        assertEquals(now, ChartRange.next(now, sunday))
        assertFalse(ChartRange.canGoNext(now, sunday))
    }

    @Test
    fun `过去周期可以往后翻`() {
        val aug = ChartRange.of(PeriodType.MONTH, LocalDate.of(2026, 8, 10))
        assertTrue(ChartRange.canGoNext(aug, sunday))
    }

    // ---------- 显示文字 ----------

    @Test
    fun `周的标题显示起止日期`() {
        assertEquals("9月21日 - 9月27日", ChartRange.label(ChartRange.of(PeriodType.WEEK, sunday)))
    }

    @Test
    fun `月的标题`() {
        assertEquals("2026年9月", ChartRange.label(ChartRange.of(PeriodType.MONTH, sunday)))
    }

    @Test
    fun `年的标题`() {
        assertEquals("2026年", ChartRange.label(ChartRange.of(PeriodType.YEAR, sunday)))
    }

    // ---------- 包含判断 ----------

    @Test
    fun `周期包含判断`() {
        val p = ChartRange.of(PeriodType.MONTH, sunday)
        assertTrue(p.contains(LocalDate.of(2026, 9, 1)))
        assertTrue(p.contains(LocalDate.of(2026, 9, 30)))
        assertFalse(p.contains(LocalDate.of(2026, 8, 31)))
        assertFalse(p.contains(LocalDate.of(2026, 10, 1)))
    }

    // ---------- 刻度 ----------

    @Test
    fun `周有7个刻度`() {
        assertEquals(7, ChartRange.trendSlots(ChartRange.of(PeriodType.WEEK, sunday)).size)
    }

    @Test
    fun `月有30个刻度`() {
        assertEquals(30, ChartRange.trendSlots(ChartRange.of(PeriodType.MONTH, sunday)).size)
    }

    @Test
    fun `年有12个刻度`() {
        assertEquals(12, ChartRange.trendSlots(ChartRange.of(PeriodType.YEAR, sunday)).size)
    }
}
