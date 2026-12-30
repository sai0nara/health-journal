package com.example.healthjournal.sync.wear

import com.example.healthjournal.core.domain.CoreStrengthExercise
import com.example.healthjournal.core.domain.CoreStrengthSet
import com.example.healthjournal.core.domain.CoreWarmupOutcome
import com.example.healthjournal.core.domain.CoreWearSyncContract
import com.example.healthjournal.core.domain.CoreWorkoutDomain
import com.google.gson.Gson
import com.example.healthjournal.core.sync.WearEntityType
import com.example.healthjournal.core.sync.WearJournalRecordDto
import com.example.healthjournal.core.sync.WearMutationBatchDto
import com.example.healthjournal.core.sync.WearMutationEnvelopeDto
import com.example.healthjournal.core.sync.WearMutationOperation
import com.example.healthjournal.core.sync.WearWaterRecordDto
import com.example.healthjournal.core.sync.WearWorkoutSessionDto
import com.example.healthjournal.data.local.DeletedEntry
import com.example.healthjournal.data.local.InMemoryWatchBindingStore
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.ProcessedWatchBatchEntity
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.WatchBindingState
import com.example.healthjournal.data.local.WaterLogEntry
import com.example.healthjournal.data.local.WorkoutSession
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FakePhoneWearSyncPersistence : PhoneWearSyncPersistence {
    val batches = linkedMapOf<String, ProcessedWatchBatchEntity>()
    val journals = linkedMapOf<String, Pair<JournalEntry, List<String>>>()
    val tombstones = linkedMapOf<String, DeletedEntry>()
    val waters = linkedMapOf<String, WaterLogEntry>()
    val workouts = linkedMapOf<String, WorkoutSession>()

    override suspend fun <T> runInTransaction(block: suspend () -> T): T = block()
    override suspend fun getProcessedBatch(batchId: String): ProcessedWatchBatchEntity? = batches[batchId]
    override suspend fun recordProcessedBatch(entity: ProcessedWatchBatchEntity) { batches[entity.batchId] = entity }
    override suspend fun pruneProcessedBatches(cutoffMs: Long, keepCount: Int) {
        batches.entries.removeAll { it.value.processedAt < cutoffMs }
        val sorted = batches.values.sortedByDescending { it.processedAt }.take(keepCount).map { it.batchId }.toSet()
        batches.keys.retainAll(sorted)
    }
    override suspend fun getJournalEntry(profileId: String, entryId: String): JournalEntry? =
        journals[entryId]?.first?.takeIf { it.profileId == profileId }
    override suspend fun getJournalTombstone(profileId: String, entryId: String): DeletedEntry? =
        tombstones[entryId]?.takeIf { it.profileId == profileId }
    override suspend fun upsertJournalEntry(entry: JournalEntry, canonicalTags: List<String>) {
        journals[entry.entry_id] = entry to canonicalTags
    }
    override suspend fun recordJournalTombstone(profileId: String, entryId: String, deletedAtMs: Long) {
        journals.remove(entryId)
        tombstones[entryId] = DeletedEntry(entryId, deletedAtMs, profileId)
    }
    override suspend fun getWaterLog(profileId: String, id: String): WaterLogEntry? =
        waters[id]?.takeIf { it.profileId == profileId }
    override suspend fun upsertWaterLog(entry: WaterLogEntry) { waters[entry.id] = entry }
    override suspend fun getWorkoutSession(profileId: String, sessionId: String): WorkoutSession? =
        workouts[sessionId]?.takeIf { it.profileId == profileId }
    override suspend fun upsertWorkoutSession(session: WorkoutSession) { workouts[session.session_id] = session }
}

class PhoneWearSyncProcessorTest {

    private val now = 1_766_570_000_000L

