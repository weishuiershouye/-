package com.aidailybrief.app.data

import com.aidailybrief.app.network.BriefNetwork
import com.aidailybrief.app.network.DataEndpoint
import com.aidailybrief.app.network.SourceMode
import kotlinx.coroutines.flow.Flow

data class BriefItemUi(
    val id: String,
    val title: String,
    val summary: String,
    val category: String,
    val source: String,
    val sourceId: String,
    val url: String,
    val publishedAt: String?,
    val briefDate: String,
    val isFavorite: Boolean = false,
)

data class LoadedBrief(
    val issue: BriefIssue,
    val sourceLabel: String,
    val stale: Boolean,
    val fetchedAt: Long,
)

data class HistoryEntry(
    val date: String,
    val cached: Boolean,
)

data class RefreshOutcome(
    val usedDate: String?,
    val sourceLabel: String?,
    val stale: Boolean,
    val message: String?,
    val isError: Boolean,
    /** true 表示本次确实从某个远程地址拿到了数据（全新或旧缓存）。 */
    val remoteAvailable: Boolean,
    /** true 表示界面当前展示的数据被本次刷新更新或确认。 */
    val updated: Boolean,
)

data class IndexOutcome(
    val count: Int,
    val error: String?,
)

data class HistoryLoadResult(
    val brief: LoadedBrief?,
    val error: String?,
)

