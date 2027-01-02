package com.example.healthjournal.wear.surfaces

import com.example.healthjournal.core.domain.CoreHydrationValidation
import com.example.healthjournal.core.domain.CoreUnitConverter
import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.wear.data.local.WearBindingStateEntity
import com.example.healthjournal.wear.data.local.WearJournalEntryEntity
import com.example.healthjournal.wear.data.local.WearWaterLogEntity
import com.example.healthjournal.wear.navigation.WearRoutes
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

/** Pure JVM summary model driving the Wear OS Today Tile and Watch Face Complications. */
data class TodaySurfaceSummary(
    val isPaired: Boolean,
    val unitSystem: CoreUnitSystem,
    val hydrationConsumedMl: Int,
    val hydrationTargetMl: Int,
    val hydrationText: String,
    val hydrationShortText: String,
    val hydrationProgressRatio: Float,
    val workoutsCompleted: Int,
    val workoutsTarget: Int,
    val workoutsText: String,
    val workoutsShortText: String,
    val workoutsProgressRatio: Float,
    val latestVitalText: String
)

/** Abstraction allowing JVM unit tests to assert immediate surface refresh pushes. */
interface WearSurfaceRefreshDispatcher {
    fun requestRefresh()
}

/** Room/storage seam consumed by [WearSurfaceSnapshotResolver] and Android [WearSurfaceSnapshotLoader]. */
interface WearSurfaceDataSource {
    suspend fun getBindingState(): WearBindingStateEntity?
    suspend fun getActiveWaterLogsForDate(profileId: String, localDate: String): List<WearWaterLogEntity>
    suspend fun getCompletedWorkoutCountInRange(profileId: String, startMs: Long, endMs: Long): Int
    suspend fun getAllJournalEntries(profileId: String): List<WearJournalEntryEntity>
}

data class WearSurfaceTapTarget(
    val selectorId: String,
    val destinationRoute: String,
    val minWidthDp: Float = WearSurfaceDataFormatter.MIN_SURFACE_TAP_TARGET_DP,
    val minHeightDp: Float = WearSurfaceDataFormatter.MIN_SURFACE_TAP_TARGET_DP
)

data class WearTileRenderSpec(
    val isPaired: Boolean,
    val rootClickable: WearSurfaceTapTarget?,
    val hydrationText: String?,
    val workoutsText: String?,
    val latestVitalText: String?,
    val actionChips: List<WearSurfaceTapTarget>,
    val freshnessIntervalMs: Long = WearSurfaceDataFormatter.TILE_FRESHNESS_INTERVAL_MS
)

enum class WearSupportedComplicationType {
    SHORT_TEXT,
    RANGED_VALUE
}

data class WearComplicationPayloadSpec(
    val type: WearSupportedComplicationType,
    val shortText: String,
    val rangedValue: Float,
    val rangedMin: Float,
    val rangedMax: Float,
    val destinationRoute: String
)

/**
 * In-memory bound-profile cache serving `R1` `RC4`/`RC5` degradation when a surface read throws.
 * Cleared on `CACHE_RESET` and epoch/profile transitions so prior-profile data never leaks (`T19`).
 * Guarded by a monotonic [mutationGeneration] counter so a stale in-flight read cannot overwrite
 * a newer mutation/tombstone summary (`TC-033`).
 */
object WearSurfaceFallbackCache {
    @Volatile
    private var cachedProfileId: String? = null

    @Volatile
    private var cachedEpoch: Long? = null

    @Volatile
    private var cachedSummary: TodaySurfaceSummary? = null

    @Volatile
    private var mutationGeneration: Long = 0L

    @Synchronized
    fun currentGeneration(): Long = mutationGeneration

    @Synchronized
    fun notifyMutation(): Long {
        mutationGeneration += 1L
        return mutationGeneration
    }

    @Synchronized
    fun recordHealthy(
        profileId: String,
        watchBindingEpoch: Long,
        summary: TodaySurfaceSummary,
        observedGeneration: Long = mutationGeneration
    ): Boolean {
        if (observedGeneration != mutationGeneration) {
            return false
        }
        cachedProfileId = profileId
        cachedEpoch = watchBindingEpoch
        cachedSummary = summary
        return true
    }

