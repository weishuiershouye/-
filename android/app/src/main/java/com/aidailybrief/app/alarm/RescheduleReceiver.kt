package com.aidailybrief.app.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 开机、更新 App、修改系统时间/时区、精确闹钟授权变化时重新注册闹钟。
 * 受系统保护的广播才会送到这里；本接收器只做重新排程，不执行其他动作。
 */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        NotificationHelper.createChannel(context)
        ReminderScheduler(context).scheduleNext()
    }
}
