package com.example.healthjournal.wear.sync

import androidx.room.withTransaction
import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.domain.CoreWearSyncContract
import com.example.healthjournal.core.domain.EpochDecision
import com.example.healthjournal.core.domain.MergeWinner
import com.example.healthjournal.core.domain.QueueBadgeState
import com.example.healthjournal.core.sync.WearBatchAckDto
import com.example.healthjournal.core.sync.WearCacheResetDto
import com.example.healthjournal.core.sync.WearEntityType
import com.example.healthjournal.core.sync.WearJournalRecordDto
import com.example.healthjournal.core.sync.WearMutationEnvelopeDto
import com.example.healthjournal.core.sync.WearMutationOperation
import com.example.healthjournal.core.sync.WearPayloadCodec
import com.example.healthjournal.core.sync.WearProfileSnapshotDto
import com.example.healthjournal.core.sync.WearWaterRecordDto
import com.example.healthjournal.core.sync.WearWorkoutPresetDto
import com.example.healthjournal.core.sync.WearWorkoutSessionDto
import com.example.healthjournal.wear.data.local.OutboundMutationEntity
import com.example.healthjournal.wear.data.local.WearBindingStateEntity
import com.example.healthjournal.wear.data.local.WearDatabase
import com.example.healthjournal.wear.data.local.WearEntryTagCrossRef
import com.example.healthjournal.wear.data.local.WearJournalEntryEntity
import com.example.healthjournal.wear.data.local.WearWaterLogEntity
import com.example.healthjournal.wear.data.local.WearWorkoutPresetEntity
import com.example.healthjournal.wear.data.local.WearWorkoutSessionEntity
import com.example.healthjournal.wear.surfaces.WearSurfaceFallbackCache
import com.google.gson.Gson

sealed interface EnqueueResult {
    data class Enqueued(
        val queuedCount: Int,
        val badgeState: QueueBadgeState,
        val coalesced: Boolean
    ) : EnqueueResult

    data class QueueFull(val queuedCount: Int) : EnqueueResult
    data class RejectedNonSyncable(val reason: String) : EnqueueResult
}

interface WearQueuePersistence {
    suspend fun <T> runInTransaction(block: suspend () -> T): T
    suspend fun getBindingState(): WearBindingStateEntity?
    suspend fun upsertBindingState(state: WearBindingStateEntity)
    suspend fun getQueueCount(): Int
    suspend fun getMutation(entityUuid: String): OutboundMutationEntity?
    suspend fun getAllMutations(): List<OutboundMutationEntity>
    suspend fun upsertMutation(mutation: OutboundMutationEntity)
    suspend fun markInFlight(batchId: String, entityUuids: List<String>)
    suspend fun clearInFlight(batchId: String)
    suspend fun deleteByInFlightBatch(batchId: String)
    suspend fun clearAllMutations()

    suspend fun getJournalEntry(entryId: String): WearJournalEntryEntity?
    suspend fun upsertJournalEntry(entry: WearJournalEntryEntity, tags: List<String>)
    suspend fun getWaterLog(id: String): WearWaterLogEntity?
    suspend fun upsertWaterLog(entry: WearWaterLogEntity)
    suspend fun getWorkoutSession(sessionId: String): WearWorkoutSessionEntity?
    suspend fun upsertWorkoutSession(session: WearWorkoutSessionEntity)
    suspend fun replacePresets(presets: List<WearWorkoutPresetEntity>)
    suspend fun clearAllCachedDomainData()
}

class RoomWearQueuePersistence(private val db: WearDatabase) : WearQueuePersistence {
    private val cache = db.wearCacheDao()
    private val queue = db.outboundMutationDao()

    override suspend fun <T> runInTransaction(block: suspend () -> T): T = db.withTransaction(block)
    override suspend fun getBindingState(): WearBindingStateEntity? = cache.getBindingState()
    override suspend fun upsertBindingState(state: WearBindingStateEntity) = cache.upsertBindingState(state)
    override suspend fun getQueueCount(): Int = queue.count()
    override suspend fun getMutation(entityUuid: String): OutboundMutationEntity? = queue.getByEntityUuid(entityUuid)
    override suspend fun getAllMutations(): List<OutboundMutationEntity> = queue.getAll()
    override suspend fun upsertMutation(mutation: OutboundMutationEntity) = queue.upsert(mutation)
    override suspend fun markInFlight(batchId: String, entityUuids: List<String>) {
        if (entityUuids.isNotEmpty()) queue.markInFlight(batchId, entityUuids)
    }
    override suspend fun clearInFlight(batchId: String) = queue.clearInFlight(batchId)
    override suspend fun deleteByInFlightBatch(batchId: String) = queue.deleteByInFlightBatch(batchId)
    override suspend fun clearAllMutations() = queue.clearAll()

