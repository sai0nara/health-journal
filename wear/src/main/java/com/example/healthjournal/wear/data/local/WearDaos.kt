package com.example.healthjournal.wear.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WearCacheDao {

    @Query("SELECT * FROM wear_binding_state WHERE id = 1 LIMIT 1")
    suspend fun getBindingState(): WearBindingStateEntity?

    @Query("SELECT * FROM wear_binding_state WHERE id = 1 LIMIT 1")
    fun observeBindingState(): Flow<WearBindingStateEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBindingState(state: WearBindingStateEntity)

    @Query("SELECT * FROM wear_journal_entries WHERE entryId = :entryId LIMIT 1")
    suspend fun getJournalEntry(entryId: String): WearJournalEntryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertJournalEntry(entry: WearJournalEntryEntity)

    @Query("DELETE FROM wear_entry_tags WHERE entryId = :entryId")
    suspend fun deleteTagsForEntry(entryId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTags(tags: List<WearEntryTagCrossRef>)

    @Query("SELECT * FROM wear_water_logs WHERE id = :id LIMIT 1")
    suspend fun getWaterLog(id: String): WearWaterLogEntity?

    @Query("SELECT * FROM wear_water_logs WHERE profileId = :profileId AND localDate = :localDate AND deletedAtMs IS NULL ORDER BY timestampMs DESC")
    fun observeActiveWaterLogs(profileId: String, localDate: String): Flow<List<WearWaterLogEntity>>

    @Query("SELECT * FROM wear_water_logs WHERE profileId = :profileId AND localDate = :localDate AND deletedAtMs IS NULL ORDER BY timestampMs DESC, createdAtMs DESC")
    suspend fun getActiveWaterLogsForDate(profileId: String, localDate: String): List<WearWaterLogEntity>

    @Query("SELECT * FROM wear_water_logs WHERE profileId = :profileId AND localDate = :localDate AND deletedAtMs IS NULL ORDER BY timestampMs DESC, createdAtMs DESC LIMIT 1")
    suspend fun getLatestActiveWaterLogForDate(profileId: String, localDate: String): WearWaterLogEntity?

    @Query("SELECT COUNT(*) FROM wear_workout_sessions WHERE profileId = :profileId AND status = 'COMPLETED' AND startTimestampMs BETWEEN :startMs AND :endMs")
    fun observeCompletedWorkoutCountInRange(profileId: String, startMs: Long, endMs: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM wear_workout_sessions WHERE profileId = :profileId AND status = 'COMPLETED' AND startTimestampMs BETWEEN :startMs AND :endMs")
    suspend fun getCompletedWorkoutCountInRange(profileId: String, startMs: Long, endMs: Long): Int

    @Query("SELECT * FROM wear_journal_entries WHERE profileId = :profileId AND deletedAtMs IS NULL ORDER BY timestampMs DESC")
    fun observeAllJournalEntries(profileId: String): Flow<List<WearJournalEntryEntity>>

    @Query("SELECT * FROM wear_journal_entries WHERE profileId = :profileId AND deletedAtMs IS NULL ORDER BY timestampMs DESC")
    suspend fun getAllJournalEntries(profileId: String): List<WearJournalEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWaterLog(entry: WearWaterLogEntity)

    @Query("SELECT * FROM wear_workout_sessions WHERE sessionId = :sessionId LIMIT 1")
    suspend fun getWorkoutSession(sessionId: String): WearWorkoutSessionEntity?

    @Query("SELECT * FROM wear_workout_sessions WHERE profileId = :profileId AND status IN ('ACTIVE', 'PAUSED') ORDER BY startTimestampMs DESC LIMIT 1")
    suspend fun getUnfinishedWorkoutSession(profileId: String): WearWorkoutSessionEntity?

    @Query("DELETE FROM wear_workout_sessions WHERE sessionId = :sessionId")
    suspend fun deleteWorkoutSession(sessionId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWorkoutSession(session: WearWorkoutSessionEntity)

    @Query("DELETE FROM wear_workout_presets")
    suspend fun clearPresets()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPresets(presets: List<WearWorkoutPresetEntity>)

    @Query("SELECT * FROM wear_workout_presets ORDER BY name COLLATE NOCASE ASC")
    fun observePresets(): Flow<List<WearWorkoutPresetEntity>>

    @Query("SELECT * FROM wear_workout_presets WHERE profileId = :profileId ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAllPresets(profileId: String): List<WearWorkoutPresetEntity>

    @Query("DELETE FROM wear_entry_tags")
    suspend fun clearAllTags()

    @Query("DELETE FROM wear_journal_entries")
    suspend fun clearAllJournalEntries()

    @Query("DELETE FROM wear_water_logs")
    suspend fun clearAllWaterLogs()

    @Query("DELETE FROM wear_workout_sessions")
    suspend fun clearAllWorkoutSessions()
}

@Dao
interface OutboundMutationDao {

    @Query("SELECT * FROM outbound_mutations ORDER BY clientLastModifiedMs ASC")
    suspend fun getAll(): List<OutboundMutationEntity>

    @Query("SELECT * FROM outbound_mutations WHERE entityUuid = :entityUuid LIMIT 1")
    suspend fun getByEntityUuid(entityUuid: String): OutboundMutationEntity?

    @Query("SELECT COUNT(*) FROM outbound_mutations")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM outbound_mutations")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(mutation: OutboundMutationEntity)

    @Query("UPDATE outbound_mutations SET inFlightBatchId = :batchId WHERE entityUuid IN (:entityUuids)")
    suspend fun markInFlight(batchId: String, entityUuids: List<String>)

    @Query("UPDATE outbound_mutations SET inFlightBatchId = NULL WHERE inFlightBatchId = :batchId")
    suspend fun clearInFlight(batchId: String)

    @Query("DELETE FROM outbound_mutations WHERE inFlightBatchId = :batchId")
    suspend fun deleteByInFlightBatch(batchId: String)

    @Query("DELETE FROM outbound_mutations")
    suspend fun clearAll()
}
