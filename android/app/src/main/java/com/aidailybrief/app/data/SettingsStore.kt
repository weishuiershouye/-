package com.aidailybrief.app.data

import android.content.Context
import com.aidailybrief.app.network.SourceMode

data class AppSettings(
    val sourceMode: SourceMode = SourceMode.AUTO,
    val customUrl: String = "",
    val notifyEnabled: Boolean = true,
    val notifyHour: Int = 7,
    val notifyMinute: Int = 0,
    val currentDate: String? = null,
)

/** 只保存界面/提醒偏好；不保存任何 Token 或账号信息。 */
class SettingsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("ai_daily_brief_settings", Context.MODE_PRIVATE)

    fun load(): AppSettings = AppSettings(
        sourceMode = SourceMode.fromKey(prefs.getString(KEY_SOURCE_MODE, SourceMode.AUTO.key)),
        customUrl = prefs.getString(KEY_CUSTOM_URL, "").orEmpty(),
        notifyEnabled = prefs.getBoolean(KEY_NOTIFY_ENABLED, true),
        notifyHour = prefs.getInt(KEY_NOTIFY_HOUR, 7).coerceIn(0, 23),
        notifyMinute = prefs.getInt(KEY_NOTIFY_MINUTE, 0).coerceIn(0, 59),
        currentDate = prefs.getString(KEY_CURRENT_DATE, null),
    )

    fun setSourceMode(mode: SourceMode) {
        prefs.edit().putString(KEY_SOURCE_MODE, mode.key).apply()
    }

    fun setCustomUrl(url: String) {
        prefs.edit().putString(KEY_CUSTOM_URL, url).apply()
    }

    fun setNotifyEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NOTIFY_ENABLED, enabled).apply()
    }

    fun setNotifyTime(hour: Int, minute: Int) {
        prefs.edit()
            .putInt(KEY_NOTIFY_HOUR, hour.coerceIn(0, 23))
            .putInt(KEY_NOTIFY_MINUTE, minute.coerceIn(0, 59))
            .apply()
    }

    fun setCurrentDate(date: String?) {
        prefs.edit().apply {
            if (date == null) remove(KEY_CURRENT_DATE) else putString(KEY_CURRENT_DATE, date)
        }.apply()
    }

    private companion object {
        const val KEY_SOURCE_MODE = "source_mode"
        const val KEY_CUSTOM_URL = "custom_url"
        const val KEY_NOTIFY_ENABLED = "notify_enabled"
        const val KEY_NOTIFY_HOUR = "notify_hour"
        const val KEY_NOTIFY_MINUTE = "notify_minute"
        const val KEY_CURRENT_DATE = "current_date"
    }
}
