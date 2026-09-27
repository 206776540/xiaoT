package com.xiaot.jizhang.ui.chart

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** 图表页的时间粒度 */
enum class PeriodType { WEEK, MONTH, YEAR }

/**
 * 一个时间周期（含首尾）。
 */
data class Period(
    val type: PeriodType,
    val start: LocalDate,
    val end: LocalDate
) {
    /** 这个周期有多少天 */
    val days: Int get() = (end.toEpochDay() - start.toEpochDay()).toInt() + 1

    fun contains(date: LocalDate): Boolean =
        !date.isBefore(start) && !date.isAfter(end)
}

/**
 * 图表页的周期计算（PRD 5.3）。
 *
 * 纯函数，方便测试。规则：
 *  - 周：**周一到周日**（跟日历习惯一致，不是周日到周六）
 *  - 月：1 号到月末
 *  - 年：1 月 1 日到 12 月 31 日
 */
object ChartRange {

    private val MONTH_DAY = DateTimeFormatter.ofPattern("M月d日")

    fun of(type: PeriodType, anchor: LocalDate): Period = when (type) {
        PeriodType.WEEK -> {
            val monday = anchor.minusDays((anchor.dayOfWeek.value - DayOfWeek.MONDAY.value).toLong())
            Period(PeriodType.WEEK, monday, monday.plusDays(6))
        }
        PeriodType.MONTH -> {
            val ym = YearMonth.from(anchor)
            Period(PeriodType.MONTH, ym.atDay(1), ym.atEndOfMonth())
        }
        PeriodType.YEAR -> Period(
            PeriodType.YEAR,
            LocalDate.of(anchor.year, 1, 1),
            LocalDate.of(anchor.year, 12, 31)
        )
    }

    /** 上一个周期 */
    fun previous(p: Period): Period = when (p.type) {
        PeriodType.WEEK -> of(PeriodType.WEEK, p.start.minusWeeks(1))
        PeriodType.MONTH -> {
            val ym = YearMonth.from(p.start).minusMonths(1)
            Period(PeriodType.MONTH, ym.atDay(1), ym.atEndOfMonth())
        }
        PeriodType.YEAR -> Period(
            PeriodType.YEAR,
            LocalDate.of(p.start.year - 1, 1, 1),
            LocalDate.of(p.start.year - 1, 12, 31)
        )
    }

    /** 下一个周期。不允许超过「今天」所在的周期（PRD 5.1：不能记未来的账） */
    fun next(p: Period, today: LocalDate = LocalDate.now()): Period {
        val n = when (p.type) {
            PeriodType.WEEK -> of(PeriodType.WEEK, p.start.plusWeeks(1))
            PeriodType.MONTH -> {
                val ym = YearMonth.from(p.start).plusMonths(1)
                Period(PeriodType.MONTH, ym.atDay(1), ym.atEndOfMonth())
            }
            PeriodType.YEAR -> Period(
                PeriodType.YEAR,
                LocalDate.of(p.start.year + 1, 1, 1),
                LocalDate.of(p.start.year + 1, 12, 31)
            )
        }
        return if (n.start.isAfter(today)) p else n
    }

    /** 能不能往后翻（已经在当前周期就不能） */
    fun canGoNext(p: Period, today: LocalDate = LocalDate.now()): Boolean =
        next(p, today) != p

    /** 顶部显示的周期文字 */
    fun label(p: Period): String = when (p.type) {
        PeriodType.WEEK -> "${MONTH_DAY.format(p.start)} - ${MONTH_DAY.format(p.end)}"
        PeriodType.MONTH -> "${p.start.year}年${p.start.monthValue}月"
        PeriodType.YEAR -> "${p.start.year}年"
    }

    /**
     * 折线图的横轴刻度。
     * 周/月按天，年按月。
     */
    fun trendSlots(p: Period): List<LocalDate> = when (p.type) {
        PeriodType.WEEK, PeriodType.MONTH -> {
            val out = ArrayList<LocalDate>(p.days)
            var d = p.start
            while (!d.isAfter(p.end)) {
                out.add(d)
                d = d.plusDays(1)
            }
            out
        }
        PeriodType.YEAR -> (1..12).map { LocalDate.of(p.start.year, it, 1) }
    }
}
