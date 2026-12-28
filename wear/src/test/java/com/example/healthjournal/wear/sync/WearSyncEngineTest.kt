package com.example.healthjournal.wear.sync

import com.example.healthjournal.core.sync.EncodedWearPayload
import com.example.healthjournal.core.sync.WearBatchAckDto
import com.example.healthjournal.core.sync.WearEntityType
import com.example.healthjournal.core.sync.WearMutationEnvelopeDto
import com.example.healthjournal.core.sync.WearMutationOperation
import com.example.healthjournal.core.sync.WearWaterRecordDto
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeWearDataLayerClient(
    var paired: Boolean = true,
    var reachable: PhoneNodeInfo? = PhoneNodeInfo("phone-1", "Phone"),
    var sendResult: Boolean = true,
    var onSend: (suspend (EncodedWearPayload.Ready) -> Unit)? = null
) : WearDataLayerClient {
    var syncRequests = 0
    override suspend fun hasAnyPairedPhoneNode(): Boolean = paired
    override suspend fun findReachablePhoneNode(): PhoneNodeInfo? = reachable
    override suspend fun sendBatchPayload(nodeId: String, payload: EncodedWearPayload.Ready): Boolean {
        if (sendResult) onSend?.invoke(payload)
        return sendResult
    }
    override suspend fun sendSyncRequest(nodeId: String): Boolean {
        syncRequests++
        return true
    }
}

class WearSyncEngineTest {

    private fun water(id: String) = WearMutationEnvelopeDto(
        WearEntityType.WATER_LOG,
        id,
        WearMutationOperation.UPSERT,
        1000L,
        water = WearWaterRecordDto(id, "2026-12-24", 1000L, 1000L, 250, null, 1000L)
    )

    @Test
    fun refreshReachability_transitionsUnpairedOfflineConnected() = runTest {
        val queue = OutboundMutationQueue(FakeWearQueuePersistence())
        val client = FakeWearDataLayerClient(paired = false, reachable = null)
        val engine = WearSyncEngine(queue, client)

        assertEquals(WatchConnectionState.UNPAIRED, engine.refreshReachability())
        client.paired = true
        assertEquals(WatchConnectionState.OFFLINE, engine.refreshReachability())
        client.reachable = PhoneNodeInfo("p1", "Phone")
        assertEquals(WatchConnectionState.CONNECTED, engine.refreshReachability())
    }

    @Test
    fun flushPending_clearsQueueOnValidAckAndHandlesTimeoutRetryBackoff() = runTest {
        val store = FakeWearQueuePersistence()
        val queue = OutboundMutationQueue(store)
        queue.enqueue(water("w-1"))

        val client = FakeWearDataLayerClient(paired = true, reachable = PhoneNodeInfo("p1", "Phone"))
        lateinit var engine: WearSyncEngine
        engine = WearSyncEngine(
            queue = queue,
            client = client,
            ackTimeoutMs = 50L,
            batchIdGenerator = { "b-timeout" }
        )

        // No ACK -> times out, clears inFlight, retains queued item, schedules 30s backoff
        val timedOut = engine.flushPending()
        assertTrue(timedOut is SyncFlushOutcome.RetryScheduled)
        assertEquals(30_000L, (timedOut as SyncFlushOutcome.RetryScheduled).nextDelayMs)
        assertEquals(1, store.getQueueCount())
        assertEquals(null, store.getMutation("w-1")?.inFlightBatchId)
        assertEquals(WatchConnectionState.OFFLINE, engine.connectionState.value)

        // Now reply with valid ACK -> deletes queued item
        client.onSend = {
            launch {
                engine.onAckReceived(
                    WearBatchAckDto("b-timeout", watchBindingEpoch = 1L, acceptedCount = 1, acknowledgedAtMs = 5_000L)
                )
            }
        }
        val synced = engine.flushPending()
        assertTrue(synced is SyncFlushOutcome.Synced)
        assertEquals(0, store.getQueueCount())
        assertEquals(WatchConnectionState.CONNECTED, engine.connectionState.value)
    }

    @Test
    fun flushPending_requestsSyncOnCacheResetAck() = runTest {
        val store = FakeWearQueuePersistence()
        val queue = OutboundMutationQueue(store)
        queue.enqueue(water("w-1"))

        val client = FakeWearDataLayerClient()
        lateinit var engine: WearSyncEngine
        engine = WearSyncEngine(queue, client, ackTimeoutMs = 200L, batchIdGenerator = { "b-reset" })
        client.onSend = {
            launch {
                engine.onAckReceived(
                    WearBatchAckDto(
                        batchId = "b-reset",
                        watchBindingEpoch = 2L,
                        epochRejected = true,
                        requiresCacheReset = true,
                        acknowledgedAtMs = 9_000L
                    )
                )
            }
        }

        val outcome = engine.flushPending()
        assertEquals(SyncFlushOutcome.CacheResetRequired, outcome)
        assertEquals(1, client.syncRequests)
    }

    @Test
    fun flushPending_unblocksImmediatelyViaCompanionCompletePendingAck() = runTest {
        val store = FakeWearQueuePersistence()
        val queue = OutboundMutationQueue(store)
        queue.enqueue(water("w-cross"))

        val client = FakeWearDataLayerClient()
        val engine = WearSyncEngine(queue, client, ackTimeoutMs = 15_000L, batchIdGenerator = { "b-cross-inst" })
        client.onSend = {
            launch {
                val handled = WearSyncEngine.completePendingAck(
                    WearBatchAckDto("b-cross-inst", watchBindingEpoch = 1L, acceptedCount = 1, acknowledgedAtMs = 7_000L)
                )
                assertTrue("Expected companion ACK handoff to match in-flight batch", handled)
            }
        }

        val outcome = engine.flushPending()
        assertEquals(SyncFlushOutcome.Synced(batchesSent = 1, itemsAcknowledged = 1), outcome)
        assertEquals(0, store.getQueueCount())
        assertEquals(0, WearSyncEngine.pendingAckCountForTest())
        assertEquals(WatchConnectionState.CONNECTED, engine.connectionState.value)
    }

    @Test
    fun computeBackoffDelayMs_doublesFrom30sAndCapsAt900s() {
        assertEquals(30_000L, WearSyncEngine.computeBackoffDelayMs(1))
        assertEquals(60_000L, WearSyncEngine.computeBackoffDelayMs(2))
        assertEquals(120_000L, WearSyncEngine.computeBackoffDelayMs(3))
        assertEquals(240_000L, WearSyncEngine.computeBackoffDelayMs(4))
        assertEquals(480_000L, WearSyncEngine.computeBackoffDelayMs(5))
        assertEquals(900_000L, WearSyncEngine.computeBackoffDelayMs(6))
        assertEquals(900_000L, WearSyncEngine.computeBackoffDelayMs(100))
    }
}