    @Synchronized
    fun resolveOnFailure(knownBinding: WearBindingStateEntity?): TodaySurfaceSummary {
        val unitSystem = knownBinding?.unitSystem
            ?.let { raw -> runCatching { CoreUnitSystem.valueOf(raw) }.getOrNull() }
            ?: CoreUnitSystem.METRIC
        val waterTarget = WearSurfaceDataFormatter.sanitizeWaterTargetMl(knownBinding?.dailyWaterTargetMl)
        val workoutTarget = WearSurfaceDataFormatter.sanitizeWeeklyWorkoutTarget(knownBinding?.weeklyWorkoutTarget)

        if (knownBinding != null && knownBinding.lastPhoneSyncAtMs == null) {
            clear()
            return WearSurfaceDataFormatter.emptyUnpairedSummary(unitSystem, waterTarget, workoutTarget)
        }

        val cached = cachedSummary
        if (cached != null && knownBinding != null &&
            cachedProfileId == knownBinding.boundProfileId &&
            cachedEpoch == knownBinding.watchBindingEpoch
        ) {
            return cached
        }
        return if (knownBinding != null && knownBinding.lastPhoneSyncAtMs != null) {
            WearSurfaceDataFormatter.degradedPairedDashSummary(unitSystem, waterTarget, workoutTarget)
        } else {
            WearSurfaceDataFormatter.emptyUnpairedSummary(unitSystem, waterTarget, workoutTarget)
        }
    }

    @Synchronized
    fun clear() {
        mutationGeneration += 1L
        cachedProfileId = null
        cachedEpoch = null
        cachedSummary = null
    }
}

/** Pure JVM loader coordinating reads, generation-fenced caching, and safe degradation (`TC-003`, `TC-007`, `TC-033`). */
object WearSurfaceSnapshotResolver {
    suspend fun load(
        dataSource: WearSurfaceDataSource,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): TodaySurfaceSummary {
        var lastReadBinding: WearBindingStateEntity? = null
        val observedGeneration = WearSurfaceFallbackCache.currentGeneration()
        return runCatching {
            val binding = dataSource.getBindingState()
            lastReadBinding = binding
            if (binding == null) {
                WearSurfaceFallbackCache.clear()
                return@runCatching WearSurfaceDataFormatter.emptyUnpairedSummary()
            }
            val today = CoreHydrationValidation.captureLocalDate(nowMs, zoneId)
            val waterLogs = dataSource.getActiveWaterLogsForDate(binding.boundProfileId, today)
            val (weekStart, weekEnd) = WearSurfaceDataFormatter.isoWeekBoundsMs(nowMs, zoneId)
            val completedWorkouts = dataSource.getCompletedWorkoutCountInRange(binding.boundProfileId, weekStart, weekEnd)
            val journals = dataSource.getAllJournalEntries(binding.boundProfileId)
            val summary = WearSurfaceDataFormatter.buildSummary(
                binding = binding,
                todayWaterLogs = waterLogs,
                weekCompletedWorkouts = completedWorkouts,
                journalEntries = journals,
                todayLocalDate = today,
                zoneId = zoneId
            )
            if (summary.isPaired) {
                WearSurfaceFallbackCache.recordHealthy(
                    profileId = binding.boundProfileId,
                    watchBindingEpoch = binding.watchBindingEpoch,
                    summary = summary,
                    observedGeneration = observedGeneration
                )
            } else {
                WearSurfaceFallbackCache.clear()
            }
            summary
        }.getOrElse { WearSurfaceFallbackCache.resolveOnFailure(lastReadBinding) }
    }
}

