package com.example.healthjournal.wear.viewmodel

import com.example.healthjournal.core.domain.CorePresetExercise
import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.domain.CoreWorkoutType
import com.example.healthjournal.core.sync.WearEntityType
import com.example.healthjournal.core.sync.WearMutationEnvelopeDto
import com.example.healthjournal.core.sync.WearMutationOperation
import com.example.healthjournal.core.sync.WearWaterRecordDto
import com.example.healthjournal.wear.data.local.WearWorkoutPresetEntity
import com.example.healthjournal.wear.sync.FakeWearQueuePersistence
import com.example.healthjournal.wear.sync.OutboundMutationQueue
import com.google.gson.Gson
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import com.example.healthjournal.wear.workout.ExerciseSensorStatus
import com.example.healthjournal.wear.workout.InMemoryWearWorkoutStore
import com.example.healthjournal.wear.workout.NoOpWorkoutOngoingController
import com.example.healthjournal.wear.workout.SensorUpdatePayload
import com.example.healthjournal.wear.workout.WearWorkoutRepository
import com.example.healthjournal.wear.workout.WorkoutOngoingController
import com.example.healthjournal.wear.workout.WorkoutRunnerIntent
import com.example.healthjournal.wear.workout.WorkoutRunnerStage
import com.example.healthjournal.wear.workout.WorkoutSensorController
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeSensorController(private val status: ExerciseSensorStatus) : WorkoutSensorController {
    var starts = 0
    var stops = 0
    override suspend fun start(
        workoutType: CoreWorkoutType,
        onStatus: (ExerciseSensorStatus) -> Unit,
        onReading: (SensorUpdatePayload) -> Unit
    ) {
        starts++
        onStatus(status)
        if (status == ExerciseSensorStatus.ACTIVE) {
            onReading(SensorUpdatePayload(heartRateBpm = 144, caloriesTotalKcal = 180.0))
        }
    }
    override suspend fun stop() { stops++ }
}

private class FakeOngoingController : WorkoutOngoingController {
    var shows = 0
    var cancels = 0
    override fun show() { shows++ }
    override fun cancel() { cancels++ }
}

class WorkoutViewModelTest {

    @Test
    fun lifecycle_startsSensorsOngoingCheckpointsCompletesAndCancels() = runTest {
        val wStore = InMemoryWearWorkoutStore()
        val qStore = FakeWearQueuePersistence()
        val queue = OutboundMutationQueue(qStore)
        val repo = WearWorkoutRepository(wStore, queue, nowMs = { 5_000L })
        val sensors = FakeSensorController(ExerciseSensorStatus.ACTIVE)
        val ongoing = FakeOngoingController()
        var haptics = 0
        val vm = WorkoutViewModel(repo, sensors, ongoing, onTimerZeroHaptic = { haptics++ }, nowMs = { 5_000L }, idGenerator = { "wo-vm" })

        vm.loadInitialState()
        assertEquals(WorkoutRunnerStage.PICKER, vm.uiState.value.stage)

        vm.dispatch(WorkoutRunnerIntent.SelectStandalone(CoreWorkoutType.RUN))
        assertEquals(1, sensors.starts)
        assertEquals(1, ongoing.shows)
        assertEquals(144, vm.uiState.value.liveHeartRateBpm)
        assertEquals(0, qStore.getQueueCount())

        vm.dispatch(WorkoutRunnerIntent.TickSecond)
        vm.dispatch(WorkoutRunnerIntent.FinishWorkout)
        assertEquals(1, sensors.stops)
        assertEquals(1, ongoing.cancels)
        assertEquals(WorkoutRunnerStage.SUMMARY, vm.uiState.value.stage)
        assertEquals(1, qStore.getQueueCount())
        assertTrue(wStore.journals.containsKey("workout_entry_wo-vm"))
        assertEquals(180.0, vm.uiState.value.summary!!.caloriesKcal, 0.01)

        vm.dispatch(WorkoutRunnerIntent.CloseSummary)
        assertEquals(WorkoutRunnerStage.PICKER, vm.uiState.value.stage)
        assertEquals(0, haptics)
    }

    @Test
    fun discardActive_deletesLocalWithoutSyncing() = runTest {
        val wStore = InMemoryWearWorkoutStore()
        val qStore = FakeWearQueuePersistence()
        val repo = WearWorkoutRepository(wStore, OutboundMutationQueue(qStore), nowMs = { 5_000L })
        val sensors = FakeSensorController(ExerciseSensorStatus.DISABLED_OR_DENIED)
        val ongoing = FakeOngoingController()
        val vm = WorkoutViewModel(repo, sensors, ongoing, idGenerator = { "wo-disc" })

        vm.dispatch(WorkoutRunnerIntent.SelectStandalone(CoreWorkoutType.YOGA))
        assertNull(vm.uiState.value.liveHeartRateBpm)
        vm.dispatch(WorkoutRunnerIntent.DiscardActive)
        assertEquals(0, qStore.getQueueCount())
        assertTrue(wStore.sessions.isEmpty())
        assertEquals(WorkoutRunnerStage.PICKER, vm.uiState.value.stage)
        NoOpWorkoutOngoingController().cancel()
    }

