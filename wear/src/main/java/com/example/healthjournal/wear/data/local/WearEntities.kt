package com.example.healthjournal.wear.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "wear_binding_state")
data class WearBindingStateEntity(
    @PrimaryKey val id: Int = SINGLETON_ID,
    val boundProfileId: String,
    val boundProfileName: String,
    val watchBindingEpoch: Long,
    val unitSystem: String,
    val dailyWaterTargetMl: Int,
    val weeklyWorkoutTarget: Int,
    val lastPhoneSyncAtMs: Long? = null
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}

@Entity(
    tableName = "wear_journal_entries",
    indices = [Index(value = ["profileId", "timestampMs"])]
)
data class WearJournalEntryEntity(
    @PrimaryKey val entryId: String,
    val profileId: String,
    val timestampMs: Long,
    val lastModifiedMs: Long,
    val description: String,
    val bpSystolic: Double? = null,
    val bpDiastolic: Double? = null,
    val heartRateAvg: Int? = null,
    val bloodGlucoseMmol: Double? = null,
    val bodyTemperatureC: Double? = null,
    val spo2Percent: Int? = null,
    val isArchived: Boolean = false,
    val deletedAtMs: Long? = null
)

@Entity(
    tableName = "wear_entry_tags",
    primaryKeys = ["entryId", "tag"]
)
data class WearEntryTagCrossRef(
    val entryId: String,
    val tag: String
)

@Entity(
    tableName = "wear_water_logs",
    indices = [Index(value = ["profileId", "localDate"])]
)
data class WearWaterLogEntity(
    @PrimaryKey val id: String,
    val profileId: String,
    val localDate: String,
    val timestampMs: Long,
    val createdAtMs: Long,
    val amountMl: Int,
    val deletedAtMs: Long? = null,
    val lastModifiedMs: Long
)

@Entity(
    tableName = "wear_workout_sessions",
    indices = [
        Index(value = ["profileId", "startTimestampMs"]),
        Index(value = ["profileId", "status"])
    ]
)
data class WearWorkoutSessionEntity(
    @PrimaryKey val sessionId: String,
    val profileId: String,
    val type: String,
    val status: String,
    val startTimestampMs: Long,
    val endTimestampMs: Long? = null,
    val elapsedSeconds: Long = 0L,
    val targetDistanceM: Double? = null,
    val targetDurationMin: Double? = null,
    val calories: Double? = null,
    val meanHeartRateBpm: Int? = null,
    val notes: String = "",
    val setMatrixJson: String? = null,
    val intervalStateJson: String? = null,
    val routineName: String? = null,
    val warmupName: String? = null,
    val warmupDurationSeconds: Int? = null,
    val warmupElapsedSeconds: Int? = null,
    val warmupOutcome: String? = null,
    val lastModifiedMs: Long
)

@Entity(
    tableName = "wear_workout_presets",
    indices = [Index(value = ["profileId", "name"])]
)
data class WearWorkoutPresetEntity(
    @PrimaryKey val id: String,
    val profileId: String,
    val name: String,
    val scheduledDay: String,
    val exercisesJson: String,
    val warmupName: String? = null,
    val warmupDurationSeconds: Int? = null,
    val lastModifiedMs: Long
)

/**
 * Offline-first outbound sync queue keyed by `entityUuid` so repeated offline edits
 * targeting the same entity coalesce in place toward the 1,000-item hard cap.
 */
@Entity(
    tableName = "outbound_mutations",
    indices = [
        Index(value = ["inFlightBatchId"]),
        Index(value = ["clientLastModifiedMs"])
    ]
)
data class OutboundMutationEntity(
    @PrimaryKey val entityUuid: String,
    val entityType: String,
    val operation: String,
    val payloadJson: String,
    val clientLastModifiedMs: Long,
    val watchBindingEpoch: Long,
    val inFlightBatchId: String? = null
)
