package com.example.healthjournal.wear.surfaces

import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.sync.WearCacheResetDto
import com.example.healthjournal.core.sync.WearJournalRecordDto
import com.example.healthjournal.core.sync.WearProfileSnapshotDto
import com.example.healthjournal.core.sync.WearWaterRecordDto
import com.example.healthjournal.wear.navigation.WearRoutes
import com.example.healthjournal.wear.surfaces.pages.WearGlanceableSurfacesPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.ZoneId

/**
 * Automated P0 suite for Area 4 (`qa-artifacts/2026-12-31-smartwatch-companion-surfaces/test-suite.md`).
 * Covers strictly the 7 P0 cases: TC-002, TC-003, TC-007, TC-008, TC-020, TC-033, TC-034.
 */
class WearGlanceableSurfacesP0Test {

    private val utc = ZoneId.of("UTC")
    private val baseNowMs = Instant.parse("2026-12-31T10:00:00Z").toEpochMilli()
    private val todayDate = "2026-12-31"

    @Before
    fun setUp() {
        WearSurfaceFallbackCache.clear()
    }

    @After
    fun tearDown() {
        WearSurfaceFallbackCache.clear()
    }

    private fun resolveProjectRootDir(): File {
        val configured = System.getProperty("healthjournal.projectRootDir")
        if (!configured.isNullOrBlank()) {
            val dir = File(configured)
            if (dir.isDirectory) return dir
        }
        return if (File("wear/src/main/AndroidManifest.xml").isFile) File(".") else File("..")
    }

    @Test
    fun tc002_unpairedSurfaceTapLaunchesWearRoutesHomeWithZeroWrites() = runTest {
        // Arrange: unpaired watch with no phone snapshot
        val page = WearGlanceableSurfacesPage(initialBinding = null, initialNowMs = baseNowMs, zoneId = utc)
        page.seedBinding(profileId = "self", profileName = "Me", epoch = 1L, lastPhoneSyncAtMs = null)
        val countsBefore = page.storeCounts()

        // Act: render and tap all unpaired surface entry points
        val tile = page.renderTile()
        val tileTap = page.tapTile(WearGlanceableSurfacesPage.TILE_OPEN_PHONE)
        val hydrationShortTap = page.tapHydrationComplication(WearGlanceableSurfacesPage.COMPLICATION_SHORT_TEXT)
        val hydrationRangedTap = page.tapHydrationComplication(WearGlanceableSurfacesPage.COMPLICATION_RANGED_VALUE)
        val workoutsShortTap = page.tapWeeklyWorkoutsComplication(WearGlanceableSurfacesPage.COMPLICATION_SHORT_TEXT)
        val workoutsRangedTap = page.tapWeeklyWorkoutsComplication(WearGlanceableSurfacesPage.COMPLICATION_RANGED_VALUE)

        // Assert: unpaired layout, strict WearRoutes.HOME routing, and zero DB/queue mutations
        assertFalse(tile.isPaired)
        assertTrue(tile.actionChips.isEmpty())
        assertEquals(WearGlanceableSurfacesPage.TILE_OPEN_PHONE, tile.rootClickable?.selectorId)
        assertEquals(WearRoutes.HOME, tileTap.destinationRoute)
        assertEquals(WearRoutes.HOME, hydrationShortTap.destinationRoute)
        assertEquals(WearRoutes.HOME, hydrationRangedTap.destinationRoute)
        assertEquals(WearRoutes.HOME, workoutsShortTap.destinationRoute)
        assertEquals(WearRoutes.HOME, workoutsRangedTap.destinationRoute)
        assertEquals(countsBefore, page.storeCounts())
        assertEquals(0, page.storeCounts().outboundQueueCount)
    }

