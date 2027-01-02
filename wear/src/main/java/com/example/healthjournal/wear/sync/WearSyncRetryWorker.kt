package com.example.healthjournal.wear.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.healthjournal.core.domain.CoreWearSyncContract
import com.example.healthjournal.wear.data.local.WearDatabase
import java.util.concurrent.TimeUnit

/**
 * WorkManager retry driver for deferred Wearable Data Layer flushes (exponential backoff
 * `30 s -> 900 s` cap, unlimited retries across `>= 72 h` disconnects).
 */
class WearSyncRetryWorker(appContext: Context, workerParams: WorkerParameters) :
    CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val db = WearDatabase.getDatabase(applicationContext)
        val queue = OutboundMutationQueue(RoomWearQueuePersistence(db))
        val engine = WearSyncEngine(
            queue = queue,
            client = PlayServicesWearDataLayerClient(applicationContext),
            _connectionState = WearSyncEngine.processConnectionState
        )
        return when (engine.flushPending()) {
            is SyncFlushOutcome.Synced, SyncFlushOutcome.CacheResetRequired -> Result.success()
            SyncFlushOutcome.Unpaired -> Result.success()
            SyncFlushOutcome.Offline, is SyncFlushOutcome.RetryScheduled -> Result.retry()
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "wear_sync_retry"

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<WearSyncRetryWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
                        .build()
                )
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    CoreWearSyncContract.BACKOFF_INITIAL_MS,
                    TimeUnit.MILLISECONDS
                )
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
