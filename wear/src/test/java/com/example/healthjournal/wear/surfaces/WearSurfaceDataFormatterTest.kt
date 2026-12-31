package com.example.healthjournal.wear.surfaces

import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.wear.data.InMemoryWearCaptureStore
import com.example.healthjournal.wear.data.WearCaptureRepository
import com.example.healthjournal.wear.data.local.WearBindingStateEntity
import com.example.healthjournal.wear.data.local.WearJournalEntryEntity
import com.example.healthjournal.wear.data.local.WearWaterLogEntity
import com.example.healthjournal.wear.sync.FakeWearQueuePersistence
import com.example.healthjournal.wear.sync.OutboundMutationQueue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class WearSurfaceDataFormatterTest {

    private val utc = ZoneId.of("UTC")
    private val todayMs = Instant.parse("2026-12-25T10:00:00Z").toEpochMilli()
    private val yesterdayMs = Instant.parse("2026-12-24T22:00:00Z").toEpochMilli()
    private val todayStr = "2026-12-25"

    private fun binding(
        unitSystem: CoreUnitSystem = CoreUnitSystem.METRIC,
        waterTargetMl: Int = 2_000,
        workoutTarget: Int = 4,
        lastSyncMs: Long? = todayMs
    ) = WearBindingStateEntity(
        boundProfileId = "p1",
        boundProfileName = "Alex",
        watchBindingEpoch = 2L,
        unitSystem = unitSystem.name,
        dailyWaterTargetMl = waterTargetMl,
        weeklyWorkoutTarget = workoutTarget,
        lastPhoneSyncAtMs = lastSyncMs
    )

    @Test
    fun unpairedAndEmpty_returnsOpenPhoneFlagAndDashPlaceholders() {
        val summary = WearSurfaceDataFormatter.buildSummary(
            binding = null,
            todayWaterLogs = emptyList(),
            weekCompletedWorkouts = 0,
            journalEntries = emptyList(),
            todayLocalDate = todayStr,
            zoneId = utc
        )
        assertFalse(summary.isPaired)
        assertEquals("—", summary.hydrationText)
        assertEquals("—", summary.hydrationShortText)
        assertEquals("—", summary.workoutsText)
        assertEquals("—", summary.workoutsShortText)
        assertEquals("—", summary.latestVitalText)
        assertEquals(0f, summary.hydrationProgressRatio, 0.001f)
        assertEquals(0f, summary.workoutsProgressRatio, 0.001f)

        val neverSynced = WearSurfaceDataFormatter.buildSummary(
            binding = binding(lastSyncMs = null),
            todayWaterLogs = emptyList(),
            weekCompletedWorkouts = 0,
            journalEntries = emptyList(),
            todayLocalDate = todayStr,
            zoneId = utc
        )
        assertFalse(neverSynced.isPaired)
    }

    @Test
    fun metricPaired_excludesTombstonedWaterAndFormatsTodayBpFirst() {
        val waters = listOf(
            WearWaterLogEntity("w1", "p1", todayStr, todayMs, todayMs, 500, null, todayMs),
            WearWaterLogEntity("w2", "p1", todayStr, todayMs, todayMs, 250, null, todayMs),
            WearWaterLogEntity("w3", "p1", todayStr, todayMs, todayMs, 1_000, todayMs, todayMs)
        )
        val journals = listOf(
            WearJournalEntryEntity(
                entryId = "j_hr",
                profileId = "p1",
                timestampMs = todayMs + 60_000L,
                lastModifiedMs = todayMs + 60_000L,
                description = "HR",
                heartRateAvg = 74
            ),
            WearJournalEntryEntity(
                entryId = "j_bp_today",
                profileId = "p1",
                timestampMs = todayMs,
                lastModifiedMs = todayMs,
                description = "BP",
                bpSystolic = 120.0,
                bpDiastolic = 80.0
            ),
            WearJournalEntryEntity(
                entryId = "j_bp_archived",
                profileId = "p1",
                timestampMs = todayMs + 120_000L,
                lastModifiedMs = todayMs + 120_000L,
                description = "Old BP",
                bpSystolic = 150.0,
                bpDiastolic = 95.0,
                isArchived = true
            )
        )
        val summary = WearSurfaceDataFormatter.buildSummary(
            binding = binding(unitSystem = CoreUnitSystem.METRIC, waterTargetMl = 2_000, workoutTarget = 4),
            todayWaterLogs = waters,
            weekCompletedWorkouts = 3,
            journalEntries = journals,
            todayLocalDate = todayStr,
            zoneId = utc
        )
        assertTrue(summary.isPaired)
        assertEquals(750, summary.hydrationConsumedMl)
        assertEquals("750 / 2000 ml", summary.hydrationText)
        assertEquals("750ml", summary.hydrationShortText)
        assertEquals(0.375f, summary.hydrationProgressRatio, 0.001f)
        assertEquals("3 / 4", summary.workoutsText)
        assertEquals("3/4", summary.workoutsShortText)
        assertEquals(0.75f, summary.workoutsProgressRatio, 0.001f)
        assertEquals("120/80 mmHg", summary.latestVitalText)
    }

    @Test
    fun imperialPaired_clampsProgressAndFormatsGlucoseAndTemperature() {
        val waters = listOf(
            WearWaterLogEntity("w1", "p1", todayStr, todayMs, todayMs, 2_500, null, todayMs)
        )
        val glucoseEntry = WearJournalEntryEntity(
            entryId = "g1",
            profileId = "p1",
            timestampMs = yesterdayMs,
            lastModifiedMs = yesterdayMs,
            description = "Glucose",
            bloodGlucoseMmol = 5.5
        )
        val tempEntry = WearJournalEntryEntity(
            entryId = "t1",
            profileId = "p1",
            timestampMs = todayMs,
            lastModifiedMs = todayMs,
            description = "Temp",
            bodyTemperatureC = 37.0
        )

        val glucoseSummary = WearSurfaceDataFormatter.buildSummary(
            binding = binding(unitSystem = CoreUnitSystem.IMPERIAL, waterTargetMl = 2_000, workoutTarget = 4),
            todayWaterLogs = waters,
            weekCompletedWorkouts = 6,
            journalEntries = listOf(glucoseEntry),
            todayLocalDate = todayStr,
            zoneId = utc
        )
        assertTrue(glucoseSummary.hydrationText.endsWith("fl oz"))
        assertTrue(glucoseSummary.hydrationShortText.endsWith("oz"))
        assertEquals(1f, glucoseSummary.hydrationProgressRatio, 0.001f)
        assertEquals(1f, glucoseSummary.workoutsProgressRatio, 0.001f)
        assertEquals("99 mg/dL", glucoseSummary.latestVitalText)

        val tempSummary = WearSurfaceDataFormatter.buildSummary(
            binding = binding(unitSystem = CoreUnitSystem.IMPERIAL),
            todayWaterLogs = emptyList(),
            weekCompletedWorkouts = 0,
            journalEntries = listOf(glucoseEntry, tempEntry),
            todayLocalDate = todayStr,
            zoneId = utc
        )
        assertEquals("98.6 °F", tempSummary.latestVitalText)
    }

    @Test
    fun latestVitalFallback_formatsMetricGlucoseTempHrSpo2AndHandlesNonBpYesterday() {
        val spo2Entry = WearJournalEntryEntity("s1", "p1", todayMs, todayMs, "SpO2", spo2Percent = 98)
        val s1 = WearSurfaceDataFormatter.buildSummary(binding(), emptyList(), 0, listOf(spo2Entry), todayStr, utc)
        assertEquals("98%", s1.latestVitalText)

        val metricTemp = WearJournalEntryEntity("t1", "p1", todayMs, todayMs, "T", bodyTemperatureC = 36.6)
        val s2 = WearSurfaceDataFormatter.buildSummary(binding(), emptyList(), 0, listOf(metricTemp), todayStr, utc)
        assertEquals("36.6 °C", s2.latestVitalText)

        val metricGlucose = WearJournalEntryEntity("g1", "p1", todayMs, todayMs, "G", bloodGlucoseMmol = 5.4)
        val s3 = WearSurfaceDataFormatter.buildSummary(binding(), emptyList(), 0, listOf(metricGlucose), todayStr, utc)
        assertEquals("5.4 mmol/L", s3.latestVitalText)

        val hrOnly = WearJournalEntryEntity("h1", "p1", yesterdayMs, yesterdayMs, "HR", heartRateAvg = 68)
        val s4 = WearSurfaceDataFormatter.buildSummary(binding(), emptyList(), 0, listOf(hrOnly), todayStr, utc)
        assertEquals("68 bpm", s4.latestVitalText)

        val yesterdayBp = WearJournalEntryEntity("b1", "p1", yesterdayMs, yesterdayMs, "BP", bpSystolic = 118.0, bpDiastolic = 76.0)
        val s5 = WearSurfaceDataFormatter.buildSummary(binding(), emptyList(), 0, listOf(yesterdayBp), todayStr, utc)
        assertEquals("118/76 mmHg", s5.latestVitalText)
    }

    @Test
    fun isoWeekBounds_startsMondayUtcAndSpansSevenDays() {
        // 2026-12-25 is a Friday; Monday is 2026-12-21
        val (startMs, endMs) = WearSurfaceDataFormatter.isoWeekBoundsMs(todayMs, utc)
        assertEquals(LocalDate.of(2026, 12, 21), Instant.ofEpochMilli(startMs).atZone(utc).toLocalDate())
        assertEquals(LocalDate.of(2026, 12, 27), Instant.ofEpochMilli(endMs).atZone(utc).toLocalDate())
        assertEquals(7L * 24L * 60L * 60L * 1_000L - 1L, endMs - startMs)
    }

    @Test
    fun localMutationCommit_triggersSurfaceRefreshHook() = runTest {
        var refreshCalls = 0
        val refresher = object : WearSurfaceRefreshDispatcher {
            override fun requestRefresh() { refreshCalls++ }
        }
        val repo = WearCaptureRepository(
            store = InMemoryWearCaptureStore(),
            queue = OutboundMutationQueue(FakeWearQueuePersistence()),
            onLocalMutationCommitted = { refresher.requestRefresh() },
            nowMs = { todayMs },
            zoneId = { utc }
        )
        repo.addPresetWater()
        assertEquals(1, refreshCalls)
        repo.undoLastWater()
        assertEquals(2, refreshCalls)
    }

    @Test
    fun tileFreshnessInterval_satisfiesBatteryAndStalenessGuardrails() {
        assertEquals(30L * 60L * 1_000L, WearSurfaceDataFormatter.TILE_FRESHNESS_INTERVAL_MS)
        assertTrue(
            WearSurfaceDataFormatter.TILE_FRESHNESS_INTERVAL_MS in
                WearSurfaceDataFormatter.MIN_TILE_FRESHNESS_INTERVAL_MS..WearSurfaceDataFormatter.MAX_TILE_FRESHNESS_INTERVAL_MS
        )
    }

    @Test
    fun pairedZeroReadingsAndTargetBounds_renderExplicitZeroAndClampOutOfRangeTargets() {
        val metricZero = WearSurfaceDataFormatter.buildSummary(
            binding = binding(unitSystem = CoreUnitSystem.METRIC, waterTargetMl = 0, workoutTarget = 0),
            todayWaterLogs = emptyList(),
            weekCompletedWorkouts = 0,
            journalEntries = emptyList(),
            todayLocalDate = todayStr,
            zoneId = utc
        )
        assertTrue(metricZero.isPaired)
        assertEquals(2_000, metricZero.hydrationTargetMl)
        assertEquals("0 / 2000 ml", metricZero.hydrationText)
        assertEquals("0ml", metricZero.hydrationShortText)
        assertEquals(0f, metricZero.hydrationProgressRatio, 0.001f)
        assertEquals(4, metricZero.workoutsTarget)
        assertEquals("0 / 4", metricZero.workoutsText)
        assertEquals("0/4", metricZero.workoutsShortText)
        assertEquals(0f, metricZero.workoutsProgressRatio, 0.001f)
        assertEquals("—", metricZero.latestVitalText)

        val imperialZeroAndOverMax = WearSurfaceDataFormatter.buildSummary(
            binding = binding(unitSystem = CoreUnitSystem.IMPERIAL, waterTargetMl = 15_001, workoutTarget = 15),
            todayWaterLogs = emptyList(),
            weekCompletedWorkouts = 0,
            journalEntries = emptyList(),
            todayLocalDate = todayStr,
            zoneId = utc
        )
        assertEquals(2_000, imperialZeroAndOverMax.hydrationTargetMl)
        assertEquals("0 / 67.6 fl oz", imperialZeroAndOverMax.hydrationText)
        assertEquals("0oz", imperialZeroAndOverMax.hydrationShortText)
        assertEquals(4, imperialZeroAndOverMax.workoutsTarget)
        assertEquals("0 / 4", imperialZeroAndOverMax.workoutsText)
        assertEquals("0/4", imperialZeroAndOverMax.workoutsShortText)

        val boundaryTargets = WearSurfaceDataFormatter.buildSummary(
            binding = binding(unitSystem = CoreUnitSystem.METRIC, waterTargetMl = 1, workoutTarget = 1),
            todayWaterLogs = emptyList(),
            weekCompletedWorkouts = 0,
            journalEntries = emptyList(),
            todayLocalDate = todayStr,
            zoneId = utc
        )
        assertEquals(1, boundaryTargets.hydrationTargetMl)
        assertEquals(1, boundaryTargets.workoutsTarget)

        val maxBoundaryTargets = WearSurfaceDataFormatter.buildSummary(
            binding = binding(unitSystem = CoreUnitSystem.METRIC, waterTargetMl = 15_000, workoutTarget = 14),
            todayWaterLogs = emptyList(),
            weekCompletedWorkouts = 0,
            journalEntries = emptyList(),
            todayLocalDate = todayStr,
            zoneId = utc
        )
        assertEquals(15_000, maxBoundaryTargets.hydrationTargetMl)
        assertEquals(14, maxBoundaryTargets.workoutsTarget)
    }

    @Test
    fun isoWeekBounds_respectsDstSpringForwardAndFallBackInLocalZone() {
        val ny = ZoneId.of("America/New_York")
        // Spring forward week: Sunday 2026-03-08 is a 23-hour day (ends Monday 2026-03-09 00:00 EDT)
        val springSampleMs = Instant.parse("2026-03-04T15:00:00Z").toEpochMilli()
        val (springStart, springEnd) = WearSurfaceDataFormatter.isoWeekBoundsMs(springSampleMs, ny)
        assertEquals(LocalDate.of(2026, 3, 2), Instant.ofEpochMilli(springStart).atZone(ny).toLocalDate())
        assertEquals(LocalDate.of(2026, 3, 8), Instant.ofEpochMilli(springEnd).atZone(ny).toLocalDate())
        assertEquals(23, Instant.ofEpochMilli(springEnd).atZone(ny).hour)
        assertEquals(59, Instant.ofEpochMilli(springEnd).atZone(ny).minute)
        assertEquals(7L * 24L * 60L * 60L * 1_000L - 60L * 60L * 1_000L - 1L, springEnd - springStart)

        // Fall back week: Sunday 2026-11-01 is a 25-hour day (ends Monday 2026-11-02 00:00 EST)
        val fallSampleMs = Instant.parse("2026-10-28T15:00:00Z").toEpochMilli()
        val (fallStart, fallEnd) = WearSurfaceDataFormatter.isoWeekBoundsMs(fallSampleMs, ny)
        assertEquals(LocalDate.of(2026, 10, 26), Instant.ofEpochMilli(fallStart).atZone(ny).toLocalDate())
        assertEquals(LocalDate.of(2026, 11, 1), Instant.ofEpochMilli(fallEnd).atZone(ny).toLocalDate())
        assertEquals(23, Instant.ofEpochMilli(fallEnd).atZone(ny).hour)
        assertEquals(59, Instant.ofEpochMilli(fallEnd).atZone(ny).minute)
        assertEquals(7L * 24L * 60L * 60L * 1_000L + 60L * 60L * 1_000L - 1L, fallEnd - fallStart)
    }

    @Test
    fun latestVital_omitsOptionalHrOnTodayBpAndBreaksSameTimestampTiesDeterministically() {
        val bpWithHr = WearJournalEntryEntity(
            entryId = "bp1",
            profileId = "p1",
            timestampMs = todayMs,
            lastModifiedMs = todayMs,
            description = "BP+HR",
            bpSystolic = 122.0,
            bpDiastolic = 78.0,
            heartRateAvg = 74
        )
        val bpSummary = WearSurfaceDataFormatter.buildSummary(
            binding = binding(),
            todayWaterLogs = emptyList(),
            weekCompletedWorkouts = 0,
            journalEntries = listOf(bpWithHr),
            todayLocalDate = todayStr,
            zoneId = utc
        )
        assertEquals("122/78 mmHg", bpSummary.latestVitalText)

        // Tied yesterday timestamp across all categories: BP > HR > Glucose > Temp > SpO2
        val spo2 = WearJournalEntryEntity("a_spo2", "p1", yesterdayMs, yesterdayMs, "S", spo2Percent = 98)
        val temp = WearJournalEntryEntity("b_temp", "p1", yesterdayMs, yesterdayMs, "T", bodyTemperatureC = 36.7)
        val gluc = WearJournalEntryEntity("c_gluc", "p1", yesterdayMs, yesterdayMs, "G", bloodGlucoseMmol = 5.5)
        val hr = WearJournalEntryEntity("d_hr", "p1", yesterdayMs, yesterdayMs, "H", heartRateAvg = 66)
        val bp = WearJournalEntryEntity("z_bp", "p1", yesterdayMs, yesterdayMs, "B", bpSystolic = 115.0, bpDiastolic = 75.0)

        assertEquals(
            "115/75 mmHg",
            WearSurfaceDataFormatter.buildSummary(binding(), emptyList(), 0, listOf(spo2, temp, gluc, hr, bp), todayStr, utc).latestVitalText
        )
        assertEquals(
            "66 bpm",
            WearSurfaceDataFormatter.buildSummary(binding(), emptyList(), 0, listOf(spo2, temp, gluc, hr), todayStr, utc).latestVitalText
        )
        assertEquals(
            "5.5 mmol/L",
            WearSurfaceDataFormatter.buildSummary(binding(), emptyList(), 0, listOf(spo2, temp, gluc), todayStr, utc).latestVitalText
        )
        assertEquals(
            "36.7 °C",
            WearSurfaceDataFormatter.buildSummary(binding(), emptyList(), 0, listOf(spo2, temp), todayStr, utc).latestVitalText
        )
        assertEquals(
            "98%",
            WearSurfaceDataFormatter.buildSummary(binding(), emptyList(), 0, listOf(spo2), todayStr, utc).latestVitalText
        )

        // Same category & timestamp: lastModifiedMs DESC, then entryId ASC
        val hrOlderMod = WearJournalEntryEntity("a_hr", "p1", yesterdayMs, yesterdayMs + 10L, "H1", heartRateAvg = 60)
        val hrNewerMod = WearJournalEntryEntity("z_hr", "p1", yesterdayMs, yesterdayMs + 20L, "H2", heartRateAvg = 72)
        assertEquals(
            "72 bpm",
            WearSurfaceDataFormatter.buildSummary(binding(), emptyList(), 0, listOf(hrOlderMod, hrNewerMod), todayStr, utc).latestVitalText
        )
        val hrTieB = WearJournalEntryEntity("b_hr", "p1", yesterdayMs, yesterdayMs + 20L, "HB", heartRateAvg = 80)
        val hrTieA = WearJournalEntryEntity("a_hr", "p1", yesterdayMs, yesterdayMs + 20L, "HA", heartRateAvg = 64)
        assertEquals(
            "64 bpm",
            WearSurfaceDataFormatter.buildSummary(binding(), emptyList(), 0, listOf(hrTieB, hrTieA), todayStr, utc).latestVitalText
        )
    }

    @Test
    fun fallbackCache_returnsCachedBoundSummaryAndClearsWithoutCrossProfileLeak() {
        WearSurfaceFallbackCache.clear()
        val p1Binding = binding(waterTargetMl = 2_000, workoutTarget = 4).copy(boundProfileId = "child", watchBindingEpoch = 2L)
        val p1Summary = WearSurfaceDataFormatter.buildSummary(
            binding = p1Binding,
            todayWaterLogs = listOf(WearWaterLogEntity("w1", "child", todayStr, todayMs, todayMs, 500, null, todayMs)),
            weekCompletedWorkouts = 1,
            journalEntries = emptyList(),
            todayLocalDate = todayStr,
            zoneId = utc
        )
        WearSurfaceFallbackCache.recordHealthy("child", 2L, p1Summary)

        // Paired exception with matching cache serves cached summary (R1 RC4)
        val degradedCached = WearSurfaceFallbackCache.resolveOnFailure(p1Binding)
        assertEquals("500 / 2000 ml", degradedCached.hydrationText)
        assertTrue(degradedCached.isPaired)

        // Profile/epoch mismatch must NOT leak prior profile data (T19)
        val p2Binding = p1Binding.copy(boundProfileId = "me", watchBindingEpoch = 3L)
        val degradedMismatch = WearSurfaceFallbackCache.resolveOnFailure(p2Binding)
        assertTrue(degradedMismatch.isPaired)
        assertEquals("—", degradedMismatch.hydrationText)
        assertEquals("—", degradedMismatch.workoutsText)

        // Explicit clear() leaves paired uncached degrading to paired "—" (RC5) and unpaired to unpaired "—" (RC2)
        WearSurfaceFallbackCache.clear()
        val degradedUncached = WearSurfaceFallbackCache.resolveOnFailure(p1Binding)
        assertTrue(degradedUncached.isPaired)
        assertEquals("—", degradedUncached.hydrationText)

        val unpairedFallback = WearSurfaceFallbackCache.resolveOnFailure(null)
        assertFalse(unpairedFallback.isPaired)
        assertEquals("—", unpairedFallback.hydrationText)
    }
}
