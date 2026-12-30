package com.example.healthjournal.sync.wear

import com.example.healthjournal.core.domain.CoreTagIdentity
import com.example.healthjournal.core.domain.CoreWearSyncContract
import com.example.healthjournal.core.domain.CoreWorkoutDomain
import com.example.healthjournal.core.domain.EpochDecision
import com.example.healthjournal.core.domain.MergeWinner
import com.example.healthjournal.core.domain.TimestampValidationResult
import com.example.healthjournal.core.sync.WearBatchAckDto
import com.example.healthjournal.core.sync.WearCacheResetDto
import com.example.healthjournal.core.sync.WearEntityType
import com.example.healthjournal.core.sync.WearJournalRecordDto
import com.example.healthjournal.core.sync.WearMutationBatchDto
import com.example.healthjournal.core.sync.WearMutationOperation
import com.example.healthjournal.core.sync.WearPayloadCodec
import com.example.healthjournal.core.sync.WearWaterRecordDto
import com.example.healthjournal.core.sync.WearWorkoutSessionDto
import com.example.healthjournal.data.local.DeletedEntry
import com.example.healthjournal.data.local.EntryTagCrossRef
import com.example.healthjournal.data.local.JournalDatabase
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.ProcessedWatchBatchEntity
import com.example.healthjournal.data.local.WatchBindingStore
import com.example.healthjournal.data.local.WaterLogEntry
import com.example.healthjournal.data.local.WorkoutSession
import com.example.healthjournal.data.local.WorkoutStatus
import kotlinx.coroutines.flow.first
import androidx.room.withTransaction

/** Storage boundary allowing deterministic JVM unit tests without an Android SQLite instance. */
interface PhoneWearSyncPersistence {
    suspend fun <T> runInTransaction(block: suspend () -> T): T
    suspend fun getProcessedBatch(batchId: String): ProcessedWatchBatchEntity?
    suspend fun recordProcessedBatch(entity: ProcessedWatchBatchEntity)
    suspend fun pruneProcessedBatches(cutoffMs: Long, keepCount: Int)

    suspend fun getJournalEntry(profileId: String, entryId: String): JournalEntry?
    suspend fun getJournalTombstone(profileId: String, entryId: String): DeletedEntry?
    suspend fun upsertJournalEntry(entry: JournalEntry, canonicalTags: List<String>)
    suspend fun recordJournalTombstone(profileId: String, entryId: String, deletedAtMs: Long)

    suspend fun getWaterLog(profileId: String, id: String): WaterLogEntry?
    suspend fun upsertWaterLog(entry: WaterLogEntry)

    suspend fun getWorkoutSession(profileId: String, sessionId: String): WorkoutSession?
    suspend fun upsertWorkoutSession(session: WorkoutSession)
}

class RoomPhoneWearSyncPersistence(private val db: JournalDatabase) : PhoneWearSyncPersistence {
    private val batchDao = db.processedWatchBatchDao()
    private val journalDao = db.journalDao()
    private val waterDao = db.waterLogDao()
    private val workoutDao = db.workoutSessionDao()

    override suspend fun <T> runInTransaction(block: suspend () -> T): T = db.withTransaction(block)
    override suspend fun getProcessedBatch(batchId: String): ProcessedWatchBatchEntity? = batchDao.getById(batchId)
    override suspend fun recordProcessedBatch(entity: ProcessedWatchBatchEntity) = batchDao.insert(entity)
    override suspend fun pruneProcessedBatches(cutoffMs: Long, keepCount: Int) {
        batchDao.deleteOlderThan(cutoffMs)
        batchDao.pruneExcessKeepingNewest(keepCount)
    }

    override suspend fun getJournalEntry(profileId: String, entryId: String): JournalEntry? =
        journalDao.getEntryById(profileId, entryId)

    override suspend fun getJournalTombstone(profileId: String, entryId: String): DeletedEntry? =
        journalDao.getAllDeletedEntries(profileId).firstOrNull { it.entry_id == entryId }

    override suspend fun upsertJournalEntry(entry: JournalEntry, canonicalTags: List<String>) {
        journalDao.insertEntry(entry)
        journalDao.deleteAllTagsForEntry(entry.profileId, entry.entry_id)
        canonicalTags.forEach { tag ->
            journalDao.insertTag(EntryTagCrossRef(entryId = entry.entry_id, tag = tag))
        }
    }

    override suspend fun recordJournalTombstone(profileId: String, entryId: String, deletedAtMs: Long) {
        journalDao.deleteAllTagsForEntry(profileId, entryId)
        journalDao.deleteEntriesByIds(profileId, listOf(entryId))
        journalDao.insertDeletedEntry(DeletedEntry(entry_id = entryId, deletedAt = deletedAtMs, profileId = profileId))
    }

