package com.xiaot.jizhang.ui.budget

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 预算页显示逻辑测试。
 * 对应 PRD 5.4 / 6.3 / 验收 F1-F8。
 */
class BudgetViewTest {

    private val sep27 = LocalDate.of(2026, 9, 27)   // 9月30天，剩4天

    // ---------- 没设预算 ----------

    @Test
    fun `没设预算时状态文案是引导设置`() {
        val v = BudgetCalculator.build("2026年9月", null, 180000L, sep27)
        assertFalse(v.hasBudget)
        assertEquals("还没设预算，点这里设置", v.statusText)
        assertNull(v.todaySpendableCents)
    }

    @Test
    fun `预算为0也算没设`() {
        val v = BudgetCalculator.build("2026年9月", 0L, 180000L, sep27)
        assertFalse(v.hasBudget)
    }

    @Test
    fun `没设预算进度为0不会崩`() {
        val v = BudgetCalculator.build("2026年9月", null, 180000L, sep27)
        assertEquals(0f, v.progress, 0.0001f)
        assertEquals(0f, v.barFraction, 0.0001f)
    }

    // ---------- 正常情况（验收 F1-F4）----------

    @Test
    fun `预算3000已花1800`() {
        val v = BudgetCalculator.build("2026年9月", 300000L, 180000L, sep27)
        assertTrue(v.hasBudget)
        assertEquals(300000L, v.budgetCents)
        assertEquals(180000L, v.spentCents)
        assertEquals(120000L, v.remainCents)
        assertEquals(0.6f, v.progress, 0.0001f)
        assertEquals("60%", v.progressPercentText)
        assertFalse(v.isOverspent)
    }

    /** 验收 F3：1200 元 ÷ 4 天 = 300 元 */
    @Test
    fun `今日可花等于剩余除以剩余天数`() {
        val v = BudgetCalculator.build("2026年9月", 300000L, 180000L, sep27)
        assertEquals(30000L, v.todaySpendableCents)
        assertEquals(4, v.remainingDays)
    }

    @Test
    fun `今天再花100元今日可花跟着变小`() {
        val before = BudgetCalculator.build("2026年9月", 300000L, 180000L, sep27)
        val after = BudgetCalculator.build("2026年9月", 300000L, 190000L, sep27)
        assertEquals(30000L, before.todaySpendableCents)
        assertEquals(27500L, after.todaySpendableCents)
        assertTrue(after.todaySpendableCents!! < before.todaySpendableCents!!)
    }

    @Test
    fun `状态文案显示已花金额`() {
        val v = BudgetCalculator.build("2026年9月", 300000L, 180000L, sep27)
        assertEquals("已花 1,800.00", v.statusText)
    }

    // ---------- 超支（验收 F5）----------

    @Test
    fun `超支时进度条变红且文案显示超支金额`() {
        val v = BudgetCalculator.build("2026年9月", 300000L, 320000L, sep27)
        assertTrue(v.isOverspent)
        assertEquals(20000L, v.overspentCents)
        assertEquals("已超支 200.00", v.statusText)
        // 进度条画到 100% 为止
        assertEquals(1f, v.barFraction, 0.0001f)
        assertEquals(1.0667f, v.progress, 0.001f)
    }

    @Test
    fun `超支后今日可花是0而不是负数`() {
        val v = BudgetCalculator.build("2026年9月", 300000L, 320000L, sep27)
        assertEquals(0L, v.todaySpendableCents)
    }

    @Test
    fun `超支后剩余显示0不显示负数`() {
        val v = BudgetCalculator.build("2026年9月", 300000L, 320000L, sep27)
        assertEquals(0L, v.remainCents)
    }

    @Test
    fun `正好花完不算超支`() {
        val v = BudgetCalculator.build("2026年9月", 300000L, 300000L, sep27)
        assertFalse(v.isOverspent)
        assertEquals(0L, v.overspentCents)
        assertEquals(0L, v.todaySpendableCents)
    }

    @Test
    fun `超支一分钱也算超支`() {
        val v = BudgetCalculator.build("2026年9月", 300000L, 300001L, sep27)
        assertTrue(v.isOverspent)
        assertEquals(1L, v.overspentCents)
    }

    // ---------- 边界 ----------

    @Test
    fun `最后一天今日可花等于剩余`() {
        val v = BudgetCalculator.build("2026年9月", 300000L, 180000L, LocalDate.of(2026, 9, 30))
        assertEquals(1, v.remainingDays)
        assertEquals(120000L, v.todaySpendableCents)
    }

    @Test
    fun `月初今日可花按整月除`() {
        val v = BudgetCalculator.build("2026年9月", 300000L, 0L, LocalDate.of(2026, 9, 1))
        assertEquals(30, v.remainingDays)
        assertEquals(10000L, v.todaySpendableCents)   // 3000 元 / 30 天 = 100 元
    }

    @Test
    fun `一个月没花过钱进度是0`() {
        val v = BudgetCalculator.build("2026年9月", 300000L, 0L, sep27)
        assertEquals(0f, v.progress, 0.0001f)
        assertEquals(300000L, v.remainCents)
    }

    @Test
    fun `月份标题会被带上`() {
        val v = BudgetCalculator.build("2026年8月", 300000L, 100L, sep27)
        assertEquals("2026年8月", v.monthLabel)
    }

    @Test
    fun `百分比四舍五入`() {
        val v = BudgetCalculator.build("2026年9月", 300000L, 185000L, sep27)
        assertEquals("62%", v.progressPercentText)   // 61.67% -> 62%
    }
}