    @Test
    fun tc003_unpairedDataSourceFailureDegradesSafelyWithoutLeakingPriorCache() = runTest {
        // Arrange: prime fallback cache with prior paired summary, then become unpaired with DB failure
        val page = WearGlanceableSurfacesPage(initialBinding = null, initialNowMs = baseNowMs, zoneId = utc)
        val priorSummary = WearSurfaceDataFormatter.buildSummary(
            binding = null,
            todayWaterLogs = emptyList(),
            weekCompletedWorkouts = 0,
            journalEntries = emptyList(),
            todayLocalDate = todayDate,
            zoneId = utc
        ).copy(
            isPaired = true,
            hydrationText = "900 / 2000 ml",
            hydrationShortText = "900ml",
            workoutsText = "3 / 4",
            workoutsShortText = "3/4",
            latestVitalText = "128/84 mmHg"
        )
        WearSurfaceFallbackCache.recordHealthy("child", 2L, priorSummary)
        page.seedBinding(profileId = "self", profileName = "Me", epoch = 1L, lastPhoneSyncAtMs = null)
        page.store.readFailure = RuntimeException("SQLiteException: database is locked")

        // Act: request Tile and both Complications under read fault
        val tile = page.renderTile()
        val hydrationShort = page.renderHydrationComplication(WearGlanceableSurfacesPage.COMPLICATION_SHORT_TEXT)
        val hydrationRanged = page.renderHydrationComplication(WearGlanceableSurfacesPage.COMPLICATION_RANGED_VALUE)
        val workoutsShort = page.renderWeeklyWorkoutsComplication(WearGlanceableSurfacesPage.COMPLICATION_SHORT_TEXT)
        val workoutsRanged = page.renderWeeklyWorkoutsComplication(WearGlanceableSurfacesPage.COMPLICATION_RANGED_VALUE)

        // Assert: zero exception, unpaired placeholders only, zero prior-profile data leaked
        assertFalse(tile.isPaired)
        assertEquals(WearGlanceableSurfacesPage.TILE_OPEN_PHONE, tile.rootClickable?.selectorId)
        assertTrue(tile.actionChips.isEmpty())
        assertEquals(null, tile.hydrationText)
        assertEquals(null, tile.latestVitalText)
        assertEquals("—", hydrationShort?.shortText)
        assertEquals("—", hydrationRanged?.shortText)
        assertEquals(0f, hydrationRanged!!.rangedValue, 0.001f)
        assertEquals(1f, hydrationRanged.rangedMax, 0.001f)
        assertEquals("—", workoutsShort?.shortText)
        assertEquals("—", workoutsRanged?.shortText)
        assertEquals(0f, workoutsRanged!!.rangedValue, 0.001f)
        assertEquals(1f, workoutsRanged.rangedMax, 0.001f)
    }

