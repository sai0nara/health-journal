package com.example.healthjournal.sync

import com.example.healthjournal.data.local.FoodCatalogItem
import com.example.healthjournal.data.local.MealLogEntry
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.WaterLogEntry
import com.google.gson.Gson

private object EatDiaryCodec {
    val gson = Gson()

    fun <T> parseList(json: String?, arrayClass: Class<Array<T>>): List<T> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            gson.fromJson(json, arrayClass)?.toList().orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
    }
}

/** Gson codec for `meal_logs[_<profileId>].json` Drive sync payloads. */
object MealLogSyncPayload {

    fun toJson(meals: List<MealLogEntry>): String =
        EatDiaryCodec.gson.toJson(meals)

    @Suppress("UNNECESSARY_SAFE_CALL", "UNNECESSARY_ELVIS", "USELESS_ELVIS")
    fun fromJson(
        json: String?,
        defaultProfileId: String = SELF_PROFILE_ID
    ): List<MealLogEntry> {
        return EatDiaryCodec.parseList(json, Array<MealLogEntry>::class.java).mapNotNull { meal ->
            if (meal == null) return@mapNotNull null
            val id = (meal.id as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val localDate = (meal.localDate as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val slot = (meal.mealSlot as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val name = (meal.foodNameSnapshot as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val profileId = (meal.profileId as String?)?.takeIf { it.isNotBlank() } ?: defaultProfileId
            val photos = (meal.photoUrls as List<String>?)?.filterNotNull() ?: emptyList()
            meal.copy(
                id = id,
                profileId = profileId,
                localDate = localDate,
                mealSlot = slot,
                foodNameSnapshot = name,
                photoUrls = photos
            )
        }
    }
}

/** Gson codec for `water_logs[_<profileId>].json` Drive sync payloads. */
object WaterLogSyncPayload {

    fun toJson(entries: List<WaterLogEntry>): String =
        EatDiaryCodec.gson.toJson(entries)

    @Suppress("UNNECESSARY_SAFE_CALL", "UNNECESSARY_ELVIS", "USELESS_ELVIS")
    fun fromJson(
        json: String?,
        defaultProfileId: String = SELF_PROFILE_ID
    ): List<WaterLogEntry> {
        return EatDiaryCodec.parseList(json, Array<WaterLogEntry>::class.java).mapNotNull { entry ->
            if (entry == null) return@mapNotNull null
            val id = (entry.id as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val localDate = (entry.localDate as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            if (entry.amountMl <= 0) return@mapNotNull null
            val profileId = (entry.profileId as String?)?.takeIf { it.isNotBlank() } ?: defaultProfileId
            entry.copy(
                id = id,
                profileId = profileId,
                localDate = localDate
            )
        }
    }
}

/** Gson codec for `custom_foods.json` Drive sync payloads (user-created food catalog & tombstones). */
object CustomFoodSyncPayload {

    fun toJson(items: List<FoodCatalogItem>): String =
        EatDiaryCodec.gson.toJson(items)

    @Suppress("UNNECESSARY_SAFE_CALL", "UNNECESSARY_ELVIS", "USELESS_ELVIS")
    fun fromJson(json: String?): List<FoodCatalogItem> {
        return EatDiaryCodec.parseList(json, Array<FoodCatalogItem>::class.java).mapNotNull { item ->
            if (item == null) return@mapNotNull null
            val id = (item.id as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val name = (item.name as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            item.copy(
                id = id,
                name = name,
                brand = item.brand?.trim()?.takeIf { it.isNotEmpty() },
                barcode = item.barcode?.trim()?.takeIf { it.isNotEmpty() },
                defaultServingLabel = item.defaultServingLabel?.trim()?.takeIf { it.isNotEmpty() },
                isUserAdded = true
            )
        }
    }
}
