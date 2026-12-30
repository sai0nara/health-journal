package com.example.healthjournal.wear.sync

import android.util.Log
import com.example.healthjournal.core.sync.WearPayloadCodec
import com.example.healthjournal.core.sync.WearSyncPaths
import com.example.healthjournal.wear.data.local.WearDatabase
import com.example.healthjournal.wear.surfaces.AndroidWearSurfaceRefreshDispatcher
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * OS-bound Wearable IPC listener on `:wear` handling ACK, CACHE_RESET, flush requests, and snapshots.
 * Play Services invokes callbacks on a background thread and unbinds immediately after return, so
 * work runs synchronously inside `runBlocking(Dispatchers.IO)` to prevent premature cancellation.
 */
class WearDataLayerListenerService : WearableListenerService() {

    override fun onMessageReceived(event: MessageEvent) {
        runBlocking(Dispatchers.IO) {
            val queue = OutboundMutationQueue(RoomWearQueuePersistence(WearDatabase.getDatabase(applicationContext)))
            runCatching {
                when (event.path) {
                    WearSyncPaths.PATH_PHONE_ACK_MSG -> {
                        val ack = WearPayloadCodec.decodeAck(event.data)
                        WearSyncEngine.markPhoneTrafficConfirmed()
                        if (!WearSyncEngine.completePendingAck(ack)) {
                            queue.applyAck(ack)
                        }
                    }
                    WearSyncPaths.PATH_PHONE_CACHE_RESET_MSG -> {
                        val reset = WearPayloadCodec.decodeCacheReset(event.data)
                        queue.applyCacheReset(reset)
                        WearSyncEngine.markPhoneTrafficConfirmed()
                        AndroidWearSurfaceRefreshDispatcher(applicationContext).requestRefresh()
                    }
                    WearSyncPaths.PATH_WATCH_REQUEST_SYNC_MSG -> {
                        WearSyncEngine.markPhoneTrafficConfirmed()
                        WearSyncRetryWorker.enqueue(applicationContext)
                    }
                }
            }.onFailure { err ->
                Log.w(TAG, "Failed handling phone message ${event.path}: ${err.message}")
            }
        }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        runBlocking(Dispatchers.IO) {
            val snapshots = mutableListOf<Pair<ByteArray, Boolean>>()
            dataEvents.forEach { event ->
                if (event.type != DataEvent.TYPE_CHANGED) return@forEach
                if (event.dataItem.uri.path != WearSyncPaths.PATH_PHONE_SNAPSHOT_DATA) return@forEach
                val dataMap = DataMapItem.fromDataItem(event.dataItem).dataMap
                val bytes = dataMap.getByteArray(WearSyncPaths.KEY_PAYLOAD_BYTES) ?: return@forEach
                val gzipped = dataMap.getBoolean(WearSyncPaths.KEY_GZIPPED, false)
                snapshots += bytes to gzipped
            }
            for ((bytes, gzipped) in snapshots) {
                runCatching {
                    val snapshot = WearPayloadCodec.decodeSnapshot(bytes, gzipped)
                    OutboundMutationQueue(RoomWearQueuePersistence(WearDatabase.getDatabase(applicationContext)))
                        .applySnapshot(snapshot)
                    WearSyncEngine.markPhoneTrafficConfirmed()
                    AndroidWearSurfaceRefreshDispatcher(applicationContext).requestRefresh()
                }.onFailure { err ->
                    Log.w(TAG, "Failed applying snapshot data item: ${err.message}")
                }
            }
        }
    }

    override fun onChannelOpened(channel: ChannelClient.Channel) {
        if (channel.path != WearSyncPaths.PATH_PHONE_SNAPSHOT_CHANNEL) return
        runBlocking(Dispatchers.IO) {
            val channelClient = Wearable.getChannelClient(applicationContext)
            runCatching {
                val input = channelClient.getInputStream(channel).awaitTask()
                val bytes = WearPayloadCodec.readBoundedChannelBytes(input)
                channelClient.close(channel).awaitTask()
                val snapshot = WearPayloadCodec.decodeSnapshot(bytes, gzipped = true)
                OutboundMutationQueue(RoomWearQueuePersistence(WearDatabase.getDatabase(applicationContext)))
                    .applySnapshot(snapshot)
                WearSyncEngine.markPhoneTrafficConfirmed()
                AndroidWearSurfaceRefreshDispatcher(applicationContext).requestRefresh()
            }.onFailure { err ->
                runCatching { channelClient.close(channel).awaitTask() }
                Log.w(TAG, "Failed applying gzip snapshot: ${err.message}")
            }
        }
    }

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result -> cont.resume(result) }
        addOnFailureListener { error -> cont.resumeWithException(error) }
    }

    companion object {
        private const val TAG = "WearDataLayerListener"
    }
}
