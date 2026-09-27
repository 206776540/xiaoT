package com.xiaot.jizhang.ui.calendar

import com.xiaot.jizhang.util.CyclePeriod
import com.xiaot.jizhang.util.DateUtils
import java.time.LocalDate

/**
 * 日历格子里一天的附加信息。
 *
 * 需求 7 用到 [count]（有没有记账、记了几笔），
 * 需求 8 用到 [expenseCents] / [incomeCents]（那天花了多少、收了多少）。
 */
data class CalendarDayInfo(
    /** 这天记了几笔 */
    val count: Int = 0,
    /** 这天的支出合计（分） */
    val expenseCents: Long = 0L,
    /** 这天的收入合计（分） */
    val incomeCents: Long = 0L
) {
    val hasRecords: Boolean get() = count > 0

    /** 格子里那行紧凑金额（超支时界面会把它标红） */
    val compactExpense: String get() = CalendarAmount.compact(expenseCents)
}

/** 某一天的收支小计，是 [CalendarBuilder.build] 的入参 */
data class DayTotal(
    val count: Int = 0,
    val expenseCents: Long = 0L,
    val incomeCents: Long = 0L
)

/**
 * 日历上的一格。
 */
data class CalendarCell(
    val date: LocalDate,
    /** 是否属于当前正在看的账期；账期外的日子会画灰（就当是"上个月/下个月"那几天） */
    val inPeriod: Boolean,
    val isToday: Boolean,
    /** 今天之后的日子。未来不能记账（PRD 5.1），所以界面上也不给点 */
    val isFuture: Boolean,
    val info: CalendarDayInfo,
    /** 这一天的"该花额度"（分）；没设预算就是 null */
    val dailyQuotaCents: Long? = null
) {
    val dayOfMonth: Int get() = date.dayOfMonth

    val hasRecords: Boolean get() = info.count > 0

    val epochDay: Long get() = date.toEpochDay()

    /**
     * 这天是不是花超了。
     *
     * 口径和预算页的「今日可花」一致：
     *   每日额度 = 月度总预算 ÷ 账期天数
     * 花得比这个多就算超支。
     *
     * 几个刻意的限制：
     *  - **没设预算就不判超支**：没有参照物，标红就是瞎标
     *  - **账期外的补白日子不判**：那几天不归这个账期管，它的额度在隔壁账期
     */
    val isOverspent: Boolean
        get() {
            val quota = dailyQuotaCents ?: return false
            if (quota <= 0L) return false
            if (!inPeriod) return false
            return info.expenseCents > quota
        }

    /** 超出每日额度多少（分）；没超就是 0 */
    val overspentCents: Long
        get() {
            if (!isOverspent) return 0L
            return info.expenseCents - (dailyQuotaCents ?: 0L)
        }
}

/**
 * 一屏日历。
 *
 * [weeks] 是「几行 × 7 列」，每行都是完整的 7 格（用相邻账期的日子补满），
 * 这样日历看起来才是一块方方正正的表格，而不是缺角的。
 */
data class CalendarMonth(
    val weeks: List<List<CalendarCell>>,
    /** 第一格（左上角）的日期 */
    val firstDate: LocalDate,
    /** 最后一格（右下角）的日期 */
    val lastDate: LocalDate,
    /** 每日额度（分）= 月度预算 ÷ 账期天数；没设预算就是 null */
    val dailyQuotaCents: Long? = null
) {
    val cells: List<CalendarCell> get() = weeks.flatten()

    val weekCount: Int get() = weeks.size

    /** 账期内所有天 */
    val periodCells: List<CalendarCell> get() = cells.filter { it.inPeriod }

    /** 花超了的日子，按日期先后 */
    val overspentCells: List<CalendarCell> get() = periodCells.filter { it.isOverspent }

    val overspentCount: Int get() = overspentCells.size

    /** 账期内支出合计 */
    val totalExpenseCents: Long get() = periodCells.sumOf { it.info.expenseCents }

    /** 账期内收入合计 */
    val totalIncomeCents: Long get() = periodCells.sumOf { it.info.incomeCents }

    /** 账期内有记账的天数 */
    val recordedDayCount: Int get() = periodCells.count { it.hasRecords }

    /** 花得最多的那天；一天都没记就是 null */
    val heaviestCell: CalendarCell?
        get() = periodCells.filter { it.hasRecords }.maxByOrNull { it.info.expenseCents }
}

