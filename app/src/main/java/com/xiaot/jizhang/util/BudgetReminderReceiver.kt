package com.xiaot.jizhang.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.di.Graph
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 每日预算结余提醒（PRD 5.4）。
 *
 * 每天固定时间读一次当期预算和已花，算出「今天还能花多少」并弹通知。
 *
 * 【修 bug 19 里顺手逮到的两个错】
 *  1. 老代码用 `YearMonth.now()` + `budgetOf(ym)` 查预算，那是**自然月**口径。
 *     可预算实际是按**账期**存的（需求 6）。用户把「每月开始日」设成 5 号时，
 *     预算存在 `2026-09-05` 这个键上，自然月去查 `2026-09-01` —— **永远查不到**，
 *     于是提醒每次都只会说「你还没设预算」。
 *  2. 老代码算「今日可花」用的是 `DateUtils.todaySpendable`（自然月剩余天数），
 *     而预算页用的是 `MonthCycle.todaySpendable`（账期剩余天数）。
 *     两边口径不一样 → **通知里的数字和 App 里看到的对不上**。
 *
 * 现在统一走账期，和预算页一模一样。
 */
class BudgetReminderReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_REMIND = "com.xiaot.jizhang.action.BUDGET_REMIND"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REMIND) return
        val pending = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val repo = Graph.repository
                // 开关只认全局设置（见 Repository.dailyReminderOn）
                if (!repo.dailyReminderOn()) return@launch

                val ledgerId = repo.currentLedgerId()
                val period = repo.currentPeriod()
                val budget = repo.budgetOfPeriod(period, ledgerId)
                val spent = repo.periodSum(TxType.EXPENSE, period, ledgerId)
                val todaySpendable = MonthCycle.todaySpendable(
                    period,
                    budget?.amountCents,
                    spent,
                    LocalDate.now()
                )
                val (title, body) = ReminderScheduler.reminderText(todaySpendable, budget != null)
                ReminderScheduler.notify(appContext, title, body)
            } catch (t: Throwable) {
                // 提醒失败不能影响别的，静默即可
            } finally {
                pending.finish()
            }
        }
    }
}
