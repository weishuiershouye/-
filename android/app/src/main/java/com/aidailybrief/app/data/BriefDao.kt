package com.aidailybrief.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
abstract class BriefDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsertIssue(issue: IssueEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertItems(items: List<BriefItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsertFavorite(favorite: FavoriteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsertHistoryIndex(entries: List<HistoryIndexEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertHistoryIndex(entry: HistoryIndexEntity)

    @Query("DELETE FROM brief_items WHERE briefDate = :date")
    abstract suspend fun deleteItemsForDate(date: String)

    @Query("DELETE FROM history_index")
    abstract suspend fun clearHistoryIndex()

    @Query("DELETE FROM favorites WHERE id = :id")
    abstract suspend fun deleteFavorite(id: String)

    @Transaction
    open suspend fun replaceIssue(issue: IssueEntity, items: List<BriefItemEntity>) {
        deleteItemsForDate(issue.date)
        upsertIssue(issue)
        insertItems(items)
    }

    @Transaction
    open suspend fun replaceHistoryIndex(entries: List<HistoryIndexEntity>) {
        clearHistoryIndex()
        upsertHistoryIndex(entries)
    }

    @Query("SELECT * FROM issues WHERE date = :date LIMIT 1")
    abstract suspend fun issue(date: String): IssueEntity?

    @Query("SELECT * FROM brief_items WHERE briefDate = :date ORDER BY rank ASC")
    abstract suspend fun itemsForDate(date: String): List<BriefItemEntity>

    @Query("SELECT * FROM issues ORDER BY date DESC")
    abstract suspend fun allIssues(): List<IssueEntity>

    @Query("SELECT date FROM issues ORDER BY date DESC")
    abstract suspend fun cachedIssueDates(): List<String>

    @Query("SELECT MAX(date) FROM issues")
    abstract suspend fun newestIssueDate(): String?

    @Query("SELECT * FROM favorites ORDER BY savedAt DESC")
    abstract fun observeFavorites(): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorites WHERE id = :id LIMIT 1")
    abstract suspend fun favorite(id: String): FavoriteEntity?

    @Query("SELECT id FROM favorites")
    abstract suspend fun favoriteIds(): List<String>

    @Query("SELECT * FROM history_index ORDER BY date DESC")
    abstract suspend fun historyIndex(): List<HistoryIndexEntity>

    // 调用方需先用 escapeLike 转义 %、_ 与反斜杠，并以 ESCAPE '\' 声明转义符。
    @Query(
        """
        SELECT * FROM brief_items
        WHERE title LIKE '%' || :pattern || '%' ESCAPE '\'
           OR summary LIKE '%' || :pattern || '%' ESCAPE '\'
           OR source LIKE '%' || :pattern || '%' ESCAPE '\'
           OR category LIKE '%' || :pattern || '%' ESCAPE '\'
        ORDER BY briefDate DESC, rank ASC
        LIMIT 200
        """
    )
    abstract suspend fun searchItems(pattern: String): List<BriefItemEntity>

    @Query(
        """
        SELECT * FROM favorites
        WHERE title LIKE '%' || :pattern || '%' ESCAPE '\'
           OR summary LIKE '%' || :pattern || '%' ESCAPE '\'
           OR source LIKE '%' || :pattern || '%' ESCAPE '\'
           OR category LIKE '%' || :pattern || '%' ESCAPE '\'
        ORDER BY savedAt DESC
        LIMIT 200
        """
    )
    abstract suspend fun searchFavorites(pattern: String): List<FavoriteEntity>
}
