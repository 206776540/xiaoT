package com.xiaot.jizhang.ui.calendar

import com.xiaot.jizhang.util.MonthCycle
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 日历格子的计算测试（需求 7）。
 *
 * 日历最容易出错的地方是「月初月末对齐」和「自定义账期跨月」，
 * 所以这里重点盯：第一格必须是周一、最后一格必须是周日、
 * 格子连续不重不漏、账期内外的标记对不对。
 */
class CalendarDataTest {

    private val today = LocalDate.of(2026, 9, 15)

    private fun naturalMonth(ym: YearMonth) = MonthCycle.periodOfMonth(ym, 1)

    private val sep = naturalMonth(YearMonth.of(2026, 9))

    // ==================== 形状 ====================

    @Test
    fun `第一格一定是周一`() {
        // 挑几个月初落在不同星期的月份，都要成立
        listOf(
            YearMonth.of(2026, 9),
            YearMonth.of(2026, 2),
            YearMonth.of(2027, 1),
            YearMonth.of(2028, 2)
        ).forEach { ym ->
            val m = CalendarBuilder.build(naturalMonth(ym), today)
            assertEquals("$ym 的第一格应该是周一", DayOfWeek.MONDAY, m.firstDate.dayOfWeek)
        }
    }

    @Test
    fun `最后一格一定是周日`() {
        listOf(
            YearMonth.of(2026, 9),
            YearMonth.of(2026, 2),
            YearMonth.of(2027, 1),
            YearMonth.of(2028, 2)
        ).forEach { ym ->
            val m = CalendarBuilder.build(naturalMonth(ym), today)
            assertEquals("$ym 的最后一格应该是周日", DayOfWeek.SUNDAY, m.lastDate.dayOfWeek)
        }
    }

    @Test
    fun `格子数总是7的倍数`() {
        (1..12).forEach { month ->
            val m = CalendarBuilder.build(naturalMonth(YearMonth.of(2026, month)), today)
            assertEquals(0, m.cells.size % 7)
            assertEquals(m.weekCount * 7, m.cells.size)
        }
    }

    @Test
    fun `每行正好7格`() {
        val m = CalendarBuilder.build(sep, today)
        m.weeks.forEach { row -> assertEquals(7, row.size) }
    }

    @Test
    fun `日期连续不重不漏`() {
        val m = CalendarBuilder.build(sep, today)
        m.cells.forEachIndexed { index, cell ->
            assertEquals(m.firstDate.plusDays(index.toLong()), cell.date)
        }
    }

    @Test
    fun `cells 就是 weeks 展平`() {
        val m = CalendarBuilder.build(sep, today)
        assertEquals(m.weeks.flatten(), m.cells)
    }

    @Test
    fun `四周到六周之间`() {
        (1..12).forEach { month ->
            val m = CalendarBuilder.build(naturalMonth(YearMonth.of(2026, month)), today)
            assertTrue("$month 月的行数不合理：${m.weekCount}", m.weekCount in 4..6)
        }
    }

    // ==================== 自然月的具体形状 ====================

    @Test
    fun `2026年9月1号是周二`() {
        assertEquals(DayOfWeek.TUESDAY, LocalDate.of(2026, 9, 1).dayOfWeek)
    }

    @Test
    fun `2026年9月的日历从8月31号排到10月4号`() {
        val m = CalendarBuilder.build(sep, today)
        assertEquals(LocalDate.of(2026, 8, 31), m.firstDate)
        assertEquals(LocalDate.of(2026, 10, 4), m.lastDate)
        assertEquals(5, m.weekCount)
    }

    @Test
    fun `账期内的日子被标出来`() {
        val m = CalendarBuilder.build(sep, today)
        val inPeriod = m.cells.filter { it.inPeriod }.map { it.date }
        assertEquals(30, inPeriod.size)
        assertEquals(sep.start, inPeriod.first())
        assertEquals(sep.end, inPeriod.last())
    }

    @Test
    fun `账期外的补白日子标成不在账期`() {
        val m = CalendarBuilder.build(sep, today)
        val outside = m.cells.filter { !it.inPeriod }.map { it.date }
        assertEquals("8月31号 + 10月1~4号", 5, outside.size)
        assertTrue(LocalDate.of(2026, 8, 31) in outside)
        assertTrue(LocalDate.of(2026, 10, 1) in outside)
        assertFalse(LocalDate.of(2026, 9, 30) in outside)
    }

    // ==================== 今天 / 未来 ====================

    @Test
    fun `今天只有一格`() {
        val m = CalendarBuilder.build(sep, today)
        val todays = m.cells.filter { it.isToday }
        assertEquals(1, todays.size)
        assertEquals(today, todays[0].date)
    }

    @Test
    fun `今天不在这个账期时一格都没有`() {
        val m = CalendarBuilder.build(sep, LocalDate.of(2027, 3, 3))
        assertEquals(0, m.cells.count { it.isToday })
    }

    @Test
    fun `今天之后的日子标记成未来`() {
        val m = CalendarBuilder.build(sep, today)
        val future = m.cells.filter { it.isFuture }
        assertTrue(future.isNotEmpty())
        future.forEach { assertTrue(it.date.isAfter(today)) }
        // 今天本身不算未来
        assertFalse(m.cells.first { it.isToday }.isFuture)
    }

    @Test
    fun `上个月的日子不算未来`() {
        val m = CalendarBuilder.build(sep, today)
        assertFalse(m.cells.first { it.date == LocalDate.of(2026, 8, 31) }.isFuture)
    }

