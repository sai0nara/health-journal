package com.example.healthjournal.wear.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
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
import org.junit.Rule
import org.junit.Test

private class StubWearQueuePersistence : WearQueuePersistence {
    var binding: WearBindingStateEntity? = null
    override suspend fun <T> runInTransaction(block: suspend () -> T): T = block()
    override suspend fun getBindingState(): WearBindingStateEntity? = binding
    override suspend fun upsertBindingState(state: WearBindingStateEntity) { binding = state }
    override suspend fun getQueueCount(): Int = 0
    override suspend fun getMutation(entityUuid: String): OutboundMutationEntity? = null
    override suspend fun getAllMutations(): List<OutboundMutationEntity> = emptyList()
    override suspend fun upsertMutation(mutation: OutboundMutationEntity) = Unit
    override suspend fun markInFlight(batchId: String, entityUuids: List<String>) = Unit
    override suspend fun clearInFlight(batchId: String) = Unit
    override suspend fun deleteByInFlightBatch(batchId: String) = Unit
    override suspend fun clearAllMutations() = Unit
    override suspend fun getJournalEntry(entryId: String): WearJournalEntryEntity? = null
    override suspend fun upsertJournalEntry(entry: WearJournalEntryEntity, tags: List<String>) = Unit
    override suspend fun getWaterLog(id: String): WearWaterLogEntity? = null
    override suspend fun upsertWaterLog(entry: WearWaterLogEntity) = Unit
    override suspend fun getWorkoutSession(sessionId: String): WearWorkoutSessionEntity? = null
    override suspend fun upsertWorkoutSession(session: WearWorkoutSessionEntity) = Unit
    override suspend fun replacePresets(presets: List<WearWorkoutPresetEntity>) = Unit
    override suspend fun clearAllCachedDomainData() = Unit
}

private class StubWearDataLayerClient : WearDataLayerClient {
    override suspend fun hasAnyPairedPhoneNode(): Boolean = true
    override suspend fun findReachablePhoneNode(): PhoneNodeInfo? = PhoneNodeInfo("p1", "Phone")
    override suspend fun sendBatchPayload(nodeId: String, payload: EncodedWearPayload.Ready): Boolean = true
    override suspend fun sendSyncRequest(nodeId: String): Boolean = true
}

class WearDeepLinkNavigationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun renderStartRoute(startRoute: String, viewport: WearViewportSpec) {
        val queue = OutboundMutationQueue(StubWearQueuePersistence())
        val captureRepo = WearCaptureRepository(InMemoryWearCaptureStore(), queue)
        val workoutRepo = WearWorkoutRepository(InMemoryWearWorkoutStore(), queue)
        val syncEngine = WearSyncEngine(queue, StubWearDataLayerClient())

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
        composeRule.onNodeWithTag("wear_vital_cat_bp").assertIsDisplayed()
    }
}
