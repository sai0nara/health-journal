package com.example.healthjournal.data.local

import androidx.room.Entity
import androidx.room.Index

/**
 * Per-profile last-used portion weight and unit memory for a catalog food (`FR-10`).
 * Drives both Recent/Frequent sorting and pre-filling portion inputs on repeat logs.
 */
@Entity(
    tableName = "food_portion_memory",
    primaryKeys = ["profileId", "foodId"],
    indices = [Index(value = ["profileId", "lastUsedAt"])]
)
data class FoodPortionMemory(
    val profileId: String = SELF_PROFILE_ID,
    val foodId: String,
    val lastQuantity: Double,
    val lastUnit: String,
    val lastPortionGrams: Double,
    val useCount: Int = 1,
    val lastUsedAt: Long = System.currentTimeMillis()
)
