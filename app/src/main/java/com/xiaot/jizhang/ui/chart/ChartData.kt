package com.xiaot.jizhang.ui.chart

import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.dao.CategorySum
import com.xiaot.jizhang.data.dao.DaySum
import java.time.LocalDate

/** 折线上的一个点 */
data class TrendPoint(val date: LocalDate, val cents: Long)

/** 分类占比的一行 */
data class CategoryShare(
    val categoryId: Long,
    val name: String,
    val emoji: String,
    val cents: Long,
    /** 0.0 ~ 1.0 */
    val fraction: Float
) {
    /** 显示成 "33%" */
    val percentText: String get() = "${Math.round(fraction * 100)}%"
}

/** 图表页需要的全部数据 */
data class ChartData(
    val totalCents: Long,
    val dailyAverageCents: Long,
    val trend: List<TrendPoint>,
    val shares: List<CategoryShare>,
    val hasData: Boolean
)

/**
 * 把数据库查出来的聚合结果组装成图表能直接画的数据。
 *
 * 纯函数，方便测试。所有金额都是「分」。
 */
object ChartDataBuilder {

    fun build(
        period: Period,
        daySums: List<DaySum>,
        categorySums: List<CategorySum>,
        categories: Map<Long, CategoryEntity>
    ): ChartData {
        val total = daySums.sumOf { it.total }
        val hasData = total > 0L

        // ---- 折线：周期内每一天（年视图按月归并）----
        val byDay = daySums.associate { it.day to it.total }
        val trend: List<TrendPoint> = when (period.type) {
            PeriodType.WEEK, PeriodType.MONTH -> {
                val out = ArrayList<TrendPoint>(period.days)
                var d = period.start
                while (!d.isAfter(period.end)) {
                    out.add(TrendPoint(d, byDay[d.toEpochDay()] ?: 0L))
                    d = d.plusDays(1)
                }
                out
            }
            PeriodType.YEAR -> {
                // 把按天的数据按月累加
                val byMonth = IntArray(13)
                daySums.forEach { ds ->
                    val m = LocalDate.ofEpochDay(ds.day).monthValue
                    byMonth[m] += ds.total.toInt()
                }
                (1..12).map { m ->
                    TrendPoint(LocalDate.of(period.start.year, m, 1), byMonth[m].toLong())
                }
            }
        }

        // ---- 日均 ----
        val dailyAverage = if (period.days > 0) total / period.days else 0L

        // ---- 分类占比 ----
        val shares = categorySums
            .filter { it.total > 0L }
            .map { cs ->
                val c = categories[cs.categoryId]
                CategoryShare(
                    categoryId = cs.categoryId,
                    name = c?.name ?: "未知",
                    emoji = c?.emoji ?: "📦",
                    cents = cs.total,
                    fraction = if (total > 0L) cs.total.toFloat() / total.toFloat() else 0f
                )
            }
            .sortedByDescending { it.cents }

        return ChartData(
            totalCents = total,
            dailyAverageCents = dailyAverage,
            trend = trend,
            shares = shares,
            hasData = hasData
        )
    }

    /**
     * 折线图点击时的小气泡内容：当天总额 + 最大 3 笔。
     * 这里只负责挑出「最大 3 笔」的排序规则，实际数据由数据库查。
     */
    fun topThree(list: List<Pair<String, Long>>): List<Pair<String, Long>> =
        list.sortedByDescending { it.second }.take(3)
}
