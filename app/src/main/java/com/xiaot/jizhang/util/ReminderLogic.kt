package com.xiaot.jizhang.util

import java.time.LocalDate
import java.util.Calendar

/**
 * 每日预算提醒的**纯逻辑**（不碰任何 Android API，所以能直接写单元测试）。
 */
object ReminderLogic {

    /**
     * 算出下一次该在什么时候提醒。
     * 如果今天这个点已经过了，就排到明天。
     */
    fun nextTriggerMillis(hour: Int, minute: Int, now: Calendar): Long {
        val c = now.clone() as Calendar
        c.set(Calendar.HOUR_OF_DAY, hour)
        c.set(Calendar.MINUTE, minute)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        if (c.timeInMillis <= now.timeInMillis) {
            c.add(Calendar.DAY_OF_YEAR, 1)
        }
        return c.timeInMillis
    }

    /**
     * 提醒通知的标题和内容。
     *
     * @param todaySpendableCents 今日可花；没设预算传 null
     * @param hasBudget 是否设了本月预算
     */
    fun reminderText(
        todaySpendableCents: Long?,
        hasBudget: Boolean,
        today: LocalDate
    ): Pair<String, String> = when {
        !hasBudget || todaySpendableCents == null ->
            "小T记账" to "还没设本月预算，点一下设置吧"

        todaySpendableCents <= 0L ->
            "本月预算已用完" to "今天要克制一下了"

        else ->
            ("今天还能花 " + Money.formatCents(todaySpendableCents)) to
                ("本月还剩 ${DateUtils.remainingDaysInMonth(today)} 天")
    }
}
