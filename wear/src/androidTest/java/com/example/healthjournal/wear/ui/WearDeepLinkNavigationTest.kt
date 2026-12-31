package com.example.healthjournal.wear.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import com.example.healthjournal.core.domain.CoreHydrationValidation
import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.sync.EncodedWearPayload
import com.example.healthjournal.wear.data.InMemoryWearCaptureStore
import com.example.healthjournal.wear.data.WearCaptureRepository
import com.example.healthjournal.wear.navigation.WearAppNavHost
import com.example.healthjournal.wear.navigation.WearRoutes
import com.example.healthjournal.wear.data.local.OutboundMutationEntity
import com.example.healthjournal.wear.data.local.WearBindingStateEntity
import com.example.healthjournal.wear.data.local.WearJournalEntryEntity
import com.example.healthjournal.wear.data.local.WearWaterLogEntity
import com.example.healthjournal.wear.data.local.WearWorkoutPresetEntity
import com.example.healthjournal.wear.data.local.WearWorkoutSessionEntity
import com.example.healthjournal.wear.sync.OutboundMutationQueue
import com.example.healthjournal.wear.sync.PhoneNodeInfo
import com.example.healthjournal.wear.sync.WearDataLayerClient
import com.example.healthjournal.wear.sync.WearQueuePersistence
import com.example.healthjournal.wear.sync.WearSyncEngine
import com.example.healthjournal.wear.ui.components.LocalWearViewportOverride
import com.example.healthjournal.wear.ui.components.WearViewportSpec
import com.example.healthjournal.wear.ui.theme.WearHealthJournalTheme
import com.example.healthjournal.wear.viewmodel.HydrationViewModel
import com.example.healthjournal.wear.viewmodel.JournalNoteViewModel
import com.example.healthjournal.wear.viewmodel.VitalEntryViewModel
import com.example.healthjournal.wear.viewmodel.WatchHomeViewModel
import com.example.healthjournal.wear.viewmodel.WorkoutViewModel
import com.example.healthjournal.wear.workout.InMemoryWearWorkoutStore
import com.example.healthjournal.wear.workout.NoOpWorkoutOngoingController
import com.example.healthjournal.wear.workout.NoOpWorkoutSensorController
import com.example.healthjournal.wear.workout.WearWorkoutRepository
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.ZoneId

private class StubWearQueuePersistence(
    var binding: WearBindingStateEntity? = null
) : WearQueuePersistence {
    val waterLogs = mutableListOf<WearWaterLogEntity>()
    var mutationsCount: Int = 0

    override suspend fun <T> runInTransaction(block: suspend () -> T): T = block()
    override suspend fun getBindingState(): WearBindingStateEntity? = binding
    override suspend fun upsertBindingState(state: WearBindingStateEntity) { binding = state }
    override suspend fun getQueueCount(): Int = mutationsCount
    override suspend fun getMutation(entityUuid: String): OutboundMutationEntity? = null
    override suspend fun getAllMutations(): List<OutboundMutationEntity> = emptyList()
    override suspend fun upsertMutation(mutation: OutboundMutationEntity) { mutationsCount += 1 }
    override suspend fun markInFlight(batchId: String, entityUuids: List<String>) = Unit
    override suspend fun clearInFlight(batchId: String) = Unit
    override suspend fun deleteByInFlightBatch(batchId: String) = Unit
    override suspend fun clearAllMutations() { mutationsCount = 0 }
    override suspend fun getJournalEntry(entryId: String): WearJournalEntryEntity? = null
    override suspend fun upsertJournalEntry(entry: WearJournalEntryEntity, tags: List<String>) = Unit
    override suspend fun getWaterLog(id: String): WearWaterLogEntity? = waterLogs.firstOrNull { it.id == id }
    override suspend fun upsertWaterLog(entry: WearWaterLogEntity) {
        waterLogs.removeAll { it.id == entry.id }
        waterLogs += entry
    }
    override suspend fun getWorkoutSession(sessionId: String): WearWorkoutSessionEntity? = null
    override suspend fun upsertWorkoutSession(session: WearWorkoutSessionEntity) = Unit
    override suspend fun replacePresets(presets: List<WearWorkoutPresetEntity>) = Unit
    override suspend fun clearAllCachedDomainData() { waterLogs.clear() }
}

