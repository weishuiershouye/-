package com.aidailybrief.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aidailybrief.app.alarm.HyperOsHelper

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BriefAppRoot(viewModel: BriefViewModel) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current

    var autoRequested by rememberSaveable { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        // 无论允许还是拒绝，都回到前台重新检查权限状态并刷新界面提示。
        viewModel.onResume()
    }

    // 首次启动时在 Android 13+ 自动申请一次通知权限；设置页也可以手动再次申请。
    LaunchedEffect(state.initialized, state.notificationsGranted) {
        if (state.initialized && !state.notificationsGranted && !autoRequested && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            autoRequested = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val detailItem = state.detailItem
    val historyShowingDetail = state.tab == AppTab.HISTORY && state.historyDetail != null
    val showBack = detailItem != null || state.searchOpen || historyShowingDetail

    BackHandler(enabled = detailItem != null) { viewModel.closeDetail() }
    BackHandler(enabled = detailItem == null && state.searchOpen) { viewModel.closeSearch() }
    BackHandler(enabled = detailItem == null && !state.searchOpen && historyShowingDetail) {
        viewModel.closeHistoryDetail()
    }

    val title = when {
        detailItem != null -> "资讯详情"
        state.searchOpen -> "搜索"
        state.tab == AppTab.TODAY -> "AI 每日简报"
        state.tab == AppTab.CATEGORIES -> "分类分栏"
        state.tab == AppTab.FAVORITES -> "我的收藏"
        state.tab == AppTab.HISTORY -> state.historyDetail?.let { "历史简报 ${it.issue.date}" } ?: "历史回看"
        else -> "设置"
    }

    fun openUrl(raw: String) {
        val opened = runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(raw))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (!opened) {
            Toast.makeText(context, "没有可用的浏览器，无法打开原文链接。", Toast.LENGTH_LONG).show()
        }
    }

    fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            HyperOsHelper.openNotificationSettings(context)
        }
    }

    fun openExactAlarm() {
        val opened = runCatching { HyperOsHelper.openExactAlarmSettings(context) }.getOrDefault(false)
        if (!opened) {
            Toast.makeText(context, "无法自动跳转，请到系统设置中允许本应用使用「闹钟和提醒」。", Toast.LENGTH_LONG).show()
        }
    }

    fun openNotificationSettings() {
        val opened = runCatching { HyperOsHelper.openNotificationSettings(context) }.getOrDefault(false)
        if (!opened) {
            Toast.makeText(context, "无法自动跳转到通知设置，请手动到系统设置中开启通知。", Toast.LENGTH_LONG).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    if (showBack) {
                        IconButton(
                            onClick = {
                                when {
                                    detailItem != null -> viewModel.closeDetail()
                                    state.searchOpen -> viewModel.closeSearch()
                                    else -> viewModel.closeHistoryDetail()
                                }
                            }
                        ) {
                            Icon(Icons.Filled.ArrowBack, contentDescription = "返回")
                        }
                    }
                },
                actions = {
                    if (!showBack) {
                        IconButton(onClick = { viewModel.openSearch() }) {
                            Icon(Icons.Filled.Search, contentDescription = "搜索")
                        }
                        if (state.loading) {
                            Box(Modifier.padding(horizontal = 14.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                            }
                        } else {
                            IconButton(onClick = { viewModel.refresh() }) {
                                Icon(Icons.Filled.Refresh, contentDescription = "刷新简报")
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = androidx.compose.material3.MaterialTheme.colorScheme.background,
                    titleContentColor = androidx.compose.material3.MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
        bottomBar = {
            if (!showBack) {
                NavigationBar {
                    AppTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = state.tab == tab,
                            onClick = { viewModel.selectTab(tab) },
                            icon = { Icon(iconFor(tab), contentDescription = tab.label) },
                            label = { Text(tab.label, maxLines = 1) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            state.message?.let { message ->
                InfoBanner(
                    message = message,
                    isError = state.messageIsError,
                    onClose = { viewModel.clearMessage() },
                )
            }

            Box(Modifier.weight(1f)) {
                if (!state.initialized) {
                    Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    when {
                        detailItem != null -> DetailScreen(
                            item = detailItem,
                            isFavorite = detailItem.id in state.favoriteIds,
                            onToggleFavorite = { viewModel.toggleFavorite(detailItem) },
                            onOpenUrl = { openUrl(it) },
                        )
                        state.searchOpen -> SearchScreen(
                            state = state,
                            onQueryChange = { viewModel.onSearchQueryChange(it) },
                            onOpenDetail = { viewModel.openDetail(it) },
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                        )
                        state.tab == AppTab.TODAY -> TodayScreen(
                            state = state,
                            onRefresh = { viewModel.refresh() },
                            onOpenDetail = { viewModel.openDetail(it) },
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                            onOpenExactAlarm = { openExactAlarm() },
                            onRequestNotifications = { requestNotifications() },
                            onOpenNotificationSettings = { openNotificationSettings() },
                        )
                        state.tab == AppTab.CATEGORIES -> CategoryScreen(
                            state = state,
                            onOpenDetail = { viewModel.openDetail(it) },
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                        )
                        state.tab == AppTab.FAVORITES -> FavoritesScreen(
                            state = state,
                            onOpenDetail = { viewModel.openDetail(it) },
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                        )
                        state.tab == AppTab.HISTORY -> HistoryScreen(
                            state = state,
                            onOpenHistory = { viewModel.openHistory(it) },
                            onRefreshIndex = { viewModel.refreshHistoryIndex() },
                            onOpenDetail = { viewModel.openDetail(it) },
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                        )
                        else -> SettingsScreen(
                            state = state,
                            onSelectMode = { viewModel.selectSourceMode(it) },
                            onClearCustomUrlError = { viewModel.clearCustomUrlError() },
                            onSaveCustomUrl = { viewModel.saveCustomUrl(it) },
                            onSetNotifyEnabled = { viewModel.setReminderEnabled(it) },
                            onSetTime = { hour, minute -> viewModel.setReminderTime(hour, minute) },
                            onRequestNotifications = { requestNotifications() },
                            onOpenNotificationSettings = { openNotificationSettings() },
                            onOpenExactAlarm = { openExactAlarm() },
                        )
                    }
                }
            }
        }
    }
}

private fun iconFor(tab: AppTab): ImageVector = when (tab) {
    AppTab.TODAY -> Icons.Filled.Home
    AppTab.CATEGORIES -> Icons.Filled.Category
    AppTab.FAVORITES -> Icons.Filled.Star
    AppTab.HISTORY -> Icons.Filled.History
    AppTab.SETTINGS -> Icons.Filled.Settings
}
