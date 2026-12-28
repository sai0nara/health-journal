package com.example.healthjournal.wear.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        WearBindingStateEntity::class,
        WearJournalEntryEntity::class,
        WearEntryTagCrossRef::class,
        WearWaterLogEntity::class,
        WearWorkoutSessionEntity::class,
        WearWorkoutPresetEntity::class,
        OutboundMutationEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class WearDatabase : RoomDatabase() {
    abstract fun wearCacheDao(): WearCacheDao
    abstract fun outboundMutationDao(): OutboundMutationDao

    companion object {
        @Volatile
        private var INSTANCE: WearDatabase? = null

        fun getDatabase(context: Context): WearDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WearDatabase::class.java,
                    "wear_journal_database"
                ).build().also { INSTANCE = it }
            }
    }
}