object WearSurfaceDataFormatter {
    const val PLACEHOLDER_DASH = "—"
    const val SELECTOR_TILE_OPEN_PHONE = "tile_open_phone"
    const val SELECTOR_TILE_WATER = "tile_water"
    const val SELECTOR_TILE_WORKOUTS = "tile_workouts"
    const val SELECTOR_TILE_VITALS = "tile_vitals"
    const val MIN_SURFACE_TAP_TARGET_DP = 48f
    const val MIN_WATER_TARGET_ML = 1
    const val MAX_WATER_TARGET_ML = 15_000
    const val DEFAULT_WATER_TARGET_ML = 2_000
    const val MIN_WEEKLY_WORKOUT_TARGET = 1
    const val MAX_WEEKLY_WORKOUT_TARGET = 14
    const val DEFAULT_WEEKLY_WORKOUT_TARGET = 4
    /** PRD battery & staleness guardrails (`G38`): periodic Tile refresh in `30..60 min`, configured to `30 min`. */
    const val MIN_TILE_FRESHNESS_INTERVAL_MS = 30L * 60L * 1_000L
    const val MAX_TILE_FRESHNESS_INTERVAL_MS = 60L * 60L * 1_000L
    const val TILE_FRESHNESS_INTERVAL_MS = MIN_TILE_FRESHNESS_INTERVAL_MS

    fun isValidTileFreshnessIntervalMs(intervalMs: Long): Boolean =
        intervalMs in MIN_TILE_FRESHNESS_INTERVAL_MS..MAX_TILE_FRESHNESS_INTERVAL_MS

    fun buildTileRenderSpec(summary: TodaySurfaceSummary): WearTileRenderSpec =
        if (!summary.isPaired) {
            WearTileRenderSpec(
                isPaired = false,
                rootClickable = WearSurfaceTapTarget(SELECTOR_TILE_OPEN_PHONE, WearRoutes.HOME),
                hydrationText = null,
                workoutsText = null,
                latestVitalText = null,
                actionChips = emptyList(),
                freshnessIntervalMs = TILE_FRESHNESS_INTERVAL_MS
            )
        } else {
            WearTileRenderSpec(
                isPaired = true,
                rootClickable = null,
                hydrationText = summary.hydrationText,
                workoutsText = summary.workoutsText,
                latestVitalText = summary.latestVitalText,
                actionChips = listOf(
                    WearSurfaceTapTarget(SELECTOR_TILE_WATER, WearRoutes.WATER),
                    WearSurfaceTapTarget(SELECTOR_TILE_WORKOUTS, WearRoutes.WORKOUTS),
                    WearSurfaceTapTarget(SELECTOR_TILE_VITALS, WearRoutes.VITALS)
                ),
                freshnessIntervalMs = TILE_FRESHNESS_INTERVAL_MS
            )
        }

    fun buildHydrationComplicationSpec(
        summary: TodaySurfaceSummary,
        rawTypeName: String
    ): WearComplicationPayloadSpec? = buildComplicationSpec(
        rawTypeName = rawTypeName,
        isPaired = summary.isPaired,
        shortText = summary.hydrationShortText,
        value = summary.hydrationConsumedMl.toFloat(),
        targetMax = summary.hydrationTargetMl.coerceAtLeast(1).toFloat(),
        pairedRoute = WearRoutes.WATER
    )

    fun buildWeeklyWorkoutsComplicationSpec(
        summary: TodaySurfaceSummary,
        rawTypeName: String
    ): WearComplicationPayloadSpec? = buildComplicationSpec(
        rawTypeName = rawTypeName,
        isPaired = summary.isPaired,
        shortText = summary.workoutsShortText,
        value = summary.workoutsCompleted.toFloat(),
        targetMax = summary.workoutsTarget.coerceAtLeast(1).toFloat(),
        pairedRoute = WearRoutes.WORKOUTS
    )

    private fun buildComplicationSpec(
        rawTypeName: String,
        isPaired: Boolean,
        shortText: String,
        value: Float,
        targetMax: Float,
        pairedRoute: String
    ): WearComplicationPayloadSpec? {
        val supportedType = runCatching { WearSupportedComplicationType.valueOf(rawTypeName) }.getOrNull()
            ?: return null
        val isFallback = !isPaired || shortText == PLACEHOLDER_DASH
        return WearComplicationPayloadSpec(
            type = supportedType,
            shortText = if (isFallback) PLACEHOLDER_DASH else shortText,
            rangedValue = if (isFallback) 0f else value.coerceIn(0f, targetMax),
            rangedMin = 0f,
            rangedMax = if (isFallback) 1f else targetMax,
            destinationRoute = if (isPaired) pairedRoute else WearRoutes.HOME
        )
    }

    fun sanitizeWaterTargetMl(targetMl: Int?): Int =
        targetMl?.takeIf { it in MIN_WATER_TARGET_ML..MAX_WATER_TARGET_ML } ?: DEFAULT_WATER_TARGET_ML

