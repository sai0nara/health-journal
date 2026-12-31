package com.example.healthjournal.wear.sync

import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.domain.QueueBadgeState
import com.example.healthjournal.core.sync.WearBatchAckDto
import com.example.healthjournal.core.sync.WearCacheResetDto
import com.example.healthjournal.core.sync.WearEntityType
import com.example.healthjournal.core.sync.WearMutationEnvelopeDto
import com.example.healthjournal.core.sync.WearMutationOperation
import com.example.healthjournal.core.sync.WearProfileSnapshotDto
import com.example.healthjournal.core.sync.WearWaterRecordDto
import com.example.healthjournal.core.sync.WearWorkoutPresetDto
import com.example.healthjournal.core.sync.WearWorkoutSessionDto
import com.example.healthjournal.wear.data.local.OutboundMutationEntity
import com.example.healthjournal.wear.data.local.WearBindingStateEntity
import com.example.healthjournal.wear.data.local.WearJournalEntryEntity
import com.example.healthjournal.wear.data.local.WearWaterLogEntity
import com.example.healthjournal.wear.data.local.WearWorkoutPresetEntity
import com.example.healthjournal.wear.data.local.WearWorkoutSessionEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeWearQueuePersistence : WearQueuePersistence {
    var binding: WearBindingStateEntity? = null
    val mutations = linkedMapOf<String, OutboundMutationEntity>()
    val journals = linkedMapOf<String, Pair<WearJournalEntryEntity, List<String>>>()
    val waters = linkedMapOf<String, WearWaterLogEntity>()
    val workouts = linkedMapOf<String, WearWorkoutSessionEntity>()
    val presets = mutableListOf<WearWorkoutPresetEntity>()

    override suspend fun <T> runInTransaction(block: suspend () -> T): T = block()
    override suspend fun getBindingState(): WearBindingStateEntity? = binding
    override suspend fun upsertBindingState(state: WearBindingStateEntity) { binding = state }
    override suspend fun getQueueCount(): Int = mutations.size
    override suspend fun getMutation(entityUuid: String): OutboundMutationEntity? = mutations[entityUuid]
    override suspend fun getAllMutations(): List<OutboundMutationEntity> = mutations.values.toList()
    override suspend fun upsertMutation(mutation: OutboundMutationEntity) { mutations[mutation.entityUuid] = mutation }
    override suspend fun markInFlight(batchId: String, entityUuids: List<String>) {
        entityUuids.forEach { uuid -> mutations[uuid]?.let { mutations[uuid] = it.copy(inFlightBatchId = batchId) } }
    }
    override suspend fun clearInFlight(batchId: String) {
        mutations.keys.toList().forEach { uuid ->
            val m = mutations[uuid]!!
            if (m.inFlightBatchId == batchId) mutations[uuid] = m.copy(inFlightBatchId = null)
        }
    }
    override suspend fun deleteByInFlightBatch(batchId: String) {
        mutations.entries.removeAll { it.value.inFlightBatchId == batchId }
    }
    override suspend fun clearAllMutations() { mutations.clear() }
    override suspend fun getJournalEntry(entryId: String): WearJournalEntryEntity? = journals[entryId]?.first
    override suspend fun upsertJournalEntry(entry: WearJournalEntryEntity, tags: List<String>) {
        journals[entry.entryId] = entry to tags
    }
    override suspend fun getWaterLog(id: String): WearWaterLogEntity? = waters[id]
    override suspend fun upsertWaterLog(entry: WearWaterLogEntity) { waters[entry.id] = entry }
    override suspend fun getWorkoutSession(sessionId: String): WearWorkoutSessionEntity? = workouts[sessionId]
    override suspend fun upsertWorkoutSession(session: WearWorkoutSessionEntity) { workouts[session.sessionId] = session }
    override suspend fun replacePresets(presets: List<WearWorkoutPresetEntity>) {
        this.presets.clear()
        this.presets.addAll(presets)
    }
    override suspend fun clearAllCachedDomainData() {
        journals.clear()
        waters.clear()
        workouts.clear()
        presets.clear()
    }
}

