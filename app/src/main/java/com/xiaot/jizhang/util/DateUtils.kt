package com.xiaot.jizhang.util

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/**
 * 日期工具。
 *
 * 这里是「今日可花」的计算核心（PRD 6.3），公式：
 *
 *     今日可花 =（本月预算 − 本月已花）÷ 本月剩余天数（含今天）
 *
 * 用纯函数实现，方便写单元测试。
 */
object DateUtils {

    private val WEEK_CN = arrayOf("星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日")
    private val WEEK_SHORT_CN = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

    /** "2026-09"，用作预算表的主键 */
    fun monthKey(date: LocalDate): String {
        val m = date.monthValue
        return "${date.year}-${if (m < 10) "0$m" else "$m"}"
    }

    fun monthKeyOf(year: Int, month: Int): String =
        "$year-${if (month < 10) "0$month" else "$month"}"

    /** 把 "2026-09" 解析回 YearMonth；非法返回 null */
    fun parseMonthKey(key: String): YearMonth? {
        val parts = key.split('-')
        if (parts.size != 2) return null
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (m < 1 || m > 12) return null
        return YearMonth.of(y, m)
    }

    /** 某年某月有多少天 */
    fun daysInMonth(year: Int, month: Int): Int = YearMonth.of(year, month).lengthOfMonth()

    /**
     * 本月剩余天数，**含今天**。
     * 例：9月有 30 天，今天是 9月27日 -> 4（27、28、29、30）
     */
    fun remainingDaysInMonth(today: LocalDate): Int {
        val total = today.lengthOfMonth()
        return total - today.dayOfMonth + 1
    }

    /** "9月26日" */
    fun formatMonthDay(date: LocalDate): String =
        "${date.monthValue}月${date.dayOfMonth}日"

    /** "9月26日 星期六" */
    fun formatMonthDayWeek(date: LocalDate): String =
        "${formatMonthDay(date)} ${weekName(date)}"

    /** "2026年9月" */
    fun formatYearMonth(ym: YearMonth): String = "${ym.year}年${ym.monthValue}月"

    fun weekName(date: LocalDate): String = WEEK_CN[date.dayOfWeek.value - 1]

    fun weekShortName(date: LocalDate): String = WEEK_SHORT_CN[date.dayOfWeek.value - 1]

    fun isWeekend(date: LocalDate): Boolean =
        date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY

    /**
     * 「今日可花」。
     *
     * @param budgetCents 本月预算（分），没设预算时传 null
     * @param spentCents  本月已花（分）
     * @param today       今天
     * @return 今天还能花多少（分）。没设预算返回 null；已超支返回 0
     */
    fun todaySpendable(budgetCents: Long?, spentCents: Long, today: LocalDate): Long? {
        if (budgetCents == null) return null
        val remain = budgetCents - spentCents
        if (remain <= 0) return 0L
        val days = remainingDaysInMonth(today)
        if (days <= 0) return remain
        return remain / days
    }

    /** 是否超支 */
    fun isOverspent(budgetCents: Long?, spentCents: Long): Boolean {
        if (budgetCents == null) return false
        return spentCents > budgetCents
    }

    /** 超支金额（分）；没超支返回 0 */
    fun overspentCents(budgetCents: Long?, spentCents: Long): Long {
        if (budgetCents == null) return 0L
        val over = spentCents - budgetCents
        return if (over > 0) over else 0L
    }

    /**
     * 预算使用百分比（0.0 ~ 1.0+）。
     * 没设预算或预算为 0 时返回 0.0。
     */
    fun budgetProgress(budgetCents: Long?, spentCents: Long): Float {
        if (budgetCents == null || budgetCents <= 0L) return 0f
        return spentCents.toFloat() / budgetCents.toFloat()
    }

    /** 取某个月的第一天 */
    fun firstDayOfMonth(ym: YearMonth): LocalDate = ym.atDay(1)

    /** 某天所在周的周一 */
    fun mondayOfWeek(date: LocalDate): LocalDate = date.minusDays((date.dayOfWeek.value - 1).toLong())

    /** 周次标签，如 "2026-39周" */
    fun weekKey(date: LocalDate): String {
        val monday = mondayOfWeek(date)
        val week = monday.get(java.time.temporal.WeekFields.ISO.weekOfWeekBasedYear())
        return "${monday.year}-${week}周"
    }
}
