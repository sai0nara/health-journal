package com.example.healthjournal.sync.wear

import android.content.Context
import com.example.healthjournal.core.domain.CorePresetExercise
import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.sync.WearCacheResetDto
import com.example.healthjournal.core.sync.WearJournalRecordDto
import com.example.healthjournal.core.sync.WearProfileSnapshotDto
import com.example.healthjournal.core.sync.WearWaterRecordDto
import com.example.healthjournal.core.sync.WearWorkoutPresetDto
import com.example.healthjournal.core.sync.WearWorkoutSessionDto
import com.example.healthjournal.data.GoalsRepository
import com.example.healthjournal.data.ProfileRepository
import com.example.healthjournal.data.RoomProfileDataEraser
import com.example.healthjournal.data.SharedPreferencesActiveProfileStore
import com.example.healthjournal.data.local.JournalDatabase
import com.example.healthjournal.data.local.ProfileEntity
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.UnitSettings
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.data.local.WatchBindingSettings
import com.example.healthjournal.data.local.WatchBindingStore
import com.google.gson.Gson
import kotlinx.coroutines.flow.first
import java.util.UUID

sealed interface SwitchBoundProfileResult {
    data class Switched(val profileId: String, val watchBindingEpoch: Long, val delivered: Boolean) :
        SwitchBoundProfileResult

    data class DisconnectedConfirmationRequired(val targetProfileId: String, val currentProfileId: String) :
        SwitchBoundProfileResult

    data object ProfileUnavailable : SwitchBoundProfileResult
}

data class WatchManualSyncResult(val connected: Boolean, val nodeName: String? = null)

enum class WatchCompanionConnectionStatus {
    CONNECTED,
    DISCONNECTED,
    UNPAIRED
}

data class SmartwatchCompanionUiState(
    val connectionStatus: WatchCompanionConnectionStatus,
    val nodeName: String?,
    val boundProfileId: String,
    val watchBindingEpoch: Long,
    val lastSyncTimestampMs: Long?,
    val syncError: Boolean = false
)

interface WatchSnapshotDataSource {
    suspend fun getActiveProfiles(): List<ProfileEntity>
    suspend fun ensureSelfProfile(): ProfileEntity
    suspend fun buildSnapshot(profile: ProfileEntity, watchBindingEpoch: Long, generatedAtMs: Long): WearProfileSnapshotDto
}

