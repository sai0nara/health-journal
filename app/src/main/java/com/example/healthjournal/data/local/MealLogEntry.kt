package com.example.healthjournal.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Logged meal entry owned by [profileId] and scoped to a local calendar day (`yyyy-MM-dd`).
 * Snapshots food title and computed metric nutrition values at log time so later edits or
 * archival of catalog definitions never mutate historical totals.
 */
@Entity(
    tableName = "meal_logs",
    indices = [
        Index(value = ["profileId", "localDate"]),
        Index(value = ["profileId", "timestamp"]),
        Index(value = ["profileId", "deletedAt"])
    ]
)
data class MealLogEntry(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val profileId: String = SELF_PROFILE_ID,
    val localDate: String,
    val timestamp: Long,
    val mealSlot: String,
    val foodId: String? = null,
    val foodNameSnapshot: String,
    val brandSnapshot: String? = null,
    val portionGrams: Double,
    val servingLabelSnapshot: String? = null,
    val servingQuantitySnapshot: Double? = null,
    val kcal: Double,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val fiberG: Double? = null,
    val sugarG: Double? = null,
    val photoUrls: List<String> = emptyList(),
    val deletedAt: Long? = null,
    val lastModified: Long = timestamp,
    val isSynced: Boolean? = false,
    val syncStatus: String? = "PENDING_SYNC"
)
