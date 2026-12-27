package com.aidailybrief.app.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "issues")
data class IssueEntity(
    @PrimaryKey val date: String,
    val generatedAt: String,
    val timezone: String,
    val model: String,
    /** 实际取到数据的地址名称，如 GitHub Raw / jsDelivr / 自定义地址。 */
    val sourceLabel: String,
    /** 该期是从旧镜像取得的（数据日期早于北京时间今天）。 */
    val stale: Boolean,
    val fetchedAt: Long,
)

@Entity(
    tableName = "brief_items",
    primaryKeys = ["briefDate", "id"],
    foreignKeys = [
        ForeignKey(
            entity = IssueEntity::class,
            parentColumns = ["date"],
            childColumns = ["briefDate"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("briefDate"), Index("id")],
)
data class BriefItemEntity(
    val briefDate: String,
    val id: String,
    val title: String,
    val summary: String,
    val category: String,
    val source: String,
    val sourceId: String,
    val url: String,
    val publishedAt: String?,
    val rank: Int,
)

/** 收藏保存条目快照，原简报被新一期替换后仍可离线阅读。 */
@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val id: String,
    val title: String,
    val summary: String,
    val category: String,
    val source: String,
    val sourceId: String,
    val url: String,
    val publishedAt: String?,
    val briefDate: String,
    val savedAt: Long,
)

@Entity(tableName = "history_index")
data class HistoryIndexEntity(
    @PrimaryKey val date: String,
    val listedAt: Long,
)
