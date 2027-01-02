package com.example.healthjournal.sync.wear

import com.example.healthjournal.core.domain.CoreWorkoutDomain
import com.example.healthjournal.data.local.WatchWorkoutHcLedgerDao
import com.example.healthjournal.data.local.WatchWorkoutHcLedgerEntity
import com.example.healthjournal.data.local.WorkoutSession
import com.example.healthjournal.health.HealthExerciseType
import com.example.healthjournal.health.WorkoutHealthDataSource
import com.example.healthjournal.health.WorkoutHealthRecord

sealed interface WatchHcWriteResult {
    data class Written(val clientRecordId: String) : WatchHcWriteResult
    data object SkippedDisabled : WatchHcWriteResult
    data object SkippedAlreadyWritten : WatchHcWriteResult
    data object SkippedNoPermission : WatchHcWriteResult
    data object WriteFailed : WatchHcWriteResult
}

/**
 * Single-producer Phone-side Health Connect workout writer (`FR-14`, `AC-14`).
 * Guarantees at-most-once writes per completed watch `session_id` via `watch_workout_hc_ledger`
 * and deterministic `clientRecordId = "hj_workout_${session_id}"`.
 */
class WatchWorkoutHealthConnectWriter(
    private val ledgerDao: WatchWorkoutHcLedgerDao,
    private val healthDataSource: WorkoutHealthDataSource,
    private val isHealthSyncEnabled: () -> Boolean,
    private val nowMs: () -> Long = System::currentTimeMillis
) {
    suspend fun writeCompletedWorkout(session: WorkoutSession): WatchHcWriteResult {
        if (!isHealthSyncEnabled()) return WatchHcWriteResult.SkippedDisabled
        if (ledgerDao.getBySessionId(session.session_id) != null) {
            return WatchHcWriteResult.SkippedAlreadyWritten
        }
        if (!healthDataSource.hasPermissions()) {
            return WatchHcWriteResult.SkippedNoPermission
        }
        val clientRecordId = CoreWorkoutDomain.healthConnectClientRecordId(session.session_id)
        val endMs = session.endTimestamp ?: (session.startTimestamp + session.elapsedSeconds * 1_000L)
        val ok = healthDataSource.writeRecord(
            WorkoutHealthRecord(
                exerciseType = session.type.toHealthExerciseType(),
                startTimeMillis = session.startTimestamp,
                endTimeMillis = endMs.coerceAtLeast(session.startTimestamp + 1_000L),
                caloriesKcal = session.calories,
                distanceMeters = session.targetDistanceM,
                notes = session.notes.ifBlank { session.routineName },
                clientRecordId = clientRecordId
            )
        )
        if (!ok) return WatchHcWriteResult.WriteFailed
        ledgerDao.insert(
            WatchWorkoutHcLedgerEntity(
                sessionId = session.session_id,
                profileId = session.profileId,
                clientRecordId = clientRecordId,
                writtenAt = nowMs()
            )
        )
        return WatchHcWriteResult.Written(clientRecordId)
    }

    private fun String.toHealthExerciseType(): HealthExerciseType = when (this) {
        "RUN" -> HealthExerciseType.RUNNING
        "FITNESS" -> HealthExerciseType.STRENGTH_TRAINING
        "YOGA" -> HealthExerciseType.YOGA
        "HIIT" -> HealthExerciseType.HIIT
        "WALKING_HIKING" -> HealthExerciseType.HIKING
        "CYCLING" -> HealthExerciseType.CYCLING
        "STRETCHING_MOBILITY" -> HealthExerciseType.STRETCHING
        "PILATES" -> HealthExerciseType.PILATES
        "SWIMMING" -> HealthExerciseType.SWIMMING
        "CALISTHENICS" -> HealthExerciseType.CALISTHENICS
        else -> HealthExerciseType.UNKNOWN
    }
}