    @Test
    fun processBatch_dropsStaleOrCorruptEpochAndTriggersReset() = runTest {
        val store = FakePhoneWearSyncPersistence()
        val binding = InMemoryWatchBindingStore(WatchBindingState(SELF_PROFILE_ID, watchBindingEpoch = 3L))
        val resets = mutableListOf<String>()
        var driveSyncs = 0
        val processor = PhoneWearSyncProcessor(
            store = store,
            bindingStore = binding,
            onRequestCorrectiveReset = { node, reason -> resets += "$node:$reason" },
            onDriveSyncRequested = { driveSyncs++ },
            nowMs = { now }
        )

        val ackStale = processor.processBatch(
            nodeId = "watch-1",
            batch = WearMutationBatchDto("b-stale", SELF_PROFILE_ID, watchBindingEpoch = 2L, now, now, emptyList())
        )
        assertTrue(ackStale.epochRejected)
        assertTrue(ackStale.requiresCacheReset)
        assertEquals(0, driveSyncs)
        assertEquals(listOf("watch-1:epoch_mismatch"), resets)
    }

    @Test
    fun processBatch_requestsCacheResetAfter30DayOfflineGap() = runTest {
        val store = FakePhoneWearSyncPersistence()
        val binding = InMemoryWatchBindingStore()
        var resetCalled = false
        val processor = PhoneWearSyncProcessor(
            store = store,
            bindingStore = binding,
            onRequestCorrectiveReset = { _, _ -> resetCalled = true },
            nowMs = { now }
        )

        val ack = processor.processBatch(
            "watch-1",
            WearMutationBatchDto(
                batchId = "b-gap",
                profileId = SELF_PROFILE_ID,
                watchBindingEpoch = 1L,
                sentAtMs = now,
                lastPhoneSyncAtMs = now - CoreWearSyncContract.TOMBSTONE_WINDOW_MS - 1L,
                items = emptyList()
            )
        )
        assertTrue(ack.requiresCacheReset)
        assertTrue(resetCalled)
    }

    @Test
    fun processBatch_handlesDuplicateBatchIdempotently() = runTest {
        val store = FakePhoneWearSyncPersistence()
        val binding = InMemoryWatchBindingStore()
        var driveSyncs = 0
        val processor = PhoneWearSyncProcessor(
            store = store,
            bindingStore = binding,
            onDriveSyncRequested = { driveSyncs++ },
            nowMs = { now }
        )
        val batch = WearMutationBatchDto(
            batchId = "b-dup",
            profileId = SELF_PROFILE_ID,
            watchBindingEpoch = 1L,
            sentAtMs = now,
            lastPhoneSyncAtMs = now - 1000L,
            items = listOf(
                WearMutationEnvelopeDto(
                    WearEntityType.WATER_LOG,
                    "w-1",
                    WearMutationOperation.UPSERT,
                    now - 500L,
                    water = WearWaterRecordDto("w-1", "2026-12-24", now - 500L, now - 500L, 250, null, now - 500L)
                )
            )
        )

        val first = processor.processBatch("watch-1", batch)
        assertEquals(1, first.acceptedCount)
        assertFalse(first.duplicateIgnored)
        assertEquals(1, driveSyncs)

        val second = processor.processBatch("watch-1", batch)
        assertTrue(second.duplicateIgnored)
        assertEquals(0, second.acceptedCount)
        assertEquals(1, driveSyncs)
    }

    @Test
    fun processBatch_clampsSmallFutureAndQuarantinesOutOfBoundsPerRecord() = runTest {
        val store = FakePhoneWearSyncPersistence()
        val binding = InMemoryWatchBindingStore()
        val processor = PhoneWearSyncProcessor(store = store, bindingStore = binding, nowMs = { now })

        val batch = WearMutationBatchDto(
            batchId = "b-skew",
            profileId = SELF_PROFILE_ID,
            watchBindingEpoch = 1L,
            sentAtMs = now,
            lastPhoneSyncAtMs = now - 1000L,
            items = listOf(
                WearMutationEnvelopeDto(
                    WearEntityType.WATER_LOG, "w-clamp", WearMutationOperation.UPSERT, now + 60_000L,
                    water = WearWaterRecordDto("w-clamp", "2026-12-24", now + 60_000L, now + 60_000L, 250, null, now + 60_000L)
                ),
                WearMutationEnvelopeDto(
                    WearEntityType.WATER_LOG, "w-old", WearMutationOperation.UPSERT, 1000L,
                    water = WearWaterRecordDto("w-old", "1970-01-01", 1000L, 1000L, 250, null, 1000L)
                ),
                WearMutationEnvelopeDto(
                    WearEntityType.WATER_LOG, "w-future", WearMutationOperation.UPSERT, now + 300_001L,
                    water = WearWaterRecordDto("w-future", "2026-12-24", now + 300_001L, now + 300_001L, 250, null, now + 300_001L)
                )
            )
        )

        val ack = processor.processBatch("watch-1", batch)
        assertEquals(1, ack.acceptedCount)
        assertEquals(2, ack.quarantinedSkewCount)
        assertEquals(now, store.waters["w-clamp"]?.timestamp)
        assertEquals(null, store.waters["w-old"])
        assertEquals(null, store.waters["w-future"])
    }

