package com.xiaot.jizhang.util

import java.time.LocalDate
import java.time.YearMonth

/**
 * 一个「记账周期」。
 *
 * 默认每月 1 号开始，就是自然月。
 * 用户可以把开始日改成 5 号，那么「9月账期」= 9月5日 ~ 10月4日。
 *
 * 首尾都**含**在内。
 */
data class CyclePeriod(
    val start: LocalDate,
    val end: LocalDate
) {
    val startEpochDay: Long get() = start.toEpochDay()
    val endEpochDay: Long get() = end.toEpochDay()
    val days: Int get() = (endEpochDay - startEpochDay).toInt() + 1

    fun contains(date: LocalDate): Boolean =
        !date.isBefore(start) && !date.isAfter(end)

    /** 用来当预算表主键，如 "2026-09-05"（带开始日，避免和自然月混淆） */
    val key: String
        get() = "%04d-%02d-%02d".format(start.year, start.monthValue, start.dayOfMonth)
}

/**
 * 自定义记账周期（需求 6：灵活设置每月开始日期）。
 *
 * 纯函数，方便测试。规则：
 *  - 开始日允许 1~28，**不允许 29/30/31**，否则 2 月会没有这一天
 *  - 周期标签按**开始日所在的月份**命名
 *  - 开始日为 1 时就是自然月，标签显示成「2026年9月」
 */
object MonthCycle {

    const val MIN_START_DAY = 1
    const val MAX_START_DAY = 28
    const val DEFAULT_START_DAY = 1

    /** 把用户填的值夹到合法区间 */
    fun normalize(startDay: Int): Int = startDay.coerceIn(MIN_START_DAY, MAX_START_DAY)

    /** 开始日是不是默认的自然月 */
    fun isNaturalMonth(startDay: Int): Boolean = normalize(startDay) == DEFAULT_START_DAY

    /**
     * 某一天属于哪个记账周期。
     *
     * 例：开始日 = 5
     *  - 9月10日  → 9月5日 ~ 10月4日
     *  - 9月3日   → 8月5日 ~ 9月4日（还没到 5 号，算上一个周期）
     *  - 9月5日   → 9月5日 ~ 10月4日（正好是 5 号，算新周期）
     */
    fun periodOf(date: LocalDate, startDay: Int): CyclePeriod {
        val sd = normalize(startDay)
        val start = if (date.dayOfMonth >= sd) {
            date.withDayOfMonth(sd)
        } else {
            date.minusMonths(1).withDayOfMonth(sd)
        }
        val end = start.plusMonths(1).minusDays(1)
        return CyclePeriod(start, end)
    }

    /** 以某个「年-月」为锚点构造周期（取该月的开始日） */
    fun periodOfMonth(ym: YearMonth, startDay: Int): CyclePeriod {
        val sd = normalize(startDay)
        val start = ym.atDay(sd)
        return CyclePeriod(start, start.plusMonths(1).minusDays(1))
    }

    fun previous(p: CyclePeriod, startDay: Int): CyclePeriod = periodOf(p.start.minusDays(1), startDay)

    fun next(p: CyclePeriod, startDay: Int): CyclePeriod = periodOf(p.end.plusDays(1), startDay)

    /** 不能翻到未来的周期 */
    fun canGoNext(p: CyclePeriod, today: LocalDate, startDay: Int): Boolean =
        !next(p, startDay).start.isAfter(today)

    /**
     * 顶部显示的标签。
     *  - 开始日 = 1：显示「2026年9月」
     *  - 开始日 > 1：显示「2026年9月5日 - 10月4日」
     */
    fun label(p: CyclePeriod, startDay: Int): String {
        val sd = normalize(startDay)
        return if (sd == DEFAULT_START_DAY) {
            "${p.start.year}年${p.start.monthValue}月"
        } else {
            val s = p.start
            val e = p.end
            val head = "${s.year}年${s.monthValue}月${s.dayOfMonth}日"
            val tail = if (e.year == s.year) {
                "${e.monthValue}月${e.dayOfMonth}日"
            } else {
                "${e.year}年${e.monthValue}月${e.dayOfMonth}日"
            }
            "$head - $tail"
        }
    }

    /** 短标签，给月份选择器用，如「9月」或「9/5起」 */
    fun shortLabel(p: CyclePeriod, startDay: Int): String {
        val sd = normalize(startDay)
        return if (sd == DEFAULT_START_DAY) "${p.start.monthValue}月"
        else "${p.start.monthValue}/${sd}起"
    }

    /**
     * 周期内剩余天数（**含今天**）。
     * 「今日可花」的分母就是它。
     */
    fun remainingDays(p: CyclePeriod, today: LocalDate): Int {
        if (today.isBefore(p.start)) return p.days
        if (today.isAfter(p.end)) return 0
        return (p.endEpochDay - today.toEpochDay()).toInt() + 1
    }

    /**
     * 今日可花 =（周期预算 − 周期已花）÷ 周期剩余天数
     *
     * @param budgetCents 周期预算，没设传 null
     */
    fun todaySpendable(
        p: CyclePeriod,
        budgetCents: Long?,
        spentCents: Long,
        today: LocalDate
    ): Long? {
        if (budgetCents == null) return null
        val remain = budgetCents - spentCents
        if (remain <= 0L) return 0L
        val days = remainingDays(p, today)
        if (days <= 0) return remain
        return remain / days
    }
}