/**
 * 日历上金额的紧凑写法（需求 8）。
 *
 * 格子只有屏幕宽度的 1/7（大概 45dp），写不下 "1,234.56"，
 * 所以缩成 "28" / "128" / "1.2k" 这种。
 */
object CalendarAmount {

    /** 0 或负数返回空串（那天没花钱，格子上就不写东西） */
    fun compact(cents: Long): String {
        if (cents <= 0L) return ""
        val yuan = cents / 100.0
        return when {
            // 10 元以内保留一位小数，不然 1.5 元会显示成 2 元
            yuan < 10 -> trimOne(yuan)
            // 10 ~ 1000 元写整数元
            yuan < 1000 -> Math.round(yuan).toString()
            // 1000 元以上缩成 1.2k / 10k
            else -> trimOne(yuan / 1000.0) + "k"
        }
    }

    /** 保留一位小数，整数的话把小尾巴去掉："3.0" -> "3" */
    private fun trimOne(v: Double): String {
        val s = String.format(java.util.Locale.US, "%.1f", v)
        return if (s.endsWith(".0")) s.dropLast(2) else s
    }
}

/**
 * 日历的算部分。
 *
 * 和其它「算」的部分一样做成纯函数：不碰安卓、不碰数据库，方便写测试。
 */
object CalendarBuilder {

    /** 表头。中国习惯从周一排到周日 */
    val WEEK_HEADERS = listOf("一", "二", "三", "四", "五", "六", "日")

    /**
     * 造一个账期的日历。
     *
     * 【为什么要跨到相邻账期】账期可能不是自然月（需求 6）。
     * 比如「每月 5 号开始」，9 月账期是 9/5 ~ 10/4，
     * 那 9 月 1~4 号其实是上一个账期的尾巴。为了画出完整的周，
     * 这些日子也照常显示，只是标记成 [CalendarCell.inPeriod] = false。
     *
     * @param dayTotals 某天记了几笔、花了多少，键是 `LocalDate.toEpochDay()`
     * @param monthlyBudgetCents 月度总预算（分）。传了就会算出每日额度用来判超支；
     *        没设预算传 null，日历上就不标红（没有参照物，标了也是瞎标）
     */
    fun build(
        period: CyclePeriod,
        today: LocalDate,
        dayTotals: Map<Long, DayTotal> = emptyMap(),
        monthlyBudgetCents: Long? = null
    ): CalendarMonth {
        // 从账期第一天所在那一周的周一开始，到账期最后一天所在那一周的周日结束
        val first = DateUtils.mondayOfWeek(period.start)
        val last = DateUtils.mondayOfWeek(period.end).plusDays(6)

        val quota = dailyQuota(monthlyBudgetCents, period)

        val totalDays = (last.toEpochDay() - first.toEpochDay()).toInt() + 1
        val weeks = mutableListOf<List<CalendarCell>>()
        var cursor = first
        while (cursor.toEpochDay() <= last.toEpochDay()) {
            val row = (0 until 7).map {
                val d = cursor.plusDays(it.toLong())
                val t = dayTotals[d.toEpochDay()]
                CalendarCell(
                    date = d,
                    inPeriod = period.contains(d),
                    isToday = d == today,
                    isFuture = d.isAfter(today),
                    info = CalendarDayInfo(
                        count = t?.count ?: 0,
                        expenseCents = t?.expenseCents ?: 0L,
                        incomeCents = t?.incomeCents ?: 0L
                    ),
                    dailyQuotaCents = quota
                )
            }
            weeks.add(row)
            cursor = cursor.plusDays(7)
        }

        check(weeks.size * 7 == totalDays) { "日历格子数算错了" }
        return CalendarMonth(
            weeks = weeks,
            firstDate = first,
            lastDate = last,
            dailyQuotaCents = quota
        )
    }

    /**
     * 每日额度 = 月度预算 ÷ 账期天数。
     *
     * 和预算页「今日可花」同一个口径（剩余 ÷ 剩余天数），
     * 只是这里用整月的平均，方便横向比较每一天。
     * 没设预算、或者预算不是正数，都返回 null。
     */
    fun dailyQuota(monthlyBudgetCents: Long?, period: CyclePeriod): Long? {
        val budget = monthlyBudgetCents ?: return null
        if (budget <= 0L) return null
        val days = period.days
        if (days <= 0) return null
        return budget / days
    }
}
