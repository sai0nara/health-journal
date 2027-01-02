package com.example.healthjournal.core.sync

import com.example.healthjournal.core.domain.CoreUnitSystem
import com.google.gson.annotations.SerializedName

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
    @SerializedName("entryId") val entryId: String,
    @SerializedName("timestampMs") val timestampMs: Long,
    @SerializedName("lastModifiedMs") val lastModifiedMs: Long,
    @SerializedName("description") val description: String,
    @SerializedName("tags") val tags: List<String> = emptyList(),
    @SerializedName("bpSystolic") val bpSystolic: Double? = null,
    @SerializedName("bpDiastolic") val bpDiastolic: Double? = null,
    @SerializedName("heartRateAvg") val heartRateAvg: Int? = null,
    @SerializedName("bloodGlucoseMmol") val bloodGlucoseMmol: Double? = null,
    @SerializedName("bodyTemperatureC") val bodyTemperatureC: Double? = null,
    @SerializedName("spo2Percent") val spo2Percent: Int? = null,
    @SerializedName("isArchived") val isArchived: Boolean = false,
    @SerializedName("deletedAtMs") val deletedAtMs: Long? = null
)

data class WearWaterRecordDto(
    @SerializedName("id") val id: String,
    @SerializedName("localDate") val localDate: String,
    @SerializedName("timestampMs") val timestampMs: Long,
    @SerializedName("createdAtMs") val createdAtMs: Long,
    @SerializedName("amountMl") val amountMl: Int,
    @SerializedName("deletedAtMs") val deletedAtMs: Long? = null,
    @SerializedName("lastModifiedMs") val lastModifiedMs: Long,
    @SerializedName("note") val note: String? = null
)

data class WearWorkoutSessionDto(
    @SerializedName("sessionId") val sessionId: String,
    @SerializedName("type") val type: String,
    @SerializedName("status") val status: String,
    @SerializedName("startTimestampMs") val startTimestampMs: Long,
    @SerializedName("endTimestampMs") val endTimestampMs: Long? = null,
    @SerializedName("elapsedSeconds") val elapsedSeconds: Long,
    @SerializedName("targetDistanceM") val targetDistanceM: Double? = null,
    @SerializedName("targetDurationMin") val targetDurationMin: Double? = null,
    @SerializedName("calories") val calories: Double? = null,
    @SerializedName("meanHeartRateBpm") val meanHeartRateBpm: Int? = null,
    @SerializedName("notes") val notes: String = "",
    @SerializedName("setMatrixJson") val setMatrixJson: String? = null,
    @SerializedName("intervalStateJson") val intervalStateJson: String? = null,
    @SerializedName("routineName") val routineName: String? = null,
    @SerializedName("warmupName") val warmupName: String? = null,
    @SerializedName("warmupDurationSeconds") val warmupDurationSeconds: Int? = null,
    @SerializedName("warmupElapsedSeconds") val warmupElapsedSeconds: Int? = null,
    @SerializedName("warmupOutcome") val warmupOutcome: String? = null,
    @SerializedName("lastModifiedMs") val lastModifiedMs: Long
)

data class WearWorkoutPresetDto(
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("scheduledDay") val scheduledDay: String,
    @SerializedName("exercisesJson") val exercisesJson: String,
    @SerializedName("warmupName") val warmupName: String? = null,
    @SerializedName("warmupDurationSeconds") val warmupDurationSeconds: Int? = null,
    @SerializedName("lastModifiedMs") val lastModifiedMs: Long
)

data class WearMutationEnvelopeDto(
    @SerializedName("entityType") val entityType: WearEntityType,
    @SerializedName("entityUuid") val entityUuid: String,
    @SerializedName("operation") val operation: WearMutationOperation,
    @SerializedName("clientLastModifiedMs") val clientLastModifiedMs: Long,
    @SerializedName("journal") val journal: WearJournalRecordDto? = null,
    @SerializedName("water") val water: WearWaterRecordDto? = null,
    @SerializedName("workout") val workout: WearWorkoutSessionDto? = null
)

data class WearMutationBatchDto(
    @SerializedName("batchId") val batchId: String,
    @SerializedName("profileId") val profileId: String,
    @SerializedName("watchBindingEpoch") val watchBindingEpoch: Long,
    @SerializedName("sentAtMs") val sentAtMs: Long,
    @SerializedName("lastPhoneSyncAtMs") val lastPhoneSyncAtMs: Long?,
    @SerializedName("items") val items: List<WearMutationEnvelopeDto>
)

data class WearProfileSnapshotDto(
    @SerializedName("snapshotId") val snapshotId: String,
    @SerializedName("profileId") val profileId: String,
    @SerializedName("profileName") val profileName: String,
    @SerializedName("watchBindingEpoch") val watchBindingEpoch: Long,
    @SerializedName("unitSystem") val unitSystem: CoreUnitSystem,
    @SerializedName("dailyWaterTargetMl") val dailyWaterTargetMl: Int,
    @SerializedName("weeklyWorkoutTarget") val weeklyWorkoutTarget: Int,
    @SerializedName("generatedAtMs") val generatedAtMs: Long,
    @SerializedName("presets") val presets: List<WearWorkoutPresetDto> = emptyList(),
    @SerializedName("recentWaterLogs") val recentWaterLogs: List<WearWaterRecordDto> = emptyList(),
    @SerializedName("recentJournalEntries") val recentJournalEntries: List<WearJournalRecordDto> = emptyList(),
    @SerializedName("completedWorkouts") val completedWorkouts: List<WearWorkoutSessionDto> = emptyList()
)

data class WearCacheResetDto(
    @SerializedName("profileId") val profileId: String,
    @SerializedName("profileName") val profileName: String,
    @SerializedName("watchBindingEpoch") val watchBindingEpoch: Long,
    @SerializedName("issuedAtMs") val issuedAtMs: Long
)

data class WearBatchAckDto(
    @SerializedName("batchId") val batchId: String,
    @SerializedName("watchBindingEpoch") val watchBindingEpoch: Long,
    @SerializedName("acceptedCount") val acceptedCount: Int = 0,
    @SerializedName("quarantinedSkewCount") val quarantinedSkewCount: Int = 0,
    @SerializedName("duplicateIgnored") val duplicateIgnored: Boolean = false,
    @SerializedName("epochRejected") val epochRejected: Boolean = false,
    @SerializedName("requiresCacheReset") val requiresCacheReset: Boolean = false,
    @SerializedName("acknowledgedAtMs") val acknowledgedAtMs: Long
)
