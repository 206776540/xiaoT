package com.xiaot.jizhang.util

import java.time.LocalDate
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 每日预算提醒的纯逻辑测试。
 * 对应 PRD 5.4「每天提醒预算结余」。
 */
class ReminderLogicTest {

    private fun cal(year: Int, month: Int, day: Int, hour: Int, minute: Int): Calendar {
        val c = Calendar.getInstance()
        c.set(year, month - 1, day, hour, minute, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c
    }

    // ---------- 下次提醒时间 ----------

    @Test
    fun `今天还没到点就排今天`() {
        val now = cal(2026, 9, 27, 10, 0)
        val at = ReminderLogic.nextTriggerMillis(21, 0, now)
        val result = Calendar.getInstance().apply { timeInMillis = at }
        assertEquals(27, result.get(Calendar.DAY_OF_MONTH))
        assertEquals(21, result.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, result.get(Calendar.MINUTE))
    }

    @Test
    fun `今天已经过点就排明天`() {
        val now = cal(2026, 9, 27, 22, 30)
        val at = ReminderLogic.nextTriggerMillis(21, 0, now)
        val result = Calendar.getInstance().apply { timeInMillis = at }
        assertEquals(28, result.get(Calendar.DAY_OF_MONTH))
        assertEquals(21, result.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun `正好是这个点也排明天`() {
        val now = cal(2026, 9, 27, 21, 0)
        val at = ReminderLogic.nextTriggerMillis(21, 0, now)
        val result = Calendar.getInstance().apply { timeInMillis = at }
        assertEquals(28, result.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `跨月也能正确排到明天`() {
        val now = cal(2026, 9, 30, 23, 0)
        val at = ReminderLogic.nextTriggerMillis(21, 0, now)
        val result = Calendar.getInstance().apply { timeInMillis = at }
        assertEquals(10, result.get(Calendar.MONTH) + 1)
        assertEquals(1, result.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `未来的时间点一定比现在大`() {
        val now = cal(2026, 9, 27, 10, 0)
        assertTrue(ReminderLogic.nextTriggerMillis(21, 0, now) > now.timeInMillis)
    }

    // ---------- 提醒文案 ----------

    private val sep27 = LocalDate.of(2026, 9, 27)

    @Test
    fun `没设预算时提醒去设置`() {
        val (title, body) = ReminderLogic.reminderText(null, hasBudget = false, today = sep27)
        assertEquals("小T记账", title)
        assertTrue(body.contains("还没设本月预算"))
    }

    @Test
    fun `设了预算但算不出今日可花也提醒去设置`() {
        val (_, body) = ReminderLogic.reminderText(null, hasBudget = true, today = sep27)
        assertTrue(body.contains("还没设本月预算"))
    }

    @Test
    fun `正常情况提醒今天还能花多少`() {
        val (title, body) = ReminderLogic.reminderText(30000L, hasBudget = true, today = sep27)
        assertEquals("今天还能花 300.00", title)
        assertEquals("本月还剩 4 天", body)
    }

    @Test
    fun `预算用完时提醒克制`() {
        val (title, body) = ReminderLogic.reminderText(0L, hasBudget = true, today = sep27)
        assertEquals("本月预算已用完", title)
        assertEquals("今天要克制一下了", body)
    }

    @Test
    fun `超支时也走用完的文案`() {
        val (title, _) = ReminderLogic.reminderText(-1L, hasBudget = true, today = sep27)
        assertEquals("本月预算已用完", title)
    }

    @Test
    fun `提醒文案里的金额带两位小数`() {
        val (title, _) = ReminderLogic.reminderText(12345L, hasBudget = true, today = sep27)
        assertEquals("今天还能花 123.45", title)
    }
}
