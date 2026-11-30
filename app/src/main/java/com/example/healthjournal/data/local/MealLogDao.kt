package com.example.healthjournal.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MealLogDao {

    @Query(
        "SELECT * FROM meal_logs " +
            "WHERE profileId = :profileId AND localDate = :localDate AND deletedAt IS NULL " +
            "ORDER BY timestamp ASC"
    )
    fun observeActiveForDate(profileId: String, localDate: String): Flow<List<MealLogEntry>>

    @Query(
        "SELECT * FROM meal_logs " +
            "WHERE profileId = :profileId AND deletedAt IS NULL " +
            "ORDER BY timestamp DESC"
    )
    fun observeActiveForProfile(profileId: String): Flow<List<MealLogEntry>>

    @Query(
        "SELECT * FROM meal_logs " +
            "WHERE profileId = :profileId AND localDate = :localDate AND deletedAt IS NULL " +
            "ORDER BY timestamp ASC"
    )
    suspend fun getActiveForDate(profileId: String, localDate: String): List<MealLogEntry>

    @Query("SELECT * FROM meal_logs WHERE profileId = :profileId")
    suspend fun getAllForProfile(profileId: String): List<MealLogEntry>

    @Query("SELECT * FROM meal_logs WHERE profileId = :profileId AND id = :id")
    suspend fun getById(profileId: String, id: String): MealLogEntry?

    @Query("SELECT * FROM meal_logs WHERE profileId = :profileId AND syncStatus = 'PENDING_SYNC'")
    suspend fun getPendingSync(profileId: String): List<MealLogEntry>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: MealLogEntry)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entries: List<MealLogEntry>)

    @Query(
        "UPDATE meal_logs SET deletedAt = :deletedAt, lastModified = :deletedAt, " +
            "isSynced = 0, syncStatus = 'PENDING_SYNC' " +
            "WHERE profileId = :profileId AND id = :id AND deletedAt IS NULL"
    )
    suspend fun markDeleted(profileId: String, id: String, deletedAt: Long)

    @Query(
        "UPDATE meal_logs SET deletedAt = NULL, lastModified = :lastModified, " +
            "isSynced = 0, syncStatus = 'PENDING_SYNC' " +
            "WHERE profileId = :profileId AND id = :id"
    )
    suspend fun restore(profileId: String, id: String, lastModified: Long)

    @Query("UPDATE meal_logs SET syncStatus = :syncStatus, isSynced = :isSynced WHERE profileId = :profileId AND id = :id")
    suspend fun updateSyncStatus(profileId: String, id: String, syncStatus: String, isSynced: Boolean)

    @Query("DELETE FROM meal_logs WHERE profileId = :profileId")
    suspend fun clearAll(profileId: String)
}
