package com.example.healthjournal.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

/**
 * Idempotency ledger for committed Wearable Data Layer batches (retains newest 500 rows / 30 days).
 */
@Entity(
    tableName = "processed_watch_batches",
    indices = [Index(value = ["processedAt"])]
)
data class ProcessedWatchBatchEntity(
    @PrimaryKey val batchId: String,
    val watchBindingEpoch: Long,
    val processedAt: Long
)

/**
 * Persisted deduplication ledger guaranteeing at-most-once Health Connect workout writes
 * for completed watch workouts (`clientRecordId = "hj_workout_${sessionId}"`).
 */
@Entity(
    tableName = "watch_workout_hc_ledger",
    indices = [Index(value = ["profileId"])]
)
data class WatchWorkoutHcLedgerEntity(
    @PrimaryKey val sessionId: String,
    val profileId: String,
    val clientRecordId: String,
    val writtenAt: Long
)

@Dao
interface ProcessedWatchBatchDao {
    @Query("SELECT * FROM processed_watch_batches WHERE batchId = :batchId LIMIT 1")
    suspend fun getById(batchId: String): ProcessedWatchBatchEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ProcessedWatchBatchEntity)

    @Query("DELETE FROM processed_watch_batches WHERE processedAt < :cutoffMs")
    suspend fun deleteOlderThan(cutoffMs: Long)

    @Query(
        "DELETE FROM processed_watch_batches WHERE batchId NOT IN " +
            "(SELECT batchId FROM processed_watch_batches ORDER BY processedAt DESC LIMIT :keepCount)"
    )
    suspend fun pruneExcessKeepingNewest(keepCount: Int)
}

@Dao
interface WatchWorkoutHcLedgerDao {
    @Query("SELECT * FROM watch_workout_hc_ledger WHERE sessionId = :sessionId LIMIT 1")
    suspend fun getBySessionId(sessionId: String): WatchWorkoutHcLedgerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: WatchWorkoutHcLedgerEntity)

    @Query("DELETE FROM watch_workout_hc_ledger WHERE profileId = :profileId")
    suspend fun deleteForProfile(profileId: String)
}
