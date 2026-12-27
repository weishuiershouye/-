package com.aidailybrief.app

import android.app.Application
import android.content.Context
import com.aidailybrief.app.alarm.NotificationHelper
import com.aidailybrief.app.alarm.ReminderScheduler
import com.aidailybrief.app.data.BriefDatabase
import com.aidailybrief.app.data.BriefRepository
import com.aidailybrief.app.data.SettingsStore
import com.aidailybrief.app.network.BriefNetwork
import com.aidailybrief.app.network.EndpointBuilder

class AppContainer(context: Context) {
    val settings = SettingsStore(context)
    private val database = BriefDatabase.get(context)
    val network = BriefNetwork()
    val repository = BriefRepository(
        dao = database.briefDao(),
        settings = settings,
        network = network,
        endpointProvider = { mode, customUrl ->
            EndpointBuilder.endpoints(
                mode = mode,
                customUrl = customUrl,
                owner = BuildConfig.BRIEF_REPO_OWNER,
                repo = BuildConfig.BRIEF_REPO_NAME,
                branch = BuildConfig.BRIEF_REPO_BRANCH,
                ghproxyBase = BuildConfig.BRIEF_GHPROXY_BASE,
            )
        },
    )
    val scheduler = ReminderScheduler(context)
}

class BriefApp : Application() {
    lateinit var container: AppContainer

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationHelper.createChannel(this)
        // 进程启动（含用户手动打开 App）时刷新一次闹钟；开机/更新由 RescheduleReceiver 负责。
        container.scheduler.scheduleNext()
    }
}
