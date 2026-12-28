package com.example.healthjournal.core.sync

import com.example.healthjournal.core.domain.CoreUnitSystem

/** Standard Wearable Data Layer paths and capability names shared by `:app` and `:wear`. */
object WearSyncPaths {
    const val PHONE_SYNC_CAPABILITY = "health_journal_phone_sync"
    const val WEAR_COMPANION_CAPABILITY = "health_journal_wear_companion"

    const val PATH_PREFIX = "/health_journal"
    const val PATH_WATCH_BATCH_MSG = "/health_journal/watch_batch"
    const val PATH_WATCH_BATCH_CHANNEL = "/health_journal/watch_batch_channel"
    const val PATH_WATCH_REQUEST_SYNC_MSG = "/health_journal/request_sync"
    const val PATH_PHONE_ACK_MSG = "/health_journal/batch_ack"
    const val PATH_PHONE_CACHE_RESET_MSG = "/health_journal/cache_reset"
    const val PATH_PHONE_SNAPSHOT_DATA = "/health_journal/profile_snapshot"
    const val PATH_PHONE_SNAPSHOT_CHANNEL = "/health_journal/profile_snapshot_channel"
    const val KEY_PAYLOAD_BYTES = "payload_bytes"
    const val KEY_GZIPPED = "gzipped"
    const val KEY_SNAPSHOT_ID = "snapshot_id"
}

enum class WearEntityType {
    JOURNAL_ENTRY,
    WATER_LOG,
    WORKOUT_SESSION
}

enum class WearMutationOperation {
    UPSERT,
    TOMBSTONE
}

data class WearJournalRecordDto(
    val entryId: String,
    val timestampMs: Long,
    val lastModifiedMs: Long,
    val description: String,
    val tags: List<String> = emptyList(),
    val bpSystolic: Double? = null,
    val bpDiastolic: Double? = null,
    val heartRateAvg: Int? = null,
    val bloodGlucoseMmol: Double? = null,
    val bodyTemperatureC: Double? = null,
    val spo2Percent: Int? = null,
    val isArchived: Boolean = false,
    val deletedAtMs: Long? = null
)

data class WearWaterRecordDto(
    val id: String,
    val localDate: String,
    val timestampMs: Long,
    val createdAtMs: Long,
    val amountMl: Int,
    val deletedAtMs: Long? = null,
    val lastModifiedMs: Long,
    val note: String? = null
)

data class WearWorkoutSessionDto(
    val sessionId: String,
    val type: String,
    val status: String,
    val startTimestampMs: Long,
    val endTimestampMs: Long? = null,
    val elapsedSeconds: Long,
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

data class WearWorkoutPresetDto(
    val id: String,
    val name: String,
    val scheduledDay: String,
    val exercisesJson: String,
    val warmupName: String? = null,
    val warmupDurationSeconds: Int? = null,
    val lastModifiedMs: Long
)

data class WearMutationEnvelopeDto(
    val entityType: WearEntityType,
    val entityUuid: String,
    val operation: WearMutationOperation,
    val clientLastModifiedMs: Long,
    val journal: WearJournalRecordDto? = null,
    val water: WearWaterRecordDto? = null,
    val workout: WearWorkoutSessionDto? = null
)

data class WearMutationBatchDto(
    val batchId: String,
    val profileId: String,
    val watchBindingEpoch: Long,
    val sentAtMs: Long,
    val lastPhoneSyncAtMs: Long?,
    val items: List<WearMutationEnvelopeDto>
)

data class WearProfileSnapshotDto(
    val snapshotId: String,
    val profileId: String,
    val profileName: String,
    val watchBindingEpoch: Long,
    val unitSystem: CoreUnitSystem,
    val dailyWaterTargetMl: Int,
    val weeklyWorkoutTarget: Int,
    val generatedAtMs: Long,
    val presets: List<WearWorkoutPresetDto> = emptyList(),
    val recentWaterLogs: List<WearWaterRecordDto> = emptyList(),
    val recentJournalEntries: List<WearJournalRecordDto> = emptyList(),
    val completedWorkouts: List<WearWorkoutSessionDto> = emptyList()
)

data class WearCacheResetDto(
    val profileId: String,
    val profileName: String,
    val watchBindingEpoch: Long,
    val issuedAtMs: Long
)

data class WearBatchAckDto(
    val batchId: String,
    val watchBindingEpoch: Long,
    val acceptedCount: Int = 0,
    val quarantinedSkewCount: Int = 0,
    val duplicateIgnored: Boolean = false,
    val epochRejected: Boolean = false,
    val requiresCacheReset: Boolean = false,
    val acknowledgedAtMs: Long
)
