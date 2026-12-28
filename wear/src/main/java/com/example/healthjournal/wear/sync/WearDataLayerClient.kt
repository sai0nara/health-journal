package com.example.healthjournal.wear.sync

import android.content.Context
import com.example.healthjournal.core.domain.WearTransport
import com.example.healthjournal.core.sync.EncodedWearPayload
import com.example.healthjournal.core.sync.WearSyncPaths
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class PhoneNodeInfo(val id: String, val displayName: String)

interface WearDataLayerClient {
    suspend fun hasAnyPairedPhoneNode(): Boolean
    suspend fun findReachablePhoneNode(): PhoneNodeInfo?
    suspend fun sendBatchPayload(nodeId: String, payload: EncodedWearPayload.Ready): Boolean
    suspend fun sendSyncRequest(nodeId: String): Boolean
}

class PlayServicesWearDataLayerClient(context: Context) : WearDataLayerClient {
    private val appContext = context.applicationContext
    private val nodeClient = Wearable.getNodeClient(appContext)
    private val capabilityClient = Wearable.getCapabilityClient(appContext)
    private val messageClient = Wearable.getMessageClient(appContext)
    private val channelClient = Wearable.getChannelClient(appContext)

    override suspend fun hasAnyPairedPhoneNode(): Boolean = runCatching {
        nodeClient.connectedNodes.awaitTask().isNotEmpty()
    }.getOrDefault(false)

    override suspend fun findReachablePhoneNode(): PhoneNodeInfo? = runCatching {
        val info = capabilityClient.getCapability(
            WearSyncPaths.PHONE_SYNC_CAPABILITY,
            CapabilityClient.FILTER_REACHABLE
        ).awaitTask()
        val node = info.nodes.firstOrNull { it.isNearby } ?: info.nodes.firstOrNull()
        node?.let { PhoneNodeInfo(it.id, it.displayName) }
    }.getOrNull()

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
