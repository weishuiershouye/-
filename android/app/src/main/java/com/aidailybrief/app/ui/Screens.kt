package com.aidailybrief.app.ui

import android.app.TimePickerDialog
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aidailybrief.app.BuildConfig
import com.aidailybrief.app.alarm.HyperOsHelper
import com.aidailybrief.app.data.BriefItem
import com.aidailybrief.app.data.BriefItemUi
import com.aidailybrief.app.data.CATEGORIES
import com.aidailybrief.app.data.SCHEMA_VERSION
import com.aidailybrief.app.network.SourceMode
import com.aidailybrief.app.util.DisplayFormat
import java.util.Locale

@Composable
fun TodayScreen(
    state: UiState,
    onRefresh: () -> Unit,
    onOpenDetail: (BriefItemUi) -> Unit,
    onToggleFavorite: (BriefItemUi) -> Unit,
    onOpenExactAlarm: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
) {
    val current = state.current
    if (current == null) {
        if (state.loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("正在获取今日简报…", style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else {
            EmptyStateBox(
                title = "暂无简报",
                detail = "还没有缓存数据。点击下方按钮重试；也可以到「设置」中切换数据源或填写自定义 JSON 地址。",
                actionLabel = "刷新简报",
                onAction = onRefresh,
            )
        }
        return
    }

    val isOld = current.issue.date < state.today
    val showStale = current.stale || isOld
    val timeText = String.format(Locale.CHINA, "%02d:%02d", state.settings.notifyHour, state.settings.notifyMinute)
    val items = current.issue.items.map { it.toUi() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") {
            Column {
                Text("今日简报", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = DisplayFormat.dateWithWeekday(current.issue.date),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = if (showStale) "旧数据 · 数据日期 ${current.issue.date}" else "数据日期 ${current.issue.date}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "来源：${current.sourceLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "生成于 ${DisplayFormat.generatedAtText(current.issue.generatedAt)} · 模型 ${current.issue.model}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (showStale) {
            item(key = "stale_notice") {
                NoticeCard(
                    icon = Icons.Filled.Warning,
                    title = "当前展示的不是今日最新简报",
                    text = "数据日期为 ${current.issue.date}，北京时间今天为 ${state.today}。App 已依次尝试所有可用地址；可稍后刷新，或到设置中检查数据源。",
                )
            }
        }
        if (!state.notificationsGranted) {
            item(key = "notification_notice") {
                NoticeCard(
                    icon = Icons.Filled.Notifications,
                    title = "通知权限未开启",
                    text = "开启后才能收到每天 $timeText 的简报提醒。",
                    actionLabel = "允许通知",
                    onAction = onRequestNotifications,
                    secondaryLabel = "系统设置",
                    onSecondaryAction = onOpenNotificationSettings,
                )
            }
        }
        if (!state.exactAllowed) {
            item(key = "exact_alarm_notice") {
                NoticeCard(
                    icon = Icons.Filled.Alarm,
                    title = "精确提醒未开启，已降级为非精确提醒",
                    text = "未获得精确闹钟权限时，系统可能把提醒延后送达。可到系统设置中允许本应用使用「闹钟和提醒」。",
                    actionLabel = "去开启",
                    onAction = onOpenExactAlarm,
                )
            }
        }
        item(key = "count") {
            Text(
                text = "本期精选 ${items.size} 条",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        itemsIndexed(items, key = { _, item -> item.id }) { _, item ->
            BriefItemCard(
                item = item,
                isFavorite = item.id in state.favoriteIds,
                onClick = { onOpenDetail(item) },
                onToggleFavorite = { onToggleFavorite(item) },
            )
        }
        item(key = "footer") {
            Text(
                text = "摘要由 AI 基于公开来源生成；原文链接与发布时间由代码从源数据带入。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 16.dp),
            )
        }
    }
}

@Composable
fun CategoryScreen(
    state: UiState,
    onOpenDetail: (BriefItemUi) -> Unit,
    onToggleFavorite: (BriefItemUi) -> Unit,
) {
    val categories = remember { listOf("全部") + CATEGORIES }
    var selected by rememberSaveable { mutableStateOf("全部") }
    val allItems = state.current?.issue?.items.orEmpty().map { it.toUi() }
    val filtered = if (selected == "全部") allItems else allItems.filter { it.category == selected }

    Column(Modifier.fillMaxSize()) {
        ScrollableTabRow(
            selectedTabIndex = categories.indexOf(selected).coerceAtLeast(0),
            edgePadding = 12.dp,
        ) {
            categories.forEach { category ->
                Tab(
                    selected = selected == category,
                    onClick = { selected = category },
                    text = { Text(category, maxLines = 1) },
                )
            }
        }
        when {
            allItems.isEmpty() -> {
                Box(Modifier.weight(1f)) {
                    EmptyStateBox(
                        title = "暂无简报",
                        detail = "获取到最新数据后，这里会按「模型发布 / 开源 / 融资 / 论文 / 政策」分栏展示。",
                    )
                }
            }
            filtered.isEmpty() -> {
                Box(Modifier.weight(1f)) {
                    EmptyStateBox(
                        title = "「$selected」暂无内容",
                        detail = "本期精选里没有这个分类的条目，试试其他分类。",
                    )
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "summary") {
                        Text(
                            text = "${state.current?.issue?.date.orEmpty()} · $selected · ${filtered.size} 条",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(filtered, key = { it.id }) { item ->
                        BriefItemCard(
                            item = item,
                            isFavorite = item.id in state.favoriteIds,
                            onClick = { onOpenDetail(item) },
                            onToggleFavorite = { onToggleFavorite(item) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FavoritesScreen(
    state: UiState,
    onOpenDetail: (BriefItemUi) -> Unit,
    onToggleFavorite: (BriefItemUi) -> Unit,
) {
    if (state.favorites.isEmpty()) {
        EmptyStateBox(
            title = "还没有收藏",
            detail = "在简报卡片或详情页点击星标，条目会保存在本机，离线也能阅读，且不会随新一期简报更新而丢失。",
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "summary") {
            Text(
                text = "已收藏 ${state.favorites.size} 条 · 保存在本机 Room 数据库，离线可读",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(state.favorites, key = { it.id }) { item ->
            BriefItemCard(
                item = item,
                isFavorite = item.id in state.favoriteIds,
                showDate = true,
                onClick = { onOpenDetail(item) },
                onToggleFavorite = { onToggleFavorite(item) },
            )
        }
    }
}

@Composable
fun HistoryScreen(
    state: UiState,
    onOpenHistory: (String) -> Unit,
    onRefreshIndex: () -> Unit,
    onOpenDetail: (BriefItemUi) -> Unit,
    onToggleFavorite: (BriefItemUi) -> Unit,
) {
    val detail = state.historyDetail
    if (detail != null) {
        val detailItems = detail.issue.items.map { it.toUi() }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "history_header") {
                Column {
                    Text("历史简报", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = DisplayFormat.dateWithWeekday(detail.issue.date),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "数据来源：${detail.sourceLabel} · 模型 ${detail.issue.model}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "共 ${detail.issue.items.size} 条 · 生成于 ${DisplayFormat.generatedAtText(detail.issue.generatedAt)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(detailItems, key = { it.id }) { item ->
                BriefItemCard(
                    item = item,
                    isFavorite = item.id in state.favoriteIds,
                    onClick = { onOpenDetail(item) },
                    onToggleFavorite = { onToggleFavorite(item) },
                )
            }
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("历史回看", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "已缓存的日期可离线阅读；未缓存的日期点击后联网获取",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = onRefreshIndex, enabled = !state.refreshingHistory) {
                if (state.refreshingHistory) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (state.refreshingHistory) "同步中" else "同步目录")
            }
        }
        if (state.indexError != null) {
            Text(
                text = "历史目录同步失败：${state.indexError}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        if (state.history.isEmpty()) {
            Box(Modifier.weight(1f)) {
                EmptyStateBox(
                    title = "暂无历史简报",
                    detail = "刷新今日简报或点击「同步目录」后，这里会列出所有可以回看的日期。",
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(state.history, key = { it.date }) { entry ->
                    HistoryDateCard(
                        date = entry.date,
                        cached = entry.cached,
                        loading = state.historyLoadingDate == entry.date,
                        onClick = { onOpenHistory(entry.date) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryDateCard(
    date: String,
    cached: Boolean,
    loading: Boolean,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(enabled = !loading, onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f),
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = DisplayFormat.dateWithWeekday(date),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (cached) "已缓存 · 可离线阅读" else "未缓存 · 点击后联网获取",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                Surface(
                    color = if (cached) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text(
                        text = if (cached) "已缓存" else "联网",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (cached) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun SearchScreen(
    state: UiState,
    onQueryChange: (String) -> Unit,
    onOpenDetail: (BriefItemUi) -> Unit,
    onToggleFavorite: (BriefItemUi) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
            placeholder = { Text("搜索标题、摘要、来源或分类") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (state.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Filled.Close, contentDescription = "清空搜索")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
        )
        when {
            state.searchQuery.isBlank() -> {
                Box(Modifier.weight(1f)) {
                    EmptyStateBox(
                        title = "关键词搜索",
                        detail = "搜索范围为已缓存的简报条目和本机收藏；打开过的历史简报也会自动缓存并加入搜索。",
                    )
                }
            }
            state.searching -> {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(10.dp))
                        Text("搜索中…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            state.searchResults.isEmpty() -> {
                Box(Modifier.weight(1f)) {
                    EmptyStateBox(
                        title = "没有找到相关内容",
                        detail = "换个关键词试试；也可以先刷新今日简报或打开历史简报，缓存更多内容后再搜索。",
                    )
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "result_count") {
                        Text(
                            text = "找到 ${state.searchResults.size} 条结果",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(state.searchResults, key = { it.id }) { item ->
                        BriefItemCard(
                            item = item,
                            isFavorite = item.id in state.favoriteIds,
                            showDate = true,
                            onClick = { onOpenDetail(item) },
                            onToggleFavorite = { onToggleFavorite(item) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DetailScreen(
    item: BriefItemUi,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryBadge(item.category)
            Spacer(Modifier.width(8.dp))
            Text(
                text = "数据日期 ${item.briefDate}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "来源：${item.source}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "发布时间：${DisplayFormat.publishedAt(item.publishedAt)}（北京时间）",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(18.dp))
        Text(
            text = "AI 摘要",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.summary,
            style = MaterialTheme.typography.bodyLarge,
            lineHeight = 27.sp,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "摘要由 AI 基于抓取到的原文内容生成，仅作信息参考；完整内容、发布时间与版权归原发布方。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(22.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                onClick = { onOpenUrl(item.url) },
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("阅读原文")
            }
            OutlinedButton(
                onClick = onToggleFavorite,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = if (isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(if (isFavorite) "取消收藏" else "收藏")
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "原文链接：${item.url}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun SettingsScreen(
    state: UiState,
    onSelectMode: (SourceMode) -> Unit,
    onClearCustomUrlError: () -> Unit,
    onSaveCustomUrl: (String) -> Unit,
    onSetNotifyEnabled: (Boolean) -> Unit,
    onSetTime: (Int, Int) -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenExactAlarm: () -> Unit,
) {
    val context = LocalContext.current

    fun launchHyperOs(action: (Context) -> Boolean) {
        val opened = runCatching { action(context) }.getOrDefault(false)
        if (!opened) {
            Toast.makeText(context, "无法自动跳转，请按卡片中的文字步骤手动设置。", Toast.LENGTH_LONG).show()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsCard(title = "数据来源") {
            Text(
                text = "默认依次尝试 GitHub Raw、fastly.jsdelivr.net、ghproxy 代理；失败或数据早于今天的地址会被跳过。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            SourceMode.entries.forEach { mode ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectMode(mode) }
                        .padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = state.settings.sourceMode == mode,
                        onClick = { onSelectMode(mode) },
                    )
                    Column(Modifier.weight(1f)) {
                        Text(sourceTitle(mode), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = sourceSubtitle(mode),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (state.settings.sourceMode == SourceMode.CUSTOM) {
                Spacer(Modifier.height(6.dp))
                var draft by rememberSaveable { mutableStateOf(state.settings.customUrl) }
                OutlinedTextField(
                    value = draft,
                    onValueChange = {
                        draft = it
                        onClearCustomUrlError()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("自定义 JSON 地址") },
                    placeholder = { Text("https://example.com/data/latest.json") },
                    isError = state.customUrlError != null,
                    supportingText = {
                        Text(
                            state.customUrlError
                                ?: "建议填写以 /latest.json 结尾的地址，这样也能同步历史目录；其他地址仅支持拉取最新一期。"
                        )
                    },
                    singleLine = true,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Button(onClick = { onSaveCustomUrl(draft) }) { Text("保存并刷新") }
                }
            }

            Spacer(Modifier.height(6.dp))
            if (BuildConfig.BRIEF_REPO_OWNER == "YOUR_GITHUB_NAME") {
                Text(
                    text = "当前安装包仍使用占位仓库名 YOUR_GITHUB_NAME。请填写自定义 JSON 地址，或按 README 用实际仓库重新打包。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(4.dp))
            }
            Text(
                text = "当前仓库：${BuildConfig.BRIEF_REPO_OWNER}/${BuildConfig.BRIEF_REPO_NAME}（分支 ${BuildConfig.BRIEF_REPO_BRANCH}）",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state.current?.let { current ->
                Text(
                    text = "最近使用：${current.sourceLabel} · 数据日期 ${current.issue.date}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        SettingsCard(title = "每日提醒") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("开启每日提醒", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "默认每天 07:00，按北京时间计算",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.settings.notifyEnabled,
                    onCheckedChange = onSetNotifyEnabled,
                )
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("提醒时间", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "修改后立即重新注册下一次闹钟",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(
                    onClick = {
                        TimePickerDialog(
                            context,
                            { _, hour, minute -> onSetTime(hour, minute) },
                            state.settings.notifyHour,
                            state.settings.notifyMinute,
                            true,
                        ).show()
                    },
                    enabled = state.settings.notifyEnabled,
                ) {
                    Icon(Icons.Filled.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        String.format(
                            Locale.CHINA,
                            "%02d:%02d",
                            state.settings.notifyHour,
                            state.settings.notifyMinute,
                        )
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            val reminder = state.reminder
            when {
                !state.settings.notifyEnabled -> Text(
                    text = "提醒已关闭，不会注册闹钟。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                reminder?.triggerAtMillis != null -> Text(
                    text = "下一次提醒：${DisplayFormat.epochMillisToBeijingText(reminder.triggerAtMillis)}（北京时间，${if (reminder.exact) "精确" else "非精确"}）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "通知权限：${if (state.notificationsGranted) "已开启" else "未开启"}",
                style = MaterialTheme.typography.bodySmall,
                color = if (state.notificationsGranted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            )
            if (!state.notificationsGranted) {
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onRequestNotifications) { Text("申请通知权限") }
                    TextButton(onClick = onOpenNotificationSettings) { Text("系统通知设置") }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (state.exactAllowed) {
                    Text(
                        text = "精确闹钟权限：已开启",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = "精确闹钟权限：未开启，已自动降级为非精确提醒（系统可能延迟送达）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(onClick = onOpenExactAlarm) { Text("开启精确提醒") }
                }
            } else {
                Text(
                    text = "Android 12 以下无需额外授权，提醒使用精确闹钟。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        SettingsCard(title = "HyperOS 保活引导") {
            Text(
                text = "小米 HyperOS 可能限制后台运行与提醒。建议完成以下设置（不同系统版本名称可能略有差异）：",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            val steps = listOf(
                "1. 省电策略：应用信息 → 省电策略 → 选择「无限制」。",
                "2. 自启动：手机管家 / 安全中心 → 应用管理 → 自启动管理 → 允许「AI 每日简报」自启动。",
                "3. 通知权限：设置 → 通知与状态栏 → 应用通知管理 → 允许「AI 每日简报」通知，并关闭「静默通知」。",
                "4. 后台加锁（推荐）：在最近任务界面长按或下拉「AI 每日简报」卡片，点击锁图标。",
            )
            steps.forEach { step ->
                Text(
                    text = step,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(vertical = 3.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { launchHyperOs(HyperOsHelper::openPowerSettings) },
                    modifier = Modifier.weight(1f),
                ) { Text("省电策略") }
                OutlinedButton(
                    onClick = { launchHyperOs(HyperOsHelper::openAutoStart) },
                    modifier = Modifier.weight(1f),
                ) { Text("自启动") }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { launchHyperOs(HyperOsHelper::openNotificationSettings) },
                    modifier = Modifier.weight(1f),
                ) { Text("通知设置") }
                OutlinedButton(
                    onClick = { launchHyperOs(HyperOsHelper::openAppDetails) },
                    modifier = Modifier.weight(1f),
                ) { Text("应用详情") }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "跳转失败时会改为打开应用详情页；如果仍无法打开，请按上面的文字步骤手动设置。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsCard(title = "关于") {
            Text(
                text = "AI 每日简报 v${BuildConfig.VERSION_NAME}（构建 ${BuildConfig.VERSION_CODE}）",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "App 只读取公开仓库里的 JSON，不包含任何 API Key；DEEPSEEK_API_KEY 仅保存在后端 GitHub Secrets 中。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "数据格式 schema v$SCHEMA_VERSION · 分类：${CATEGORIES.joinToString(" / ")}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state.current?.let { current ->
                Text(
                    text = "最近数据：日期 ${current.issue.date} · 模型 ${current.issue.model} · 来源 ${current.sourceLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f),
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(6.dp))
            content()
        }
    }
}

private fun sourceTitle(mode: SourceMode): String = when (mode) {
    SourceMode.AUTO -> "自动切换（推荐）"
    SourceMode.GITHUB -> "GitHub Raw"
    SourceMode.JSDELIVR -> "fastly.jsdelivr.net"
    SourceMode.GHPROXY -> "ghproxy 代理"
    SourceMode.CUSTOM -> "自定义 JSON URL"
}

/** 把网络/数据库校验后的领域模型转换成页面使用的展示模型（收藏状态由 favoriteIds 单独提供）。 */
private fun BriefItem.toUi(): BriefItemUi = BriefItemUi(
    id = id,
    title = title,
    summary = summary,
    category = category,
    source = source,
    sourceId = sourceId,
    url = url,
    publishedAt = publishedAt,
    briefDate = briefDate,
    isFavorite = false,
)

private fun sourceSubtitle(mode: SourceMode): String = when (mode) {
    SourceMode.AUTO -> "按顺序尝试三个内置地址，自动跳过失败或旧于今天的数据"
    SourceMode.GITHUB -> "raw.githubusercontent.com，数据通常最新"
    SourceMode.JSDELIVR -> "全球 CDN，访问较快，但可能返回旧缓存"
    SourceMode.GHPROXY -> "国内访问通常更好，同样可能返回旧缓存"
    SourceMode.CUSTOM -> "只使用你填写的公开地址"
}
