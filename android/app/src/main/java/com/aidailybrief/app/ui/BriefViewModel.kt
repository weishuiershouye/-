package com.aidailybrief.app.ui

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aidailybrief.app.BriefApp
import com.aidailybrief.app.alarm.NotificationHelper
import com.aidailybrief.app.alarm.ReminderSchedule
import com.aidailybrief.app.alarm.ReminderScheduler
import com.aidailybrief.app.data.AppSettings
import com.aidailybrief.app.data.BriefIssue
import com.aidailybrief.app.data.BriefItemUi
import com.aidailybrief.app.data.BriefRepository
import com.aidailybrief.app.data.FavoriteEntity
import com.aidailybrief.app.data.LoadedBrief
import com.aidailybrief.app.data.SettingsStore
import com.aidailybrief.app.network.EndpointBuilder
import com.aidailybrief.app.network.SourceMode
import com.aidailybrief.app.util.BeijingDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppTab(val label: String) {
    TODAY("今日"),
    CATEGORIES("分类"),
    FAVORITES("收藏"),
    HISTORY("历史"),
    SETTINGS("设置"),
}

data class IssueUi(
    val issue: BriefIssue,
    val sourceLabel: String,
    val stale: Boolean,
    val fetchedAt: Long,
)

data class HistoryDateUi(
    val date: String,
    val cached: Boolean,
)

data class UiState(
    val initialized: Boolean = false,
    val loading: Boolean = false,
    val refreshingHistory: Boolean = false,
    val today: String = BeijingDate.today(),
    val tab: AppTab = AppTab.TODAY,
    val current: IssueUi? = null,
    val favorites: List<BriefItemUi> = emptyList(),
    val favoriteIds: Set<String> = emptySet(),
    val history: List<HistoryDateUi> = emptyList(),
    val historyDetail: IssueUi? = null,
    val historyLoadingDate: String? = null,
    val indexError: String? = null,
    val searchOpen: Boolean = false,
    val searchQuery: String = "",
    val searchResults: List<BriefItemUi> = emptyList(),
    val searching: Boolean = false,
    val detailItem: BriefItemUi? = null,
    val settings: AppSettings = AppSettings(),
    val exactAllowed: Boolean = true,
    val notificationsGranted: Boolean = true,
    val reminder: ReminderSchedule? = null,
    val customUrlError: String? = null,
    val message: String? = null,
    val messageIsError: Boolean = false,
)

