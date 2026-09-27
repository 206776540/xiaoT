package com.xiaot.jizhang.util

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 记账统计测试（需求 16）。
 */
class StatsCalculatorTest {

    private val today = LocalDate.of(2026, 9, 27)

    private fun days(vararg dates: LocalDate): List<Long> = dates.map { it.toEpochDay() }

    private fun d(month: Int, day: Int) = LocalDate.of(2026, month, day)

    // ---------- 空数据 ----------

    @Test
    fun `一条账都没有时全是0`() {
        val s = StatsCalculator.compute(emptyList(), 0, today)
        assertEquals(0, s.totalCount)
        assertEquals(0, s.totalDays)
        assertEquals(0, s.currentStreak)
        assertEquals(0, s.longestStreak)
        assertFalse(s.hasAny)
    }

    // ---------- 总笔数与总天数 ----------

    @Test
    fun `总笔数原样带出`() {
        val s = StatsCalculator.compute(days(d(9, 27)), totalCount = 128, today = today)
        assertEquals(128, s.totalCount)
        assertTrue(s.hasAny)
    }

    @Test
    fun `总天数是不同日期的个数`() {
        val s = StatsCalculator.compute(
            days(d(9, 25), d(9, 26), d(9, 27)),
            totalCount = 10,
            today = today
        )
        assertEquals(3, s.totalDays)
    }

    @Test
    fun `同一天算一天`() {
        // 集合里天然去重，这里验证重复传也不会多算
        val list = mutableListOf(d(9, 27).toEpochDay(), d(9, 27).toEpochDay())
        val s = StatsCalculator.compute(list, 5, today)
        assertEquals(1, s.totalDays)
    }

    // ---------- 连续打卡 ----------

    @Test
    fun `今天记了账_连续从今天算`() {
        val s = StatsCalculator.compute(
            days(d(9, 25), d(9, 26), d(9, 27)),
            3,
            today
        )
        assertEquals(3, s.currentStreak)
    }

    /** 白天还没记账时不该显示断签 */
    @Test
    fun `今天还没记但昨天记了_连续从昨天算`() {
        val s = StatsCalculator.compute(
            days(d(9, 24), d(9, 25), d(9, 26)),
            3,
            today
        )
        assertEquals(3, s.currentStreak)
    }

    @Test
    fun `今天和昨天都没记_连续为0`() {
        val s = StatsCalculator.compute(
            days(d(9, 20), d(9, 21), d(9, 22)),
            3,
            today
        )
        assertEquals(0, s.currentStreak)
    }

    @Test
    fun `只记了今天_连续1天`() {
        val s = StatsCalculator.compute(days(d(9, 27)), 1, today)
        assertEquals(1, s.currentStreak)
    }

    @Test
    fun `中间断了_连续只算最近这一段`() {
        // 9/20~9/22 一段，断一天，9/26~9/27 一段
        val s = StatsCalculator.compute(
            days(d(9, 20), d(9, 21), d(9, 22), d(9, 26), d(9, 27)),
            5,
            today
        )
        assertEquals(2, s.currentStreak)
    }

    @Test
    fun `跨月连续也算`() {
        val s = StatsCalculator.compute(
            days(LocalDate.of(2026, 8, 30), LocalDate.of(2026, 8, 31), d(9, 1)),
            3,
            LocalDate.of(2026, 9, 1)
        )
        assertEquals(3, s.currentStreak)
    }

    @Test
    fun `跨年连续也算`() {
        val s = StatsCalculator.compute(
            days(LocalDate.of(2026, 12, 31), LocalDate.of(2027, 1, 1)),
            2,
            LocalDate.of(2027, 1, 1)
        )
        assertEquals(2, s.currentStreak)
    }

    // ---------- 最长连续 ----------

    @Test
    fun `最长连续取历史最长的那一段`() {
        // 一段 4 天，一段 2 天
        val s = StatsCalculator.compute(
            days(d(9, 1), d(9, 2), d(9, 3), d(9, 4), d(9, 26), d(9, 27)),
            6,
            today
        )
        assertEquals(4, s.longestStreak)
        assertEquals(2, s.currentStreak)
    }

    @Test
    fun `只有一天时最长连续是1`() {
        assertEquals(1, StatsCalculator.longestStreak(days(d(9, 27))))
    }

    @Test
    fun `空列表最长连续是0`() {
        assertEquals(0, StatsCalculator.longestStreak(emptyList()))
    }

    @Test
    fun `乱序输入也能正确算最长连续`() {
        val s = StatsCalculator.compute(
            days(d(9, 3), d(9, 1), d(9, 2), d(9, 10)),
            4,
            today
        )
        assertEquals(3, s.longestStreak)
    }

    @Test
    fun `全部连续的极端情况`() {
        val list = (1..30).map { LocalDate.of(2026, 9, it).toEpochDay() }
        val s = StatsCalculator.compute(list, 30, LocalDate.of(2026, 9, 30))
        assertEquals(30, s.currentStreak)
        assertEquals(30, s.longestStreak)
        assertEquals(30, s.totalDays)
    }

    // ---------- 综合 ----------

    @Test
    fun `三个数字一起算`() {
        val s = StatsCalculator.compute(
            days(d(9, 25), d(9, 26), d(9, 27)),
            totalCount = 42,
            today = today
        )
        assertEquals(42, s.totalCount)
        assertEquals(3, s.totalDays)
        assertEquals(3, s.currentStreak)
    }
}
