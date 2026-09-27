package com.xiaot.jizhang.util

import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自定义记账周期测试（需求 6）。
 *
 * 核心是搞清楚「9月3日 + 每月5号开始」到底属于哪个周期。
 */
class MonthCycleTest {

    // ---------- 开始日归一化 ----------

    @Test
    fun `开始日默认为1`() {
        assertEquals(1, MonthCycle.DEFAULT_START_DAY)
    }

    @Test
    fun `开始日最小是1`() {
        assertEquals(1, MonthCycle.normalize(0))
        assertEquals(1, MonthCycle.normalize(-5))
    }

    /** 不允许 29/30/31，否则 2 月会没有这一天 */
    @Test
    fun `开始日最大是28`() {
        assertEquals(28, MonthCycle.normalize(29))
        assertEquals(28, MonthCycle.normalize(31))
        assertEquals(28, MonthCycle.MAX_START_DAY)
    }

    @Test
    fun `合法范围内的开始日原样保留`() {
        assertEquals(5, MonthCycle.normalize(5))
        assertEquals(15, MonthCycle.normalize(15))
        assertEquals(28, MonthCycle.normalize(28))
    }

    @Test
    fun `开始日为1时就是自然月`() {
        assertTrue(MonthCycle.isNaturalMonth(1))
        assertFalse(MonthCycle.isNaturalMonth(5))
    }

    // ---------- 周期归属 ----------

    @Test
    fun `默认开始日时周期等于自然月`() {
        val p = MonthCycle.periodOf(LocalDate.of(2026, 9, 15), 1)
        assertEquals(LocalDate.of(2026, 9, 1), p.start)
        assertEquals(LocalDate.of(2026, 9, 30), p.end)
        assertEquals(30, p.days)
    }

    /** 需求 6 的核心场景 */
    @Test
    fun `每月5号开始_9月10日属于9月5日到10月4日`() {
        val p = MonthCycle.periodOf(LocalDate.of(2026, 9, 10), 5)
        assertEquals(LocalDate.of(2026, 9, 5), p.start)
        assertEquals(LocalDate.of(2026, 10, 4), p.end)
        assertEquals(30, p.days)
    }

    @Test
    fun `每月5号开始_9月3日算上一个周期`() {
        val p = MonthCycle.periodOf(LocalDate.of(2026, 9, 3), 5)
        assertEquals(LocalDate.of(2026, 8, 5), p.start)
        assertEquals(LocalDate.of(2026, 9, 4), p.end)
    }

    @Test
    fun `每月5号开始_正好5号算新周期`() {
        val p = MonthCycle.periodOf(LocalDate.of(2026, 9, 5), 5)
        assertEquals(LocalDate.of(2026, 9, 5), p.start)
    }

    @Test
    fun `每月5号开始_4号还算上一个周期`() {
        val p = MonthCycle.periodOf(LocalDate.of(2026, 9, 4), 5)
        assertEquals(LocalDate.of(2026, 8, 5), p.start)
        assertEquals(LocalDate.of(2026, 9, 4), p.end)
    }

    @Test
    fun `跨年边界_1月3日算上一年12月周期`() {
        val p = MonthCycle.periodOf(LocalDate.of(2027, 1, 3), 5)
        assertEquals(LocalDate.of(2026, 12, 5), p.start)
        assertEquals(LocalDate.of(2027, 1, 4), p.end)
    }

    @Test
    fun `2月也安全_开始日28`() {
        val p = MonthCycle.periodOf(LocalDate.of(2026, 2, 28), 28)
        assertEquals(LocalDate.of(2026, 2, 28), p.start)
        assertEquals(LocalDate.of(2026, 3, 27), p.end)
    }

    @Test
    fun `闰年2月29日包含在周期里`() {
        // 2028 是闰年，2月有 29 天
        val p = MonthCycle.periodOf(LocalDate.of(2028, 2, 29), 28)
        assertEquals(LocalDate.of(2028, 2, 28), p.start)
        assertEquals(LocalDate.of(2028, 3, 27), p.end)
        assertTrue(p.contains(LocalDate.of(2028, 2, 29)))
    }

    // ---------- 按年-月构造 ----------

    @Test
    fun `按年月构造周期`() {
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        assertEquals(LocalDate.of(2026, 9, 5), p.start)
        assertEquals(LocalDate.of(2026, 10, 4), p.end)
    }