class OutboundMutationQueueTest {

    private fun water(id: String, op: WearMutationOperation = WearMutationOperation.UPSERT, lm: Long = 1000L) =
        WearMutationEnvelopeDto(
            entityType = WearEntityType.WATER_LOG,
            entityUuid = id,
            operation = op,
            clientLastModifiedMs = lm,
            water = WearWaterRecordDto(
                id = id,
                localDate = "2026-12-24",
                timestampMs = lm,
                createdAtMs = lm,
                amountMl = 250,
                deletedAtMs = if (op == WearMutationOperation.TOMBSTONE) lm else null,
                lastModifiedMs = lm
            )
        )

    @Test
    fun enqueue_coalescesByUuidAndClearsInFlightBatchId() = runTest {
        val store = FakeWearQueuePersistence()
        val queue = OutboundMutationQueue(store)

        val first = queue.enqueue(water("w-1", WearMutationOperation.UPSERT, 1000L)) as EnqueueResult.Enqueued
        assertEquals(1, first.queuedCount)
        assertFalse(first.coalesced)
        queue.markBatchInFlight("batch-1", listOf("w-1"))

        val second = queue.enqueue(water("w-1", WearMutationOperation.TOMBSTONE, 2000L)) as EnqueueResult.Enqueued
        assertEquals(1, second.queuedCount)
        assertTrue(second.coalesced)
        assertEquals(WearMutationOperation.TOMBSTONE.name, store.getMutation("w-1")?.operation)
        assertEquals(null, store.getMutation("w-1")?.inFlightBatchId)

        // ACK for stale batch-1 must NOT delete the re-mutated tombstone
        assertTrue(
            queue.applyAck(
                WearBatchAckDto(batchId = "batch-1", watchBindingEpoch = 1L, acknowledgedAtMs = 3000L)
            )
        )
        assertEquals(1, store.getQueueCount())
    }

    @Test
    fun enqueue_warnsAt800BlocksNewDistinctAt1000AndAllowsInPlaceUndo() = runTest {
        val store = FakeWearQueuePersistence()
        val queue = OutboundMutationQueue(store)

        repeat(799) { idx ->
            val r = queue.enqueue(water("w-$idx")) as EnqueueResult.Enqueued
            assertEquals(QueueBadgeState.NORMAL, r.badgeState)
        }
        val r800 = queue.enqueue(water("w-799")) as EnqueueResult.Enqueued
        assertEquals(800, r800.queuedCount)
        assertEquals(QueueBadgeState.WARNING, r800.badgeState)

        repeat(200) { idx ->
            queue.enqueue(water("w-${800 + idx}"))
        }
        assertEquals(1_000, store.getQueueCount())

        val blocked = queue.enqueue(water("w-1000"))
        assertTrue(blocked is EnqueueResult.QueueFull)
        assertEquals(1_000, store.getQueueCount())

        val undoExisting = queue.enqueue(water("w-5", WearMutationOperation.TOMBSTONE, 5000L))
        assertTrue(undoExisting is EnqueueResult.Enqueued)
        assertEquals(QueueBadgeState.FULL, (undoExisting as EnqueueResult.Enqueued).badgeState)
        assertEquals(1_000, store.getQueueCount())
    }

    @Test
    fun enqueue_rejectsActivePausedDiscardedWorkouts() = runTest {
        val queue = OutboundMutationQueue(FakeWearQueuePersistence())
        listOf("ACTIVE", "PAUSED", "DISCARDED").forEach { status ->
            val result = queue.enqueue(
                WearMutationEnvelopeDto(
                    entityType = WearEntityType.WORKOUT_SESSION,
                    entityUuid = "wo-$status",
                    operation = WearMutationOperation.UPSERT,
                    clientLastModifiedMs = 1000L,
                    workout = WearWorkoutSessionDto(
                        sessionId = "wo-$status",
                        type = "RUN",
                        status = status,
                        startTimestampMs = 500L,
                        elapsedSeconds = 10L,
                        lastModifiedMs = 1000L
                    )
                )
            )
            assertTrue("Expected rejection for $status", result is EnqueueResult.RejectedNonSyncable)
        }
    }

