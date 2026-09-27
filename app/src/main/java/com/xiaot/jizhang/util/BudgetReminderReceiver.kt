package com.xiaot.jizhang.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.xiaot.jizhang.data.SettingsKeys
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.di.Graph
import java.time.YearMonth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 每日预算结余提醒（PRD 5.4）。
 *
 * 每天固定时间读一次本月预算和已花，算出「今天还能花多少」并弹通知。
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
                val enabled = repo.getBoolSetting(SettingsKeys.DAILY_REMINDER, false)
                if (!enabled) return@launch

                val ym = YearMonth.now()
                val budget = repo.budgetOf(ym)
                val spent = repo.monthSum(TxType.EXPENSE, ym)
                val todaySpendable = DateUtils.todaySpendable(budget?.amountCents, spent, java.time.LocalDate.now())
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