    @Test
    fun `按年月构造_自然月`() {
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 1)
        assertEquals(LocalDate.of(2026, 9, 1), p.start)
        assertEquals(LocalDate.of(2026, 9, 30), p.end)
    }

    // ---------- 前后翻页 ----------

    @Test
    fun `上一个周期`() {
        val p = MonthCycle.periodOf(LocalDate.of(2026, 9, 10), 5)
        val prev = MonthCycle.previous(p, 5)
        assertEquals(LocalDate.of(2026, 8, 5), prev.start)
        assertEquals(LocalDate.of(2026, 9, 4), prev.end)
    }

    @Test
    fun `下一个周期`() {
        val p = MonthCycle.periodOf(LocalDate.of(2026, 9, 10), 5)
        val next = MonthCycle.next(p, 5)
        assertEquals(LocalDate.of(2026, 10, 5), next.start)
        assertEquals(LocalDate.of(2026, 11, 4), next.end)
    }

    @Test
    fun `前后翻页能对上_连翻两次回到原位`() {
        val p = MonthCycle.periodOf(LocalDate.of(2026, 9, 10), 5)
        val back = MonthCycle.previous(MonthCycle.next(p, 5), 5)
        assertEquals(p.start, back.start)
        assertEquals(p.end, back.end)
    }

    @Test
    fun `已经在当前周期时不能往后翻`() {
        val today = LocalDate.of(2026, 9, 27)
        val p = MonthCycle.periodOf(today, 5)
        assertFalse(MonthCycle.canGoNext(p, today, 5))
    }

    @Test
    fun `过去的周期可以往后翻`() {
        val today = LocalDate.of(2026, 9, 27)
        val old = MonthCycle.periodOf(LocalDate.of(2026, 6, 10), 5)
        assertTrue(MonthCycle.canGoNext(old, today, 5))
    }

    // ---------- 标签 ----------

    @Test
    fun `自然月的标签`() {
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 1)
        assertEquals("2026年9月", MonthCycle.label(p, 1))
    }

    @Test
    fun `自定义周期的标签显示起止日期`() {
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        assertEquals("2026年9月5日 - 10月4日", MonthCycle.label(p, 5))
    }

    @Test
    fun `跨年的周期标签带上年份`() {
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 12), 5)
        assertEquals("2026年12月5日 - 2027年1月4日", MonthCycle.label(p, 5))
    }

    @Test
    fun `短标签_自然月`() {
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 1)
        assertEquals("9月", MonthCycle.shortLabel(p, 1))
    }

    @Test
    fun `短标签_自定义周期`() {
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        assertEquals("9/5起", MonthCycle.shortLabel(p, 5))
    }

    // ---------- 主键 ----------

    @Test
    fun `周期主键带开始日`() {
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        assertEquals("2026-09-05", p.key)
    }

    @Test
    fun `自然月主键也是月初`() {
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 1)
        assertEquals("2026-09-01", p.key)
    }

    @Test
    fun `不同开始日产生不同主键_不会串账`() {
        val a = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 1).key
        val b = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5).key
        assertFalse(a == b)
    }

    // ---------- 剩余天数 ----------

    @Test
    fun `剩余天数含今天_自然月`() {
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 1)
        assertEquals(4, MonthCycle.remainingDays(p, LocalDate.of(2026, 9, 27)))
    }

    @Test
    fun `剩余天数含今天_自定义周期`() {
        // 9月5日 ~ 10月4日，今天是 9月27日 -> 27,28,29,30, 10月1,2,3,4 = 8 天
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        assertEquals(8, MonthCycle.remainingDays(p, LocalDate.of(2026, 9, 27)))
    }

    @Test
    fun `周期最后一天剩余为1`() {
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 1)
        assertEquals(1, MonthCycle.remainingDays(p, LocalDate.of(2026, 9, 30)))
    }

    @Test
    fun `还没到周期时返回整周期天数`() {
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        assertEquals(p.days, MonthCycle.remainingDays(p, LocalDate.of(2026, 8, 1)))
    }

    @Test
    fun `已经过了周期返回0`() {
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        assertEquals(0, MonthCycle.remainingDays(p, LocalDate.of(2026, 11, 1)))
    }

    // ---------- 今日可花 ----------

    @Test
    fun `今日可花_自定义周期`() {
        // 周期 9/5~10/4，剩 8 天；预算 3000 元，已花 1800 元 -> 剩 1200 元 / 8 = 150 元
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        val v = MonthCycle.todaySpendable(p, 300000L, 180000L, LocalDate.of(2026, 9, 27))
        assertEquals(15000L, v)
    }

    @Test
    fun `今日可花_没设预算返回null`() {
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        assertNull(MonthCycle.todaySpendable(p, null, 1000L, LocalDate.of(2026, 9, 27)))
    }

    @Test
    fun `今日可花_超支返回0不是负数`() {
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        assertEquals(0L, MonthCycle.todaySpendable(p, 100000L, 150000L, LocalDate.of(2026, 9, 27)))
    }

    @Test
    fun `改了开始日今日可花会变_证明真的生效`() {
        val today = LocalDate.of(2026, 9, 27)
        val natural = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 1)
        val custom = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        val a = MonthCycle.todaySpendable(natural, 300000L, 180000L, today)
        val b = MonthCycle.todaySpendable(custom, 300000L, 180000L, today)
        // 自然月剩 4 天 -> 30000；自定义剩 8 天 -> 15000
        assertEquals(30000L, a)
        assertEquals(15000L, b)
        assertFalse(a == b)
    }

    // ---------- 包含判断 ----------

    @Test
    fun `周期包含判断`() {
        val p = MonthCycle.periodOfMonth(YearMonth.of(2026, 9), 5)
        assertTrue(p.contains(LocalDate.of(2026, 9, 5)))
        assertTrue(p.contains(LocalDate.of(2026, 10, 4)))
        assertFalse(p.contains(LocalDate.of(2026, 9, 4)))
        assertFalse(p.contains(LocalDate.of(2026, 10, 5)))
    }
}