    @Test
    fun applyAck_deletesOnlyMatchingInFlightBatch() = runTest {
        val store = FakeWearQueuePersistence()
        val queue = OutboundMutationQueue(store)
        queue.enqueue(water("w-1"))
        queue.enqueue(water("w-2"))
        queue.markBatchInFlight("b1", listOf("w-1"))

        assertTrue(queue.applyAck(WearBatchAckDto("b1", watchBindingEpoch = 1L, acknowledgedAtMs = 5000L)))
        assertEquals(listOf("w-2"), queue.pendingEnvelopes().map { it.entityUuid })
    }

    @Test
    fun applyCacheResetAndSnapshot_enforceEpochAndPreserveNewerLocalData() = runTest {
        val store = FakeWearQueuePersistence()
        val queue = OutboundMutationQueue(store)
        queue.enqueue(water("w-old"))

        assertFalse(queue.applyCacheReset(WearCacheResetDto("other", "Other", watchBindingEpoch = 0L, issuedAtMs = 10L)))
        assertTrue(queue.applyCacheReset(WearCacheResetDto("child", "Kid", watchBindingEpoch = 2L, issuedAtMs = 20L)))
        assertEquals(0, store.getQueueCount())
        assertEquals("child", store.binding?.boundProfileId)
        assertEquals(2L, store.binding?.watchBindingEpoch)

        // Stale epoch snapshot is rejected
        assertFalse(
            queue.applySnapshot(
                WearProfileSnapshotDto(
                    snapshotId = "s-stale",
                    profileId = "self",
                    profileName = "Me",
                    watchBindingEpoch = 1L,
                    unitSystem = CoreUnitSystem.METRIC,
                    dailyWaterTargetMl = 2500,
                    weeklyWorkoutTarget = 4,
                    generatedAtMs = 30L
                )
            )
        )

        // Newer un-synced local water survives older snapshot record
        store.upsertWaterLog(
            WearWaterLogEntity("w-keep", "child", "2026-12-24", 100L, 100L, 300, null, lastModifiedMs = 200L)
        )
        assertTrue(
            queue.applySnapshot(
                WearProfileSnapshotDto(
                    snapshotId = "s-2",
                    profileId = "child",
                    profileName = "Kid",
                    watchBindingEpoch = 2L,
                    unitSystem = CoreUnitSystem.IMPERIAL,
                    dailyWaterTargetMl = 2500,
                    weeklyWorkoutTarget = 5,
                    generatedAtMs = 250L,
                    presets = listOf(WearWorkoutPresetDto("p-1", "Push", "ANY", "[]", lastModifiedMs = 100L)),
                    recentWaterLogs = listOf(
                        WearWaterRecordDto("w-keep", "2026-12-24", 100L, 100L, 100, null, lastModifiedMs = 150L)
                    )
                )
            )
        )
        assertEquals(300, store.waters["w-keep"]?.amountMl)
        assertEquals(CoreUnitSystem.IMPERIAL.name, store.binding?.unitSystem)
        assertEquals(1, store.presets.size)
    }

