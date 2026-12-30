package com.example.healthjournal.sync.wear

import android.content.Context
import com.example.healthjournal.core.domain.WearTransport
import com.example.healthjournal.core.sync.EncodedWearPayload
import com.example.healthjournal.core.sync.WearBatchAckDto
import com.example.healthjournal.core.sync.WearCacheResetDto
import com.example.healthjournal.core.sync.WearPayloadCodec
import com.example.healthjournal.core.sync.WearProfileSnapshotDto
import com.example.healthjournal.core.sync.WearSyncPaths
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class ConnectedWatchNode(val id: String, val displayName: String)

interface WearDataLayerGateway {
    suspend fun findConnectedWatchNode(): ConnectedWatchNode?
    suspend fun findAnyPairedWatchNode(): ConnectedWatchNode?
    suspend fun sendAck(nodeId: String, ack: WearBatchAckDto): Boolean
    suspend fun sendCacheReset(nodeId: String, reset: WearCacheResetDto): Boolean
    suspend fun sendSnapshot(nodeId: String, snapshot: WearProfileSnapshotDto): Boolean
    suspend fun requestFlush(nodeId: String): Boolean
}

class PlayServicesWearDataLayerGateway(context: Context) : WearDataLayerGateway {
    private val appContext = context.applicationContext
    private val capabilityClient = Wearable.getCapabilityClient(appContext)
    private val nodeClient = Wearable.getNodeClient(appContext)
    private val messageClient = Wearable.getMessageClient(appContext)
    private val dataClient = Wearable.getDataClient(appContext)
    private val channelClient = Wearable.getChannelClient(appContext)

    @Volatile
    private var capabilityAdvertised = false

    private suspend fun ensureLocalCapabilityAdvertised() {
        if (capabilityAdvertised) return
        runCatching {
            capabilityClient.addLocalCapability(WearSyncPaths.PHONE_SYNC_CAPABILITY).awaitTask()
            capabilityAdvertised = true
        }
    }

    override suspend fun findConnectedWatchNode(): ConnectedWatchNode? = runCatching {
        ensureLocalCapabilityAdvertised()
        val info = capabilityClient.getCapability(
            WearSyncPaths.WEAR_COMPANION_CAPABILITY,
            CapabilityClient.FILTER_REACHABLE
        ).awaitTask()
        val node = info.nodes.firstOrNull { it.isNearby } ?: info.nodes.firstOrNull()
        if (node != null) return@runCatching ConnectedWatchNode(node.id, node.displayName)
        val fallback = nodeClient.connectedNodes.awaitTask()
            .let { list -> list.firstOrNull { it.isNearby } ?: list.firstOrNull() }
        fallback?.let { ConnectedWatchNode(it.id, it.displayName) }
    }.getOrNull()

    override suspend fun findAnyPairedWatchNode(): ConnectedWatchNode? = runCatching {
        nodeClient.connectedNodes.awaitTask()
            .firstOrNull()
            ?.let { ConnectedWatchNode(it.id, it.displayName) }
    }.getOrNull()

    override suspend fun sendAck(nodeId: String, ack: WearBatchAckDto): Boolean = runCatching {
        val bytes = WearPayloadCodec.encodeAck(ack)
        messageClient.sendMessage(nodeId, WearSyncPaths.PATH_PHONE_ACK_MSG, bytes).awaitTask()
        true
    }.getOrDefault(false)

    override suspend fun sendCacheReset(nodeId: String, reset: WearCacheResetDto): Boolean = runCatching {
        val bytes = WearPayloadCodec.encodeCacheReset(reset)
        messageClient.sendMessage(nodeId, WearSyncPaths.PATH_PHONE_CACHE_RESET_MSG, bytes).awaitTask()
        true
    }.getOrDefault(false)

    override suspend fun sendSnapshot(nodeId: String, snapshot: WearProfileSnapshotDto): Boolean = runCatching {
        val encoded = WearPayloadCodec.encodeSnapshot(snapshot)
        if (encoded !is EncodedWearPayload.Ready) return@runCatching false
        if (encoded.transport == WearTransport.DATA_OR_MESSAGE_CLIENT) {
            val req = PutDataMapRequest.create(WearSyncPaths.PATH_PHONE_SNAPSHOT_DATA).apply {
                dataMap.putByteArray(WearSyncPaths.KEY_PAYLOAD_BYTES, encoded.bytes)
                dataMap.putBoolean(WearSyncPaths.KEY_GZIPPED, false)
                dataMap.putString(WearSyncPaths.KEY_SNAPSHOT_ID, snapshot.snapshotId)
            }.asPutDataRequest().setUrgent()
            dataClient.putDataItem(req).awaitTask()
        } else {
            val channel = channelClient.openChannel(nodeId, WearSyncPaths.PATH_PHONE_SNAPSHOT_CHANNEL).awaitTask()
            val stream = channelClient.getOutputStream(channel).awaitTask()
            stream.use { it.write(encoded.bytes) }
            channelClient.close(channel).awaitTask()
        }
        true
    }.getOrDefault(false)

    override suspend fun requestFlush(nodeId: String): Boolean = runCatching {
        messageClient.sendMessage(nodeId, WearSyncPaths.PATH_WATCH_REQUEST_SYNC_MSG, ByteArray(0)).awaitTask()
        true
    }.getOrDefault(false)

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result -> cont.resume(result) }
        addOnFailureListener { error -> cont.resumeWithException(error) }
    }
}
