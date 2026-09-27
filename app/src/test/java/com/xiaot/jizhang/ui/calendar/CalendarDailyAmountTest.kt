package com.xiaot.jizhang.ui.calendar

import com.xiaot.jizhang.util.MonthCycle
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 日历上的每日收支与超支高亮测试（需求 8）。
 *
 * 超支口径和预算页的「今日可花」保持一致：
 *   每日额度 = 月度总预算 ÷ 账期天数
 * 花得比这天多就算超支。**没设预算就不标红** —— 没有参照物，标了也是瞎标。
 */
class CalendarDailyAmountTest {

    private val today = LocalDate.of(2026, 9, 20)
    private val sep = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 1)

    private fun day(d: Int) = LocalDate.of(2026, 9, d)

    private fun totals(vararg items: Pair<Int, DayTotal>) =
        items.associate { (d, t) -> day(d).toEpochDay() to t }

    private fun spent(d: Int, cents: Long, count: Int = 1) =
        d to DayTotal(count = count, expenseCents = cents)

    // ==================== 每日额度 ====================

    @Test
    fun `每日额度等于预算除以账期天数`() {
        // 3000 元 / 30 天 = 100 元 = 10000 分
        assertEquals(10000L, CalendarBuilder.dailyQuota(300000L, sep))
    }

    @Test
    fun `除不尽时向下取整`() {
        // 1000 元 / 30 天 = 33.33 元 -> 3333 分
        assertEquals(3333L, CalendarBuilder.dailyQuota(100000L, sep))
    }

    @Test
    fun `没设预算就没有每日额度`() {
        assertNull(CalendarBuilder.dailyQuota(null, sep))
    }

    @Test
    fun `预算为0或负数等于没设`() {
        assertNull(CalendarBuilder.dailyQuota(0L, sep))
        assertNull(CalendarBuilder.dailyQuota(-500L, sep))
    }

    @Test
    fun `自定义账期的每日额度按账期天数算`() {
        // 开始日 5 号：9 月账期 9/5 ~ 10/4，正好 30 天
        val p = MonthCycle.periodOf(day(15), 5)
        assertEquals(30, p.days)
        assertEquals(10000L, CalendarBuilder.dailyQuota(300000L, p))
    }

    @Test
    fun `日历整体带上每日额度`() {
        val m = CalendarBuilder.build(sep, today, monthlyBudgetCents = 300000L)
        assertEquals(10000L, m.dailyQuotaCents)
    }

    // ==================== 超支判定 ====================

    @Test
    fun `没设预算时谁都不算超支`() {
        val m = CalendarBuilder.build(sep, today, totals(spent(3, 999999L)))
        val c = m.cells.first { it.date == day(3) }
        assertFalse("没有参照物就不该标红", c.isOverspent)
        assertEquals(0L, c.overspentCents)
        assertEquals(0, m.overspentCount)
    }

    @Test
    fun `没超过每日额度不算超支`() {
        val m = CalendarBuilder.build(sep, today, totals(spent(3, 9999L)), monthlyBudgetCents = 300000L)
        val c = m.cells.first { it.date == day(3) }
        assertFalse(c.isOverspent)
    }

    @Test
    fun `刚好等于每日额度不算超支`() {
        val m = CalendarBuilder.build(sep, today, totals(spent(3, 10000L)), monthlyBudgetCents = 300000L)
        assertFalse(m.cells.first { it.date == day(3) }.isOverspent)
    }

    @Test
    fun `多花一分就算超支`() {
        val m = CalendarBuilder.build(sep, today, totals(spent(3, 10001L)), monthlyBudgetCents = 300000L)
        val c = m.cells.first { it.date == day(3) }
        assertTrue(c.isOverspent)
        assertEquals(1L, c.overspentCents)
    }

    @Test
    fun `超支的日子被收集起来`() {
        val m = CalendarBuilder.build(
            sep,
            today,
            totals(
                spent(3, 10000L),    // 刚好
                spent(5, 15000L),    // 超
                spent(9, 5000L),     // 没超
                spent(12, 99999L)    // 超
            ),
            monthlyBudgetCents = 300000L
        )
        assertEquals(2, m.overspentCount)
        assertEquals(listOf(day(5), day(12)), m.overspentCells.map { it.date })
        assertEquals(5000L, m.overspentCells[0].overspentCents)
        assertEquals(89999L, m.overspentCells[1].overspentCents)
    }

    @Test
    fun `账期外的补白日子不判超支`() {
        // 8月31号是补白格，花再多也不算这个账期的超支
        val d = LocalDate.of(2026, 8, 31).toEpochDay()
        val m = CalendarBuilder.build(
            sep,
            today,
            mapOf(d to DayTotal(count = 1, expenseCents = 999999L)),
            monthlyBudgetCents = 300000L
        )
        val c = m.cells.first { it.date == LocalDate.of(2026, 8, 31) }
        assertFalse(c.inPeriod)
        assertFalse(c.isOverspent)
        assertEquals(0, m.overspentCount)
    }

    @Test
    fun `收入不影响超支判定`() {
        val m = CalendarBuilder.build(
            sep,
            today,
            mapOf(day(3).toEpochDay() to DayTotal(count = 2, expenseCents = 0L, incomeCents = 999999L)),
            monthlyBudgetCents = 300000L
        )
        assertFalse(m.cells.first { it.date == day(3) }.isOverspent)
    }

    @Test
    fun `预算很小的时候每天都会超支`() {
        // 30 元 / 30 天 = 每天 1 元 = 100 分
        val m = CalendarBuilder.build(
            sep,
            today,
            totals(spent(1, 200L), spent(2, 100L), spent(3, 500L)),
            monthlyBudgetCents = 3000L
        )
        assertEquals(100L, m.dailyQuotaCents)
        assertEquals(2, m.overspentCount)
    }

    // ==================== 每日收支与汇总 ====================

    @Test
    fun `每天的支出带在格子上`() {
        val m = CalendarBuilder.build(sep, today, totals(spent(3, 2850L, count = 2)))
        val c = m.cells.first { it.date == day(3) }
        assertEquals(2850L, c.info.expenseCents)
        assertEquals(2, c.info.count)
    }

    @Test
    fun `每天的收支是分开记的`() {
        val m = CalendarBuilder.build(
            sep,
            today,
            mapOf(day(10).toEpochDay() to DayTotal(count = 2, expenseCents = 3000L, incomeCents = 500000L))
        )
        val c = m.cells.first { it.date == day(10) }
        assertEquals(3000L, c.info.expenseCents)
        assertEquals(500000L, c.info.incomeCents)
    }

    @Test
    fun `账期汇总只算账期内`() {
        val outside = LocalDate.of(2026, 10, 2).toEpochDay()
        val m = CalendarBuilder.build(
            sep,
            today,
            mapOf(
                day(3).toEpochDay() to DayTotal(count = 1, expenseCents = 1000L, incomeCents = 2000L),
                day(4).toEpochDay() to DayTotal(count = 1, expenseCents = 3000L),
                outside to DayTotal(count = 1, expenseCents = 999999L)
            )
        )
        assertEquals(4000L, m.totalExpenseCents)
        assertEquals(2000L, m.totalIncomeCents)
        assertEquals(2, m.recordedDayCount)
    }

    @Test
    fun `花得最多的那天`() {
        val m = CalendarBuilder.build(
            sep,
            today,
            totals(spent(3, 1000L), spent(8, 50000L), spent(20, 20000L))
        )
        assertEquals(day(8), m.heaviestCell?.date)
    }

    @Test
    fun `一天都没记时没有最贵的一天`() {
        val m = CalendarBuilder.build(sep, today)
        assertNull(m.heaviestCell)
        assertEquals(0, m.recordedDayCount)
        assertEquals(0L, m.totalExpenseCents)
    }

    // ==================== 格子上的紧凑金额 ====================

    @Test
    fun `没花钱的格子不写金额`() {
        assertEquals("", CalendarAmount.compact(0L))
        assertEquals("", CalendarAmount.compact(-100L))
    }

    @Test
    fun `十元以内保留一位小数`() {
        assertEquals("1.5", CalendarAmount.compact(150L))
        assertEquals("0.5", CalendarAmount.compact(50L))
        assertEquals("3", CalendarAmount.compact(300L))
    }

    @Test
    fun `十元到一千元写整数元`() {
        assertEquals("10", CalendarAmount.compact(1000L))
        assertEquals("28", CalendarAmount.compact(2800L))
        assertEquals("29", CalendarAmount.compact(2850L))   // 四舍五入
        assertEquals("999", CalendarAmount.compact(99900L))
    }

    @Test
    fun `一千元以上缩写成k`() {
        assertEquals("1k", CalendarAmount.compact(100000L))
        assertEquals("1.2k", CalendarAmount.compact(123400L))
        assertEquals("10k", CalendarAmount.compact(1000000L))
    }

    @Test
    fun `格子上的金额直接可用`() {
        val m = CalendarBuilder.build(sep, today, totals(spent(3, 2800L)))
        assertEquals("28", m.cells.first { it.date == day(3) }.info.compactExpense)
        assertEquals("", m.cells.first { it.date == day(4) }.info.compactExpense)
    }

    // ==================== 和需求 7 的老行为不冲突 ====================

    @Test
    fun `加了金额之后日历形状还是对的`() {
        val m = CalendarBuilder.build(
            sep,
            today,
            totals(spent(3, 1000L)),
            monthlyBudgetCents = 300000L
        )
        assertEquals(5, m.weekCount)
        assertEquals(30, m.periodCells.size)
        assertEquals(1, m.cells.count { it.isToday })
    }
}
