package com.example.healthjournal.wear.surfaces

import android.content.ComponentName
import android.content.Context
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester

/**
 * Triggers immediate OS refresh of the Today Summary Tile and both Watch Face Complications
 * after any local mutation or inbound phone snapshot/CACHE_RESET (`<= 2 s` SLA).
 */
class AndroidWearSurfaceRefreshDispatcher(context: Context) : WearSurfaceRefreshDispatcher {
    private val appContext = context.applicationContext

    override fun requestRefresh() {
        runCatching {
            TileService.getUpdater(appContext).requestUpdate(TodaySummaryTileService::class.java)
        }
        runCatching {
            ComplicationDataSourceUpdateRequester
                .create(appContext, ComponentName(appContext, HydrationComplicationService::class.java))
                .requestUpdateAll()
        }
        runCatching {
            ComplicationDataSourceUpdateRequester
                .create(appContext, ComponentName(appContext, WeeklyWorkoutsComplicationService::class.java))
                .requestUpdateAll()
        }
    }
}
