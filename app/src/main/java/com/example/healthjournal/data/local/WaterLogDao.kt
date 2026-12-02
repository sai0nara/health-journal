package com.example.healthjournal.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WaterLogDao {

    @Query(
        "SELECT * FROM water_logs " +
            "WHERE profileId = :profileId AND localDate = :localDate AND deletedAt IS NULL " +
            "ORDER BY timestamp DESC, createdAt DESC"
    )
    fun observeActiveForDate(profileId: String, localDate: String): Flow<List<WaterLogEntry>>

    @Query(
        "SELECT * FROM water_logs " +
            "WHERE profileId = :profileId AND localDate = :localDate AND deletedAt IS NULL " +
            "ORDER BY timestamp DESC, createdAt DESC"
    )
    suspend fun getActiveForDate(profileId: String, localDate: String): List<WaterLogEntry>

    @Query(
        "SELECT * FROM water_logs " +
            "WHERE profileId = :profileId AND localDate = :localDate AND deletedAt IS NULL " +
            "ORDER BY timestamp DESC, createdAt DESC LIMIT 1"
    )
    suspend fun getLatestActiveForDate(profileId: String, localDate: String): WaterLogEntry?

    @Query("SELECT * FROM water_logs WHERE profileId = :profileId")
    suspend fun getAllForProfile(profileId: String): List<WaterLogEntry>

    @Query("SELECT * FROM water_logs WHERE profileId = :profileId AND id = :id")
    suspend fun getById(profileId: String, id: String): WaterLogEntry?

    @Query("SELECT * FROM water_logs WHERE profileId = :profileId AND syncStatus = 'PENDING_SYNC'")
    suspend fun getPendingSync(profileId: String): List<WaterLogEntry>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: WaterLogEntry)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entries: List<WaterLogEntry>)

    @Query(
        "UPDATE water_logs SET deletedAt = :deletedAt, lastModified = :deletedAt, " +
            "isSynced = 0, syncStatus = 'PENDING_SYNC' " +
            "WHERE profileId = :profileId AND id = :id AND deletedAt IS NULL"
    )
    suspend fun markDeleted(profileId: String, id: String, deletedAt: Long)

    @Query(
        "UPDATE water_logs SET deletedAt = NULL, lastModified = :lastModified, " +
            "isSynced = 0, syncStatus = 'PENDING_SYNC' " +
            "WHERE profileId = :profileId AND id = :id"
    )
    suspend fun restore(profileId: String, id: String, lastModified: Long)

    @Query("UPDATE water_logs SET syncStatus = :syncStatus, isSynced = :isSynced WHERE profileId = :profileId AND id = :id")
    suspend fun updateSyncStatus(profileId: String, id: String, syncStatus: String, isSynced: Boolean)

    @Query("DELETE FROM water_logs WHERE profileId = :profileId")
    suspend fun clearAll(profileId: String)
}
