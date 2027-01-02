package com.example.healthjournal.core.domain

enum class EpochDecision {
    ACCEPT,
    DROP_AND_RESET
}

enum class WearTransport {
    DATA_OR_MESSAGE_CLIENT,
    GZIP_CHANNEL_CLIENT,
    REJECT_OVERSIZE
}

sealed interface TimestampValidationResult {
    data class Accepted(
        val timestampMs: Long,
        val lastModifiedMs: Long,
        val clamped: Boolean
    ) : TimestampValidationResult

    data class Quarantined(val reason: String) : TimestampValidationResult
}

enum class MergeWinner {
    PHONE,
    WATCH
}

enum class QueueBadgeState {
    NORMAL,
    WARNING,
    FULL
}

/** Shared Wearable Data Layer sync, epoch fence, clock-skew, LWW, and queue rules. */
object CoreWearSyncContract {
    const val PHONE_SYNC_CAPABILITY = "health_journal_phone_sync"
    const val INITIAL_EPOCH = 1L

    const val MAX_DATA_ITEM_BYTES = 65_536
    const val MAX_CHANNEL_BYTES = 2_097_152
    const val MAX_ITEMS_PER_BATCH = 500

    const val ACK_TIMEOUT_MS = 15_000L
    const val BACKOFF_INITIAL_MS = 30_000L
    const val BACKOFF_MAX_MS = 900_000L
    const val PROCESSED_BATCH_RETENTION_COUNT = 500
    const val TOMBSTONE_WINDOW_MS = 2_592_000_000L // 30 days

    /** 2020-01-01T00:00:00Z floor and +5 min future skew ceiling. */
    const val MIN_VALID_EPOCH_MS = 1_577_836_800_000L
    const val MAX_FUTURE_SKEW_MS = 300_000L

    const val QUEUE_WARNING_THRESHOLD = 800
    const val QUEUE_MAX_CAPACITY = 1_000

    fun isValidEpoch(epoch: Long): Boolean = epoch >= INITIAL_EPOCH

    fun nextEpoch(currentEpoch: Long): Long {
        require(isValidEpoch(currentEpoch)) { "watchBindingEpoch must be >= 1, got $currentEpoch" }
        require(currentEpoch < Long.MAX_VALUE) { "watchBindingEpoch overflow at Long.MAX_VALUE" }
        return currentEpoch + 1L
    }

    fun evaluateBatchEpoch(incomingEpoch: Long, currentEpoch: Long): EpochDecision {
        if (!isValidEpoch(incomingEpoch) || !isValidEpoch(currentEpoch)) {
            return EpochDecision.DROP_AND_RESET
        }
        return if (incomingEpoch == currentEpoch) {
            EpochDecision.ACCEPT
        } else {
            EpochDecision.DROP_AND_RESET
        }
    }

    fun selectTransport(payloadBytes: Int): WearTransport = when {
        payloadBytes <= MAX_DATA_ITEM_BYTES -> WearTransport.DATA_OR_MESSAGE_CLIENT
        payloadBytes <= MAX_CHANNEL_BYTES -> WearTransport.GZIP_CHANNEL_CLIENT
        else -> WearTransport.REJECT_OVERSIZE
    }

    fun validateRecordTimestamps(
        timestampMs: Long,
        lastModifiedMs: Long,
        phoneNowMs: Long
    ): TimestampValidationResult {
        val maxAllowed = phoneNowMs + MAX_FUTURE_SKEW_MS
        if (timestampMs < MIN_VALID_EPOCH_MS || timestampMs > maxAllowed) {
            return TimestampValidationResult.Quarantined("timestamp_out_of_bounds")
        }
        if (lastModifiedMs < MIN_VALID_EPOCH_MS || lastModifiedMs > maxAllowed) {
            return TimestampValidationResult.Quarantined("last_modified_out_of_bounds")
        }
        val clampedTs = timestampMs.coerceAtMost(phoneNowMs)
        val clampedLm = lastModifiedMs.coerceAtMost(phoneNowMs)
        return TimestampValidationResult.Accepted(
            timestampMs = clampedTs,
            lastModifiedMs = clampedLm,
            clamped = (clampedTs != timestampMs || clampedLm != lastModifiedMs)
        )
    }

    fun resolveLww(
        phoneLastModifiedMs: Long,
        phoneIsTombstone: Boolean,
        watchLastModifiedMs: Long,
        watchIsTombstone: Boolean
    ): MergeWinner {
        if (watchLastModifiedMs > phoneLastModifiedMs) return MergeWinner.WATCH
        if (phoneLastModifiedMs > watchLastModifiedMs) return MergeWinner.PHONE
        // Exact-millisecond tie: tombstone wins if either side is deleted; else phone wins.
        if (watchIsTombstone && !phoneIsTombstone) return MergeWinner.WATCH
        return MergeWinner.PHONE
    }

    fun requiresCacheResetForOfflineGap(offlineElapsedMs: Long): Boolean =
        offlineElapsedMs > TOMBSTONE_WINDOW_MS

    fun queueBadgeState(queuedCount: Int): QueueBadgeState = when {
        queuedCount >= QUEUE_MAX_CAPACITY -> QueueBadgeState.FULL
        queuedCount >= QUEUE_WARNING_THRESHOLD -> QueueBadgeState.WARNING
        else -> QueueBadgeState.NORMAL
    }

    fun canEnqueue(currentQueuedCount: Int, entityUuidAlreadyQueued: Boolean): Boolean =
        entityUuidAlreadyQueued || currentQueuedCount < QUEUE_MAX_CAPACITY
}