    @Test
    fun tc007_cacheResetProfileSwitchPurgesCachedSummaryBlockingCrossProfileLeak() = runTest {
        // Arrange: paired "child" profile at epoch 2 with populated cached summary
        val page = WearGlanceableSurfacesPage(initialBinding = null, initialNowMs = baseNowMs, zoneId = utc)
        page.seedBinding(profileId = "child", profileName = "Child", epoch = 2L, dailyWaterTargetMl = 1_500, weeklyWorkoutTarget = 3)
        page.seedWater("w-child", "child", todayDate, 750)
        page.seedJournal("j-child", "child", "Child BP", bpSystolic = 110.0, bpDiastolic = 70.0)
        val initialChildTile = page.renderTile()
        assertEquals("750 / 1500 ml", initialChildTile.hydrationText)
        assertEquals("110/70 mmHg", initialChildTile.latestVitalText)

        // Act (1): deliver CACHE_RESET switching to "me" (epoch 3) and fault DB read before "me" snapshot loads
        val resetApplied = page.deliverInboundCacheReset(
            WearCacheResetDto(
                profileId = "me",
                profileName = "Me",
                watchBindingEpoch = 3L,
                issuedAtMs = baseNowMs + 500L
            ),
            dispatchDelayMs = 150L
        )
        page.store.domainQueryFailure = RuntimeException("SQLiteException: transient failure during profile switch")
        val degradedTile = page.renderTile()
        val degradedHydrationRanged = page.renderHydrationComplication(WearGlanceableSurfacesPage.COMPLICATION_RANGED_VALUE)

        // Assert (1): cache purged immediately, updater <= 2_000 ms, zero "child" leak under read failure
        assertTrue(resetApplied)
        assertTrue(page.refreshDispatcher.recordedLatenciesMs.last() <= 2_000L)
        assertTrue(degradedTile.isPaired)
        assertEquals("—", degradedTile.hydrationText)
        assertEquals("—", degradedTile.workoutsText)
        assertEquals("—", degradedTile.latestVitalText)
        assertEquals("—", degradedHydrationRanged?.shortText)
        assertEquals(0f, degradedHydrationRanged!!.rangedValue, 0.001f)
        assertEquals(1f, degradedHydrationRanged.rangedMax, 0.001f)

        // Act (2): recover DB and deliver "me" snapshot
        page.store.domainQueryFailure = null
        val snapshotApplied = page.deliverInboundSnapshot(
            WearProfileSnapshotDto(
                snapshotId = "snap-me-3",
                profileId = "me",
                profileName = "Me",
                watchBindingEpoch = 3L,
                unitSystem = CoreUnitSystem.METRIC,
                dailyWaterTargetMl = 2_200,
                weeklyWorkoutTarget = 5,
                generatedAtMs = baseNowMs + 1_000L,
                recentWaterLogs = listOf(
                    WearWaterRecordDto("w-me", todayDate, baseNowMs, baseNowMs, 250, null, baseNowMs)
                ),
                recentJournalEntries = listOf(
                    WearJournalRecordDto("j-me", baseNowMs, baseNowMs, "Me BP", listOf("health"), bpSystolic = 118.0, bpDiastolic = 76.0)
                )
            ),
            dispatchDelayMs = 200L
        )
        val meTile = page.renderTile()

        // Assert (2): updater dispatched <= 2_000 ms and strictly "me" metrics render
        assertTrue(snapshotApplied)
        assertTrue(page.refreshDispatcher.recordedLatenciesMs.last() <= 2_000L)
        assertEquals("250 / 2200 ml", meTile.hydrationText)
        assertEquals("0 / 5", meTile.workoutsText)
        assertEquals("118/76 mmHg", meTile.latestVitalText)
    }

    @Test
    fun tc008_pairedZeroMutationDeepLinkTapOnTileWaterAndHydrationComplication() = runTest {
        // Arrange: paired watch with 500 ml logged and empty outbound queue
        val page = WearGlanceableSurfacesPage(initialBinding = null, initialNowMs = baseNowMs, zoneId = utc)
        page.seedBinding(profileId = "self", profileName = "Me", epoch = 1L, dailyWaterTargetMl = 2_000)
        page.seedWater("w-1", "self", todayDate, 500)
        val countsBefore = page.storeCounts()
        val refreshBefore = page.refreshDispatcher.dispatchCount

        // Act: tap Tile Water and Hydration Complication (SHORT_TEXT & RANGED_VALUE)
        val tileTap = page.tapTile(WearGlanceableSurfacesPage.TILE_WATER)
        val shortTap = page.tapHydrationComplication(WearGlanceableSurfacesPage.COMPLICATION_SHORT_TEXT)
        val rangedTap = page.tapHydrationComplication(WearGlanceableSurfacesPage.COMPLICATION_RANGED_VALUE)
        val summaryAfter = page.loadSummary()

        // Assert: all route to WearRoutes.WATER with zero Room/queue writes and zero mutation refreshes
        assertEquals(WearRoutes.WATER, tileTap.destinationRoute)
        assertEquals(WearRoutes.WATER, shortTap.destinationRoute)
        assertEquals(WearRoutes.WATER, rangedTap.destinationRoute)
        assertEquals(500, summaryAfter.hydrationConsumedMl)
        assertEquals(countsBefore, page.storeCounts())
        assertEquals(0, page.storeCounts().outboundQueueCount)
        assertEquals(refreshBefore, page.refreshDispatcher.dispatchCount)
    }