    // ==================== 记账标记 ====================

    @Test
    fun `有记账的日子带上笔数`() {
        val d1 = LocalDate.of(2026, 9, 3).toEpochDay()
        val d2 = LocalDate.of(2026, 9, 15).toEpochDay()
        val m = CalendarBuilder.build(sep, today, mapOf(d1 to DayTotal(count = 2), d2 to DayTotal(count = 5)))

        val c1 = m.cells.first { it.date == LocalDate.of(2026, 9, 3) }
        assertEquals(2, c1.info.count)
        assertTrue(c1.hasRecords)

        val c2 = m.cells.first { it.date == LocalDate.of(2026, 9, 15) }
        assertEquals(5, c2.info.count)
    }

    @Test
    fun `没记账的日子笔数是0`() {
        val m = CalendarBuilder.build(
            sep,
            today,
            mapOf(LocalDate.of(2026, 9, 3).toEpochDay() to DayTotal(count = 1))
        )
        val c = m.cells.first { it.date == LocalDate.of(2026, 9, 4) }
        assertEquals(0, c.info.count)
        assertFalse(c.hasRecords)
    }

    @Test
    fun `相邻账期的记账也能在补白格里看到`() {
        // 8月31号不属于 9 月账期，但它记了账，日历上仍然该有记号
        val d = LocalDate.of(2026, 8, 31).toEpochDay()
        val m = CalendarBuilder.build(sep, today, mapOf(d to DayTotal(count = 3)))
        val c = m.cells.first { !it.inPeriod && it.date == LocalDate.of(2026, 8, 31) }
        assertEquals(3, c.info.count)
    }

    // ==================== 自定义账期（需求 6）====================

    @Test
    fun `开始日5号时_九月账期是9月5到10月4`() {
        val p = MonthCycle.periodOf(LocalDate.of(2026, 9, 15), 5)
        assertEquals(LocalDate.of(2026, 9, 5), p.start)
        assertEquals(LocalDate.of(2026, 10, 4), p.end)

        val m = CalendarBuilder.build(p, today)
        // 9月5号是周六 -> 所在周的周一是 8月31号
        assertEquals(LocalDate.of(2026, 8, 31), m.firstDate)
        // 10月4号是周日 -> 正好收在周日
        assertEquals(LocalDate.of(2026, 10, 4), m.lastDate)

        val inPeriod = m.cells.filter { it.inPeriod }
        assertEquals(30, inPeriod.size)   // 9月5日 ~ 10月4日，正好 30 天
        assertEquals(LocalDate.of(2026, 9, 5), inPeriod.first().date)
        assertEquals(LocalDate.of(2026, 10, 4), inPeriod.last().date)
    }

    @Test
    fun `开始日5号时_9月1到4号算上一个账期的补白`() {
        val p = MonthCycle.periodOf(LocalDate.of(2026, 9, 15), 5)
        val m = CalendarBuilder.build(p, today)
        listOf(1, 2, 3, 4).forEach { d ->
            val c = m.cells.first { it.date == LocalDate.of(2026, 9, d) }
            assertFalse("9月${d}号不该算进 9/5~10/4 这个账期", c.inPeriod)
        }
        assertTrue(m.cells.first { it.date == LocalDate.of(2026, 9, 5) }.inPeriod)
    }

    @Test
    fun `跨年的账期也能画出来`() {
        // 开始日 5 号：1 月账期 = 1月5日 ~ 2月4日
        val p = MonthCycle.periodOf(LocalDate.of(2027, 1, 20), 5)
        assertEquals(LocalDate.of(2027, 1, 5), p.start)
        assertEquals(LocalDate.of(2027, 2, 4), p.end)

        val m = CalendarBuilder.build(p, LocalDate.of(2027, 1, 20))
        assertEquals(31, m.cells.count { it.inPeriod })
        assertEquals(DayOfWeek.MONDAY, m.firstDate.dayOfWeek)
        assertEquals(DayOfWeek.SUNDAY, m.lastDate.dayOfWeek)
    }

    @Test
    fun `闰年二月有29天`() {
        val p = naturalMonth(YearMonth.of(2028, 2))
        assertEquals(29, p.days)
        val m = CalendarBuilder.build(p, LocalDate.of(2028, 2, 10))
        assertEquals(29, m.cells.count { it.inPeriod })
    }

    // ==================== 和数据库对得上 ====================

    @Test
    fun `格子带 epochDay 方便直接查库`() {
        val m = CalendarBuilder.build(sep, today)
        m.cells.forEach { assertEquals(it.date.toEpochDay(), it.epochDay) }
    }

    @Test
    fun `dayOfMonth 就是日期的号数`() {
        val m = CalendarBuilder.build(sep, today)
        m.cells.forEach { assertEquals(it.date.dayOfMonth, it.dayOfMonth) }
    }

    // ==================== 表头 ====================

    @Test
    fun `表头是周一到周日`() {
        assertEquals(listOf("一", "二", "三", "四", "五", "六", "日"), CalendarBuilder.WEEK_HEADERS)
        assertEquals(7, CalendarBuilder.WEEK_HEADERS.size)
    }

    @Test
    fun `表头顺序和格子里的星期对得上`() {
        // 第 0 列永远是周一，第 6 列永远是周日
        val m = CalendarBuilder.build(sep, today)
        m.weeks.forEach { row ->
            assertEquals(DayOfWeek.MONDAY, row[0].date.dayOfWeek)
            assertEquals(DayOfWeek.SUNDAY, row[6].date.dayOfWeek)
        }
    }
}
