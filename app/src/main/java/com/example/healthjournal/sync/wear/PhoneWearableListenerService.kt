package com.example.healthjournal.sync.wear

import android.util.Log
import com.example.healthjournal.core.sync.WearPayloadCodec
import com.example.healthjournal.core.sync.WearSyncPaths
import com.example.healthjournal.data.local.JournalDatabase
import com.example.healthjournal.data.local.WatchBindingSettings
import com.example.healthjournal.sync.SyncManager
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * OS-bound Wearable IPC listener on `:app` (zero ForegroundService). Receives watch mutation
 * batches over MessageClient or gzipped ChannelClient, processes them transactionally, and
 * replies with `ACK(batchId)` or corrective `CACHE_RESET`. Runs synchronously on the binder
 * callback thread via `runBlocking(Dispatchers.IO)` so Play Services stays bound until ACK send.
 */
class PhoneWearableListenerService : WearableListenerService() {

    override fun onMessageReceived(event: MessageEvent) {
        when (event.path) {
            WearSyncPaths.PATH_WATCH_BATCH_MSG -> {
                runBlocking(Dispatchers.IO) {
                    handleBatchBytes(event.sourceNodeId, event.data, gzipped = false)
                }
            }
            WearSyncPaths.PATH_WATCH_REQUEST_SYNC_MSG -> {
                runBlocking(Dispatchers.IO) {
                    runCatching {
                        PhoneWearBindingCoordinator.fromContext(applicationContext)
                            .pushCurrentSnapshot(event.sourceNodeId)
                    }.onFailure { err ->
                        Log.w(TAG, "Failed snapshot push on sync request: ${err.message}")
                    }
                }
            }
        }
    }

    override fun onChannelOpened(channel: ChannelClient.Channel) {
        if (channel.path != WearSyncPaths.PATH_WATCH_BATCH_CHANNEL) return
        runBlocking(Dispatchers.IO) {
            val channelClient = Wearable.getChannelClient(applicationContext)
            runCatching {
                val input = channelClient.getInputStream(channel).awaitTask()
                val bytes = WearPayloadCodec.readBoundedChannelBytes(input)
                channelClient.close(channel).awaitTask()
                handleBatchBytes(channel.nodeId, bytes, gzipped = true)
            }.onFailure { err ->
                runCatching { channelClient.close(channel).awaitTask() }
                Log.w(TAG, "Failed reading gzip watch channel: ${err.message}")
            }
        }
    }

    private suspend fun handleBatchBytes(nodeId: String, bytes: ByteArray, gzipped: Boolean) {
        val db = JournalDatabase.getDatabase(applicationContext)
        val bindingStore = WatchBindingSettings.store(applicationContext)
        val gateway = PlayServicesWearDataLayerGateway(applicationContext)
        val coordinator = PhoneWearBindingCoordinator.fromContext(applicationContext)
        val hcWriter = WatchWorkoutHealthConnectWriter(
            ledgerDao = db.watchWorkoutHcLedgerDao(),
            healthDataSource = com.example.healthjournal.health.HealthConnectWorkoutDataSource(applicationContext),
            isHealthSyncEnabled = { com.example.healthjournal.data.local.HealthSyncSettings.read(applicationContext) }
        )
        val processor = PhoneWearSyncProcessor(
            store = RoomPhoneWearSyncPersistence(db),
            bindingStore = bindingStore,
            onRequestCorrectiveReset = { targetNode, _ ->
                coordinator.pushCacheResetAndSnapshot(targetNode)
            },
            onDriveSyncRequested = { SyncManager.triggerManualSync(applicationContext) },
            onCompletedWorkoutReceived = { session, _ ->
                runCatching { hcWriter.writeCompletedWorkout(session) }
            }
        )
        runCatching {
            val batch = WearPayloadCodec.decodeBatch(bytes, gzipped)
            val ack = processor.processBatch(nodeId, batch)
            if (ack.quarantinedSkewCount > 0) {
                Log.w(TAG, "rejectedSkewCount=${ack.quarantinedSkewCount}")
            }
            gateway.sendAck(nodeId, ack)
        }.onFailure { err ->
            Log.w(TAG, "Failed processing watch batch: ${err.message}")
        }
    }

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result -> cont.resume(result) }
        addOnFailureListener { error -> cont.resumeWithException(error) }
    }

    companion object {
        private const val TAG = "PhoneWearListener"
    }
}
