package com.example.healthjournal.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FoodCatalogDao {

    @Query(
        "SELECT * FROM food_catalog " +
            "WHERE isArchived = 0 AND deletedAt IS NULL " +
            "ORDER BY isUserAdded DESC, name ASC"
    )
    fun observeActiveFoods(): Flow<List<FoodCatalogItem>>

    @Query(
        "SELECT * FROM food_catalog " +
            "WHERE isArchived = 0 AND deletedAt IS NULL " +
            "ORDER BY isUserAdded DESC, name ASC"
    )
    suspend fun getAllActiveFoods(): List<FoodCatalogItem>

    @Query(
        "SELECT * FROM food_catalog " +
            "WHERE isUserAdded = 1 AND isArchived = 0 AND deletedAt IS NULL " +
            "ORDER BY name ASC"
    )
    fun observeUserFoods(): Flow<List<FoodCatalogItem>>

    @Query(
        "SELECT * FROM food_catalog " +
            "WHERE isArchived = 0 AND deletedAt IS NULL " +
            "AND (name LIKE '%' || :query || '%' OR nameRu LIKE '%' || :query || '%' OR brand LIKE '%' || :query || '%') " +
            "ORDER BY isUserAdded DESC, name ASC"
    )
    suspend fun searchActiveFoods(query: String): List<FoodCatalogItem>

    @Query(
        "SELECT * FROM food_catalog " +
            "WHERE barcode = :barcode AND isArchived = 0 AND deletedAt IS NULL LIMIT 1"
    )
    suspend fun findByBarcode(barcode: String): FoodCatalogItem?

    @Query("SELECT * FROM food_catalog WHERE id = :id")
    suspend fun getById(id: String): FoodCatalogItem?

    @Query("SELECT * FROM food_catalog WHERE isUserAdded = 1")
    suspend fun getAllUserAdded(): List<FoodCatalogItem>

    @Query("SELECT * FROM food_catalog WHERE isUserAdded = 1 AND syncStatus = 'PENDING_SYNC'")
    suspend fun getPendingSyncUserFoods(): List<FoodCatalogItem>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: FoodCatalogItem)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<FoodCatalogItem>)

    @Query(
        "UPDATE food_catalog SET isArchived = 1, deletedAt = :deletedAt, lastModified = :lastModified, " +
            "isSynced = 0, syncStatus = 'PENDING_SYNC' " +
            "WHERE id = :id AND isUserAdded = 1"
    )
    suspend fun softArchive(id: String, deletedAt: Long, lastModified: Long)

    @Query(
        "UPDATE food_catalog SET isArchived = 0, deletedAt = NULL, lastModified = :lastModified, " +
            "isSynced = 0, syncStatus = 'PENDING_SYNC' " +
            "WHERE id = :id AND isUserAdded = 1"
    )
    suspend fun restore(id: String, lastModified: Long)

    @Query("UPDATE food_catalog SET syncStatus = :syncStatus, isSynced = :isSynced WHERE id = :id")
    suspend fun updateSyncStatus(id: String, syncStatus: String, isSynced: Boolean)

    @Query("SELECT COUNT(*) FROM food_catalog")
    suspend fun countAll(): Int

    @Query("DELETE FROM food_catalog WHERE isUserAdded = 1")
    suspend fun clearAllUserAdded()
}