class RoomWatchSnapshotDataSource(
    private val context: Context,
    private val db: JournalDatabase
) : WatchSnapshotDataSource {
    private val gson = Gson()
    private val profileRepository = ProfileRepository(
        profileDao = db.profileDao(),
        settings = SharedPreferencesActiveProfileStore(context),
        eraser = RoomProfileDataEraser(db, context.filesDir)
    )

    override suspend fun getActiveProfiles(): List<ProfileEntity> =
        db.profileDao().getAll().filter { !it.isArchived }

    override suspend fun ensureSelfProfile(): ProfileEntity =
        profileRepository.ensureSelfProfile()

    override suspend fun buildSnapshot(
        profile: ProfileEntity,
        watchBindingEpoch: Long,
        generatedAtMs: Long
    ): WearProfileSnapshotDto {
        val goals = db.goalDao().getAll(profile.id)
        val waterTarget = goals.firstOrNull { it.parameterId == GoalsRepository.WATER_DAILY_TARGET_ML }
            ?.target?.toInt()
            ?: GoalsRepository.DEFAULT_WATER_DAILY_TARGET_ML
        val workoutTarget = goals.firstOrNull { it.parameterId == GoalsRepository.WORKOUT_WEEKLY_TARGET }
            ?.target?.toInt()
            ?: GoalsRepository.DEFAULT_WORKOUT_WEEKLY_TARGET
        val unitSystem = if (UnitSettings.read(context) == UnitSystem.IMPERIAL) {
            CoreUnitSystem.IMPERIAL
        } else {
            CoreUnitSystem.METRIC
        }
        val catalogById = db.exerciseCatalogDao().getAllExercises().first().associateBy { it.id }
        val presets = db.workoutPresetDao().getAllPresets(profile.id).first().map { p ->
            val coreExercises = p.exercises.map { ex ->
                CorePresetExercise(
                    exerciseId = ex.exerciseId,
                    exerciseName = catalogById[ex.exerciseId]?.name ?: ex.exerciseId,
                    targetSets = ex.targetSets,
                    defaultReps = ex.defaultReps,
                    defaultWeightKg = ex.defaultWeightKg,
                    restSeconds = ex.restSeconds
                )
            }
            WearWorkoutPresetDto(
                id = p.id,
                name = p.name,
                scheduledDay = p.scheduledDay,
                exercisesJson = gson.toJson(coreExercises),
                warmupName = p.warmupName,
                warmupDurationSeconds = p.warmupDurationSeconds,
                lastModifiedMs = p.lastModified
            )
        }
        val recentWaters = db.waterLogDao().getAllForProfile(profile.id)
            .sortedByDescending { it.lastModified }
            .take(100)
            .map { w ->
                WearWaterRecordDto(
                    id = w.id,
                    localDate = w.localDate,
                    timestampMs = w.timestamp,
                    createdAtMs = w.createdAt,
                    amountMl = w.amountMl,
                    deletedAtMs = w.deletedAt,
                    lastModifiedMs = w.lastModified
                )
            }
        val allCompletedSessions = db.workoutSessionDao().getCompletedSessions(profile.id).first()
        val converters = com.example.healthjournal.data.local.JournalTypeConverters()
        // Retroactively upgrade legacy one-line watch workout entries created by older APKs.
        for (s in allCompletedSessions.take(50)) {
            val linkedId = com.example.healthjournal.core.domain.CoreWorkoutDomain.linkedJournalEntryId(s.session_id)
            val existingEntry = db.journalDao().getEntryById(profile.id, linkedId) ?: continue
            if (!existingEntry.description.startsWith("Workout:")) {
                val upgradedDesc = com.example.healthjournal.core.domain.CoreWorkoutDomain.formatWorkoutJournalDescription(
                    type = s.type,
                    elapsedSeconds = s.elapsedSeconds,
                    caloriesKcal = s.calories ?: 0.0,
                    routineName = s.routineName,
                    warmupName = s.warmupName,
                    warmupDurationSeconds = s.warmupDurationSeconds,
                    warmupOutcome = s.warmupOutcome,
                    exercises = PhoneWearSyncProcessor.toCoreExercises(s.setMatrix),
                    notes = s.notes
                )
                db.journalDao().insertEntry(
                    existingEntry.copy(
                        description = upgradedDesc,
                        lastModified = maxOf(existingEntry.lastModified + 1L, generatedAtMs),
                        isSynced = false,
                        syncStatus = "PENDING_SYNC"
                    )
                )
            }
        }
        val recentJournals = db.journalDao().getAllEntriesIncludingArchived(profile.id).first()
            .take(50)
            .map { e ->
                WearJournalRecordDto(
                    entryId = e.entry_id,
                    timestampMs = e.timestamp,
                    lastModifiedMs = e.lastModified,
                    description = e.description,
                    tags = db.journalDao().getTagsForEntry(profile.id, e.entry_id),
                    bpSystolic = e.bp_systolic,
                    bpDiastolic = e.bp_diastolic,
                    heartRateAvg = e.heart_rate_avg,
                    bloodGlucoseMmol = e.blood_glucose_mmol,
                    bodyTemperatureC = e.body_temperature_c,
                    spo2Percent = e.spo2_percent,
                    isArchived = e.isArchived == true
                )
            }
        val completedWorkouts = allCompletedSessions
            .take(25)
            .map { s ->
                WearWorkoutSessionDto(
                    sessionId = s.session_id,
                    type = s.type,
                    status = s.status,
                    startTimestampMs = s.startTimestamp,
                    endTimestampMs = s.endTimestamp,
                    elapsedSeconds = s.elapsedSeconds,
                    targetDistanceM = s.targetDistanceM,
                    targetDurationMin = s.targetDurationMin,
                    calories = s.calories,
                    meanHeartRateBpm = db.journalDao().getEntryById(
                        profile.id,
                        com.example.healthjournal.core.domain.CoreWorkoutDomain.linkedJournalEntryId(s.session_id)
                    )?.heart_rate_avg,
                    notes = s.notes,
                    setMatrixJson = s.setMatrix?.takeIf { it.isNotEmpty() }?.let { converters.fromStrengthExercises(it) },
                    routineName = s.routineName,
                    warmupName = s.warmupName,
                    warmupDurationSeconds = s.warmupDurationSeconds,
                    warmupElapsedSeconds = s.warmupElapsedSeconds,
                    warmupOutcome = s.warmupOutcome,
                    lastModifiedMs = s.lastModified
                )
            }
        return WearProfileSnapshotDto(
            snapshotId = UUID.randomUUID().toString(),
            profileId = profile.id,
            profileName = profile.name,
            watchBindingEpoch = watchBindingEpoch,
            unitSystem = unitSystem,
            dailyWaterTargetMl = waterTarget,
            weeklyWorkoutTarget = workoutTarget,
            generatedAtMs = generatedAtMs,
            presets = presets,
            recentWaterLogs = recentWaters,
            recentJournalEntries = recentJournals,
            completedWorkouts = completedWorkouts
        )
    }
}