class BriefViewModel(
    private val app: Application,
    private val repository: BriefRepository,
    private val settings: SettingsStore,
    private val scheduler: ReminderScheduler,
) : ViewModel() {
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            val loaded = settings.load()
            _state.update { it.copy(settings = loaded, initialized = true, today = BeijingDate.today()) }
            launch {
                repository.favoritesFlow().collect { favorites ->
                    _state.update { current ->
                        current.copy(
                            favorites = favorites.map { it.toBriefItemUi() },
                            favoriteIds = favorites.map { it.id }.toSet(),
                        )
                    }
                }
            }
            refreshPermissionState()
            loadLocalCache()
            refresh()
        }
    }

    /** 每次 Activity onResume 调用：重新检查权限并重新注册闹钟（便于从系统设置页返回后生效）。 */
    fun onResume() {
        _state.update { it.copy(today = BeijingDate.today()) }
        refreshPermissionState()
    }

    private fun refreshPermissionState() {
        val schedule = runCatching { scheduler.scheduleNext() }.getOrNull()
        val exact = runCatching { scheduler.canScheduleExact() }.getOrDefault(true)
        val notifications = runCatching { NotificationHelper.canPost(app) }.getOrDefault(true)
        _state.update {
            it.copy(
                reminder = schedule,
                exactAllowed = exact,
                notificationsGranted = notifications,
            )
        }
    }

    private suspend fun loadLocalCache() {
        val current = withContext(Dispatchers.IO) { repository.loadCurrent() }
        val history = withContext(Dispatchers.IO) { repository.historyEntries() }
        _state.update {
            it.copy(
                current = current?.toIssueUi(),
                history = history.map { entry -> HistoryDateUi(entry.date, entry.cached) },
            )
        }
    }

    fun refresh() {
        if (_state.value.loading) return
        val sourceSettings = _state.value.settings
        viewModelScope.launch {
            _state.update { it.copy(loading = true, message = null, today = BeijingDate.today()) }
            if (sourceSettings.sourceMode == SourceMode.CUSTOM) {
                val error = EndpointBuilder.customUrlError(sourceSettings.customUrl)
                if (error != null) {
                    _state.update {
                        it.copy(
                            loading = false,
                            customUrlError = error,
                            message = "自定义地址无效：$error",
                            messageIsError = true,
                        )
                    }
                    return@launch
                }
            }

            val outcome = withContext(Dispatchers.IO) {
                repository.refreshLatest(sourceSettings.sourceMode, sourceSettings.customUrl)
            }
            val current = withContext(Dispatchers.IO) { repository.loadCurrent() }
            val history = withContext(Dispatchers.IO) { repository.historyEntries() }
            _state.update {
                it.copy(
                    loading = false,
                    current = current?.toIssueUi(),
                    history = history.map { entry -> HistoryDateUi(entry.date, entry.cached) },
                    message = outcome.message,
                    messageIsError = outcome.isError,
                    today = BeijingDate.today(),
                )
            }

            if (outcome.remoteAvailable) {
                // 最佳努力同步历史目录；失败不覆盖主刷新结果，由历史页单独提示。
                val indexOutcome = withContext(Dispatchers.IO) {
                    repository.refreshIndex(sourceSettings.sourceMode, sourceSettings.customUrl)
                }
                val newHistory = withContext(Dispatchers.IO) { repository.historyEntries() }
                _state.update {
                    it.copy(
                        history = newHistory.map { entry -> HistoryDateUi(entry.date, entry.cached) },
                        indexError = indexOutcome.error,
                    )
                }
            }
        }
    }

    fun refreshHistoryIndex() {
        if (_state.value.refreshingHistory) return
        val sourceSettings = _state.value.settings
        viewModelScope.launch {
            _state.update { it.copy(refreshingHistory = true, message = null) }
            val indexOutcome = withContext(Dispatchers.IO) {
                repository.refreshIndex(sourceSettings.sourceMode, sourceSettings.customUrl)
            }
            val history = withContext(Dispatchers.IO) { repository.historyEntries() }
            _state.update {
                it.copy(
                    refreshingHistory = false,
                    history = history.map { entry -> HistoryDateUi(entry.date, entry.cached) },
                    indexError = indexOutcome.error,
                    message = indexOutcome.error?.let { error -> "历史目录同步失败：$error" },
                    messageIsError = indexOutcome.error != null,
                )
            }
        }
    }

    fun selectTab(tab: AppTab) {
        _state.update { it.copy(tab = tab) }
    }

    fun openHistory(date: String) {
        if (_state.value.historyLoadingDate != null) return
        val sourceSettings = _state.value.settings
        viewModelScope.launch {
            _state.update { it.copy(historyLoadingDate = date, message = null) }
            val result = withContext(Dispatchers.IO) {
                repository.loadHistoryIssue(date, sourceSettings.sourceMode, sourceSettings.customUrl)
            }
            val brief = result.brief
            if (brief != null) {
                val history = withContext(Dispatchers.IO) { repository.historyEntries() }
                _state.update {
                    it.copy(
                        historyLoadingDate = null,
                        historyDetail = brief.toIssueUi(),
                        history = history.map { entry -> HistoryDateUi(entry.date, entry.cached) },
                    )
                }
            } else {
                _state.update {
                    it.copy(
                        historyLoadingDate = null,
                        message = result.error ?: "加载历史简报失败",
                        messageIsError = true,
                    )
                }
            }
        }
    }

    fun closeHistoryDetail() {
        _state.update { it.copy(historyDetail = null) }
    }

    fun openSearch() {
        searchJob?.cancel()
        _state.update {
            it.copy(
                searchOpen = true,
                searchQuery = "",
                searchResults = emptyList(),
                searching = false,
                detailItem = null,
            )
        }
    }

    fun closeSearch() {
        searchJob?.cancel()
        _state.update {
            it.copy(searchOpen = false, searchQuery = "", searchResults = emptyList(), searching = false)
        }
    }

    fun onSearchQueryChange(raw: String) {
        val query = raw.take(80)
        searchJob?.cancel()
        if (query.isBlank()) {
            _state.update { it.copy(searchQuery = query, searchResults = emptyList(), searching = false) }
            return
        }
        _state.update { it.copy(searchQuery = query, searching = true) }
        searchJob = viewModelScope.launch {
            delay(250)
            val results = withContext(Dispatchers.IO) { repository.search(query) }
            if (_state.value.searchOpen && _state.value.searchQuery == query) {
                _state.update { it.copy(searchResults = results, searching = false) }
            }
        }
    }

    fun openDetail(item: BriefItemUi) {
        _state.update { it.copy(detailItem = item) }
    }

    fun closeDetail() {
        _state.update { it.copy(detailItem = null) }
    }

    fun toggleFavorite(item: BriefItemUi) {
        viewModelScope.launch {
            val isNowFavorite = withContext(Dispatchers.IO) { repository.toggleFavorite(item) }
            _state.update { current ->
                current.copy(
                    favoriteIds = if (isNowFavorite) {
                        current.favoriteIds + item.id
                    } else {
                        current.favoriteIds - item.id
                    },
                )
            }
        }
    }

    fun selectSourceMode(mode: SourceMode) {
        settings.setSourceMode(mode)
        val updated = _state.value.settings.copy(sourceMode = mode)
        _state.update { it.copy(settings = updated, customUrlError = null) }
        if (mode != SourceMode.CUSTOM || EndpointBuilder.customUrlError(updated.customUrl) == null) {
            refresh()
        }
    }

    fun saveCustomUrl(raw: String) {
        val error = EndpointBuilder.customUrlError(raw)
        if (error != null) {
            _state.update { it.copy(customUrlError = error) }
            return
        }
        val url = raw.trim()
        settings.setCustomUrl(url)
        settings.setSourceMode(SourceMode.CUSTOM)
        _state.update {
            it.copy(
                customUrlError = null,
                settings = it.settings.copy(customUrl = url, sourceMode = SourceMode.CUSTOM),
            )
        }
        refresh()
    }

    fun clearCustomUrlError() {
        _state.update { it.copy(customUrlError = null) }
    }

    fun setReminderEnabled(enabled: Boolean) {
        settings.setNotifyEnabled(enabled)
        _state.update { it.copy(settings = it.settings.copy(notifyEnabled = enabled)) }
        refreshPermissionState()
    }

    fun setReminderTime(hour: Int, minute: Int) {
        settings.setNotifyTime(hour, minute)
        _state.update {
            it.copy(settings = it.settings.copy(notifyHour = hour, notifyMinute = minute))
        }
        refreshPermissionState()
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    private fun LoadedBrief.toIssueUi(): IssueUi = IssueUi(
        issue = issue,
        sourceLabel = sourceLabel,
        stale = stale,
        fetchedAt = fetchedAt,
    )

    private fun FavoriteEntity.toBriefItemUi(): BriefItemUi = BriefItemUi(
        id = id,
        title = title,
        summary = summary,
        category = category,
        source = source,
        sourceId = sourceId,
        url = url,
        publishedAt = publishedAt,
        briefDate = briefDate,
        isFavorite = true,
    )

    class Factory(private val app: Application) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val container = (app as BriefApp).container
            return BriefViewModel(app, container.repository, container.settings, container.scheduler) as T
        }
    }
}
