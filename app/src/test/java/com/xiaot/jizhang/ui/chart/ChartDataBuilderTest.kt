package com.xiaot.jizhang.ui.chart

import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.data.dao.CategorySum
import com.xiaot.jizhang.data.dao.DaySum
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图表数据聚合测试。
 * 对应 PRD 5.3 / 验收 E5、E6、E7、E8。
 */
class ChartDataBuilderTest {

    private val sep = LocalDate.of(2026, 9, 1)
    private val period = ChartRange.of(PeriodType.MONTH, sep)

    private fun cat(id: Long, name: String, emoji: String = "🍚") = CategoryEntity(
        id = id, name = name, emoji = emoji, type = TxType.EXPENSE.name,
        sortOrder = 0, isBuiltIn = true, createdAt = 0, updatedAt = 0
    )

    private val categories = mapOf(
        1L to cat(1, "餐饮", "🍚"),
        2L to cat(2, "购物", "🛒"),
        3L to cat(3, "交通", "🚌")
    )

    private fun day(dayOfMonth: Int, cents: Long) =
        DaySum(LocalDate.of(2026, 9, dayOfMonth).toEpochDay(), cents)

    // ---------- 无数据 ----------

    @Test
    fun `没有数据时不画图`() {
        val d = ChartDataBuilder.build(period, emptyList(), emptyList(), categories)
        assertFalse(d.hasData)
        assertEquals(0L, d.totalCents)
        assertEquals(0, d.shares.size)
    }

    @Test
    fun `全部是0也算没数据`() {
        val d = ChartDataBuilder.build(period, listOf(day(1, 0), day(2, 0)), emptyList(), categories)
        assertFalse(d.hasData)
    }

    // ---------- 折线 ----------

    @Test
    fun `月视图每天一个点且没有账的天补0`() {
        val d = ChartDataBuilder.build(
            period,
            listOf(day(3, 1000), day(10, 2000)),
            emptyList(),
            categories
        )
        assertEquals(30, d.trend.size)
        assertEquals(1000L, d.trend[2].cents)   // 9月3日
        assertEquals(0L, d.trend[3].cents)      // 9月4日
        assertEquals(2000L, d.trend[9].cents)   // 9月10日
    }

    @Test
    fun `周视图7个点`() {
        val week = ChartRange.of(PeriodType.WEEK, LocalDate.of(2026, 9, 23))
        val d = ChartDataBuilder.build(week, emptyList(), emptyList(), categories)
        assertEquals(7, d.trend.size)
    }

    @Test
    fun `年视图按月归并成12个点`() {
        val year = ChartRange.of(PeriodType.YEAR, sep)
        val d = ChartDataBuilder.build(
            year,
            listOf(
                DaySum(LocalDate.of(2026, 3, 5).toEpochDay(), 1000),
                DaySum(LocalDate.of(2026, 3, 20).toEpochDay(), 2000),
                DaySum(LocalDate.of(2026, 7, 1).toEpochDay(), 500)
            ),
            emptyList(),
            categories
        )
        assertEquals(12, d.trend.size)
        assertEquals(3000L, d.trend[2].cents)   // 3月
        assertEquals(0L, d.trend[3].cents)      // 4月
        assertEquals(500L, d.trend[6].cents)    // 7月
    }

    // ---------- 总额与日均 ----------

    @Test
    fun `总额等于各天之和`() {
        val d = ChartDataBuilder.build(period, listOf(day(1, 1000), day(2, 2000)), emptyList(), categories)
        assertEquals(3000L, d.totalCents)
    }

    @Test
    fun `日均按周期总天数算而不是有账的天数`() {
        // 9月30天，总额 3000 分 -> 日均 100 分
        val d = ChartDataBuilder.build(period, listOf(day(1, 3000)), emptyList(), categories)
        assertEquals(100L, d.dailyAverageCents)
    }

    // ---------- 分类占比 ----------

    @Test
    fun `占比按金额从大到小`() {
        val d = ChartDataBuilder.build(
            period,
            listOf(day(1, 5000)),
            listOf(CategorySum(1L, 1000), CategorySum(2L, 3000), CategorySum(3L, 1000)),
            categories
        )
        assertEquals(3, d.shares.size)
        assertEquals("购物", d.shares[0].name)
        assertEquals(3000L, d.shares[0].cents)
    }

    @Test
    fun `占比百分比加起来约等于100`() {
        val d = ChartDataBuilder.build(
            period,
            listOf(day(1, 10000)),
            listOf(CategorySum(1L, 3300), CategorySum(2L, 2300), CategorySum(3L, 4400)),
            categories
        )
        val sum = d.shares.sumOf { it.fraction.toDouble() }
        assertEquals(1.0, sum, 0.001)
    }

    @Test
    fun `占比文字格式化`() {
        val d = ChartDataBuilder.build(
            period,
            listOf(day(1, 10000)),
            listOf(CategorySum(1L, 3333)),
            categories
        )
        assertEquals("33%", d.shares[0].percentText)
    }

    @Test
    fun `金额为0的分类不显示`() {
        val d = ChartDataBuilder.build(
            period,
            listOf(day(1, 1000)),
            listOf(CategorySum(1L, 1000), CategorySum(2L, 0)),
            categories
        )
        assertEquals(1, d.shares.size)
    }

    @Test
    fun `找不到分类时显示未知而不是崩溃`() {
        val d = ChartDataBuilder.build(
            period,
            listOf(day(1, 1000)),
            listOf(CategorySum(999L, 1000)),
            categories
        )
        assertEquals("未知", d.shares[0].name)
        assertEquals("📦", d.shares[0].emoji)
    }

    @Test
    fun `排行榜横条长度与占比成正比`() {
        val d = ChartDataBuilder.build(
            period,
            listOf(day(1, 10000)),
            listOf(CategorySum(1L, 5000), CategorySum(2L, 2500)),
            categories
        )
        assertEquals(0.5f, d.shares[0].fraction, 0.0001f)
        assertEquals(0.25f, d.shares[1].fraction, 0.0001f)
    }

    // ---------- 当天最大三笔 ----------

    @Test
    fun `气泡里最多显示三笔且从大到小`() {
        val top = ChartDataBuilder.topThree(
            listOf("A" to 100L, "B" to 900L, "C" to 500L, "D" to 300L)
        )
        assertEquals(3, top.size)
        assertEquals("B", top[0].first)
        assertEquals("C", top[1].first)
        assertEquals("D", top[2].first)
    }

    @Test
    fun `不足三笔时有几笔显示几笔`() {
        assertEquals(2, ChartDataBuilder.topThree(listOf("A" to 1L, "B" to 2L)).size)
    }

    @Test
    fun `没有账目时有数据标记为false`() {
        val d = ChartDataBuilder.build(period, emptyList(), emptyList(), categories)
        assertTrue(d.trend.all { it.cents == 0L })
        assertFalse(d.hasData)
    }
}