    @Test
    fun tc020_tilePeriodicFreshnessBvaAndZeroAlarmFgsHealthConnectDriveIsolation() {
        // Arrange: inspect module files and freshness bounds
        val rootDir = resolveProjectRootDir()
        val surfacesDir = File(rootDir, "wear/src/main/java/com/example/healthjournal/wear/surfaces")
        val surfaceSources = surfacesDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        val tileServiceSource = File(surfacesDir, "TodaySummaryTileService.kt").readText()
        val manifest = File(rootDir, "wear/src/main/AndroidManifest.xml").readText()
        val wearGradle = File(rootDir, "wear/build.gradle.kts").readText()

        // Act: evaluate freshness interval BVA points
        val configured = WearSurfaceDataFormatter.TILE_FRESHNESS_INTERVAL_MS
        val bvaInvalidLow = listOf(0L, 1_799_999L).map(WearSurfaceDataFormatter::isValidTileFreshnessIntervalMs)
        val bvaValid = listOf(1_800_000L, 1_800_001L, 3_599_999L, 3_600_000L).map(WearSurfaceDataFormatter::isValidTileFreshnessIntervalMs)
        val bvaInvalidHigh = WearSurfaceDataFormatter.isValidTileFreshnessIntervalMs(3_600_001L)

        // Assert: exact 30 min wired, strict BVA range, and zero forbidden OS/cloud calls (T20)
        assertEquals(1_800_000L, configured)
        assertTrue(bvaInvalidLow.all { !it })
        assertTrue(bvaValid.all { it })
        assertFalse(bvaInvalidHigh)
        assertTrue(tileServiceSource.contains("setFreshnessIntervalMillis(WearSurfaceDataFormatter.TILE_FRESHNESS_INTERVAL_MS)"))

        val forbiddenTokens = listOf(
            "AlarmManager",
            "startForeground",
            "androidx.health.connect",
            "com.google.api.services.drive",
            "DriveServiceHelper"
        )
        assertTrue(surfaceSources.isNotEmpty())
        surfaceSources.forEach { file ->
            val content = file.readText()
            forbiddenTokens.forEach { token ->
                assertFalse("Forbidden token '$token' in ${file.name}", content.contains(token))
            }
        }
        assertFalse(manifest.contains("androidx.health.connect"))
        assertFalse(wearGradle.contains("androidx.health.connect"))
        assertFalse(wearGradle.contains("google-api-services-drive"))
    }

    @Test
    fun tc033_rapidBurstWaterAddAndUndoLastPreventsStaleSurfaceResurrection() = runTest {
        // Arrange: paired watch at 0 / 2000 ml (METRIC)
        val page = WearGlanceableSurfacesPage(initialBinding = null, initialNowMs = baseNowMs, zoneId = utc)
        page.seedBinding(profileId = "self", profileName = "Me", epoch = 1L, dailyWaterTargetMl = 2_000)

        // Act: log +250 ml at t=0, suspend an in-flight read mid-query, then Undo Last at t=50 ms before releasing stale read
        val addResult = page.addPresetWater(dispatchDelayMs = 20L)
        assertNotNull(addResult)

        val staleReadEntered = CompletableDeferred<Unit>()
        val allowStaleReadToFinish = CompletableDeferred<Unit>()
        var intercepted = false
        page.store.onBeforeWaterQuery = {
            if (!intercepted) {
                intercepted = true
                staleReadEntered.complete(Unit)
                allowStaleReadToFinish.await()
            }
        }

        val staleRenderJob = async { page.loadSummary() }
        staleReadEntered.await()

        page.advanceTimeMs(30L) // t=50 ms (< 200 ms burst)
        page.undoLastWater(dispatchDelayMs = 25L)
        val postUndoTile = page.renderTile()
        val postUndoComplication = page.renderHydrationComplication(WearGlanceableSurfacesPage.COMPLICATION_RANGED_VALUE)

        allowStaleReadToFinish.complete(Unit)
        staleRenderJob.await()

        // Inject DB fault on domain query to verify fallback cache still holds post-undo "0 / 2000 ml" (not stale 250 ml)
        page.store.domainQueryFailure = RuntimeException("SQLiteException: simulated read error")
        val degradedAfterBurst = page.renderTile()
        val degradedComplication = page.renderHydrationComplication(WearGlanceableSurfacesPage.COMPLICATION_SHORT_TEXT)

        // Assert: updaters within <= 2_000 ms and zero stale 250 ml resurrection
        assertTrue(page.refreshDispatcher.dispatchCount >= 2)
        assertTrue(page.refreshDispatcher.recordedLatenciesMs.all { it <= 2_000L })
        assertEquals("0 / 2000 ml", postUndoTile.hydrationText)
        assertEquals("0ml", postUndoComplication?.shortText)
        assertEquals(0f, postUndoComplication!!.rangedValue, 0.001f)
        assertEquals("0 / 2000 ml", degradedAfterBurst.hydrationText)
        assertEquals("0ml", degradedComplication?.shortText)
    }