    fun sanitizeWeeklyWorkoutTarget(target: Int?): Int =
        target?.takeIf { it in MIN_WEEKLY_WORKOUT_TARGET..MAX_WEEKLY_WORKOUT_TARGET } ?: DEFAULT_WEEKLY_WORKOUT_TARGET

    fun emptyUnpairedSummary(
        unitSystem: CoreUnitSystem = CoreUnitSystem.METRIC,
        waterTargetMl: Int = DEFAULT_WATER_TARGET_ML,
        workoutTarget: Int = DEFAULT_WEEKLY_WORKOUT_TARGET
    ): TodaySurfaceSummary = TodaySurfaceSummary(
        isPaired = false,
        unitSystem = unitSystem,
        hydrationConsumedMl = 0,
        hydrationTargetMl = sanitizeWaterTargetMl(waterTargetMl),
        hydrationText = PLACEHOLDER_DASH,
        hydrationShortText = PLACEHOLDER_DASH,
        hydrationProgressRatio = 0f,
        workoutsCompleted = 0,
        workoutsTarget = sanitizeWeeklyWorkoutTarget(workoutTarget),
        workoutsText = PLACEHOLDER_DASH,
        workoutsShortText = PLACEHOLDER_DASH,
        workoutsProgressRatio = 0f,
        latestVitalText = PLACEHOLDER_DASH
    )

    fun degradedPairedDashSummary(
        unitSystem: CoreUnitSystem = CoreUnitSystem.METRIC,
        waterTargetMl: Int = DEFAULT_WATER_TARGET_ML,
        workoutTarget: Int = DEFAULT_WEEKLY_WORKOUT_TARGET
    ): TodaySurfaceSummary = emptyUnpairedSummary(unitSystem, waterTargetMl, workoutTarget).copy(isPaired = true)

    /** DST-accurate ISO-8601 week bounds (Monday `00:00:00.000` through Sunday `23:59:59.999` local time). */
    fun isoWeekBoundsMs(nowMs: Long, zoneId: ZoneId): Pair<Long, Long> {
        val mondayDate = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val start = mondayDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val end = mondayDate.plusDays(7).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L
        return start to end
    }

    fun buildSummary(
        binding: WearBindingStateEntity?,
        todayWaterLogs: List<WearWaterLogEntity>,
        weekCompletedWorkouts: Int,
        journalEntries: List<WearJournalEntryEntity>,
        todayLocalDate: String,
        zoneId: ZoneId
    ): TodaySurfaceSummary {
        val unitSystem = binding?.unitSystem
            ?.let { raw -> runCatching { CoreUnitSystem.valueOf(raw) }.getOrNull() }
            ?: CoreUnitSystem.METRIC
        val targetMl = sanitizeWaterTargetMl(binding?.dailyWaterTargetMl)
        val workoutTarget = sanitizeWeeklyWorkoutTarget(binding?.weeklyWorkoutTarget)

        val activeWater = todayWaterLogs.filter { it.deletedAtMs == null }
        val consumedMl = activeWater.sumOf { it.amountMl }.coerceAtLeast(0)
        val safeWorkouts = weekCompletedWorkouts.coerceAtLeast(0)
        val latestVital = resolveLatestVitalText(journalEntries, unitSystem, todayLocalDate, zoneId)

        val hasLocalData = activeWater.isNotEmpty() || safeWorkouts > 0 || latestVital != PLACEHOLDER_DASH
        val isPaired = (binding != null && binding.lastPhoneSyncAtMs != null) || hasLocalData
        if (!isPaired) {
            return emptyUnpairedSummary(unitSystem, targetMl, workoutTarget)
        }

        val (hydrationText, hydrationShort) = if (unitSystem == CoreUnitSystem.IMPERIAL) {
            val consumedOz = CoreUnitConverter.mlToFlOz(consumedMl)
            val targetOz = CoreUnitConverter.mlToFlOz(targetMl)
            "${CoreUnitConverter.formatDouble(consumedOz)} / ${CoreUnitConverter.formatDouble(targetOz)} fl oz" to
                "${consumedOz.roundToInt()}oz"
        } else {
            "$consumedMl / $targetMl ml" to "${consumedMl}ml"
        }

        val hydrationRatio = (consumedMl.toFloat() / targetMl.toFloat()).coerceIn(0f, 1f)
        val workoutsText = "$safeWorkouts / $workoutTarget"
        val workoutsShort = "$safeWorkouts/$workoutTarget"
        val workoutsRatio = (safeWorkouts.toFloat() / workoutTarget.toFloat()).coerceIn(0f, 1f)

        return TodaySurfaceSummary(
            isPaired = true,
            unitSystem = unitSystem,
            hydrationConsumedMl = consumedMl,
            hydrationTargetMl = targetMl,
            hydrationText = hydrationText,
            hydrationShortText = hydrationShort,
            hydrationProgressRatio = hydrationRatio,
            workoutsCompleted = safeWorkouts,
            workoutsTarget = workoutTarget,
            workoutsText = workoutsText,
            workoutsShortText = workoutsShort,
            workoutsProgressRatio = workoutsRatio,
            latestVitalText = latestVital
        )
    }