    override suspend fun getWaterLog(profileId: String, id: String): WaterLogEntry? =
        waterDao.getById(profileId, id)

    override suspend fun upsertWaterLog(entry: WaterLogEntry) = waterDao.upsert(entry)

    override suspend fun getWorkoutSession(profileId: String, sessionId: String): WorkoutSession? =
        workoutDao.getSessionById(profileId, sessionId)

    override suspend fun upsertWorkoutSession(session: WorkoutSession) = workoutDao.upsertSession(session)
}

/**
 * Authoritative Phone-side processor for inbound Wearable Data Layer batches.
 * Enforces `watchBindingEpoch` fencing, 30-day offline gap `CACHE_RESET`, batch idempotency,
 * per-record clock-skew clamping/quarantine, LWW conflict resolution, and Drive sync triggering.
 */
class PhoneWearSyncProcessor(
    private val store: PhoneWearSyncPersistence,
    private val bindingStore: WatchBindingStore,
    private val onRequestCorrectiveReset: suspend (nodeId: String, reason: String) -> Unit = { _, _ -> },
    private val onDriveSyncRequested: () -> Unit = {},
    private val onCompletedWorkoutReceived: suspend (WorkoutSession, Int?) -> Unit = { _, _ -> },
    private val nowMs: () -> Long = System::currentTimeMillis
) {
    suspend fun processBatch(nodeId: String, batch: WearMutationBatchDto): WearBatchAckDto {
        val currentBinding = bindingStore.read()
        val phoneNow = nowMs()

        // 1. Epoch fence (drop stale or corrupt epochs and push corrective CACHE_RESET + snapshot).
        if (batch.profileId != currentBinding.boundProfileId ||
            CoreWearSyncContract.evaluateBatchEpoch(batch.watchBindingEpoch, currentBinding.watchBindingEpoch)
            != EpochDecision.ACCEPT
        ) {
            onRequestCorrectiveReset(nodeId, "epoch_mismatch")
            return WearBatchAckDto(
                batchId = batch.batchId,
                watchBindingEpoch = currentBinding.watchBindingEpoch,
                epochRejected = true,
                requiresCacheReset = true,
                acknowledgedAtMs = phoneNow
            )
        }

        // 2. 30-day offline gap check triggers CACHE_RESET so pruned tombstones cannot resurrect data.
        val lastWatchSync = batch.lastPhoneSyncAtMs
        if (lastWatchSync != null && CoreWearSyncContract.requiresCacheResetForOfflineGap(phoneNow - lastWatchSync)) {
            onRequestCorrectiveReset(nodeId, "offline_gap_exceeded_30d")
            return WearBatchAckDto(
                batchId = batch.batchId,
                watchBindingEpoch = currentBinding.watchBindingEpoch,
                requiresCacheReset = true,
                acknowledgedAtMs = phoneNow
            )
        }

        var acceptedCount = 0
        var quarantinedSkewCount = 0
        var duplicateIgnored = false
        val completedWorkouts = mutableListOf<Pair<WorkoutSession, Int?>>()

        store.runInTransaction {
            val existingBatch = store.getProcessedBatch(batch.batchId)
            if (existingBatch != null && existingBatch.watchBindingEpoch == currentBinding.watchBindingEpoch) {
                duplicateIgnored = true
                return@runInTransaction
            }

            for (item in batch.items) {
                when (item.entityType) {
                    WearEntityType.JOURNAL_ENTRY -> {
                        val dto = item.journal ?: continue
                        when (applyJournalItem(currentBinding.boundProfileId, dto, item.operation, phoneNow)) {
                            ItemOutcome.ACCEPTED -> acceptedCount++
                            ItemOutcome.QUARANTINED_SKEW -> quarantinedSkewCount++
                            ItemOutcome.IGNORED -> Unit
                        }
                    }
                    WearEntityType.WATER_LOG -> {
                        val dto = item.water ?: continue
                        when (applyWaterItem(currentBinding.boundProfileId, dto, item.operation, phoneNow)) {
                            ItemOutcome.ACCEPTED -> acceptedCount++
                            ItemOutcome.QUARANTINED_SKEW -> quarantinedSkewCount++
                            ItemOutcome.IGNORED -> Unit
                        }
                    }
                    WearEntityType.WORKOUT_SESSION -> {
                        val dto = item.workout ?: continue
                        if (!WearPayloadCodec.isSyncableWorkoutStatus(dto.status)) continue
                        when (val outcome = applyWorkoutItem(currentBinding.boundProfileId, dto, phoneNow)) {
                            is WorkoutOutcome.Accepted -> {
                                acceptedCount++
                                completedWorkouts += outcome.session to dto.meanHeartRateBpm
                            }
                            WorkoutOutcome.QuarantinedSkew -> quarantinedSkewCount++
                            WorkoutOutcome.Ignored -> Unit
                        }
                    }
                }
            }

            store.recordProcessedBatch(
                ProcessedWatchBatchEntity(
                    batchId = batch.batchId,
                    watchBindingEpoch = currentBinding.watchBindingEpoch,
                    processedAt = phoneNow
                )
            )
            store.pruneProcessedBatches(
                cutoffMs = phoneNow - CoreWearSyncContract.TOMBSTONE_WINDOW_MS,
                keepCount = CoreWearSyncContract.PROCESSED_BATCH_RETENTION_COUNT
            )
        }

        bindingStore.recordSyncSuccess(phoneNow)
        if (!duplicateIgnored && acceptedCount > 0) {
            completedWorkouts.forEach { (session, meanHr) -> onCompletedWorkoutReceived(session, meanHr) }
            onDriveSyncRequested()
        }

        return WearBatchAckDto(
            batchId = batch.batchId,
            watchBindingEpoch = currentBinding.watchBindingEpoch,
            acceptedCount = acceptedCount,
            quarantinedSkewCount = quarantinedSkewCount,
            duplicateIgnored = duplicateIgnored,
            acknowledgedAtMs = phoneNow
        )
    }

    private suspend fun applyJournalItem(
        profileId: String,
        dto: WearJournalRecordDto,
        op: WearMutationOperation,
        phoneNow: Long
    ): ItemOutcome {
        val checked = CoreWearSyncContract.validateRecordTimestamps(dto.timestampMs, dto.lastModifiedMs, phoneNow)
        if (checked !is TimestampValidationResult.Accepted) return ItemOutcome.QUARANTINED_SKEW

        val isTombstone = op == WearMutationOperation.TOMBSTONE || dto.deletedAtMs != null
        val existingTombstone = store.getJournalTombstone(profileId, dto.entryId)
        val existingLive = store.getJournalEntry(profileId, dto.entryId)

        val phoneLastMod = maxOf(existingTombstone?.deletedAt ?: -1L, existingLive?.lastModified ?: -1L)
        val phoneIsTombstone = existingTombstone != null && (existingLive == null || existingTombstone.deletedAt >= existingLive.lastModified)

        if (phoneLastMod >= 0L) {
            val winner = CoreWearSyncContract.resolveLww(
                phoneLastModifiedMs = phoneLastMod,
                phoneIsTombstone = phoneIsTombstone,
                watchLastModifiedMs = checked.lastModifiedMs,
                watchIsTombstone = isTombstone
            )
            if (winner == MergeWinner.PHONE) return ItemOutcome.IGNORED
        }

        if (isTombstone) {
            store.recordJournalTombstone(profileId, dto.entryId, checked.lastModifiedMs)
        } else {
            val tags = CoreTagIdentity.canonicalDistinct(dto.tags)
            store.upsertJournalEntry(
                entry = JournalEntry(
                    entry_id = dto.entryId,
                    timestamp = checked.timestampMs,
                    lastModified = checked.lastModifiedMs,
                    description = dto.description,
                    bp_systolic = dto.bpSystolic,
                    bp_diastolic = dto.bpDiastolic,
                    heart_rate_avg = dto.heartRateAvg,
                    blood_glucose_mmol = dto.bloodGlucoseMmol,
                    body_temperature_c = dto.bodyTemperatureC,
                    spo2_percent = dto.spo2Percent,
                    isArchived = dto.isArchived,
                    isSynced = false,
                    syncStatus = "PENDING_SYNC",
                    profileId = profileId
                ),
                canonicalTags = tags
            )
        }
        return ItemOutcome.ACCEPTED
    }

    private suspend fun applyWaterItem(
        profileId: String,
        dto: WearWaterRecordDto,
        op: WearMutationOperation,
        phoneNow: Long
    ): ItemOutcome {
        val checked = CoreWearSyncContract.validateRecordTimestamps(dto.timestampMs, dto.lastModifiedMs, phoneNow)
        if (checked !is TimestampValidationResult.Accepted) return ItemOutcome.QUARANTINED_SKEW

        val isTombstone = op == WearMutationOperation.TOMBSTONE || dto.deletedAtMs != null
        val existing = store.getWaterLog(profileId, dto.id)
        if (existing != null) {
            val winner = CoreWearSyncContract.resolveLww(
                phoneLastModifiedMs = existing.lastModified,
                phoneIsTombstone = existing.deletedAt != null,
                watchLastModifiedMs = checked.lastModifiedMs,
                watchIsTombstone = isTombstone
            )
            if (winner == MergeWinner.PHONE) return ItemOutcome.IGNORED
        }

        store.upsertWaterLog(
            WaterLogEntry(
                id = dto.id,
                profileId = profileId,
                localDate = dto.localDate,
                timestamp = checked.timestampMs,
                createdAt = dto.createdAtMs.coerceAtMost(phoneNow),
                amountMl = dto.amountMl,
                deletedAt = if (isTombstone) checked.lastModifiedMs else null,
                lastModified = checked.lastModifiedMs,
                isSynced = false,
                syncStatus = "PENDING_SYNC"
            )
        )
        return ItemOutcome.ACCEPTED
    }

    private suspend fun applyWorkoutItem(
        profileId: String,
        dto: WearWorkoutSessionDto,
        phoneNow: Long
    ): WorkoutOutcome {
        val checked = CoreWearSyncContract.validateRecordTimestamps(dto.startTimestampMs, dto.lastModifiedMs, phoneNow)
        if (checked !is TimestampValidationResult.Accepted) return WorkoutOutcome.QuarantinedSkew

        val existing = store.getWorkoutSession(profileId, dto.sessionId)
        if (existing != null && existing.lastModified >= checked.lastModifiedMs) {
            return WorkoutOutcome.Ignored
        }

        val parsedSetMatrix = dto.setMatrixJson?.let { raw ->
            runCatching { com.example.healthjournal.data.local.JournalTypeConverters().toStrengthExercises(raw) }.getOrNull()
        }
        val session = WorkoutSession(
            session_id = dto.sessionId,
            type = dto.type,
            status = WorkoutStatus.COMPLETED.name,
            startTimestamp = checked.timestampMs,
            endTimestamp = dto.endTimestampMs?.coerceAtMost(phoneNow),
            elapsedSeconds = dto.elapsedSeconds,
            targetDistanceM = dto.targetDistanceM,
            targetDurationMin = dto.targetDurationMin,
            calories = dto.calories,
            notes = dto.notes,
            setMatrix = parsedSetMatrix,
            routineName = dto.routineName,
            warmupName = dto.warmupName,
            warmupDurationSeconds = dto.warmupDurationSeconds,
            warmupElapsedSeconds = dto.warmupElapsedSeconds,
            warmupOutcome = dto.warmupOutcome,
            lastModified = checked.lastModifiedMs,
            profileId = profileId
        )
        store.upsertWorkoutSession(session)

        val coreExercises: List<com.example.healthjournal.core.domain.CoreStrengthExercise> = dto.setMatrixJson?.let { raw ->
            runCatching {
                com.google.gson.Gson()
                    .fromJson(raw, Array<com.example.healthjournal.core.domain.CoreStrengthExercise>::class.java)
                    ?.toList()
            }.getOrNull()
        }?.takeIf { it.isNotEmpty() } ?: toCoreExercises(parsedSetMatrix)
        val description = CoreWorkoutDomain.formatWorkoutJournalDescription(
            type = dto.type,
            elapsedSeconds = dto.elapsedSeconds,
            caloriesKcal = dto.calories ?: 0.0,
            routineName = dto.routineName,
            warmupName = dto.warmupName,
            warmupDurationSeconds = dto.warmupDurationSeconds,
            warmupOutcome = dto.warmupOutcome,
            exercises = coreExercises,
            notes = dto.notes
        )
        store.upsertJournalEntry(
            entry = JournalEntry(
                entry_id = CoreWorkoutDomain.linkedJournalEntryId(dto.sessionId),
                timestamp = checked.timestampMs,
                lastModified = checked.lastModifiedMs,
                description = description,
                heart_rate_avg = dto.meanHeartRateBpm,
                isArchived = false,
                isSynced = false,
                syncStatus = "PENDING_SYNC",
                profileId = profileId
            ),
            canonicalTags = listOf("exercises")
        )
        return WorkoutOutcome.Accepted(session)
    }

    private enum class ItemOutcome { ACCEPTED, QUARANTINED_SKEW, IGNORED }
    private sealed interface WorkoutOutcome {
        data class Accepted(val session: WorkoutSession) : WorkoutOutcome
        data object QuarantinedSkew : WorkoutOutcome
        data object Ignored : WorkoutOutcome
    }

    companion object {
        fun toCoreExercises(
            matrix: List<com.example.healthjournal.domain.StrengthExercise>?
        ): List<com.example.healthjournal.core.domain.CoreStrengthExercise> =
            matrix.orEmpty().map { ex ->
                com.example.healthjournal.core.domain.CoreStrengthExercise(
                    id = ex.id,
                    name = ex.name,
                    sets = ex.sets.map { st ->
                        com.example.healthjournal.core.domain.CoreStrengthSet(
                            id = st.id,
                            kg = st.kg,
                            reps = st.reps,
                            rpe = st.rpe,
                            completed = st.completed
                        )
                    },
                    targetSets = ex.targetSets,
                    targetReps = ex.targetReps,
                    targetWeightKg = ex.targetWeightKg,
                    restSeconds = ex.restSeconds,
                    exerciseId = ex.exerciseId
                )
            }
    }
}