    override suspend fun getJournalEntry(entryId: String): WearJournalEntryEntity? = cache.getJournalEntry(entryId)
    override suspend fun upsertJournalEntry(entry: WearJournalEntryEntity, tags: List<String>) {
        cache.upsertJournalEntry(entry)
        cache.deleteTagsForEntry(entry.entryId)
        if (tags.isNotEmpty()) {
            cache.insertTags(tags.map { WearEntryTagCrossRef(entry.entryId, it) })
        }
    }
    override suspend fun getWaterLog(id: String): WearWaterLogEntity? = cache.getWaterLog(id)
    override suspend fun upsertWaterLog(entry: WearWaterLogEntity) = cache.upsertWaterLog(entry)
    override suspend fun getWorkoutSession(sessionId: String): WearWorkoutSessionEntity? =
        cache.getWorkoutSession(sessionId)
    override suspend fun upsertWorkoutSession(session: WearWorkoutSessionEntity) = cache.upsertWorkoutSession(session)
    override suspend fun replacePresets(presets: List<WearWorkoutPresetEntity>) {
        cache.clearPresets()
        if (presets.isNotEmpty()) cache.insertPresets(presets)
    }
    override suspend fun clearAllCachedDomainData() {
        cache.clearAllTags()
        cache.clearAllJournalEntries()
        cache.clearAllWaterLogs()
        cache.clearAllWorkoutSessions()
        cache.clearPresets()
    }
}

/**
 * Coordinates Watch-side offline mutation queuing, UUID coalescing, 800/1,000 saturation guards,
 * transactional `ACK(batchId)` cleanup, `CACHE_RESET`, and LWW snapshot merging.
 */
