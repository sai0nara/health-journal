package com.example.healthjournal.wear.sync

import android.content.Context
import android.net.Uri
import com.example.healthjournal.core.domain.WearTransport
import com.example.healthjournal.core.sync.EncodedWearPayload
import com.example.healthjournal.core.sync.WearSyncPaths
import com.example.healthjournal.wear.data.local.WearDatabase
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class PhoneNodeInfo(val id: String, val displayName: String)

interface WearDataLayerClient {
    suspend fun advertiseLocalCapability() = Unit
    suspend fun pullCachedSnapshotPayload(): Pair<ByteArray, Boolean>? = null
    suspend fun hasAnyPairedPhoneNode(): Boolean
    suspend fun findReachablePhoneNode(): PhoneNodeInfo?
    suspend fun sendBatchPayload(nodeId: String, payload: EncodedWearPayload.Ready): Boolean
    suspend fun sendSyncRequest(nodeId: String): Boolean
}

class PlayServicesWearDataLayerClient(context: Context) : WearDataLayerClient {
    private val appContext = context.applicationContext
    private val nodeClient = Wearable.getNodeClient(appContext)
    private val capabilityClient = Wearable.getCapabilityClient(appContext)
    private val dataClient = Wearable.getDataClient(appContext)
    private val messageClient = Wearable.getMessageClient(appContext)
    private val channelClient = Wearable.getChannelClient(appContext)

    @Volatile
    private var capabilityAdvertised = false

    override suspend fun advertiseLocalCapability() {
        if (capabilityAdvertised) return
        runCatching {
            capabilityClient.addLocalCapability(WearSyncPaths.WEAR_COMPANION_CAPABILITY).awaitTask()
            capabilityAdvertised = true
        }
    }

    override suspend fun pullCachedSnapshotPayload(): Pair<ByteArray, Boolean>? = runCatching {
        val uri = Uri.parse("wear://*${WearSyncPaths.PATH_PHONE_SNAPSHOT_DATA}")
        val buffer = dataClient.getDataItems(uri, DataClient.FILTER_LITERAL).awaitTask()
        try {
            val item = buffer.firstOrNull() ?: return@runCatching null
            val dataMap = DataMapItem.fromDataItem(item).dataMap
            val bytes = dataMap.getByteArray(WearSyncPaths.KEY_PAYLOAD_BYTES) ?: return@runCatching null
            val gzipped = dataMap.getBoolean(WearSyncPaths.KEY_GZIPPED, false)
            bytes to gzipped
        } finally {
            buffer.release()
        }
    }.getOrNull()

    override suspend fun hasAnyPairedPhoneNode(): Boolean = runCatching {
        nodeClient.connectedNodes.awaitTask().isNotEmpty()
    }.getOrDefault(false)

    override suspend fun findReachablePhoneNode(): PhoneNodeInfo? = runCatching {
        val info = capabilityClient.getCapability(
            WearSyncPaths.PHONE_SYNC_CAPABILITY,
            CapabilityClient.FILTER_REACHABLE
        ).awaitTask()
        val advertised = info.nodes.firstOrNull { it.isNearby } ?: info.nodes.firstOrNull()
        if (advertised != null) {
            return@runCatching PhoneNodeInfo(advertised.id, advertised.displayName)
        }

        // Fallback when phone APK capability array was stripped by R8 (pre-keep.xml dist build):
        // confirm same-cert companion presence via cached Room sync state or snapshot DataItem.
        val connected = nodeClient.connectedNodes.awaitTask()
        val peer = connected.firstOrNull { it.isNearby } ?: connected.firstOrNull() ?: return@runCatching null
        val hasLocalSync = WearDatabase.getDatabase(appContext)
            .wearCacheDao()
            .getBindingState()
            ?.lastPhoneSyncAtMs != null
        if (hasLocalSync || hasPhoneSnapshotItem(peer.id)) {
            return@runCatching PhoneNodeInfo(peer.id, peer.displayName)
        }

        // Probe phone listener once so an installed companion pushes its initial snapshot back.
        sendSyncRequest(peer.id)
        null
    }.getOrNull()

    private suspend fun hasPhoneSnapshotItem(peerNodeId: String): Boolean = runCatching {
        val uri = Uri.parse("wear://$peerNodeId${WearSyncPaths.PATH_PHONE_SNAPSHOT_DATA}")
        val buffer = dataClient.getDataItems(uri, DataClient.FILTER_LITERAL).awaitTask()
        try {
            buffer.count > 0
        } finally {
            buffer.release()
        }
    }.getOrDefault(false)

    override suspend fun sendBatchPayload(nodeId: String, payload: EncodedWearPayload.Ready): Boolean = runCatching {
        if (payload.transport == WearTransport.DATA_OR_MESSAGE_CLIENT) {
            messageClient.sendMessage(nodeId, WearSyncPaths.PATH_WATCH_BATCH_MSG, payload.bytes).awaitTask()
        } else {
            val channel = channelClient.openChannel(nodeId, WearSyncPaths.PATH_WATCH_BATCH_CHANNEL).awaitTask()
            val stream = channelClient.getOutputStream(channel).awaitTask()
            stream.use { it.write(payload.bytes) }
            channelClient.close(channel).awaitTask()
        }
        true
    }.getOrDefault(false)

    override suspend fun sendSyncRequest(nodeId: String): Boolean = runCatching {
        messageClient.sendMessage(nodeId, WearSyncPaths.PATH_WATCH_REQUEST_SYNC_MSG, ByteArray(0)).awaitTask()
        true
    }.getOrDefault(false)

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result -> cont.resume(result) }
        addOnFailureListener { error -> cont.resumeWithException(error) }
    }
}
