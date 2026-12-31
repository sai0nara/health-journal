package com.example.healthjournal.wear.surfaces

import android.content.Context
import com.example.healthjournal.wear.data.local.WearBindingStateEntity
import com.example.healthjournal.wear.data.local.WearDatabase
import com.example.healthjournal.wear.data.local.WearJournalEntryEntity
import com.example.healthjournal.wear.data.local.WearWaterLogEntity
import java.time.ZoneId

/** Loads the latest cached summary for Tile and Complication services, degrading safely on error. */
object WearSurfaceSnapshotLoader {
    suspend fun load(
        context: Context,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): TodaySurfaceSummary {
        val dataSource = object : WearSurfaceDataSource {
            private val cache by lazy { WearDatabase.getDatabase(context.applicationContext).wearCacheDao() }

            override suspend fun getBindingState(): WearBindingStateEntity? = cache.getBindingState()

            override suspend fun getActiveWaterLogsForDate(
                profileId: String,
                localDate: String
            ): List<WearWaterLogEntity> = cache.getActiveWaterLogsForDate(profileId, localDate)

            override suspend fun getCompletedWorkoutCountInRange(
                profileId: String,
                startMs: Long,
                endMs: Long
            ): Int = cache.getCompletedWorkoutCountInRange(profileId, startMs, endMs)

            override suspend fun getAllJournalEntries(profileId: String): List<WearJournalEntryEntity> =
                cache.getAllJournalEntries(profileId)
        }
        return WearSurfaceSnapshotResolver.load(dataSource = dataSource, nowMs = nowMs, zoneId = zoneId)
    }
}