private class StubWearDataLayerClient(
    private val pairedNodePresent: Boolean = true,
    private val reachableNode: PhoneNodeInfo? = PhoneNodeInfo("p1", "Phone")
) : WearDataLayerClient {
    override suspend fun hasAnyPairedPhoneNode(): Boolean = pairedNodePresent
    override suspend fun findReachablePhoneNode(): PhoneNodeInfo? = reachableNode
    override suspend fun sendBatchPayload(nodeId: String, payload: EncodedWearPayload.Ready): Boolean = true
    override suspend fun sendSyncRequest(nodeId: String): Boolean = true
}

class WearDeepLinkNavigationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun renderStartRoute(
        startRoute: String,
        viewport: WearViewportSpec,
        persistence: StubWearQueuePersistence = StubWearQueuePersistence(),
        captureStore: InMemoryWearCaptureStore = InMemoryWearCaptureStore(),
        workoutStore: InMemoryWearWorkoutStore = InMemoryWearWorkoutStore(),
        dataLayerClient: StubWearDataLayerClient = StubWearDataLayerClient()
    ) {
        val queue = OutboundMutationQueue(persistence)
        val captureRepo = WearCaptureRepository(captureStore, queue)
        val workoutRepo = WearWorkoutRepository(workoutStore, queue)
        val syncEngine = WearSyncEngine(queue, dataLayerClient)

        composeRule.setContent {
            CompositionLocalProvider(LocalWearViewportOverride provides viewport) {
                WearHealthJournalTheme {
                    WearAppNavHost(
                        startDestination = startRoute,
                        homeViewModel = WatchHomeViewModel(captureRepo, syncEngine),
                        hydrationViewModel = HydrationViewModel(captureRepo),
                        vitalEntryViewModel = VitalEntryViewModel(captureRepo),
                        journalNoteViewModel = JournalNoteViewModel(captureRepo),
                        workoutViewModel = WorkoutViewModel(
                            workoutRepo,
                            NoOpWorkoutSensorController(),
                            NoOpWorkoutOngoingController()
                        )
                    )
                }
            }
        }
    }

    @Test
    fun tileDeepLink_water_opensHydrationScreenOnRound192() {
        renderStartRoute(WearRoutes.WATER, WearViewportSpec(192f, 192f, isRound = true))
        composeRule.onNodeWithTag("wear_water_add_preset").assertIsDisplayed()
    }

    @Test
    fun tileDeepLink_workouts_opensWorkoutPickerOnSquare200x240() {
        renderStartRoute(WearRoutes.WORKOUTS, WearViewportSpec(200f, 240f, isRound = false))
        composeRule.onNodeWithTag("wear_workout_type_run").assertIsDisplayed()
    }

    @Test
    fun tileDeepLink_vitals_opensVitalsCategoryPickerOnRound227() {
        renderStartRoute(WearRoutes.VITALS, WearViewportSpec(227f, 227f, isRound = true))
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("wear_vital_cat_blood_pressure"))
        composeRule.onNodeWithTag("wear_vital_cat_blood_pressure").assertIsDisplayed()
    }

    @Test
    fun tc002_unpairedDeepLink_home_disablesCaptureChipsAndPerformsZeroWrites() {
        val unpairedBinding = WearBindingStateEntity(
            boundProfileId = "self",
            boundProfileName = "Me",
            watchBindingEpoch = 1L,
            unitSystem = CoreUnitSystem.METRIC.name,
            dailyWaterTargetMl = 2_000,
            weeklyWorkoutTarget = 4,
            lastPhoneSyncAtMs = null
        )
        val persistence = StubWearQueuePersistence(binding = unpairedBinding)
        val captureStore = InMemoryWearCaptureStore(initialBinding = unpairedBinding)
        val workoutStore = InMemoryWearWorkoutStore(binding = unpairedBinding)

        renderStartRoute(
            startRoute = WearRoutes.HOME,
            viewport = WearViewportSpec(192f, 192f, isRound = true),
            persistence = persistence,
            captureStore = captureStore,
            workoutStore = workoutStore,
            dataLayerClient = StubWearDataLayerClient(pairedNodePresent = false, reachableNode = null)
        )

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wear_home_sync_status").assertIsDisplayed()
        composeRule.onNodeWithTag("wear_home_retry_sync").assertIsDisplayed()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("wear_home_chip_workouts"))
        composeRule.onNodeWithTag("wear_home_chip_workouts").assertIsNotEnabled()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("wear_home_chip_water"))
        composeRule.onNodeWithTag("wear_home_chip_water").assertIsNotEnabled()
        assertEquals(0, captureStore.waterFlow.value.size)
        assertEquals(0, persistence.mutationsCount)
    }

    @Test
    fun tc008_pairedDeepLink_water_displaysSeededTotalWithZeroAutoWritesOnLaunch() {
        val pairedBinding = WearBindingStateEntity(
            boundProfileId = "self",
            boundProfileName = "Me",
            watchBindingEpoch = 1L,
            unitSystem = CoreUnitSystem.METRIC.name,
            dailyWaterTargetMl = 2_000,
            weeklyWorkoutTarget = 4,
            lastPhoneSyncAtMs = 1_000L
        )
        val persistence = StubWearQueuePersistence(binding = pairedBinding)
        val captureStore = InMemoryWearCaptureStore(initialBinding = pairedBinding)
        val nowMs = System.currentTimeMillis()
        val today = CoreHydrationValidation.captureLocalDate(nowMs, ZoneId.systemDefault())
        captureStore.waterFlow.value = listOf(
            WearWaterLogEntity(
                id = "w-seed-1",
                profileId = "self",
                localDate = today,
                timestampMs = nowMs,
                createdAtMs = nowMs,
                amountMl = 500,
                deletedAtMs = null,
                lastModifiedMs = nowMs
            )
        )

        renderStartRoute(
            startRoute = WearRoutes.WATER,
            viewport = WearViewportSpec(192f, 192f, isRound = true),
            persistence = persistence,
            captureStore = captureStore
        )

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wear_water_progress").assertTextEquals("500 / 2000 ml")
        composeRule.onNodeWithTag("wear_water_add_preset").assertIsDisplayed()
        assertEquals(1, captureStore.waterFlow.value.size)
        assertEquals(500, captureStore.waterFlow.value.first().amountMl)
        assertEquals(0, persistence.mutationsCount)
    }

    @Test
    fun tc009_pairedDeepLink_workoutsWithLocalActiveSession_rehydratesActiveSessionWithZeroQueueWrites() {
        val pairedBinding = WearBindingStateEntity(
            boundProfileId = "self",
            boundProfileName = "Me",
            watchBindingEpoch = 1L,
            unitSystem = CoreUnitSystem.METRIC.name,
            dailyWaterTargetMl = 2_000,
            weeklyWorkoutTarget = 4,
            lastPhoneSyncAtMs = 1_000L
        )
        val persistence = StubWearQueuePersistence(binding = pairedBinding)
        val captureStore = InMemoryWearCaptureStore(initialBinding = pairedBinding)
        val workoutStore = InMemoryWearWorkoutStore(binding = pairedBinding)
        workoutStore.sessions["s-local-1"] = WearWorkoutSessionEntity(
            sessionId = "s-local-1",
            profileId = "self",
            type = "RUNNING",
            status = "ACTIVE",
            startTimestampMs = 1_000L,
            elapsedSeconds = 95L,
            lastModifiedMs = 1_000L
        )

        renderStartRoute(
            startRoute = WearRoutes.WORKOUTS,
            viewport = WearViewportSpec(200f, 240f, isRound = false),
            persistence = persistence,
            captureStore = captureStore,
            workoutStore = workoutStore
        )

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wear_workout_live_hr").assertIsDisplayed()
        assertEquals(1, workoutStore.sessions.size)
        assertEquals(0, persistence.mutationsCount)
    }
}