/**
 * Authoritative coordinator for the single bound watch profile and monotonic `watchBindingEpoch`
 * fence across manual profile switches, archiving/deletion (local & Drive), and Backup Restore.
 */
class PhoneWearBindingCoordinator(
    private val bindingStore: WatchBindingStore,
    private val gateway: WearDataLayerGateway,
    private val dataSource: WatchSnapshotDataSource,
    private val nowMs: () -> Long = System::currentTimeMillis
) {
    suspend fun readCompanionUiState(syncError: Boolean = false): SmartwatchCompanionUiState {
        val current = bindingStore.read()
        val connected = gateway.findConnectedWatchNode()
        val paired = connected ?: gateway.findAnyPairedWatchNode()
        val status = when {
            connected != null -> WatchCompanionConnectionStatus.CONNECTED
            paired != null -> WatchCompanionConnectionStatus.DISCONNECTED
            else -> WatchCompanionConnectionStatus.UNPAIRED
        }
        val nodeName = paired?.displayName ?: current.connectedNodeName
        if (paired != null && paired.displayName != current.connectedNodeName) {
            bindingStore.updateNodeName(paired.displayName)
        }
        return SmartwatchCompanionUiState(
            connectionStatus = status,
            nodeName = nodeName,
            boundProfileId = current.boundProfileId,
            watchBindingEpoch = current.watchBindingEpoch,
            lastSyncTimestampMs = current.lastSyncTimestampMs,
            syncError = syncError
        )
    }

    suspend fun switchBoundProfile(
        targetProfileId: String,
        forceWhenDisconnected: Boolean
    ): SwitchBoundProfileResult {
        val target = dataSource.getActiveProfiles().firstOrNull { it.id == targetProfileId }
            ?: return SwitchBoundProfileResult.ProfileUnavailable
        val current = bindingStore.read()
        if (current.boundProfileId == target.id) {
            return SwitchBoundProfileResult.Switched(target.id, current.watchBindingEpoch, delivered = true)
        }

        val connectedNode = gateway.findConnectedWatchNode()
        if (connectedNode == null && !forceWhenDisconnected) {
            return SwitchBoundProfileResult.DisconnectedConfirmationRequired(
                targetProfileId = target.id,
                currentProfileId = current.boundProfileId
            )
        }

        if (connectedNode != null) {
            gateway.requestFlush(connectedNode.id)
        }
        val advanced = bindingStore.advanceBinding(target.id)
        val delivered = connectedNode != null && pushCacheResetAndSnapshot(connectedNode.id, target, advanced.watchBindingEpoch)
        return SwitchBoundProfileResult.Switched(
            profileId = advanced.boundProfileId,
            watchBindingEpoch = advanced.watchBindingEpoch,
            delivered = delivered
        )
    }

    /** Handles local or remote profile archive/deletion; fences only when the bound profile is affected. */
    suspend fun onProfileArchivedOrDeleted(profileId: String): Boolean {
        if (bindingStore.read().boundProfileId != profileId) return false
        rebindToFallbackAndReset()
        return true
    }

    /** Always reconciles bound profile and advances `watchBindingEpoch` after Backup Restore (`FR-4`). */
    suspend fun onBackupRestored() {
        rebindToFallbackAndReset()
    }

    suspend fun syncWatchNow(): WatchManualSyncResult {
        val node = gateway.findConnectedWatchNode()
            ?: return WatchManualSyncResult(connected = false)
        gateway.requestFlush(node.id)
        val ok = pushCurrentSnapshot(node.id)
        if (ok) {
            bindingStore.recordSyncSuccess(nowMs(), node.displayName)
        }
        return WatchManualSyncResult(connected = ok, nodeName = node.displayName)
    }

    suspend fun pushCurrentSnapshot(nodeId: String? = null): Boolean {
        val targetNode = nodeId ?: gateway.findConnectedWatchNode()?.id ?: return false
        val current = bindingStore.read()
        val profile = resolveActiveProfile(current.boundProfileId)
        val snapshot = dataSource.buildSnapshot(profile, current.watchBindingEpoch, nowMs())
        return gateway.sendSnapshot(targetNode, snapshot)
    }

    suspend fun pushCacheResetAndSnapshot(nodeId: String): Boolean {
        val current = bindingStore.read()
        val profile = resolveActiveProfile(current.boundProfileId)
        return pushCacheResetAndSnapshot(nodeId, profile, current.watchBindingEpoch)
    }

    private suspend fun rebindToFallbackAndReset() {
        val current = bindingStore.read()
        val fallback = resolveFallbackProfile(excludingProfileId = current.boundProfileId)
        val advanced = bindingStore.advanceBinding(fallback.id)
        val node = gateway.findConnectedWatchNode() ?: return
        pushCacheResetAndSnapshot(node.id, fallback, advanced.watchBindingEpoch)
    }

    private suspend fun resolveActiveProfile(preferredId: String): ProfileEntity {
        val active = dataSource.getActiveProfiles()
        return active.firstOrNull { it.id == preferredId }
            ?: active.firstOrNull { it.id == SELF_PROFILE_ID }
            ?: active.firstOrNull()
            ?: dataSource.ensureSelfProfile()
    }

    private suspend fun resolveFallbackProfile(excludingProfileId: String): ProfileEntity {
        val active = dataSource.getActiveProfiles().filterNot { it.id == excludingProfileId }
        return active.firstOrNull { it.id == SELF_PROFILE_ID }
            ?: active.firstOrNull()
            ?: dataSource.ensureSelfProfile()
    }

    private suspend fun pushCacheResetAndSnapshot(
        nodeId: String,
        profile: ProfileEntity,
        epoch: Long
    ): Boolean {
        val now = nowMs()
        val resetOk = gateway.sendCacheReset(
            nodeId,
            WearCacheResetDto(
                profileId = profile.id,
                profileName = profile.name,
                watchBindingEpoch = epoch,
                issuedAtMs = now
            )
        )
        val snapshot = dataSource.buildSnapshot(profile, epoch, now)
        val snapOk = gateway.sendSnapshot(nodeId, snapshot)
        if (resetOk && snapOk) {
            bindingStore.recordSyncSuccess(now)
        }
        return resetOk && snapOk
    }

    companion object {
        fun fromContext(context: Context): PhoneWearBindingCoordinator {
            val appCtx = context.applicationContext
            val db = JournalDatabase.getDatabase(appCtx)
            return PhoneWearBindingCoordinator(
                bindingStore = WatchBindingSettings.store(appCtx),
                gateway = PlayServicesWearDataLayerGateway(appCtx),
                dataSource = RoomWatchSnapshotDataSource(appCtx, db)
            )
        }
    }
}
