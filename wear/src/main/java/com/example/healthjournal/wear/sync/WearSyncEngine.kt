package com.example.healthjournal.wear.sync

import com.example.healthjournal.core.domain.CoreWearSyncContract
import com.example.healthjournal.core.sync.WearBatchAckDto
import com.example.healthjournal.core.sync.WearCacheResetDto
import com.example.healthjournal.core.sync.WearPayloadCodec
import com.example.healthjournal.core.sync.WearProfileSnapshotDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min

enum class WatchConnectionState {
    UNPAIRED,
    OFFLINE,
    CONNECTED,
    SYNCING
}

sealed interface SyncFlushOutcome {
    data object Unpaired : SyncFlushOutcome
    data object Offline : SyncFlushOutcome
    data class Synced(val batchesSent: Int, val itemsAcknowledged: Int) : SyncFlushOutcome
    data object CacheResetRequired : SyncFlushOutcome
    data class RetryScheduled(val failedBatchId: String, val nextDelayMs: Long) : SyncFlushOutcome
}

/**
 * Coordinates Watch-side reachability, chunked outbound batch dispatch, `15 s` `ACK(batchId)`
 * timeout handling, exponential retry backoff (`30 s -> 900 s` cap), and incoming reset/snapshot handling.
 */
class WearSyncEngine(
    private val queue: OutboundMutationQueue,
    private val client: WearDataLayerClient,
    private val ackTimeoutMs: Long = CoreWearSyncContract.ACK_TIMEOUT_MS,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val batchIdGenerator: () -> String = { UUID.randomUUID().toString() },
    private val _connectionState: MutableStateFlow<WatchConnectionState> =
        MutableStateFlow(WatchConnectionState.OFFLINE)
) {
    val connectionState: StateFlow<WatchConnectionState> = _connectionState.asStateFlow()

    private var attemptCount = 0

    /** Pulls a pre-existing DataClient snapshot if Room has never synced from the phone yet. */
    suspend fun hydrateCachedSnapshotIfNeeded(): Boolean {
        if (queue.getOrInitBindingState().lastPhoneSyncAtMs != null) return false
        val (bytes, gzipped) = client.pullCachedSnapshotPayload() ?: return false
        return runCatching {
            val snapshot = WearPayloadCodec.decodeSnapshot(bytes, gzipped)
            queue.applySnapshot(snapshot)
        }.getOrDefault(false)
    }

    suspend fun refreshReachability(): WatchConnectionState {
        client.advertiseLocalCapability()
        hydrateCachedSnapshotIfNeeded()
        val reachable = client.findReachablePhoneNode()
        val next = when {
            reachable != null -> WatchConnectionState.CONNECTED
            client.hasAnyPairedPhoneNode() -> WatchConnectionState.OFFLINE
            else -> WatchConnectionState.UNPAIRED
        }
        _connectionState.value = next
        if (reachable != null && queue.getOrInitBindingState().lastPhoneSyncAtMs == null) {
            client.sendSyncRequest(reachable.id)
        }
        return next
    }

    suspend fun flushPending(): SyncFlushOutcome {
        val phone = client.findReachablePhoneNode()
        if (phone == null) {
            _connectionState.value = if (client.hasAnyPairedPhoneNode()) {
                WatchConnectionState.OFFLINE
            } else {
                WatchConnectionState.UNPAIRED
            }
            return if (_connectionState.value == WatchConnectionState.UNPAIRED) {
                SyncFlushOutcome.Unpaired
            } else {
                SyncFlushOutcome.Offline
            }
        }

        val binding = queue.getOrInitBindingState()
        val pending = queue.pendingEnvelopes()
        if (pending.isEmpty()) {
            attemptCount = 0
            _connectionState.value = WatchConnectionState.CONNECTED
            return SyncFlushOutcome.Synced(batchesSent = 0, itemsAcknowledged = 0)
        }

        _connectionState.value = WatchConnectionState.SYNCING
        val chunks = WearPayloadCodec.chunkMutations(
            items = pending,
            profileId = binding.boundProfileId,
            watchBindingEpoch = binding.watchBindingEpoch,
            sentAtMs = nowMs(),
            lastPhoneSyncAtMs = binding.lastPhoneSyncAtMs,
            batchIdProvider = { batchIdGenerator() }
        )

        var batchesSent = 0
        var itemsAcked = 0
        for (chunk in chunks) {
            val batchId = chunk.batch.batchId
            val uuids = chunk.batch.items.map { it.entityUuid }
            val deferred = CompletableDeferred<WearBatchAckDto>()
            pendingAcks[batchId] = deferred
            queue.markBatchInFlight(batchId, uuids)

            val sent = client.sendBatchPayload(phone.id, chunk.payload)
            if (!sent) {
                pendingAcks.remove(batchId)
                queue.clearBatchInFlight(batchId)
                return scheduleRetry(batchId)
            }

            val ack = withTimeoutOrNull(ackTimeoutMs) { deferred.await() }
            pendingAcks.remove(batchId)
            if (ack == null) {
                queue.clearBatchInFlight(batchId)
                return scheduleRetry(batchId)
            }

            val committed = queue.applyAck(ack)
            if (!committed) {
                _connectionState.value = WatchConnectionState.CONNECTED
                client.sendSyncRequest(phone.id)
                return SyncFlushOutcome.CacheResetRequired
            }

            batchesSent++
            itemsAcked += uuids.size
        }

        attemptCount = 0
        _connectionState.value = WatchConnectionState.CONNECTED
        return SyncFlushOutcome.Synced(batchesSent = batchesSent, itemsAcknowledged = itemsAcked)
    }

    suspend fun onAckReceived(ack: WearBatchAckDto) {
        if (!completePendingAck(ack)) {
            queue.applyAck(ack)
        }
    }

    suspend fun onCacheResetReceived(reset: WearCacheResetDto): Boolean =
        queue.applyCacheReset(reset)

    suspend fun onSnapshotReceived(snapshot: WearProfileSnapshotDto): Boolean =
        queue.applySnapshot(snapshot)

    private fun scheduleRetry(failedBatchId: String): SyncFlushOutcome.RetryScheduled {
        attemptCount++
        _connectionState.value = WatchConnectionState.OFFLINE
        return SyncFlushOutcome.RetryScheduled(
            failedBatchId = failedBatchId,
            nextDelayMs = computeBackoffDelayMs(attemptCount)
        )
    }

    companion object {
        private val pendingAcks = ConcurrentHashMap<String, CompletableDeferred<WearBatchAckDto>>()

        /** Process-wide live state shared across Activity, RetryWorker, and ListenerService. */
        val processConnectionState: MutableStateFlow<WatchConnectionState> =
            MutableStateFlow(WatchConnectionState.OFFLINE)

        /** Marks connection live when inbound phone traffic arrives via WearableListenerService. */
        fun markPhoneTrafficConfirmed() {
            processConnectionState.value = WatchConnectionState.CONNECTED
        }

        /** Wakes any in-flight `flushPending()` across Activity, Worker, and Listener instances. */
        fun completePendingAck(ack: WearBatchAckDto): Boolean =
            pendingAcks[ack.batchId]?.complete(ack) == true

        internal fun pendingAckCountForTest(): Int = pendingAcks.size

        fun computeBackoffDelayMs(attempt: Int): Long {
            val safeAttempt = attempt.coerceAtLeast(1)
            var delay = CoreWearSyncContract.BACKOFF_INITIAL_MS
            repeat(safeAttempt - 1) {
                delay = min(delay * 2L, CoreWearSyncContract.BACKOFF_MAX_MS)
                if (delay >= CoreWearSyncContract.BACKOFF_MAX_MS) return CoreWearSyncContract.BACKOFF_MAX_MS
            }
            return delay.coerceAtMost(CoreWearSyncContract.BACKOFF_MAX_MS)
        }
    }
}
