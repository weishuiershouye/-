package com.aidailybrief.app.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 由每天一次的 AlarmManager 显式 PendingIntent 触发：发通知并预约下一天。 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ReminderScheduler.ACTION_REMINDER) return
        NotificationHelper.showDailyBrief(context)
        ReminderScheduler(context).scheduleNext()
    }
}
