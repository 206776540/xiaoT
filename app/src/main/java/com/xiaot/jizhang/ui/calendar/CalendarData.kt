package com.xiaot.jizhang.ui.calendar

import com.xiaot.jizhang.util.CyclePeriod
import com.xiaot.jizhang.util.DateUtils
import java.time.LocalDate

/**
 * 日历格子里一天的附加信息。
 *
 * 需求 7 先只用到 [count]（有没有记账、记了几笔），
 * 需求 8 会在同一块日历上显示每天的收支金额和超支标记。
 */
data class CalendarDayInfo(
    /** 这天记了几笔 */
    val count: Int = 0
) {
    val hasRecords: Boolean get() = count > 0
}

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
    val info: CalendarDayInfo
) {
    val dayOfMonth: Int get() = date.dayOfMonth

    val hasRecords: Boolean get() = info.count > 0

    val epochDay: Long get() = date.toEpochDay()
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
    val lastDate: LocalDate
) {
    val cells: List<CalendarCell> get() = weeks.flatten()

    val weekCount: Int get() = weeks.size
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
     * @param dayCounts 某天记了几笔，键是 `LocalDate.toEpochDay()`
     */
    fun build(
        period: CyclePeriod,
        today: LocalDate,
        dayCounts: Map<Long, Int> = emptyMap()
    ): CalendarMonth {
        // 从账期第一天所在那一周的周一开始，到账期最后一天所在那一周的周日结束
        val first = DateUtils.mondayOfWeek(period.start)
        val last = DateUtils.mondayOfWeek(period.end).plusDays(6)

        val totalDays = (last.toEpochDay() - first.toEpochDay()).toInt() + 1
        val weeks = mutableListOf<List<CalendarCell>>()
        var cursor = first
        while (cursor.toEpochDay() <= last.toEpochDay()) {
            val row = (0 until 7).map {
                val d = cursor.plusDays(it.toLong())
                CalendarCell(
                    date = d,
                    inPeriod = period.contains(d),
                    isToday = d == today,
                    isFuture = d.isAfter(today),
                    info = CalendarDayInfo(count = dayCounts[d.toEpochDay()] ?: 0)
                )
            }
            weeks.add(row)
            cursor = cursor.plusDays(7)
        }

        check(weeks.size * 7 == totalDays) { "日历格子数算错了" }
        return CalendarMonth(weeks = weeks, firstDate = first, lastDate = last)
    }
}
