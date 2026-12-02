package com.example.healthjournal.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Canonical `per 100 g` (or `per 100 ml` for liquids) food catalog definition.
 * Covers bilingual seeded staples (`isUserAdded = false`), user custom foods
 * (`isUserAdded = true`), and cached Open Food Facts products (`cachedAt != null`).
 */
@Entity(
    tableName = "food_catalog",
    indices = [
        Index(value = ["name"]),
        Index(value = ["barcode"]),
        Index(value = ["isArchived"])
    ]
)
data class FoodCatalogItem(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val nameRu: String? = null,
    val brand: String? = null,
    val barcode: String? = null,
    val kcalPer100g: Double,
    val proteinPer100g: Double,
    val carbsPer100g: Double,
    val fatPer100g: Double,
    val fiberPer100g: Double? = null,
    val sugarPer100g: Double? = null,
    val defaultServingLabel: String? = null,
    val defaultServingLabelRu: String? = null,
    val defaultServingWeightG: Double? = null,
    val isUserAdded: Boolean = false,
    val isArchived: Boolean = false,
    val deletedAt: Long? = null,
    val cachedAt: Long? = null,
    val lastModified: Long = System.currentTimeMillis(),
    val isSynced: Boolean? = false,
    val syncStatus: String? = "PENDING_SYNC"
)