    @Test
    fun processBatch_commitsCompletedWorkoutAndLinkedExercisesJournalEntry() = runTest {
        val store = FakePhoneWearSyncPersistence()
        val binding = InMemoryWatchBindingStore()
        var hookCalls = 0
        val processor = PhoneWearSyncProcessor(
            store = store,
            bindingStore = binding,
            onCompletedWorkoutReceived = { _, hr -> if (hr == 152) hookCalls++ },
            nowMs = { now }
        )

        val batch = WearMutationBatchDto(
            batchId = "b-wo",
            profileId = SELF_PROFILE_ID,
            watchBindingEpoch = 1L,
            sentAtMs = now,
            lastPhoneSyncAtMs = now - 5_000L,
            items = listOf(
                WearMutationEnvelopeDto(
                    WearEntityType.WORKOUT_SESSION, "s-active", WearMutationOperation.UPSERT, now - 1000L,
                    workout = WearWorkoutSessionDto("s-active", "RUN", "ACTIVE", now - 2000L, null, 60L, lastModifiedMs = now - 1000L)
                ),
                WearMutationEnvelopeDto(
                    WearEntityType.WORKOUT_SESSION, "s-done", WearMutationOperation.UPSERT, now - 500L,
                    workout = WearWorkoutSessionDto(
                        "s-done", "RUN", "COMPLETED", now - 1_800_000L, now - 500L, 1_800L,
                        calories = 350.0, meanHeartRateBpm = 152, lastModifiedMs = now - 500L
                    )
                ),
                WearMutationEnvelopeDto(
                    WearEntityType.JOURNAL_ENTRY, "j-1", WearMutationOperation.UPSERT, now - 200L,
                    journal = WearJournalRecordDto("j-1", now - 200L, now - 200L, "Note", tags = listOf("DOCTOR", "doctor"))
                )
            )
        )

        val ack = processor.processBatch("watch-1", batch)
        assertEquals(2, ack.acceptedCount)
        assertEquals(1, hookCalls)
        assertEquals(null, store.workouts["s-active"])
        assertNotNull(store.workouts["s-done"])
        val linked = store.journals[CoreWorkoutDomain.linkedJournalEntryId("s-done")]
        assertNotNull(linked)
        assertEquals(152, linked!!.first.heart_rate_avg)
        assertEquals(listOf("exercises"), linked.second)
        assertEquals(listOf("doctor"), store.journals["j-1"]?.second)
    }

