package com.example.healthjournal.wear.surfaces

import android.content.Context
import com.example.healthjournal.core.domain.CoreHydrationValidation
import com.example.healthjournal.wear.data.local.WearDatabase
import java.time.ZoneId

/** Loads the latest cached summary for Tile and Complication services, degrading safely on error. */
object WearSurfaceSnapshotLoader {
    suspend fun load(
        context: Context,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): TodaySurfaceSummary = runCatching {
        val db = WearDatabase.getDatabase(context.applicationContext)
        val cache = db.wearCacheDao()
        val binding = cache.getBindingState() ?: return@runCatching WearSurfaceDataFormatter.emptyUnpairedSummary()
        val today = CoreHydrationValidation.captureLocalDate(nowMs, zoneId)
        val waterLogs = cache.getActiveWaterLogsForDate(binding.boundProfileId, today)
        val (weekStart, weekEnd) = WearSurfaceDataFormatter.isoWeekBoundsMs(nowMs, zoneId)
        val completedWorkouts = cache.getCompletedWorkoutCountInRange(binding.boundProfileId, weekStart, weekEnd)
        val journals = cache.getAllJournalEntries(binding.boundProfileId)
        WearSurfaceDataFormatter.buildSummary(
            binding = binding,
            todayWaterLogs = waterLogs,
            weekCompletedWorkouts = completedWorkouts,
            journalEntries = journals,
            todayLocalDate = today,
            zoneId = zoneId
        )
    }.getOrElse { WearSurfaceDataFormatter.emptyUnpairedSummary() }
}
