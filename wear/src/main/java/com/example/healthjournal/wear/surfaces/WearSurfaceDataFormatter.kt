package com.example.healthjournal.wear.surfaces

import com.example.healthjournal.core.domain.CoreHydrationValidation
import com.example.healthjournal.core.domain.CoreUnitConverter
import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.wear.data.local.WearBindingStateEntity
import com.example.healthjournal.wear.data.local.WearJournalEntryEntity
import com.example.healthjournal.wear.data.local.WearWaterLogEntity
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

object WearSurfaceDataFormatter {
    const val PLACEHOLDER_DASH = "—"
    const val DEFAULT_WATER_TARGET_ML = 2_000
    const val DEFAULT_WEEKLY_WORKOUT_TARGET = 4
    /** PRD battery guardrail: periodic Tile refresh interval >= 30 minutes. */
    const val TILE_FRESHNESS_INTERVAL_MS = 30L * 60L * 1_000L

    fun emptyUnpairedSummary(
        unitSystem: CoreUnitSystem = CoreUnitSystem.METRIC,
        waterTargetMl: Int = DEFAULT_WATER_TARGET_ML,
        workoutTarget: Int = DEFAULT_WEEKLY_WORKOUT_TARGET
    ): TodaySurfaceSummary = TodaySurfaceSummary(
        isPaired = false,
        unitSystem = unitSystem,
        hydrationConsumedMl = 0,
        hydrationTargetMl = waterTargetMl.coerceAtLeast(1),
        hydrationText = PLACEHOLDER_DASH,
        hydrationShortText = PLACEHOLDER_DASH,
        hydrationProgressRatio = 0f,
        workoutsCompleted = 0,
        workoutsTarget = workoutTarget.coerceAtLeast(1),
        workoutsText = PLACEHOLDER_DASH,
        workoutsShortText = PLACEHOLDER_DASH,
        workoutsProgressRatio = 0f,
        latestVitalText = PLACEHOLDER_DASH
    )

    fun isoWeekBoundsMs(nowMs: Long, zoneId: ZoneId): Pair<Long, Long> {
        val zoned = Instant.ofEpochMilli(nowMs).atZone(zoneId)
        val start = zoned.toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .atStartOfDay(zoneId)
            .toInstant()
            .toEpochMilli()
        val end = start + 7L * 24L * 60L * 60L * 1_000L - 1L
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
        val targetMl = binding?.dailyWaterTargetMl?.takeIf { it > 0 } ?: DEFAULT_WATER_TARGET_ML
        val workoutTarget = binding?.weeklyWorkoutTarget?.takeIf { it > 0 } ?: DEFAULT_WEEKLY_WORKOUT_TARGET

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

        val todayBp = vitalEntries
            .filter {
                it.bpSystolic != null && it.bpDiastolic != null &&
                    CoreHydrationValidation.captureLocalDate(it.timestampMs, zoneId) == todayLocalDate
            }
            .maxByOrNull { it.timestampMs }
        if (todayBp != null) {
            return formatBloodPressure(todayBp.bpSystolic!!, todayBp.bpDiastolic!!)
        }

        val latest = vitalEntries.maxByOrNull { it.timestampMs } ?: return PLACEHOLDER_DASH
        return when {
            latest.bpSystolic != null && latest.bpDiastolic != null ->
                formatBloodPressure(latest.bpSystolic, latest.bpDiastolic)
            latest.heartRateAvg != null -> "${latest.heartRateAvg} bpm"
            latest.bloodGlucoseMmol != null -> {
                if (unitSystem == CoreUnitSystem.IMPERIAL) {
                    "${CoreUnitConverter.mmolToMgdl(latest.bloodGlucoseMmol).roundToInt()} mg/dL"
                } else {
                    "${CoreUnitConverter.formatDouble(latest.bloodGlucoseMmol)} mmol/L"
                }
            }
            latest.bodyTemperatureC != null -> {
                if (unitSystem == CoreUnitSystem.IMPERIAL) {
                    "${CoreUnitConverter.formatDouble(CoreUnitConverter.celsiusToFahrenheit(latest.bodyTemperatureC))} °F"
                } else {
                    "${CoreUnitConverter.formatDouble(latest.bodyTemperatureC)} °C"
                }
            }
            latest.spo2Percent != null -> "${latest.spo2Percent}%"
            else -> PLACEHOLDER_DASH
        }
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
