package com.example.healthjournal.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Canonical-ml daily hydration entry owned by [profileId]. Soft deletions record
 * [deletedAt] as a sync tombstone so stale cloud copies cannot resurrect undone water.
 */
@Entity(
    tableName = "water_logs",
    indices = [
        Index(value = ["profileId", "localDate"]),
        Index(value = ["profileId", "deletedAt"])
    ]
)
data class WaterLogEntry(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val profileId: String = SELF_PROFILE_ID,
    val localDate: String,
    val timestamp: Long,
    val createdAt: Long = System.currentTimeMillis(),
    val amountMl: Int,
    val deletedAt: Long? = null,
    val lastModified: Long = createdAt,
    val isSynced: Boolean? = false,
    val syncStatus: String? = "PENDING_SYNC"
)
