package com.xiaot.jizhang.util

import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 日期与「今日可花」测试。
 *
 * 「今日可花」是 PRD 6.3 的核心公式：
 *     今日可花 =（本月预算 − 本月已花）÷ 本月剩余天数（含今天）
 */
class DateUtilsTest {

    private val sep27 = LocalDate.of(2026, 9, 27)

    // ---------- 剩余天数 ----------

    @Test
    fun `9月有30天`() {
        assertEquals(30, DateUtils.daysInMonth(2026, 9))
    }

    @Test
    fun `2月平年28天`() {
        assertEquals(28, DateUtils.daysInMonth(2026, 2))
    }

    @Test
    fun `2月闰年29天`() {
        assertEquals(29, DateUtils.daysInMonth(2028, 2))
    }

    /** 含今天：9月30天，今天27号 -> 27、28、29、30 一共 4 天 */
    @Test
    fun `剩余天数含今天`() {
        assertEquals(4, DateUtils.remainingDaysInMonth(sep27))
    }

    @Test
    fun `月初时剩余天数等于整月`() {
        assertEquals(30, DateUtils.remainingDaysInMonth(LocalDate.of(2026, 9, 1)))
    }

    @Test
    fun `最后一天剩余天数为1`() {
        assertEquals(1, DateUtils.remainingDaysInMonth(LocalDate.of(2026, 9, 30)))
    }

    // ---------- 今日可花 ----------

    @Test
    fun `今日可花_预算3000已花1800剩4天`() {
        // 剩余 1200 元 = 120000 分，除以 4 天 = 30000 分 = 300.00
        val result = DateUtils.todaySpendable(300000L, 180000L, sep27)
        assertEquals(30000L, result)
        assertEquals("300.00", Money.formatCents(result!!))
    }

    @Test
    fun `今日可花_没设预算返回null`() {
        assertNull(DateUtils.todaySpendable(null, 180000L, sep27))
    }

    @Test
    fun `今日可花_已花等于预算返回0`() {
        assertEquals(0L, DateUtils.todaySpendable(300000L, 300000L, sep27))
    }

    @Test
    fun `今日可花_已超支返回0而不是负数`() {
        assertEquals(0L, DateUtils.todaySpendable(300000L, 350000L, sep27))
    }

    @Test
    fun `今日可花_最后一天等于剩余金额`() {
        assertEquals(120000L, DateUtils.todaySpendable(300000L, 180000L, LocalDate.of(2026, 9, 30)))
    }

    // ---------- 超支判断 ----------

    @Test
    fun `刚花完不算超支`() {
        assertFalse(DateUtils.isOverspent(300000L, 300000L))
    }

    @Test
    fun `多花一分就是超支`() {
        assertTrue(DateUtils.isOverspent(300000L, 300001L))
    }

    @Test
    fun `没设预算永远不算超支`() {
        assertFalse(DateUtils.isOverspent(null, 999999L))
    }

    @Test
    fun `超支金额`() {
        assertEquals(20000L, DateUtils.overspentCents(300000L, 320000L))
    }

    @Test
    fun `没超支时超支金额为0`() {
        assertEquals(0L, DateUtils.overspentCents(300000L, 180000L))
    }

    // ---------- 进度 ----------

    @Test
    fun `进度六成`() {
        assertEquals(0.6f, DateUtils.budgetProgress(300000L, 180000L), 0.0001f)
    }

    @Test
    fun `超支时进度可以超过1`() {
        assertEquals(1.2f, DateUtils.budgetProgress(300000L, 360000L), 0.0001f)
    }

    @Test
    fun `没设预算进度为0`() {
        assertEquals(0f, DateUtils.budgetProgress(null, 180000L), 0.0001f)
    }

    @Test
    fun `预算为0时进度为0不除零崩溃`() {
        assertEquals(0f, DateUtils.budgetProgress(0L, 180000L), 0.0001f)
    }

    // ---------- 月份键 ----------

    @Test
    fun `月份键补零`() {
        assertEquals("2026-09", DateUtils.monthKey(sep27))
    }

    @Test
    fun `月份键两位数月份不补零`() {
        assertEquals("2026-12", DateUtils.monthKey(LocalDate.of(2026, 12, 1)))
    }

    @Test
    fun `解析月份键`() {
        assertEquals(YearMonth.of(2026, 9), DateUtils.parseMonthKey("2026-09"))
    }

    @Test
    fun `解析非法月份键返回null`() {
        assertNull(DateUtils.parseMonthKey("2026-13"))
        assertNull(DateUtils.parseMonthKey("bad"))
        assertNull(DateUtils.parseMonthKey(""))
        assertNull(DateUtils.parseMonthKey("2026/09"))
    }

    @Test
    fun `月份键往返一致`() {
        val d = LocalDate.of(2026, 3, 15)
        assertEquals(YearMonth.of(2026, 3), DateUtils.parseMonthKey(DateUtils.monthKey(d)))
    }

    // ---------- 显示格式 ----------

    @Test
    fun `显示月日`() {
        assertEquals("9月26日", DateUtils.formatMonthDay(LocalDate.of(2026, 9, 26)))
    }

    /** 2026-01-01 是星期四，所以 01-05 是星期一 */
    @Test
    fun `星期几`() {
        assertEquals("星期一", DateUtils.weekName(LocalDate.of(2026, 1, 5)))
        assertEquals("星期六", DateUtils.weekName(LocalDate.of(2026, 1, 10)))
        assertEquals("星期日", DateUtils.weekName(LocalDate.of(2026, 1, 11)))
    }

    @Test
    fun `简短星期几`() {
        assertEquals("周一", DateUtils.weekShortName(LocalDate.of(2026, 1, 5)))
    }

    @Test
    fun `显示年月日加星期`() {
        assertEquals("1月5日 星期一", DateUtils.formatMonthDayWeek(LocalDate.of(2026, 1, 5)))
    }

    @Test
    fun `显示年月`() {
        assertEquals("2026年9月", DateUtils.formatYearMonth(YearMonth.of(2026, 9)))
    }

    @Test
    fun `周末判断`() {
        assertTrue(DateUtils.isWeekend(LocalDate.of(2026, 1, 10)))  // 周六
        assertTrue(DateUtils.isWeekend(LocalDate.of(2026, 1, 11)))  // 周日
        assertFalse(DateUtils.isWeekend(LocalDate.of(2026, 1, 5)))  // 周一
    }

    // ---------- 周 ----------

    @Test
    fun `取所在周的周一`() {
        // 2026-09-27 是周日，所在周的周一是 2026-09-21
        assertEquals(LocalDate.of(2026, 9, 21), DateUtils.mondayOfWeek(sep27))
    }

    @Test
    fun `周键包含年份和周次`() {
        assertTrue(DateUtils.weekKey(sep27).endsWith("周"))
        assertTrue(DateUtils.weekKey(sep27).startsWith("2026-"))
    }
}