    @Test
    fun processBatch_routineWorkoutWritesPerformedExercisesAndWarmupToHistory() = runTest {
        val store = FakePhoneWearSyncPersistence()
        val binding = InMemoryWatchBindingStore()
        val processor = PhoneWearSyncProcessor(store = store, bindingStore = binding, nowMs = { now })
        val matrixJson = Gson().toJson(
            listOf(
                CoreStrengthExercise(
                    id = "ex-1",
                    name = "Squat",
                    targetSets = 2,
                    sets = listOf(
                        CoreStrengthSet("s1", kg = 80.0, reps = 5, completed = true),
                        CoreStrengthSet("s2", kg = 82.5, reps = 5, completed = true)
                    )
                )
            )
        )
        val batch = WearMutationBatchDto(
            batchId = "b-routine",
            profileId = SELF_PROFILE_ID,
            watchBindingEpoch = 1L,
            sentAtMs = now,
            lastPhoneSyncAtMs = now - 5_000L,
            items = listOf(
                WearMutationEnvelopeDto(
                    WearEntityType.WORKOUT_SESSION, "s-routine", WearMutationOperation.UPSERT, now - 500L,
                    workout = WearWorkoutSessionDto(
                        sessionId = "s-routine",
                        type = "FITNESS",
                        status = "COMPLETED",
                        startTimestampMs = now - 1_800_000L,
                        endTimestampMs = now - 500L,
                        elapsedSeconds = 1_800L,
                        calories = 260.0,
                        setMatrixJson = matrixJson,
                        routineName = "Leg Day",
                        warmupName = "Hip Openers",
                        warmupDurationSeconds = 120,
                        warmupOutcome = CoreWarmupOutcome.COMPLETED.name,
                        lastModifiedMs = now - 500L
                    )
                )
            )
        )

        val ack = processor.processBatch("watch-1", batch)
        assertEquals(1, ack.acceptedCount)
        val desc = store.journals[CoreWorkoutDomain.linkedJournalEntryId("s-routine")]!!.first.description
        assertTrue("Expected header in: $desc", desc.contains("Workout: Fitness, 30 min, 260 kcal"))
        assertTrue("Expected warmup in: $desc", desc.contains("Warm-up: Hip Openers · 2 min · Completed"))
        assertTrue("Expected routine name in: $desc", desc.contains("Leg Day"))
        assertTrue("Expected sets in: $desc", desc.contains("Squat: 2 sets · Set 1 80 kg (176.4 lb) × 5, Set 2 82.5 kg (181.9 lb) × 5"))
        assertTrue("Expected tonnage in: $desc", desc.contains("Tonnage: 812.5 kg (1791.3 lb)"))
    }

    @Test
    fun processBatch_earlyFinishedRoutineWithZeroCompletedSetsStillWritesAllPlannedExercises() = runTest {
        val store = FakePhoneWearSyncPersistence()
        val binding = InMemoryWatchBindingStore()
        val processor = PhoneWearSyncProcessor(store = store, bindingStore = binding, nowMs = { now })
        val matrixJson = Gson().toJson(
            listOf(
                CoreStrengthExercise(
                    id = "ex-1",
                    name = "Smith Machine Incline Press",
                    targetSets = 4,
                    targetReps = 10,
                    targetWeightKg = 27.5,
                    sets = listOf(CoreStrengthSet("s1", kg = 27.5, reps = 10, completed = false))
                )
            )
        )
        val batch = WearMutationBatchDto(
            batchId = "b-early",
            profileId = SELF_PROFILE_ID,
            watchBindingEpoch = 1L,
            sentAtMs = now,
            lastPhoneSyncAtMs = now - 5_000L,
            items = listOf(
                WearMutationEnvelopeDto(
                    WearEntityType.WORKOUT_SESSION, "s-early", WearMutationOperation.UPSERT, now - 500L,
                    workout = WearWorkoutSessionDto(
                        sessionId = "s-early",
                        type = "FITNESS",
                        status = "COMPLETED",
                        startTimestampMs = now - 60_000L,
                        endTimestampMs = now - 500L,
                        elapsedSeconds = 55L,
                        calories = 3.54,
                        setMatrixJson = matrixJson,
                        routineName = "Chest & Triceps",
                        warmupName = "Elipse",
                        warmupDurationSeconds = 300,
                        warmupOutcome = CoreWarmupOutcome.SKIPPED.name,
                        lastModifiedMs = now - 500L
                    )
                )
            )
        )

        processor.processBatch("watch-1", batch)
        val desc = store.journals[CoreWorkoutDomain.linkedJournalEntryId("s-early")]!!.first.description
        assertTrue("Expected decimal header in: $desc", desc.contains("Workout: Fitness, 0.9 min, 3.5 kcal"))
        assertTrue("Expected skipped warmup in: $desc", desc.contains("Warm-up: Elipse · 5 min · Skipped"))
        assertTrue("Expected escaped routine name in: $desc", desc.contains("Chest &amp; Triceps"))
        assertTrue("Expected uncompleted fallback in: $desc", desc.contains("Smith Machine Incline Press: 0/4 sets · 27.5 kg (60.6 lb) × 10"))
    }
}
