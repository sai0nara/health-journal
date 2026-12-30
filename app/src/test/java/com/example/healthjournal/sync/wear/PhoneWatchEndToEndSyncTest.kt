package com.example.healthjournal.sync.wear

import com.example.healthjournal.core.domain.CoreJournalNoteFormatter
import com.example.healthjournal.core.domain.CoreNoteResult
import com.example.healthjournal.core.domain.CorePresetExercise
import com.example.healthjournal.core.domain.CoreWarmupOutcome
import com.example.healthjournal.core.domain.CoreWatchNoteTag
import com.example.healthjournal.core.domain.CoreWorkoutDomain
import com.example.healthjournal.core.sync.EncodedWearPayload
import com.example.healthjournal.core.sync.WearEntityType
import com.example.healthjournal.core.sync.WearJournalRecordDto
import com.example.healthjournal.core.sync.WearMutationBatchDto
import com.example.healthjournal.core.sync.WearMutationEnvelopeDto
import com.example.healthjournal.core.sync.WearMutationOperation
import com.example.healthjournal.core.sync.WearPayloadCodec
import com.example.healthjournal.core.sync.WearWaterRecordDto
import com.example.healthjournal.core.sync.WearWorkoutSessionDto
import com.example.healthjournal.data.local.InMemoryWatchBindingStore
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.WatchBindingState
import com.example.healthjournal.data.local.WatchWorkoutHcLedgerDao
import com.example.healthjournal.data.local.WatchWorkoutHcLedgerEntity
import com.example.healthjournal.health.WorkoutHealthDataSource
import com.example.healthjournal.health.WorkoutHealthRecord
import com.google.gson.Gson
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class E2ELedgerDao : WatchWorkoutHcLedgerDao {
    val rows = linkedMapOf<String, WatchWorkoutHcLedgerEntity>()
    override suspend fun getBySessionId(sessionId: String): WatchWorkoutHcLedgerEntity? = rows[sessionId]
    override suspend fun insert(entity: WatchWorkoutHcLedgerEntity) { rows[entity.sessionId] = entity }
    override suspend fun deleteForProfile(profileId: String) { rows.entries.removeAll { it.value.profileId == profileId } }
}

private class E2EHealthConnectSource(var enabled: Boolean = true) : WorkoutHealthDataSource {
    val written = mutableListOf<WorkoutHealthRecord>()
    override suspend fun hasPermissions(): Boolean = enabled
    override suspend fun writeRecord(record: WorkoutHealthRecord): Boolean {
        written += record
        return true
    }
    override suspend fun readRecent(daysBack: Int): List<WorkoutHealthRecord> = emptyList()
}

/**
 * End-to-end JVM integration test covering the full phone-watch wire contract:
 * offline capture DTOs -> WearPayloadCodec encode/decode -> PhoneWearSyncProcessor
 * -> linked #Exercises JournalEntry -> at-most-once Health Connect write
 * -> Drive sync callback -> watchBindingEpoch switch fence.
 */
class PhoneWatchEndToEndSyncTest {

    private val now = 1_766_656_800_000L // 2026-12-25T10:00:00Z
    private val gson = Gson()

