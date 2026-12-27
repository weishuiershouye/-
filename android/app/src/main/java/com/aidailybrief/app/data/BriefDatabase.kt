package com.aidailybrief.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        IssueEntity::class,
        BriefItemEntity::class,
        FavoriteEntity::class,
        HistoryIndexEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class BriefDatabase : RoomDatabase() {
    abstract fun briefDao(): BriefDao

    companion object {
        @Volatile
        private var instance: BriefDatabase? = null

        fun get(context: Context): BriefDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    BriefDatabase::class.java,
                    "ai_daily_brief.db",
                ).build().also { instance = it }
            }
    }
}