    @Test
    fun loadInitialState_recoversUnfinishedSessionAndStartsSensorsOnGrant() = runTest {
        val wStore = InMemoryWearWorkoutStore()
        val qStore = FakeWearQueuePersistence()
        val repo = WearWorkoutRepository(wStore, OutboundMutationQueue(qStore), nowMs = { 5_000L })
        val sensors = FakeSensorController(ExerciseSensorStatus.ACTIVE)
        val ongoing = FakeOngoingController()
        val vm = WorkoutViewModel(repo, sensors, ongoing, nowMs = { 5_000L }, idGenerator = { "wo-rec" })

        vm.dispatch(WorkoutRunnerIntent.SelectStandalone(CoreWorkoutType.CYCLING))
        val vm2 = WorkoutViewModel(repo, sensors, ongoing, nowMs = { 6_000L }, idGenerator = { "wo-2" })
        vm2.loadInitialState()
        assertEquals("wo-rec", vm2.uiState.value.sessionId)
        assertEquals(144, vm2.uiState.value.liveHeartRateBpm)
        assertEquals(2, ongoing.shows)

        vm2.startSensorsForActiveSession()
        assertEquals(3, sensors.starts)
    }

    @Test
    fun finishWorkout_whenQueueFull_keepsWorkoutInWorkSetAndExposesQueueFullError() = runTest {
        val wStore = InMemoryWearWorkoutStore()
        val qStore = FakeWearQueuePersistence()
        val queue = OutboundMutationQueue(qStore)
        repeat(1_000) { idx ->
            queue.enqueue(
                WearMutationEnvelopeDto(
                    WearEntityType.WATER_LOG,
                    "w-$idx",
                    WearMutationOperation.UPSERT,
                    1_000L + idx,
                    water = WearWaterRecordDto("w-$idx", "2026-12-25", 1_000L, 1_000L, 250, null, 1_000L + idx)
                )
            )
        }
        assertEquals(1_000, qStore.getQueueCount())

        val repo = WearWorkoutRepository(wStore, queue, nowMs = { 5_000L })
        val sensors = FakeSensorController(ExerciseSensorStatus.ACTIVE)
        val ongoing = FakeOngoingController()
        val vm = WorkoutViewModel(repo, sensors, ongoing, nowMs = { 5_000L }, idGenerator = { "wo-full" })

        vm.dispatch(WorkoutRunnerIntent.SelectStandalone(CoreWorkoutType.RUN))
        vm.dispatch(WorkoutRunnerIntent.TickSecond)
        vm.dispatch(WorkoutRunnerIntent.FinishWorkout)

        assertEquals(WorkoutRunnerStage.WORK_SET, vm.uiState.value.stage)
        assertEquals("queue_full", vm.uiState.value.errorMessageKey)
        assertEquals(0, sensors.stops)
        assertEquals(0, ongoing.cancels)
        assertEquals(1_000, qStore.getQueueCount())
        assertEquals("ACTIVE", wStore.sessions["wo-full"]?.status)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun observePresets_updatesAvailablePresetsLiveWhenSnapshotArrivesAfterStartup() = runTest {
        val wStore = InMemoryWearWorkoutStore()
        val qStore = FakeWearQueuePersistence()
        val repo = WearWorkoutRepository(wStore, OutboundMutationQueue(qStore), nowMs = { 5_000L })
        val vm = WorkoutViewModel(
            repo,
            FakeSensorController(ExerciseSensorStatus.DISABLED_OR_DENIED),
            FakeOngoingController(),
            nowMs = { 5_000L }
        )

        val job = launch { vm.observePresets() }
        vm.loadInitialState()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.availablePresets.isEmpty())

        val exercisesJson = Gson().toJson(
            listOf(CorePresetExercise("sq", "Squat", targetSets = 3, defaultReps = 8, defaultWeightKg = 80.0, restSeconds = 90))
        )
        wStore.emitBinding(wStore.binding!!.copy(unitSystem = CoreUnitSystem.IMPERIAL.name))
        wStore.emitPresets(
            listOf(
                WearWorkoutPresetEntity(
                    id = "preset-1",
                    profileId = wStore.binding!!.boundProfileId,
                    name = "Leg Day",
                    scheduledDay = "MONDAY",
                    exercisesJson = exercisesJson,
                    lastModifiedMs = 10_000L
                )
            )
        )
        advanceUntilIdle()

        assertEquals(CoreUnitSystem.IMPERIAL, vm.uiState.value.unitSystem)
        assertEquals(1, vm.uiState.value.availablePresets.size)
        assertEquals("Leg Day", vm.uiState.value.availablePresets.single().name)
        assertEquals("Squat", vm.uiState.value.availablePresets.single().exercises.single().exerciseName)
        job.cancel()
    }
}