    @Test
    fun fullRoundTrip_offlineBatchToPhoneCommitHcOnceAndEpochFence() = runTest {
        val store = FakePhoneWearSyncPersistence()
        val binding = InMemoryWatchBindingStore(WatchBindingState(SELF_PROFILE_ID, watchBindingEpoch = 2L))
        val hcLedger = E2ELedgerDao()
        val hcSource = E2EHealthConnectSource(enabled = true)
        val hcWriter = WatchWorkoutHealthConnectWriter(
            ledgerDao = hcLedger,
            healthDataSource = hcSource,
            isHealthSyncEnabled = { true },
            nowMs = { now }
        )
        var driveSyncRequests = 0
        val resetReasons = mutableListOf<String>()
        val processor = PhoneWearSyncProcessor(
            store = store,
            bindingStore = binding,
            onRequestCorrectiveReset = { _, reason -> resetReasons += reason },
            onDriveSyncRequested = { driveSyncRequests++ },
            onCompletedWorkoutReceived = { session, _ -> hcWriter.writeCompletedWorkout(session) },
            nowMs = { now }
        )

        // 1. Construct watch offline captures: tombstoned water, live water, BP vital (Skip HR),
        //    Cyrillic + HTML-special note, and completed strength workout with warm-up + set matrix.
        val formattedNote = CoreJournalNoteFormatter.validateAndFormat(
            rawText = "Головная боль <острая> & усталость\nпосле бега",
            selectedTags = listOf(CoreWatchNoteTag.ILLNESS, CoreWatchNoteTag.EXERCISES)
        ) as CoreNoteResult.Valid

        val setMatrix = CoreWorkoutDomain.buildStrengthMatrixFromPreset(
            listOf(CorePresetExercise("bench", "Bench Press", targetSets = 2, defaultReps = 8, defaultWeightKg = 60.0, restSeconds = 60))
        ) { ex, idx -> "$ex-$idx" }.map { ex ->
            ex.copy(sets = ex.sets.map { it.copy(completed = true) })
        }

        val outboundBatch = WearMutationBatchDto(
            batchId = "batch-e2e-1",
            profileId = SELF_PROFILE_ID,
            watchBindingEpoch = 2L,
            sentAtMs = now,
            lastPhoneSyncAtMs = now - 60_000L,
            items = listOf(
                WearMutationEnvelopeDto(
                    entityType = WearEntityType.WATER_LOG,
                    entityUuid = "water-undone",
                    operation = WearMutationOperation.TOMBSTONE,
                    clientLastModifiedMs = now - 10_000L,
                    water = WearWaterRecordDto("water-undone", "2026-12-25", now - 20_000L, now - 20_000L, 250, now - 10_000L, now - 10_000L)
                ),
                WearMutationEnvelopeDto(
                    entityType = WearEntityType.WATER_LOG,
                    entityUuid = "water-kept",
                    operation = WearMutationOperation.UPSERT,
                    clientLastModifiedMs = now - 5_000L,
                    water = WearWaterRecordDto("water-kept", "2026-12-25", now - 5_000L, now - 5_000L, 500, null, now - 5_000L)
                ),
                WearMutationEnvelopeDto(
                    entityType = WearEntityType.JOURNAL_ENTRY,
                    entityUuid = "vital-bp-1",
                    operation = WearMutationOperation.UPSERT,
                    clientLastModifiedMs = now - 4_000L,
                    journal = WearJournalRecordDto(
                        entryId = "vital-bp-1",
                        timestampMs = now - 4_000L,
                        lastModifiedMs = now - 4_000L,
                        description = "BP 120/80 mmHg",
                        tags = listOf("health"),
                        bpSystolic = 120.0,
                        bpDiastolic = 80.0,
                        heartRateAvg = null
                    )
                ),
                WearMutationEnvelopeDto(
                    entityType = WearEntityType.JOURNAL_ENTRY,
                    entityUuid = "note-ru-1",
                    operation = WearMutationOperation.UPSERT,
                    clientLastModifiedMs = now - 3_000L,
                    journal = WearJournalRecordDto(
                        entryId = "note-ru-1",
                        timestampMs = now - 3_000L,
                        lastModifiedMs = now - 3_000L,
                        description = formattedNote.htmlBody,
                        tags = formattedNote.canonicalTags
                    )
                ),
                WearMutationEnvelopeDto(
                    entityType = WearEntityType.WORKOUT_SESSION,
                    entityUuid = "sess-e2e-99",
                    operation = WearMutationOperation.UPSERT,
                    clientLastModifiedMs = now - 1_000L,
                    workout = WearWorkoutSessionDto(
                        sessionId = "sess-e2e-99",
                        type = "FITNESS",
                        status = "COMPLETED",
                        startTimestampMs = now - 1_800_000L,
                        endTimestampMs = now - 1_000L,
                        elapsedSeconds = 1_800L,
                        calories = 290.0,
                        meanHeartRateBpm = 138,
                        setMatrixJson = gson.toJson(setMatrix),
                        routineName = "Upper A",
                        warmupName = "Mobility",
                        warmupDurationSeconds = 180,
                        warmupElapsedSeconds = 180,
                        warmupOutcome = CoreWarmupOutcome.COMPLETED.name,
                        lastModifiedMs = now - 1_000L
                    )
                )
            )
        )

        // 2. Round-trip through real WearPayloadCodec wire encoding/decoding.
        val encoded = WearPayloadCodec.encodeBatch(outboundBatch) as EncodedWearPayload.Ready
        val decoded = WearPayloadCodec.decodeBatch(encoded.bytes, encoded.gzipped)

        // 3. Process batch on phone.
        val ack = processor.processBatch("watch-node-1", decoded)
        assertFalse(ack.epochRejected)
        assertFalse(ack.duplicateIgnored)
        assertEquals(5, ack.acceptedCount)
        assertEquals(0, ack.quarantinedSkewCount)
        assertEquals(1, driveSyncRequests)

        // Verify tombstoned water stays deleted; kept water is live and PENDING_SYNC.
        assertNotNull(store.waters["water-undone"]?.deletedAt)
        assertNull(store.waters["water-kept"]?.deletedAt)
        assertEquals(500, store.waters["water-kept"]?.amountMl)
        assertEquals("PENDING_SYNC", store.waters["water-kept"]?.syncStatus)

        // Verify BP vital (Skip HR) & escaped Cyrillic note with canonical tags.
        val bp = store.journals["vital-bp-1"]?.first
        assertEquals(120.0, bp?.bp_systolic ?: 0.0, 0.01)
        assertEquals(80.0, bp?.bp_diastolic ?: 0.0, 0.01)
        assertNull(bp?.heart_rate_avg)

        val note = store.journals["note-ru-1"]
        assertEquals("Головная боль &lt;острая&gt; &amp; усталость<br>после бега", note?.first?.description)
        assertEquals(listOf("illness", "exercises"), note?.second)
        assertEquals("PENDING_SYNC", note?.first?.syncStatus)

        // Verify completed workout, parsed setMatrix, linked #Exercises entry, and HC write.
        val savedWorkout = store.workouts["sess-e2e-99"]
        assertNotNull(savedWorkout)
        assertEquals("COMPLETED", savedWorkout?.status)
        assertEquals("Upper A", savedWorkout?.routineName)
        assertEquals(CoreWarmupOutcome.COMPLETED.name, savedWorkout?.warmupOutcome)
        assertEquals(1, savedWorkout?.setMatrix?.size)

        val linked = store.journals[CoreWorkoutDomain.linkedJournalEntryId("sess-e2e-99")]
        assertNotNull(linked)
        assertEquals(138, linked!!.first.heart_rate_avg)
        assertEquals(listOf("exercises"), linked.second)
        val desc = linked.first.description
        assertTrue("Expected routine name in description: $desc", desc.contains("Upper A"))
        assertTrue("Expected warm-up line in description: $desc", desc.contains("Warm-up: Mobility · 3 min · Completed"))
        assertTrue("Expected exercise & dual-unit weight/reps in description: $desc", desc.contains("Bench Press: 2 sets · Set 1 60 kg (132.3 lb) × 8, Set 2 60 kg (132.3 lb) × 8"))
        assertTrue("Expected tonnage line in description: $desc", desc.contains("Tonnage: 960 kg (2116.4 lb)"))

        assertEquals(1, hcSource.written.size)
        assertEquals("hj_workout_sess-e2e-99", hcSource.written.single().clientRecordId)
        assertNotNull(hcLedger.getBySessionId("sess-e2e-99"))

        // 4. Duplicate batch delivery is idempotent (0 extra HC writes, 0 extra Drive syncs).
        val replayAck = processor.processBatch("watch-node-1", decoded)
        assertTrue(replayAck.duplicateIgnored)
        assertEquals(0, replayAck.acceptedCount)
        assertEquals(1, hcSource.written.size)
        assertEquals(1, driveSyncRequests)

        // 5. Profile switch advances watchBindingEpoch -> stale epoch batch is fenced & triggers CACHE_RESET.
        binding.advanceBinding("child-profile")
        val staleAck = processor.processBatch(
            "watch-node-1",
            decoded.copy(batchId = "batch-e2e-stale")
        )
        assertTrue(staleAck.epochRejected)
        assertTrue(staleAck.requiresCacheReset)
        assertEquals(listOf("epoch_mismatch"), resetReasons)
        assertEquals(1, hcSource.written.size)
        assertEquals(1, driveSyncRequests)
    }
}
