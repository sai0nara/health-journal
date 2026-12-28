package com.example.healthjournal.core.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreWearSyncContractTest {

    @Test
    fun bindingEpochFence_validatesAndGuardsOverflow() {
        assertTrue(CoreWearSyncContract.isValidEpoch(1L))
        assertFalse(CoreWearSyncContract.isValidEpoch(0L))
        assertFalse(CoreWearSyncContract.isValidEpoch(-5L))

        assertEquals(2L, CoreWearSyncContract.nextEpoch(1L))
        assertTrue(runCatching { CoreWearSyncContract.nextEpoch(Long.MAX_VALUE) }.isFailure)

        assertEquals(EpochDecision.ACCEPT, CoreWearSyncContract.evaluateBatchEpoch(incomingEpoch = 3L, currentEpoch = 3L))
        assertEquals(EpochDecision.DROP_AND_RESET, CoreWearSyncContract.evaluateBatchEpoch(incomingEpoch = 2L, currentEpoch = 3L))
        assertEquals(EpochDecision.DROP_AND_RESET, CoreWearSyncContract.evaluateBatchEpoch(incomingEpoch = 4L, currentEpoch = 3L))
        assertEquals(EpochDecision.DROP_AND_RESET, CoreWearSyncContract.evaluateBatchEpoch(incomingEpoch = 0L, currentEpoch = 3L))
    }

    @Test
    fun transportRouting_respects64KiBAnd2MiBCeilings() {
        assertEquals(WearTransport.DATA_OR_MESSAGE_CLIENT, CoreWearSyncContract.selectTransport(0))
        assertEquals(WearTransport.DATA_OR_MESSAGE_CLIENT, CoreWearSyncContract.selectTransport(65_536))
        assertEquals(WearTransport.GZIP_CHANNEL_CLIENT, CoreWearSyncContract.selectTransport(65_537))
        assertEquals(WearTransport.GZIP_CHANNEL_CLIENT, CoreWearSyncContract.selectTransport(2_097_152))
        assertEquals(WearTransport.REJECT_OVERSIZE, CoreWearSyncContract.selectTransport(2_097_153))
        assertEquals(500, CoreWearSyncContract.MAX_ITEMS_PER_BATCH)
        assertEquals(15_000L, CoreWearSyncContract.ACK_TIMEOUT_MS)
        assertEquals(30_000L, CoreWearSyncContract.BACKOFF_INITIAL_MS)
        assertEquals(900_000L, CoreWearSyncContract.BACKOFF_MAX_MS)
        assertEquals(500, CoreWearSyncContract.PROCESSED_BATCH_RETENTION_COUNT)
        assertEquals(2_592_000_000L, CoreWearSyncContract.TOMBSTONE_WINDOW_MS)
    }

    @Test
    fun clockSkewValidation_clampsSmallFutureAndQuarantinesOutOfBounds() {
        val phoneNow = 1_766_570_000_000L
        val floor = CoreWearSyncContract.MIN_VALID_EPOCH_MS // 2020-01-01T00:00:00Z

        val exact = CoreWearSyncContract.validateRecordTimestamps(phoneNow, phoneNow, phoneNow)
        assertTrue(exact is TimestampValidationResult.Accepted)
        assertEquals(phoneNow, (exact as TimestampValidationResult.Accepted).timestampMs)

        val slightFuture = CoreWearSyncContract.validateRecordTimestamps(
            timestampMs = phoneNow + 120_000L,
            lastModifiedMs = phoneNow + 300_000L,
            phoneNowMs = phoneNow
        )
        assertTrue(slightFuture is TimestampValidationResult.Accepted)
        assertEquals(phoneNow, (slightFuture as TimestampValidationResult.Accepted).timestampMs)
        assertEquals(phoneNow, slightFuture.lastModifiedMs)
        assertTrue(slightFuture.clamped)

        assertTrue(
            CoreWearSyncContract.validateRecordTimestamps(floor - 1L, phoneNow, phoneNow)
                is TimestampValidationResult.Quarantined
        )
        assertTrue(
            CoreWearSyncContract.validateRecordTimestamps(phoneNow + 300_001L, phoneNow, phoneNow)
                is TimestampValidationResult.Quarantined
        )
    }

    @Test
    fun lwwMerge_tombstoneAndPhoneTieBreakers() {
        // Newer timestamp wins
        assertEquals(
            MergeWinner.WATCH,
            CoreWearSyncContract.resolveLww(
                phoneLastModifiedMs = 100L,
                phoneIsTombstone = false,
                watchLastModifiedMs = 200L,
                watchIsTombstone = false
            )
        )
        // Exact tie: tombstone wins over live
        assertEquals(
            MergeWinner.WATCH,
            CoreWearSyncContract.resolveLww(
                phoneLastModifiedMs = 200L,
                phoneIsTombstone = false,
                watchLastModifiedMs = 200L,
                watchIsTombstone = true
            )
        )
        assertEquals(
            MergeWinner.PHONE,
            CoreWearSyncContract.resolveLww(
                phoneLastModifiedMs = 200L,
                phoneIsTombstone = true,
                watchLastModifiedMs = 200L,
                watchIsTombstone = false
            )
        )
        // Exact tie: live vs live -> phone wins
        assertEquals(
            MergeWinner.PHONE,
            CoreWearSyncContract.resolveLww(
                phoneLastModifiedMs = 200L,
                phoneIsTombstone = false,
                watchLastModifiedMs = 200L,
                watchIsTombstone = false
            )
        )
        // 30-day reconnect window check
        assertFalse(CoreWearSyncContract.requiresCacheResetForOfflineGap(2_592_000_000L))
        assertTrue(CoreWearSyncContract.requiresCacheResetForOfflineGap(2_592_000_001L))
    }

    @Test
    fun queuePolicy_coalescesAndBlocksNewDistinctAt1000() {
        assertEquals(QueueBadgeState.NORMAL, CoreWearSyncContract.queueBadgeState(799))
        assertEquals(QueueBadgeState.WARNING, CoreWearSyncContract.queueBadgeState(800))
        assertEquals(QueueBadgeState.WARNING, CoreWearSyncContract.queueBadgeState(999))
        assertEquals(QueueBadgeState.FULL, CoreWearSyncContract.queueBadgeState(1_000))

        assertTrue(
            CoreWearSyncContract.canEnqueue(
                currentQueuedCount = 1_000,
                entityUuidAlreadyQueued = true
            )
        )
        assertFalse(
            CoreWearSyncContract.canEnqueue(
                currentQueuedCount = 1_000,
                entityUuidAlreadyQueued = false
            )
        )
        assertTrue(
            CoreWearSyncContract.canEnqueue(
                currentQueuedCount = 999,
                entityUuidAlreadyQueued = false
            )
        )
    }
}