class BriefRepository(
    private val dao: BriefDao,
    private val settings: SettingsStore,
    private val network: BriefNetwork,
    private val endpointProvider: (SourceMode, String) -> List<DataEndpoint>,
) {
    fun favoritesFlow(): Flow<List<FavoriteEntity>> = dao.observeFavorites()

    suspend fun currentCachedDate(): String? {
        val stored = settings.load().currentDate
        if (stored != null && dao.issue(stored) != null) return stored
        return dao.newestIssueDate()
    }

    suspend fun loadCurrent(): LoadedBrief? {
        val stored = settings.load().currentDate
        val date = currentCachedDate() ?: return null
        if (stored != date) settings.setCurrentDate(date)
        return readIssue(date)
    }

    suspend fun refreshLatest(mode: SourceMode, customUrl: String): RefreshOutcome {
        val endpoints = endpointProvider(mode, customUrl)
        val today = com.aidailybrief.app.util.BeijingDate.today()
        return when (val result = network.fetchLatest(endpoints, today)) {
            is BriefNetwork.LatestResult.Fresh -> {
                cacheIssue(result.issue, result.sourceLabel, stale = false, fetchedAt = System.currentTimeMillis())
                settings.setCurrentDate(result.issue.date)
                RefreshOutcome(
                    usedDate = result.issue.date,
                    sourceLabel = result.sourceLabel,
                    stale = false,
                    message = null,
                    isError = false,
                    remoteAvailable = true,
                    updated = true,
                )
            }

            is BriefNetwork.LatestResult.Stale -> {
                val cachedDate = currentCachedDate()
                val cached = cachedDate?.let { dao.issue(it) }
                val staleDate = result.issue.date
                if (cached != null && cachedDate != null && cachedDate > staleDate) {
                    // 远端镜像比本地已有缓存更旧：绝不降级覆盖。
                    RefreshOutcome(
                        usedDate = cachedDate,
                        sourceLabel = cached.sourceLabel,
                        stale = cached.stale,
                        message = "远端数据仍是旧版本（最新为 $staleDate），已保留本地较新的 $cachedDate 一期。",
                        isError = false,
                        remoteAvailable = true,
                        updated = false,
                    )
                } else {
                    cacheIssue(result.issue, result.sourceLabel, stale = true, fetchedAt = System.currentTimeMillis())
                    settings.setCurrentDate(staleDate)
                    RefreshOutcome(
                        usedDate = staleDate,
                        sourceLabel = result.sourceLabel,
                        stale = true,
                        message = "今日最新数据尚未同步，当前展示的是最新可取到的 $staleDate 一期简报。",
                        isError = false,
                        remoteAvailable = true,
                        updated = true,
                    )
                }
            }

            is BriefNetwork.LatestResult.Failed -> {
                val cachedDate = currentCachedDate()
                val cached = cachedDate?.let { dao.issue(it) }
                val reason = result.errors.joinToString("；").take(400)
                val message = if (cached != null) {
                    "刷新失败，继续显示本地缓存（数据日期 $cachedDate）。原因：$reason"
                } else {
                    "刷新失败：$reason"
                }
                RefreshOutcome(
                    usedDate = cachedDate,
                    sourceLabel = cached?.sourceLabel,
                    stale = cached?.stale ?: false,
                    message = message,
                    isError = true,
                    remoteAvailable = false,
                    updated = false,
                )
            }
        }
    }

    suspend fun refreshIndex(mode: SourceMode, customUrl: String): IndexOutcome {
        val endpoints = endpointProvider(mode, customUrl)
        return when (val result = network.fetchIndex(endpoints)) {
            is BriefNetwork.SimpleResult.Success -> {
                val now = System.currentTimeMillis()
                dao.replaceHistoryIndex(result.data.dates.map { HistoryIndexEntity(it, now) })
                IndexOutcome(result.data.dates.size, null)
            }

            is BriefNetwork.SimpleResult.Failure -> IndexOutcome(0, result.errors.joinToString("；").take(400))
        }
    }

    /** 本地已缓存的历史日期 + 远端 index 列出的日期，合并去重并倒序。 */
    suspend fun historyEntries(): List<HistoryEntry> {
        val cachedDates = dao.cachedIssueDates().toSet()
        val indexedDates = dao.historyIndex().map { it.date }
        return (cachedDates + indexedDates).sortedDescending().map { date ->
            HistoryEntry(date, cached = date in cachedDates)
        }
    }

    suspend fun loadHistoryIssue(date: String, mode: SourceMode, customUrl: String): HistoryLoadResult {
        if (!BriefValidator.isValidDate(date)) return HistoryLoadResult(null, "历史日期格式不正确：$date")
        val cached = readIssue(date)
        if (cached != null) return HistoryLoadResult(cached, null)
        val endpoints = endpointProvider(mode, customUrl)
        return when (val result = network.fetchArchive(endpoints, date)) {
            is BriefNetwork.SimpleResult.Success -> {
                cacheIssue(result.data, result.sourceLabel, stale = false, fetchedAt = System.currentTimeMillis())
                HistoryLoadResult(readIssue(date), null)
            }

            is BriefNetwork.SimpleResult.Failure -> HistoryLoadResult(
                null,
                "加载 $date 的历史简报失败：${result.errors.joinToString("；").take(400)}",
            )
        }
    }

    suspend fun search(rawQuery: String): List<BriefItemUi> {
        val query = rawQuery.trim()
        if (query.isEmpty()) return emptyList()
        val pattern = escapeLike(query)
        val favoriteIds = dao.favoriteIds().toSet()
        val favoriteMatches = dao.searchFavorites(pattern)
        val merged = LinkedHashMap<String, BriefItemUi>()
        dao.searchItems(pattern).forEach { entity ->
            if (!merged.containsKey(entity.id)) {
                merged[entity.id] = entity.toUi(isFavorite = entity.id in favoriteIds)
            }
        }
        favoriteMatches.forEach { favorite ->
            if (!merged.containsKey(favorite.id)) {
                merged[favorite.id] = favorite.toUi()
            }
        }
        return merged.values.take(200)
    }

    suspend fun toggleFavorite(item: BriefItemUi): Boolean {
        val existing = dao.favorite(item.id)
        if (existing != null) {
            dao.deleteFavorite(item.id)
            return false
        }
        dao.upsertFavorite(
            FavoriteEntity(
                id = item.id,
                title = item.title,
                summary = item.summary,
                category = item.category,
                source = item.source,
                sourceId = item.sourceId,
                url = item.url,
                publishedAt = item.publishedAt,
                briefDate = item.briefDate,
                savedAt = System.currentTimeMillis(),
            )
        )
        return true
    }

    private suspend fun readIssue(date: String): LoadedBrief? {
        val issueEntity = dao.issue(date) ?: return null
        val items = dao.itemsForDate(date).map { entity ->
            BriefItem(
                id = entity.id,
                title = entity.title,
                summary = entity.summary,
                category = entity.category,
                source = entity.source,
                sourceId = entity.sourceId,
                url = entity.url,
                publishedAt = entity.publishedAt,
                briefDate = entity.briefDate,
            )
        }
        return LoadedBrief(
            issue = BriefIssue(
                date = issueEntity.date,
                generatedAt = issueEntity.generatedAt,
                timezone = issueEntity.timezone,
                model = issueEntity.model,
                items = items,
            ),
            sourceLabel = issueEntity.sourceLabel,
            stale = issueEntity.stale,
            fetchedAt = issueEntity.fetchedAt,
        )
    }

    private suspend fun cacheIssue(issue: BriefIssue, sourceLabel: String, stale: Boolean, fetchedAt: Long) {
        val issueEntity = IssueEntity(
            date = issue.date,
            generatedAt = issue.generatedAt,
            timezone = issue.timezone,
            model = issue.model,
            sourceLabel = sourceLabel,
            stale = stale,
            fetchedAt = fetchedAt,
        )
        val itemEntities = issue.items.mapIndexed { index, item ->
            BriefItemEntity(
                briefDate = issue.date,
                id = item.id,
                title = item.title,
                summary = item.summary,
                category = item.category,
                source = item.source,
                sourceId = item.sourceId,
                url = item.url,
                publishedAt = item.publishedAt,
                rank = index,
            )
        }
        dao.replaceIssue(issueEntity, itemEntities)
    }

    companion object {
        /** SQLite LIKE 转义：\ 最先处理，随后 % 与 _。 */
        fun escapeLike(raw: String): String = raw
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")
    }
}

private fun BriefItemEntity.toUi(isFavorite: Boolean): BriefItemUi = BriefItemUi(
    id = id,
    title = title,
    summary = summary,
    category = category,
    source = source,
    sourceId = sourceId,
    url = url,
    publishedAt = publishedAt,
    briefDate = briefDate,
    isFavorite = isFavorite,
)

private fun FavoriteEntity.toUi(): BriefItemUi = BriefItemUi(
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