class OutboundMutationQueue(
    private val store: WearQueuePersistence,
    private val gson: Gson = Gson()
) {
    suspend fun getOrInitBindingState(): WearBindingStateEntity =
        store.getBindingState() ?: WearBindingStateEntity(
            boundProfileId = DEFAULT_PROFILE_ID,
            boundProfileName = "Me",
            watchBindingEpoch = CoreWearSyncContract.INITIAL_EPOCH,
            unitSystem = CoreUnitSystem.METRIC.name,
            dailyWaterTargetMl = 2_000,
            weeklyWorkoutTarget = 4,
            lastPhoneSyncAtMs = null
        ).also { store.upsertBindingState(it) }

    suspend fun enqueue(envelope: WearMutationEnvelopeDto): EnqueueResult {
        if (envelope.entityType == WearEntityType.WORKOUT_SESSION &&
            envelope.operation == WearMutationOperation.UPSERT
        ) {
            val status = envelope.workout?.status
            if (status == null || !WearPayloadCodec.isSyncableWorkoutStatus(status)) {
                return EnqueueResult.RejectedNonSyncable("Only COMPLETED workouts may be queued (got $status)")
            }
        }
        return store.runInTransaction {
            val binding = getOrInitBindingState()
            val existing = store.getMutation(envelope.entityUuid)
            val currentCount = store.getQueueCount()
            if (!CoreWearSyncContract.canEnqueue(currentCount, existing != null)) {
                return@runInTransaction EnqueueResult.QueueFull(currentCount)
            }
            val row = OutboundMutationEntity(
                entityUuid = envelope.entityUuid,
                entityType = envelope.entityType.name,
                operation = envelope.operation.name,
                payloadJson = gson.toJson(envelope),
                clientLastModifiedMs = envelope.clientLastModifiedMs,
                watchBindingEpoch = binding.watchBindingEpoch,
                inFlightBatchId = null // Re-mutation supersedes any prior in-flight batch tag
            )
            store.upsertMutation(row)
            val updatedCount = if (existing != null) currentCount else currentCount + 1
            EnqueueResult.Enqueued(
                queuedCount = updatedCount,
                badgeState = CoreWearSyncContract.queueBadgeState(updatedCount),
                coalesced = existing != null
            )
        }
    }

    suspend fun pendingEnvelopes(): List<WearMutationEnvelopeDto> =
        store.getAllMutations().map { gson.fromJson(it.payloadJson, WearMutationEnvelopeDto::class.java) }

    suspend fun markBatchInFlight(batchId: String, entityUuids: List<String>) {
        store.markInFlight(batchId, entityUuids)
    }

    suspend fun clearBatchInFlight(batchId: String) {
        store.clearInFlight(batchId)
    }

    suspend fun applyAck(ack: WearBatchAckDto): Boolean = store.runInTransaction {
        val binding = getOrInitBindingState()
        if (ack.requiresCacheReset || ack.epochRejected) {
            store.clearInFlight(ack.batchId)
            return@runInTransaction false
        }
        if (CoreWearSyncContract.evaluateBatchEpoch(ack.watchBindingEpoch, binding.watchBindingEpoch)
            != EpochDecision.ACCEPT
        ) {
            store.clearInFlight(ack.batchId)
            return@runInTransaction false
        }
        store.deleteByInFlightBatch(ack.batchId)
        store.upsertBindingState(binding.copy(lastPhoneSyncAtMs = ack.acknowledgedAtMs))
        true
    }

    suspend fun applyCacheReset(reset: WearCacheResetDto): Boolean {
        if (!CoreWearSyncContract.isValidEpoch(reset.watchBindingEpoch)) return false
        return store.runInTransaction {
            val current = getOrInitBindingState()
            if (reset.watchBindingEpoch < current.watchBindingEpoch) return@runInTransaction false
            store.clearAllCachedDomainData()
            store.clearAllMutations()
            WearSurfaceFallbackCache.clear()
            store.upsertBindingState(
                current.copy(
                    boundProfileId = reset.profileId,
                    boundProfileName = reset.profileName,
                    watchBindingEpoch = reset.watchBindingEpoch,
                    lastPhoneSyncAtMs = reset.issuedAtMs
                )
            )
            true
        }
    }

    suspend fun applySnapshot(snapshot: WearProfileSnapshotDto): Boolean {
        if (!CoreWearSyncContract.isValidEpoch(snapshot.watchBindingEpoch)) return false
        return store.runInTransaction {
            val current = getOrInitBindingState()
            if (snapshot.watchBindingEpoch < current.watchBindingEpoch) return@runInTransaction false
            if (snapshot.watchBindingEpoch > current.watchBindingEpoch ||
                snapshot.profileId != current.boundProfileId
            ) {
                store.clearAllCachedDomainData()
                store.clearAllMutations()
                WearSurfaceFallbackCache.clear()
            }
            store.upsertBindingState(
                current.copy(
                    boundProfileId = snapshot.profileId,
                    boundProfileName = snapshot.profileName,
                    watchBindingEpoch = snapshot.watchBindingEpoch,
                    unitSystem = snapshot.unitSystem.name,
                    dailyWaterTargetMl = snapshot.dailyWaterTargetMl,
                    weeklyWorkoutTarget = snapshot.weeklyWorkoutTarget,
                    lastPhoneSyncAtMs = snapshot.generatedAtMs
                )
            )
            store.replacePresets(snapshot.presets.orEmpty().map { it.toEntity(snapshot.profileId) })
            snapshot.recentWaterLogs.orEmpty().forEach { remote -> mergeRemoteWater(snapshot.profileId, remote) }
            snapshot.recentJournalEntries.orEmpty().forEach { remote -> mergeRemoteJournal(snapshot.profileId, remote) }
            snapshot.completedWorkouts.orEmpty().forEach { remote -> mergeRemoteWorkout(snapshot.profileId, remote) }
            WearSurfaceFallbackCache.notifyMutation()
            true
        }
    }

    private suspend fun mergeRemoteWater(profileId: String, remote: WearWaterRecordDto) {
        if (store.getMutation(remote.id) != null) return
        val local = store.getWaterLog(remote.id)
        val shouldApply = local == null || CoreWearSyncContract.resolveLww(
            phoneLastModifiedMs = remote.lastModifiedMs,
            phoneIsTombstone = remote.deletedAtMs != null,
            watchLastModifiedMs = local.lastModifiedMs,
            watchIsTombstone = local.deletedAtMs != null
        ) == MergeWinner.PHONE
        if (shouldApply) {
            store.upsertWaterLog(remote.toEntity(profileId))
        }
    }

    private suspend fun mergeRemoteJournal(profileId: String, remote: WearJournalRecordDto) {
        if (store.getMutation(remote.entryId) != null) return
        val local = store.getJournalEntry(remote.entryId)
        val shouldApply = local == null || CoreWearSyncContract.resolveLww(
            phoneLastModifiedMs = remote.lastModifiedMs,
            phoneIsTombstone = remote.deletedAtMs != null,
            watchLastModifiedMs = local.lastModifiedMs,
            watchIsTombstone = local.deletedAtMs != null
        ) == MergeWinner.PHONE
        if (shouldApply) {
            store.upsertJournalEntry(remote.toEntity(profileId), remote.tags)
        }
    }

    private suspend fun mergeRemoteWorkout(profileId: String, remote: WearWorkoutSessionDto) {
        if (store.getMutation(remote.sessionId) != null) return
        val local = store.getWorkoutSession(remote.sessionId)
        if (local != null && (local.status == "ACTIVE" || local.status == "PAUSED")) return
        val shouldApply = local == null || remote.lastModifiedMs >= local.lastModifiedMs
        if (shouldApply) {
            val merged = remote.toEntity(profileId).let { entity ->
                if (entity.meanHeartRateBpm == null && local?.meanHeartRateBpm != null) {
                    entity.copy(meanHeartRateBpm = local.meanHeartRateBpm)
                } else {
                    entity
                }
            }
            store.upsertWorkoutSession(merged)
        }
    }

    private fun WearWorkoutPresetDto.toEntity(profileId: String) = WearWorkoutPresetEntity(
        id = id,
        profileId = profileId,
        name = name,
        scheduledDay = scheduledDay,
        exercisesJson = exercisesJson,
        warmupName = warmupName,
        warmupDurationSeconds = warmupDurationSeconds,
        lastModifiedMs = lastModifiedMs
    )

    private fun WearWaterRecordDto.toEntity(profileId: String) = WearWaterLogEntity(
        id = id,
        profileId = profileId,
        localDate = localDate,
        timestampMs = timestampMs,
        createdAtMs = createdAtMs,
        amountMl = amountMl,
        deletedAtMs = deletedAtMs,
        lastModifiedMs = lastModifiedMs
    )

    private fun WearJournalRecordDto.toEntity(profileId: String) = WearJournalEntryEntity(
        entryId = entryId,
        profileId = profileId,
        timestampMs = timestampMs,
        lastModifiedMs = lastModifiedMs,
        description = description,
        bpSystolic = bpSystolic,
        bpDiastolic = bpDiastolic,
        heartRateAvg = heartRateAvg,
        bloodGlucoseMmol = bloodGlucoseMmol,
        bodyTemperatureC = bodyTemperatureC,
        spo2Percent = spo2Percent,
        isArchived = isArchived,
        deletedAtMs = deletedAtMs
    )

    private fun WearWorkoutSessionDto.toEntity(profileId: String) = WearWorkoutSessionEntity(
        sessionId = sessionId,
        profileId = profileId,
        type = type,
        status = status,
        startTimestampMs = startTimestampMs,
        endTimestampMs = endTimestampMs,
        elapsedSeconds = elapsedSeconds,
        targetDistanceM = targetDistanceM,
        targetDurationMin = targetDurationMin,
        calories = calories,
        meanHeartRateBpm = meanHeartRateBpm,
        notes = notes,
        setMatrixJson = setMatrixJson,
        intervalStateJson = intervalStateJson,
        routineName = routineName,
        warmupName = warmupName,
        warmupDurationSeconds = warmupDurationSeconds,
        warmupElapsedSeconds = warmupElapsedSeconds,
        warmupOutcome = warmupOutcome,
        lastModifiedMs = lastModifiedMs
    )

    companion object {
        const val DEFAULT_PROFILE_ID = "self"
    }
}