    @Test
    fun applySnapshot_mergesJournalAndWorkoutWhileProtectingActiveLocalSession() = runTest {
        val store = FakeWearQueuePersistence()
        val queue = OutboundMutationQueue(store)
        queue.getOrInitBindingState()

        store.upsertWorkoutSession(
            WearWorkoutSessionEntity(
                sessionId = "wo-active",
                profileId = "self",
                type = "RUN",
                status = "ACTIVE",
                startTimestampMs = 100L,
                elapsedSeconds = 50L,
                lastModifiedMs = 150L
            )
        )

        assertTrue(
            queue.applySnapshot(
                WearProfileSnapshotDto(
                    snapshotId = "s-full",
                    profileId = "self",
                    profileName = "Me",
                    watchBindingEpoch = 1L,
                    unitSystem = CoreUnitSystem.METRIC,
                    dailyWaterTargetMl = 2200,
                    weeklyWorkoutTarget = 4,
                    generatedAtMs = 500L,
                    recentJournalEntries = listOf(
                        com.example.healthjournal.core.sync.WearJournalRecordDto(
                            entryId = "j-1",
                            timestampMs = 100L,
                            lastModifiedMs = 200L,
                            description = "BP log",
                            tags = listOf("health"),
                            bpSystolic = 120.0,
                            bpDiastolic = 80.0
                        )
                    ),
                    completedWorkouts = listOf(
                        WearWorkoutSessionDto(
                            sessionId = "wo-active",
                            type = "RUN",
                            status = "COMPLETED",
                            startTimestampMs = 100L,
                            endTimestampMs = 300L,
                            elapsedSeconds = 200L,
                            lastModifiedMs = 300L
                        ),
                        WearWorkoutSessionDto(
                            sessionId = "wo-new",
                            type = "YOGA",
                            status = "COMPLETED",
                            startTimestampMs = 100L,
                            endTimestampMs = 300L,
                            elapsedSeconds = 200L,
                            calories = 95.0,
                            lastModifiedMs = 300L
                        )
                    )
                )
            )
        )

        assertEquals("ACTIVE", store.workouts["wo-active"]?.status)
        assertEquals("COMPLETED", store.workouts["wo-new"]?.status)
        assertEquals("BP log", store.journals["j-1"]?.first?.description)
        assertEquals(listOf("health"), store.journals["j-1"]?.second)

        // Rejected ACK with requiresCacheReset clears in-flight tag without deleting queued item
        queue.enqueue(water("w-retry"))
        queue.markBatchInFlight("b-rej", listOf("w-retry"))
        assertFalse(
            queue.applyAck(
                WearBatchAckDto("b-rej", watchBindingEpoch = 1L, requiresCacheReset = true, acknowledgedAtMs = 600L)
            )
        )
        assertEquals(1, store.getQueueCount())
        assertEquals(null, store.getMutation("w-retry")?.inFlightBatchId)
    }

