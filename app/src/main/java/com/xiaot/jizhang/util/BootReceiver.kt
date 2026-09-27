package com.xiaot.jizhang.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.xiaot.jizhang.di.Graph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 开机后把每日提醒补排回去（修 bug 19）。
 *
 * 【为什么必须有这个类】AlarmManager 里排的闹钟**一重启就全清空了**。
 * 没有这个接收器的话，「每天提醒预算结余」会在用户重启一次手机之后
 * 悄悄失效 —— 开关还显示开着，但永远不会再响。
 * 用户根本无从判断是"没到点"还是"坏了"。
 *
 * 【为什么 exported = true】BOOT_COMPLETED 是系统发的广播，
 * 导出属性设成 false 的话系统就送不进来了。它是**受保护广播**，
 * 普通 App 伪造不了，所以开着不会带来安全问题。
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        val pending = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // 只认全局设置这一个来源（见 Repository.dailyReminderOn 的说明）
                val on = Graph.repository.dailyReminderOn()
                if (on) {
                    ReminderScheduler.scheduleDaily(appContext)
                } else {
                    ReminderScheduler.cancel(appContext)
                }
            } catch (_: Throwable) {
                // 补排失败不能影响开机流程
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** 这个接收器认哪些广播（测试里也用得到） */
        val ACTIONS = setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)
    }
}
