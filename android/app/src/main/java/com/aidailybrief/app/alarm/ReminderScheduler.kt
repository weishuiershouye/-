package com.aidailybrief.app.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.aidailybrief.app.data.SettingsStore
import com.aidailybrief.app.util.ReminderTime

data class ReminderSchedule(
    val enabled: Boolean,
    val exact: Boolean,
    val triggerAtMillis: Long?,
)

/**
 * 每天只注册“下一次”提醒；触发后由 ReminderReceiver 再排下一天。
 * 未授予精确闹钟权限时自动降级为 setAndAllowWhileIdle（非精确，系统可能延后）。
 */
class ReminderScheduler(context: Context) {
    private val appContext = context.applicationContext

    fun canScheduleExact(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return alarmManager.canScheduleExactAlarms()
    }

    fun scheduleNext(): ReminderSchedule {
        val settings = SettingsStore(appContext).load()
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = reminderPendingIntent(appContext)
        alarmManager.cancel(pendingIntent)

        if (!settings.notifyEnabled) {
            return ReminderSchedule(enabled = false, exact = false, triggerAtMillis = null)
        }

        val triggerAt = ReminderTime.nextTriggerMillis(settings.notifyHour, settings.notifyMinute)
        var exact = canScheduleExact()
        if (exact) {
            try {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
            } catch (_: SecurityException) {
                // 权限可能在检查后被撤销：降级注册非精确提醒，而不是让 App 崩溃。
                exact = false
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
            }
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        }
        return ReminderSchedule(enabled = true, exact = exact, triggerAtMillis = triggerAt)
    }

    companion object {
        const val REQUEST_CODE = 4101
        const val ACTION_REMINDER = "com.aidailybrief.app.action.REMINDER"

        fun reminderPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, ReminderReceiver::class.java).setAction(ACTION_REMINDER)
            return PendingIntent.getBroadcast(
                context,
                REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
