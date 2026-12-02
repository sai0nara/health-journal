package com.example.healthjournal.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FoodPortionMemoryDao {

    @Query(
        "SELECT * FROM food_portion_memory " +
            "WHERE profileId = :profileId ORDER BY lastUsedAt DESC"
    )
    fun observeRecentForProfile(profileId: String): Flow<List<FoodPortionMemory>>

    @Query("SELECT * FROM food_portion_memory WHERE profileId = :profileId AND foodId = :foodId")
    suspend fun get(profileId: String, foodId: String): FoodPortionMemory?

    @Query("SELECT * FROM food_portion_memory WHERE profileId = :profileId")
    suspend fun getAllForProfile(profileId: String): List<FoodPortionMemory>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(memory: FoodPortionMemory)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(memories: List<FoodPortionMemory>)

    @Query("DELETE FROM food_portion_memory WHERE profileId = :profileId")
    suspend fun clearAll(profileId: String)
}
