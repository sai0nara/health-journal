package com.example.healthjournal.wear.workout

import com.example.healthjournal.core.domain.CorePresetExercise
import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.domain.CoreWarmupOutcome
import com.example.healthjournal.core.domain.CoreWorkoutDomain
import com.example.healthjournal.core.domain.CoreWorkoutType
import com.example.healthjournal.wear.sync.FakeWearQueuePersistence
import com.example.healthjournal.wear.sync.OutboundMutationQueue
import com.google.gson.Gson
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutRunnerReducerTest {

    private val samplePreset = WorkoutPresetOption(
        id = "p-1",
        name = "Push Day",
        exercises = listOf(
            CorePresetExercise("bench", "Bench Press", targetSets = 2, defaultReps = 8, defaultWeightKg = 60.0, restSeconds = 2)
        ),
        warmupName = "Mobility",
        warmupDurationSeconds = 2
    )

    @Test
    fun presetWithWarmup_runsCountdownRestHapticsAndCompletesWithFallbackCalories() {
        var nextId = 0
        val start = WorkoutRunnerReducer.reduce(
            current = WorkoutRunnerState(unitSystem = CoreUnitSystem.METRIC),
            intent = WorkoutRunnerIntent.SelectPreset(samplePreset),
            nowMs = 1_000L,
            newSessionId = { "wo-${++nextId}" }
        )
        assertEquals(WorkoutRunnerStage.WARMUP, start.state.stage)
        assertTrue(start.effects.contains(WorkoutSideEffect.ShowOngoing))

        // Tick warm-up to 0 -> COMPLETED + haptic
        val t1 = WorkoutRunnerReducer.reduce(start.state, WorkoutRunnerIntent.TickSecond, 2_000L, { "unused" })
        val t2 = WorkoutRunnerReducer.reduce(t1.state, WorkoutRunnerIntent.TickSecond, 3_000L, { "unused" })
        assertEquals(WorkoutRunnerStage.WORK_SET, t2.state.stage)
        assertEquals(CoreWarmupOutcome.COMPLETED, t2.state.warmupOutcome)
        assertTrue(t2.effects.contains(WorkoutSideEffect.TriggerTimerZeroHaptic))

        // Edit weight/reps and complete set 1 -> enters REST (2s)
        val steppedW = WorkoutRunnerReducer.reduce(t2.state, WorkoutRunnerIntent.StepWeight(1), 4_000L, { "unused" })
        val steppedR = WorkoutRunnerReducer.reduce(steppedW.state, WorkoutRunnerIntent.StepReps(2), 4_000L, { "unused" })
        assertEquals(62.5, steppedR.state.editingWeightKg, 0.01)
        assertEquals(10, steppedR.state.editingReps)

        val set1 = WorkoutRunnerReducer.reduce(steppedR.state, WorkoutRunnerIntent.CompleteCurrentSet, 5_000L, { "unused" })
        assertEquals(WorkoutRunnerStage.REST, set1.state.stage)
        assertEquals(2, set1.state.restRemainingSeconds)
        assertEquals(1, set1.state.completedSetsCount)

        // +15s then SkipRest
        val plus15 = WorkoutRunnerReducer.reduce(set1.state, WorkoutRunnerIntent.AddRest15Seconds, 6_000L, { "unused" })
        assertEquals(17, plus15.state.restRemainingSeconds)
        val backToWork = WorkoutRunnerReducer.reduce(plus15.state, WorkoutRunnerIntent.SkipRest, 7_000L, { "unused" })
        assertEquals(WorkoutRunnerStage.WORK_SET, backToWork.state.stage)
        assertEquals(2, backToWork.state.currentSetNumber)

        // Complete final set -> SUMMARY with CalorieEstimator fallback
        val done = WorkoutRunnerReducer.reduce(backToWork.state, WorkoutRunnerIntent.CompleteCurrentSet, 8_000L, { "unused" })
        assertEquals(WorkoutRunnerStage.SUMMARY, done.state.stage)
        val expectedFallback = CoreWorkoutDomain.estimateCalories(CoreWorkoutType.FITNESS, 1.0, 70.0)
        assertEquals(expectedFallback, done.state.summary!!.caloriesKcal, 0.01)
        assertNull(done.state.summary!!.meanHeartRateBpm)
        assertTrue(done.effects.any { it is WorkoutSideEffect.CompleteAndSyncSession })
    }

    @Test
    fun skipWarmup_existingSessionPrompt_ambientAndMeasuredSensors() {
        val start = WorkoutRunnerReducer.reduce(
            WorkoutRunnerState(unitSystem = CoreUnitSystem.IMPERIAL),
            WorkoutRunnerIntent.SelectPreset(samplePreset),
            nowMs = 1_000L,
            newSessionId = { "wo-1" }
        ).state

        // Attempt to start standalone while active -> prompts
        val prompt = WorkoutRunnerReducer.reduce(
            start,
            WorkoutRunnerIntent.SelectStandalone(CoreWorkoutType.RUN),
            nowMs = 1_500L,
            newSessionId = { "wo-2" }
        )
        assertEquals(WorkoutRunnerStage.EXISTING_UNFINISHED_PROMPT, prompt.state.stage)

        // Resume restores WARMUP
        val resumed = WorkoutRunnerReducer.reduce(prompt.state, WorkoutRunnerIntent.ResumeExisting, 2_000L, { "x" }).state
        assertEquals(WorkoutRunnerStage.WARMUP, resumed.stage)

        val skipped = WorkoutRunnerReducer.reduce(resumed, WorkoutRunnerIntent.SkipWarmup, 2_100L, { "x" }).state
        assertEquals(CoreWarmupOutcome.SKIPPED, skipped.warmupOutcome)
        assertEquals(WorkoutRunnerStage.WORK_SET, skipped.stage)

        // Ambient mode keeps workout active
        val ambient = WorkoutRunnerReducer.reduce(skipped, WorkoutRunnerIntent.AmbientModeChanged(true), 2_200L, { "x" }).state
        assertTrue(ambient.isAmbientMode)
        assertTrue(ambient.isSessionUnfinished)

        // Sensor readings populate mean HR & measured calories
        val hr1 = WorkoutRunnerReducer.reduce(ambient, WorkoutRunnerIntent.SensorReadingReceived(140, 120.5), 3_000L, { "x" }).state
        val hr2 = WorkoutRunnerReducer.reduce(hr1, WorkoutRunnerIntent.SensorReadingReceived(150, null), 4_000L, { "x" }).state
        val finished = WorkoutRunnerReducer.reduce(hr2, WorkoutRunnerIntent.FinishWorkout, 5_000L, { "x" }).state
        assertEquals(145, finished.summary?.meanHeartRateBpm)
        assertEquals(120.5, finished.summary!!.caloriesKcal, 0.01)

        // Sensor denied clears live HR
        val denied = WorkoutRunnerReducer.reduce(hr2, WorkoutRunnerIntent.SensorStatusChanged(ExerciseSensorStatus.DISABLED_OR_DENIED), 6_000L, { "x" }).state
        assertNull(denied.liveHeartRateBpm)
        assertFalse(finished.isAmbientMode)
    }

    @Test
    fun repository_isolatesActiveAndDiscardedAndRecoversFromCrashAndEnqueuesCompleted() = runTest {
        val wStore = InMemoryWearWorkoutStore()
        val qStore = FakeWearQueuePersistence()
        val queue = OutboundMutationQueue(qStore)
        var commits = 0
        val repo = WearWorkoutRepository(wStore, queue, onLocalMutationCommitted = { commits++ }, nowMs = { 9_000L })

        val started = WorkoutRunnerReducer.reduce(
            WorkoutRunnerState(),
            WorkoutRunnerIntent.SelectPreset(samplePreset.copy(warmupDurationSeconds = null)),
            nowMs = 1_000L,
            newSessionId = { "wo-crash" }
        ).state
        repo.checkpointLocalSession(started)
        assertEquals(0, qStore.getQueueCount()) // ACTIVE never queued!

        // Simulate process death & recovery
        val recovered = repo.loadInitialRunnerState()
        assertEquals("wo-crash", recovered.sessionId)
        assertEquals(WorkoutRunnerStage.WORK_SET, recovered.stage)
        assertEquals(1, recovered.currentSetNumber)

        // Complete -> atomically queues 1 COMPLETED WorkoutSession (phone derives linked #Exercises entry)
        val done = WorkoutRunnerReducer.reduce(recovered, WorkoutRunnerIntent.FinishWorkout, 9_000L, { "x" })
        repo.completeAndEnqueueSession(done.state, done.state.summary!!)
        assertEquals(1, qStore.getQueueCount())
        assertEquals(1, commits)
        assertTrue(wStore.journals.containsKey(CoreWorkoutDomain.linkedJournalEntryId("wo-crash")))

        // Discard deletes locally with zero additional queue writes
        repo.deleteLocalSession("wo-crash")
        assertNull(wStore.sessions["wo-crash"])
        assertEquals(1, qStore.getQueueCount())
        val _gsonCheck = Gson().toJson(samplePreset)
        assertTrue(_gsonCheck.contains("Bench Press"))
    }

    @Test
    fun finishDuringWarmupAndBodyweightSet_populateRichSummaryAndMarkWarmupSkipped() {
        val bwPreset = WorkoutPresetOption(
            id = "p-bw",
            name = "Core Flow",
            exercises = listOf(
                CorePresetExercise("pushup", "Push-ups", targetSets = 2, defaultReps = 12, defaultWeightKg = 0.0, restSeconds = 0),
                CorePresetExercise("bench", "Bench Press", targetSets = 2, defaultReps = 8, defaultWeightKg = 50.0, restSeconds = 0)
            ),
            warmupName = "Elipse",
            warmupDurationSeconds = 300
        )
        val started = WorkoutRunnerReducer.reduce(
            WorkoutRunnerState(),
            WorkoutRunnerIntent.SelectPreset(bwPreset),
            nowMs = 1_000L,
            newSessionId = { "wo-bw" }
        ).state
        assertEquals(WorkoutRunnerStage.WARMUP, started.stage)

        // Finish directly during warm-up -> outcome becomes SKIPPED and summary carries all exercises
        val earlyFinish = WorkoutRunnerReducer.reduce(started, WorkoutRunnerIntent.FinishWorkout, 56_000L, { "unused" }).state
        assertEquals(CoreWarmupOutcome.SKIPPED, earlyFinish.warmupOutcome)
        val earlySummary = earlyFinish.summary!!
        assertEquals("Core Flow", earlySummary.label)
        assertEquals(4, earlySummary.totalPlannedSets)
        assertEquals(0, earlySummary.completedSets)
        assertEquals(0.0, earlySummary.tonnageKg, 0.01)
        assertEquals(CoreWarmupOutcome.SKIPPED, earlySummary.warmupOutcome)
        assertEquals(2, earlySummary.exercises.size)

        // Skip warm-up and complete 0 kg bodyweight sets + 1 weighted set
        val afterSkip = WorkoutRunnerReducer.reduce(started, WorkoutRunnerIntent.SkipWarmup, 2_000L, { "unused" }).state
        val bw1 = WorkoutRunnerReducer.reduce(afterSkip, WorkoutRunnerIntent.CompleteCurrentSet, 3_000L, { "unused" }).state
        assertEquals(1, bw1.completedSetsCount)
        val bw2 = WorkoutRunnerReducer.reduce(bw1, WorkoutRunnerIntent.CompleteCurrentSet, 4_000L, { "unused" }).state
        assertEquals(2, bw2.completedSetsCount)
        val w1 = WorkoutRunnerReducer.reduce(bw2, WorkoutRunnerIntent.CompleteCurrentSet, 5_000L, { "unused" }).state
        val done = WorkoutRunnerReducer.reduce(w1, WorkoutRunnerIntent.FinishWorkout, 6_000L, { "unused" }).state
        val summary = done.summary!!
        assertEquals(3, summary.completedSets)
        assertEquals(4, summary.totalPlannedSets)
        assertEquals(400.0, summary.tonnageKg, 0.01)
        assertEquals("Elipse", summary.warmupName)
    }
}