    internal fun resolveLatestVitalText(
        entries: List<WearJournalEntryEntity>,
        unitSystem: CoreUnitSystem,
        todayLocalDate: String,
        zoneId: ZoneId
    ): String {
        val vitalEntries = entries.filter { it.deletedAtMs == null && !it.isArchived && it.hasAnyVital() }
        if (vitalEntries.isEmpty()) return PLACEHOLDER_DASH

        val deterministicOrder = compareByDescending<WearJournalEntryEntity> { it.timestampMs }
            .thenByDescending { it.lastModifiedMs }
            .thenBy { it.entryId }

        val todayBp = vitalEntries
            .filter {
                it.bpSystolic != null && it.bpDiastolic != null &&
                    CoreHydrationValidation.captureLocalDate(it.timestampMs, zoneId) == todayLocalDate
            }
            .sortedWith(deterministicOrder)
            .firstOrNull()
        if (todayBp != null) {
            return formatBloodPressure(todayBp.bpSystolic!!, todayBp.bpDiastolic!!)
        }

        val maxTimestamp = vitalEntries.maxOf { it.timestampMs }
        val atNewest = vitalEntries
            .filter { it.timestampMs == maxTimestamp }
            .sortedWith(compareByDescending<WearJournalEntryEntity> { it.lastModifiedMs }.thenBy { it.entryId })

        atNewest.firstOrNull { it.bpSystolic != null && it.bpDiastolic != null }?.let {
            return formatBloodPressure(it.bpSystolic!!, it.bpDiastolic!!)
        }
        atNewest.firstOrNull { it.heartRateAvg != null }?.let {
            return "${it.heartRateAvg} bpm"
        }
        atNewest.firstOrNull { it.bloodGlucoseMmol != null }?.let {
            return if (unitSystem == CoreUnitSystem.IMPERIAL) {
                "${CoreUnitConverter.mmolToMgdl(it.bloodGlucoseMmol!!).roundToInt()} mg/dL"
            } else {
                "${CoreUnitConverter.formatDouble(it.bloodGlucoseMmol!!)} mmol/L"
            }
        }
        atNewest.firstOrNull { it.bodyTemperatureC != null }?.let {
            return if (unitSystem == CoreUnitSystem.IMPERIAL) {
                "${CoreUnitConverter.formatDouble(CoreUnitConverter.celsiusToFahrenheit(it.bodyTemperatureC!!))} °F"
            } else {
                "${CoreUnitConverter.formatDouble(it.bodyTemperatureC!!)} °C"
            }
        }
        atNewest.firstOrNull { it.spo2Percent != null }?.let {
            return "${it.spo2Percent}%"
        }
        return PLACEHOLDER_DASH
    }

    private fun formatBloodPressure(systolic: Double, diastolic: Double): String =
        "${systolic.roundToInt()}/${diastolic.roundToInt()} mmHg"

    private fun WearJournalEntryEntity.hasAnyVital(): Boolean =
        (bpSystolic != null && bpDiastolic != null) ||
            heartRateAvg != null ||
            bloodGlucoseMmol != null ||
            bodyTemperatureC != null ||
            spo2Percent != null
}
