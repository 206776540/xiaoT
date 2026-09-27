package com.xiaot.jizhang.util

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.xiaot.jizhang.MainActivity
import com.xiaot.jizhang.R
import java.time.LocalDate
import java.util.Calendar

/**
 * 每日预算结余提醒的调度（PRD 5.4「每天提醒预算结余」开关）。
 */
object ReminderScheduler {

    const val CHANNEL_ID = "xiaot.budget.reminder"
    private const val REQUEST_CODE = 1001

    /** 默认每天 21:00 提醒 */
    const val DEFAULT_HOUR = 21
    const val DEFAULT_MINUTE = 0

    /**
     * 排一个每天重复的提醒。
     *
     * @return 真的排上了返回 true。排不上（比如系统省电策略拒绝）返回 false，
     *         **调用方必须据此把开关拨回去**，不然用户会看到一个开着但永远不会响的开关。
     */
    fun scheduleDaily(context: Context, hour: Int = DEFAULT_HOUR, minute: Int = DEFAULT_MINUTE): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        val pi = pendingIntent(context)
        val triggerAt = nextTrigger(hour, minute)
        // 用 setInexactRepeating：省电，且系统会在合适时机唤醒，记账提醒不需要精确到秒
        return runCatching {
            am.setInexactRepeating(
                AlarmManager.RTC_WAKEUP,
                triggerAt,
                AlarmManager.INTERVAL_DAY,
                pi
            )
            true
        }.getOrElse { false }
    }

    /** 取消每日提醒。取消之后 [scheduleDaily] 才算没排过 */
    fun cancel(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching { am.cancel(pendingIntent(context)) }
    }

    /** 算出下一次触发的时间戳（实现在 ReminderLogic，那里有测试覆盖） */
    fun nextTrigger(hour: Int, minute: Int, now: Calendar = Calendar.getInstance()): Long =
        ReminderLogic.nextTriggerMillis(hour, minute, now)

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, BudgetReminderReceiver::class.java).apply {
            action = BudgetReminderReceiver.ACTION_REMIND
        }
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags = flags or PendingIntent.FLAG_IMMUTABLE
        }
        return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags)
    }

    /** 建通知渠道（Android 8+ 必须） */
    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "预算提醒",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "每天提醒今天还能花多少钱"
        }
        nm.createNotificationChannel(channel)
    }

    /** 弹一条通知 */
    fun notify(context: Context, title: String, body: String) {
        ensureChannel(context)
        val tap = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(tap)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(REQUEST_CODE, n)
        }
    }

    /** 提醒文案（实现在 ReminderLogic，那里有测试覆盖） */
    fun reminderText(todaySpendableCents: Long?, hasBudget: Boolean): Pair<String, String> =
        ReminderLogic.reminderText(todaySpendableCents, hasBudget, LocalDate.now())
}
