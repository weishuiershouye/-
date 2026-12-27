package com.aidailybrief.app.alarm

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * HyperOS / MIUI 的保活引导。
 * 每个入口都按顺序尝试；所有候选页都打不开时回退到系统“应用详情”页。
 * 无论自动跳转是否成功，设置页都会始终展示文字步骤。
 */
object HyperOsHelper {
    fun openPowerSettings(context: Context): Boolean {
        val packageName = context.packageName
        val appLabel = runCatching {
            context.applicationInfo.loadLabel(context.packageManager).toString()
        }.getOrDefault("AI 每日简报")
        val opened = tryOpen(
            context,
            listOf(
                Intent("miui.intent.action.OP_IGNORE_BATTERY_OPTIMIZATIONS")
                    .putExtra("package_name", packageName),
                Intent().setClassName(
                    "com.miui.securitycenter",
                    "com.miui.powerkeeper.ui.HiddenAppsConfigActivity",
                ).putExtra("package_name", packageName).putExtra("package_label", appLabel),
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            ),
        )
        return opened || openAppDetails(context)
    }

    fun openAutoStart(context: Context): Boolean {
        val packageName = context.packageName
        val opened = tryOpen(
            context,
            listOf(
                Intent("miui.intent.action.OP_AUTO_START").putExtra("extra_pkgname", packageName),
                Intent("miui.intent.action.AUTO_START_SCREEN").putExtra("extra_pkgname", packageName),
                Intent().setClassName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity",
                ),
            ),
        )
        return opened || openAppDetails(context)
    }

    fun openNotificationSettings(context: Context): Boolean {
        val opened = tryOpen(
            context,
            listOf(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                Intent("android.settings.APP_NOTIFICATION_SETTINGS")
                    .putExtra("android.provider.extra.APP_PACKAGE", context.packageName),
            ),
        )
        return opened || openAppDetails(context)
    }

    fun openExactAlarmSettings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return tryOpen(
            context,
            listOf(
                Intent(
                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:${context.packageName}"),
                ),
            ),
        ) || openAppDetails(context)
    }

    fun openAppDetails(context: Context): Boolean = tryOpen(
        context,
        listOf(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}"),
            ),
        ),
    )

    private fun tryOpen(context: Context, intents: List<Intent>): Boolean {
        for (intent in intents) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return true
            } catch (_: Exception) {
                // 页面不存在、被厂商改名或权限不足：继续尝试下一个入口。
            }
        }
        return false
    }
}