    @Test
    fun tc034_sqlInjectionAndMultiByteUnicodeIsolationInSurfaceQueries() = runTest {
        // Arrange: bound profile with SQLi literal + Cyrillic/emoji/em-dash alongside a separate sibling profile
        val maliciousProfileId = "p1' OR '1'='1"
        val unicodeName = "Анна \uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67 —"
        val page = WearGlanceableSurfacesPage(initialBinding = null, initialNowMs = baseNowMs, zoneId = utc)
        page.seedBinding(
            profileId = maliciousProfileId,
            profileName = unicodeName,
            epoch = 4L,
            dailyWaterTargetMl = 2_000,
            weeklyWorkoutTarget = 4
        )
        page.seedWater("w-bound", maliciousProfileId, todayDate, 250)
        page.seedWorkout("wk-bound", maliciousProfileId, status = "COMPLETED", startTimestampMs = baseNowMs)
        page.seedJournal(
            entryId = "j-bound",
            profileId = maliciousProfileId,
            description = "Утро \uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67 — ' OR '1'='1",
            bpSystolic = 118.0,
            bpDiastolic = 76.0
        )

        // Seed non-bound sibling rows that must never leak
        page.seedWater("w-other", "sibling_2", todayDate, 999)
        page.seedWorkout("wk-other-1", "sibling_2", status = "COMPLETED", startTimestampMs = baseNowMs)
        page.seedWorkout("wk-other-2", "sibling_2", status = "COMPLETED", startTimestampMs = baseNowMs)
        page.seedWorkout("wk-other-3", "sibling_2", status = "COMPLETED", startTimestampMs = baseNowMs)
        page.seedJournal("j-other", "sibling_2", "Other", bpSystolic = 180.0, bpDiastolic = 110.0)

        // Act: render surfaces and inspect WearCacheDao @Query annotations
        val tile = page.renderTile()
        val hydrationComp = page.renderHydrationComplication(WearGlanceableSurfacesPage.COMPLICATION_SHORT_TEXT)
        val workoutsComp = page.renderWeeklyWorkoutsComplication(WearGlanceableSurfacesPage.COMPLICATION_SHORT_TEXT)
        val daoSource = File(resolveProjectRootDir(), "wear/src/main/java/com/example/healthjournal/wear/data/local/WearDaos.kt").readText()
        val queries = Regex("""@Query\("([^"]+)"\)""").findAll(daoSource).map { it.groupValues[1] }.toList()

        // Assert: strict bound-profile isolation, intact UTF-8, and parameterized Room queries
        assertEquals(unicodeName, page.store.bindingFlow.value?.boundProfileName)
        assertEquals("250 / 2000 ml", tile.hydrationText)
        assertEquals("250ml", hydrationComp?.shortText)
        assertEquals("1 / 4", tile.workoutsText)
        assertEquals("1/4", workoutsComp?.shortText)
        assertEquals("118/76 mmHg", tile.latestVitalText)
        assertTrue(queries.isNotEmpty())
        queries.forEach { sql ->
            assertFalse("Unparameterized SQL interpolation found: $sql", sql.contains("$"))
        }
    }
}