    @Test
    fun applySnapshot_protectsQueuedMutationsAndPreservesLocalWorkoutMeanHeartRate() = runTest {
        val store = FakeWearQueuePersistence()
        val queue = OutboundMutationQueue(store)
        queue.getOrInitBindingState()

        // Local unacknowledged water, journal, and workout entries
        store.upsertWaterLog(WearWaterLogEntity("w-q", "self", "2026-12-30", 100L, 100L, 500, null, lastModifiedMs = 100L))
        queue.enqueue(water("w-q", WearMutationOperation.UPSERT, lm = 100L))

        store.upsertJournalEntry(
            WearJournalEntryEntity("j-q", "self", 100L, 100L, "Local draft"),
            tags = listOf("doctor")
        )
        queue.enqueue(
            WearMutationEnvelopeDto(
                entityType = WearEntityType.JOURNAL_ENTRY,
                entityUuid = "j-q",
                operation = WearMutationOperation.UPSERT,
                clientLastModifiedMs = 100L,
                journal = com.example.healthjournal.core.sync.WearJournalRecordDto("j-q", 100L, 100L, "Local draft", tags = listOf("doctor"))
            )
        )

        store.upsertWorkoutSession(
            WearWorkoutSessionEntity(
                sessionId = "wo-hr",
                profileId = "self",
                type = "FITNESS",
                status = "COMPLETED",
                startTimestampMs = 100L,
                endTimestampMs = 200L,
                elapsedSeconds = 100L,
                meanHeartRateBpm = 142,
                lastModifiedMs = 200L
            )
        )

        assertTrue(
            queue.applySnapshot(
                WearProfileSnapshotDto(
                    snapshotId = "s-merge",
                    profileId = "self",
                    profileName = "Me",
                    watchBindingEpoch = 1L,
                    unitSystem = CoreUnitSystem.METRIC,
                    dailyWaterTargetMl = 2_000,
                    weeklyWorkoutTarget = 4,
                    generatedAtMs = 999L,
                    recentWaterLogs = listOf(
                        WearWaterRecordDto("w-q", "2026-12-30", 100L, 100L, 100, null, lastModifiedMs = 999L)
                    ),
                    recentJournalEntries = listOf(
                        com.example.healthjournal.core.sync.WearJournalRecordDto("j-q", 100L, 999L, "Stale phone text")
                    ),
                    completedWorkouts = listOf(
                        WearWorkoutSessionDto(
                            sessionId = "wo-hr",
                            type = "FITNESS",
                            status = "COMPLETED",
                            startTimestampMs = 100L,
                            endTimestampMs = 200L,
                            elapsedSeconds = 100L,
                            meanHeartRateBpm = null,
                            lastModifiedMs = 200L
                        )
                    )
                )
            )
        )

        assertEquals(500, store.waters["w-q"]?.amountMl)
        assertEquals("Local draft", store.journals["j-q"]?.first?.description)
        assertEquals(142, store.workouts["wo-hr"]?.meanHeartRateBpm)
    }

    @Test
    fun applyCacheResetAndEpochSwitch_clearsSurfaceFallbackCache() = runTest {
        val store = FakeWearQueuePersistence()
        val queue = OutboundMutationQueue(store)
        val initial = queue.getOrInitBindingState().copy(boundProfileId = "child", watchBindingEpoch = 2L, lastPhoneSyncAtMs = 100L)
        store.upsertBindingState(initial)

        val cached = com.example.healthjournal.wear.surfaces.WearSurfaceDataFormatter.buildSummary(
            binding = initial,
            todayWaterLogs = listOf(WearWaterLogEntity("w1", "child", "2026-12-31", 100L, 100L, 750, null, 100L)),
            weekCompletedWorkouts = 2,
            journalEntries = emptyList(),
            todayLocalDate = "2026-12-31",
            zoneId = java.time.ZoneId.of("UTC")
        )
        com.example.healthjournal.wear.surfaces.WearSurfaceFallbackCache.recordHealthy("child", 2L, cached)
        assertEquals(
            "750 / 2000 ml",
            com.example.healthjournal.wear.surfaces.WearSurfaceFallbackCache.resolveOnFailure(initial).hydrationText
        )

        assertTrue(queue.applyCacheReset(WearCacheResetDto("me", "Me", watchBindingEpoch = 3L, issuedAtMs = 200L)))
        assertEquals(
            "—",
            com.example.healthjournal.wear.surfaces.WearSurfaceFallbackCache.resolveOnFailure(initial).hydrationText
        )

        val epoch3Binding = store.getBindingState()!!
        com.example.healthjournal.wear.surfaces.WearSurfaceFallbackCache.recordHealthy("me", 3L, cached)
        assertTrue(
            queue.applySnapshot(
                WearProfileSnapshotDto(
                    snapshotId = "s-4",
                    profileId = "other",
                    profileName = "Other",
                    watchBindingEpoch = 4L,
                    unitSystem = CoreUnitSystem.METRIC,
                    dailyWaterTargetMl = 2_000,
                    weeklyWorkoutTarget = 4,
                    generatedAtMs = 300L
                )
            )
        )
        assertEquals(
            "—",
            com.example.healthjournal.wear.surfaces.WearSurfaceFallbackCache.resolveOnFailure(epoch3Binding).hydrationText
        )
    }
}
