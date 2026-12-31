package com.example.healthjournal.wear.surfaces

import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.example.healthjournal.wear.R
import com.example.healthjournal.wear.WearMainActivity
import com.example.healthjournal.wear.navigation.WearRoutes
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Vendor-neutral Wear OS Today Summary Tile (`FR-12`) rendering hydration, weekly workouts,
 * latest vital, and three `>= 48x48 dp` quick-launch targets on a pure `#000000` OLED surface.
 */
class TodaySummaryTileService : TileService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onTileRequest(
        requestParams: RequestBuilders.TileRequest
    ): ListenableFuture<TileBuilders.Tile> {
        val future = SimpleListenableFuture<TileBuilders.Tile>()
        serviceScope.launch {
            val summary = WearSurfaceSnapshotLoader.load(applicationContext)
            val root = if (!summary.isPaired) buildUnpairedLayout() else buildSummaryLayout(summary)
            val tile = TileBuilders.Tile.Builder()
                .setResourcesVersion(RESOURCES_VERSION)
                .setFreshnessIntervalMillis(WearSurfaceDataFormatter.TILE_FRESHNESS_INTERVAL_MS)
                .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(root))
                .build()
            future.complete(tile)
        }
        return future
    }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest
    ): ListenableFuture<ResourceBuilders.Resources> =
        SimpleListenableFuture<ResourceBuilders.Resources>().apply {
            complete(
                ResourceBuilders.Resources.Builder()
                    .setVersion(RESOURCES_VERSION)
                    .build()
            )
        }

    private class SimpleListenableFuture<T> : ListenableFuture<T> {
        private val delegate = CompletableFuture<T>()
        fun complete(value: T) {
            delegate.complete(value)
        }
        override fun addListener(listener: Runnable, executor: Executor) {
            delegate.whenComplete { _, _ -> executor.execute(listener) }
        }
        override fun cancel(mayInterruptIfRunning: Boolean): Boolean = delegate.cancel(mayInterruptIfRunning)
        override fun isCancelled(): Boolean = delegate.isCancelled
        override fun isDone(): Boolean = delegate.isDone
        override fun get(): T = delegate.get()
        override fun get(timeout: Long, unit: TimeUnit): T = delegate.get(timeout, unit)
    }

    private fun buildUnpairedLayout(): LayoutElementBuilders.LayoutElement {
        val label = getString(R.string.wear_tile_open_phone)
        val openHome = buildLaunchClickable(WearSurfaceDataFormatter.SELECTOR_TILE_OPEN_PHONE, WearRoutes.HOME)
        return blackRootColumn()
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setBackground(blackBackground())
                    .setClickable(openHome)
                    .build()
            )
            .addContent(text(getString(R.string.wear_tile_label), 14f, COLOR_SKY, bold = true))
            .addContent(spacer(6f))
            .addContent(text(label, 12f, COLOR_WHITE, maxLines = 3))
            .build()
    }

    private fun buildSummaryLayout(summary: TodaySurfaceSummary): LayoutElementBuilders.LayoutElement {
        val vitalLine = "${getString(R.string.wear_tile_vital_prefix)}: ${summary.latestVitalText}"
        return blackRootColumn()
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setBackground(blackBackground())
                    .build()
            )
            .addContent(text(getString(R.string.wear_tile_label), 13f, COLOR_SKY, bold = true))
            .addContent(spacer(4f))
            .addContent(text(summary.hydrationText, 12f, COLOR_EMERALD))
            .addContent(text(summary.workoutsText, 12f, COLOR_CORAL))
            .addContent(text(vitalLine, 11f, COLOR_MUTED))
            .addContent(spacer(8f))
            .addContent(
                LayoutElementBuilders.Row.Builder()
                    .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                    .addContent(
                        actionChip(
                            WearSurfaceDataFormatter.SELECTOR_TILE_WATER,
                            getString(R.string.wear_nav_water),
                            WearRoutes.WATER,
                            COLOR_EMERALD
                        )
                    )
                    .addContent(hSpacer(4f))
                    .addContent(
                        actionChip(
                            WearSurfaceDataFormatter.SELECTOR_TILE_WORKOUTS,
                            getString(R.string.wear_nav_workouts),
                            WearRoutes.WORKOUTS,
                            COLOR_CORAL
                        )
                    )
                    .addContent(hSpacer(4f))
                    .addContent(
                        actionChip(
                            WearSurfaceDataFormatter.SELECTOR_TILE_VITALS,
                            getString(R.string.wear_nav_vitals),
                            WearRoutes.VITALS,
                            COLOR_SKY
                        )
                    )
                    .build()
            )
            .build()
    }

    private fun blackRootColumn(): LayoutElementBuilders.Column.Builder =
        LayoutElementBuilders.Column.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)

    private fun blackBackground(): ModifiersBuilders.Background =
        ModifiersBuilders.Background.Builder()
            .setColor(ColorBuilders.argb(COLOR_BLACK))
            .build()

    private fun actionChip(id: String, label: String, route: String, accentColor: Int): LayoutElementBuilders.LayoutElement =
        LayoutElementBuilders.Box.Builder()
            .setWidth(DimensionBuilders.dp(56f))
            .setHeight(DimensionBuilders.dp(48f))
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setBackground(
                        ModifiersBuilders.Background.Builder()
                            .setColor(ColorBuilders.argb(COLOR_SURFACE))
                            .setCorner(
                                ModifiersBuilders.Corner.Builder()
                                    .setRadius(DimensionBuilders.dp(12f))
                                    .build()
                            )
                            .build()
                    )
                    .setClickable(buildLaunchClickable(id, route))
                    .build()
            )
            .addContent(text(label, 10f, accentColor, bold = true))
            .build()

    private fun buildLaunchClickable(id: String, route: String): ModifiersBuilders.Clickable {
        val action = ActionBuilders.LaunchAction.Builder()
            .setAndroidActivity(
                ActionBuilders.AndroidActivity.Builder()
                    .setPackageName(packageName)
                    .setClassName(WearMainActivity::class.java.name)
                    .addKeyToExtraMapping(
                        WearRoutes.EXTRA_START_DESTINATION,
                        ActionBuilders.AndroidStringExtra.Builder().setValue(route).build()
                    )
                    .build()
            )
            .build()
        return ModifiersBuilders.Clickable.Builder()
            .setId(id)
            .setOnClick(action)
            .setMinimumClickableWidth(DimensionBuilders.dp(WearSurfaceDataFormatter.MIN_SURFACE_TAP_TARGET_DP))
            .setMinimumClickableHeight(DimensionBuilders.dp(WearSurfaceDataFormatter.MIN_SURFACE_TAP_TARGET_DP))
            .build()
    }

    private fun text(
        value: String,
        sizeSp: Float,
        colorArgb: Int,
        bold: Boolean = false,
        maxLines: Int = 1
    ): LayoutElementBuilders.Text =
        LayoutElementBuilders.Text.Builder()
            .setText(value)
            .setMaxLines(maxLines)
            .setOverflow(LayoutElementBuilders.TEXT_OVERFLOW_ELLIPSIZE_END)
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder()
                    .setSize(DimensionBuilders.sp(sizeSp))
                    .setColor(ColorBuilders.argb(colorArgb))
                    .setWeight(
                        if (bold) LayoutElementBuilders.FONT_WEIGHT_BOLD else LayoutElementBuilders.FONT_WEIGHT_NORMAL
                    )
                    .build()
            )
            .build()

    private fun spacer(heightDp: Float): LayoutElementBuilders.Spacer =
        LayoutElementBuilders.Spacer.Builder()
            .setHeight(DimensionBuilders.dp(heightDp))
            .build()

    private fun hSpacer(widthDp: Float): LayoutElementBuilders.Spacer =
        LayoutElementBuilders.Spacer.Builder()
            .setWidth(DimensionBuilders.dp(widthDp))
            .build()

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val RESOURCES_VERSION = "1"
        private const val COLOR_BLACK = 0xFF000000.toInt()
        private const val COLOR_SURFACE = 0xFF1A1C1E.toInt()
        private const val COLOR_WHITE = 0xFFFFFFFF.toInt()
        private const val COLOR_MUTED = 0xFFB8C0CC.toInt()
        private const val COLOR_EMERALD = 0xFF34D399.toInt()
        private const val COLOR_CORAL = 0xFFFF6B6B.toInt()
        private const val COLOR_SKY = 0xFF38BDF8.toInt()
    }
}
