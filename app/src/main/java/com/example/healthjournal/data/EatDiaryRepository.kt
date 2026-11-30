package com.example.healthjournal.data

import com.example.healthjournal.data.local.FoodCatalogDao
import com.example.healthjournal.data.local.FoodCatalogItem
import com.example.healthjournal.data.local.FoodPortionMemory
import com.example.healthjournal.data.local.FoodPortionMemoryDao
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.MealLogDao
import com.example.healthjournal.data.local.MealLogEntry
import com.example.healthjournal.data.local.WaterLogDao
import com.example.healthjournal.data.local.WaterLogEntry
import com.example.healthjournal.data.remote.FoodRemoteDataSource
import com.example.healthjournal.data.remote.OffLookupResult
import com.example.healthjournal.data.remote.OffSearchResult
import com.example.healthjournal.domain.EntryKindTag
import com.example.healthjournal.domain.MealSlot
import com.example.healthjournal.domain.PortionUnit
import com.example.healthjournal.domain.ScaledMacros
import com.example.healthjournal.domain.ValidateEatDiary
import com.example.healthjournal.domain.ValidatedCustomFood
import com.example.healthjournal.domain.ValidatedQuickAdd
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/** Result of a local-first barcode lookup against Room `food_catalog` and Open Food Facts. */
sealed interface BarcodeLookupOutcome {
    data class Hit(
        val item: FoodCatalogItem,
        val fromLocalCache: Boolean,
        val needsBackgroundRefresh: Boolean = false
    ) : BarcodeLookupOutcome

    data class NotFound(val barcode: String) : BarcodeLookupOutcome
    data class Offline(val barcode: String) : BarcodeLookupOutcome
}

/**
 * Profile-scoped repository owning the local Eat Diary catalog, meal logs (with
 * immutable nutrition snapshots), water hydration logs, and portion recall memory.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EatDiaryRepository(
    private val foodCatalogDao: FoodCatalogDao,
    private val mealLogDao: MealLogDao,
    private val waterLogDao: WaterLogDao,
    private val portionMemoryDao: FoodPortionMemoryDao,
    private val activeProfile: ActiveProfileProvider,
    private val remoteDataSource: FoodRemoteDataSource? = null,
    private val now: () -> Long = System::currentTimeMillis,
    private val journalRepository: JournalRepository? = null
) {

    fun observeActiveFoods(): Flow<List<FoodCatalogItem>> =
        foodCatalogDao.observeActiveFoods()

    fun observeUserFoods(): Flow<List<FoodCatalogItem>> =
        foodCatalogDao.observeUserFoods()

    fun observeRecentFoods(): Flow<List<Pair<FoodCatalogItem, FoodPortionMemory>>> =
        combine(
            foodCatalogDao.observeActiveFoods(),
            activeProfile.activeProfileId.flatMapLatest { portionMemoryDao.observeRecentForProfile(it) }
        ) { foods, memories ->
            val foodsById = foods.associateBy { it.id }
            memories.mapNotNull { mem ->
                foodsById[mem.foodId]?.let { it to mem }
            }
        }

    fun observeMealsForDate(localDate: String): Flow<List<MealLogEntry>> =
        activeProfile.activeProfileId.flatMapLatest { profileId ->
            mealLogDao.observeActiveForDate(profileId, localDate)
        }

    fun observeWaterForDate(localDate: String): Flow<List<WaterLogEntry>> =
        activeProfile.activeProfileId.flatMapLatest { profileId ->
            waterLogDao.observeActiveForDate(profileId, localDate)
        }

    suspend fun searchActiveFoods(query: String): List<FoodCatalogItem> =
        filterActiveFoods(foodCatalogDao.getAllActiveFoods(), query)

    suspend fun lookupBarcode(barcode: String): BarcodeLookupOutcome {
        val clean = barcode.trim()
        if (clean.isEmpty()) return BarcodeLookupOutcome.NotFound(clean)
        val local = foodCatalogDao.findByBarcode(clean)
        if (local != null) {
            val cachedAt = local.cachedAt
            val isStale = !local.isUserAdded && cachedAt != null && (now() - cachedAt) > CACHE_TTL_MS
            return BarcodeLookupOutcome.Hit(
                item = local,
                fromLocalCache = true,
                needsBackgroundRefresh = isStale
            )
        }
        val remote = remoteDataSource ?: return BarcodeLookupOutcome.NotFound(clean)
        return when (val res = remote.lookupBarcode(clean)) {
            is OffLookupResult.Found -> {
                foodCatalogDao.upsert(res.item)
                BarcodeLookupOutcome.Hit(item = res.item, fromLocalCache = false)
            }
            OffLookupResult.NotFound -> BarcodeLookupOutcome.NotFound(clean)
            OffLookupResult.NetworkError -> BarcodeLookupOutcome.Offline(clean)
        }
    }

    suspend fun refreshStaleBarcodeInBackground(barcode: String) {
        val clean = barcode.trim()
        if (clean.isEmpty()) return
        val remote = remoteDataSource ?: return
        val existing = foodCatalogDao.findByBarcode(clean)
        if (existing != null && existing.isUserAdded) return
        val res = remote.lookupBarcode(clean)
        if (res is OffLookupResult.Found) {
            foodCatalogDao.upsert(res.item)
        }
    }

    suspend fun searchOnlineFoods(query: String): OffSearchResult =
        remoteDataSource?.searchProducts(query) ?: OffSearchResult.NetworkError

    suspend fun cacheOnlineFood(item: FoodCatalogItem): FoodCatalogItem {
        val existing = foodCatalogDao.getById(item.id)
        if (existing != null && existing.isUserAdded && !existing.isArchived) {
            return existing
        }
        val timestamp = now()
        val cached = item.copy(
            isUserAdded = false,
            isArchived = false,
            deletedAt = null,
            cachedAt = item.cachedAt ?: timestamp,
            lastModified = timestamp,
            syncStatus = "LOCAL_CACHE"
        )
        foodCatalogDao.upsert(cached)
        return cached
    }

    suspend fun getFoodById(id: String): FoodCatalogItem? =
        foodCatalogDao.getById(id)

    suspend fun getMealById(
        entryId: String,
        profileId: String = activeProfile.currentProfileId()
    ): MealLogEntry? = mealLogDao.getById(profileId, entryId)

    suspend fun getMealsForDate(
        localDate: String,
        profileId: String = activeProfile.currentProfileId()
    ): List<MealLogEntry> = mealLogDao.getActiveForDate(profileId, localDate)

    suspend fun getPortionMemory(
        foodId: String,
        profileId: String = activeProfile.currentProfileId()
    ): FoodPortionMemory? = portionMemoryDao.get(profileId, foodId)

    suspend fun addCustomFood(
        food: ValidatedCustomFood,
        barcode: String? = null
    ): FoodCatalogItem {
        val timestamp = now()
        val entity = FoodCatalogItem(
            name = food.name,
            brand = food.brand,
            barcode = barcode?.trim()?.takeIf { it.isNotEmpty() },
            kcalPer100g = food.kcalPer100g,
            proteinPer100g = food.proteinPer100g,
            carbsPer100g = food.carbsPer100g,
            fatPer100g = food.fatPer100g,
            fiberPer100g = food.fiberPer100g,
            sugarPer100g = food.sugarPer100g,
            defaultServingLabel = food.defaultServingLabel,
            defaultServingWeightG = food.defaultServingWeightG,
            isUserAdded = true,
            isArchived = false,
            deletedAt = null,
            lastModified = timestamp,
            isSynced = false,
            syncStatus = "PENDING_SYNC"
        )
        foodCatalogDao.upsert(entity)
        return entity
    }

    /** Rejects edits to seeded built-in staples (`isUserAdded == false`). */
    suspend fun updateCustomFood(id: String, food: ValidatedCustomFood): Result<FoodCatalogItem> {
        val existing = foodCatalogDao.getById(id)
            ?: return Result.failure(NoSuchElementException("Food $id not found"))
        if (!existing.isUserAdded) {
            return Result.failure(IllegalStateException("Built-in staple foods cannot be edited"))
        }
        val updated = existing.copy(
            name = food.name,
            brand = food.brand,
            kcalPer100g = food.kcalPer100g,
            proteinPer100g = food.proteinPer100g,
            carbsPer100g = food.carbsPer100g,
            fatPer100g = food.fatPer100g,
            fiberPer100g = food.fiberPer100g,
            sugarPer100g = food.sugarPer100g,
            defaultServingLabel = food.defaultServingLabel,
            defaultServingWeightG = food.defaultServingWeightG,
            lastModified = now(),
            isSynced = false,
            syncStatus = "PENDING_SYNC"
        )
        foodCatalogDao.upsert(updated)
        return Result.success(updated)
    }

    /**
     * Soft-archives a user-created custom food (`G6`) with a sync tombstone (`deletedAt`).
     * Built-in seeded staples strictly reject delete/archive.
     */
    suspend fun softArchiveCustomFood(id: String, deletedAt: Long = now()): Result<Unit> {
        val existing = foodCatalogDao.getById(id)
            ?: return Result.failure(NoSuchElementException("Food $id not found"))
        if (!existing.isUserAdded) {
            return Result.failure(IllegalStateException("Built-in staple foods cannot be archived or deleted"))
        }
        foodCatalogDao.softArchive(id, deletedAt = deletedAt, lastModified = deletedAt)
        return Result.success(Unit)
    }

    suspend fun restoreCustomFood(id: String): Result<Unit> {
        val existing = foodCatalogDao.getById(id)
            ?: return Result.failure(NoSuchElementException("Food $id not found"))
        if (!existing.isUserAdded) {
            return Result.failure(IllegalStateException("Built-in staple foods cannot be restored"))
        }
        foodCatalogDao.restore(id, lastModified = now())
        return Result.success(Unit)
    }

    suspend fun logCatalogMeal(
        food: FoodCatalogItem,
        slot: MealSlot,
        quantity: Double,
        unit: PortionUnit,
        scaled: ScaledMacros,
        timestampMs: Long,
        photoUrls: List<String> = emptyList(),
        useRuLocale: Boolean = false,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): MealLogEntry {
        val profileId = activeProfile.currentProfileId()
        val localDate = toLocalDateString(timestampMs, zoneId)
        val displayName = if (useRuLocale && !food.nameRu.isNullOrBlank()) food.nameRu else food.name
        val servingLabel = if (unit == PortionUnit.SERVING) {
            if (useRuLocale && !food.defaultServingLabelRu.isNullOrBlank()) food.defaultServingLabelRu else food.defaultServingLabel
        } else {
            null
        }
        val entry = MealLogEntry(
            profileId = profileId,
            localDate = localDate,
            timestamp = timestampMs,
            mealSlot = slot.name,
            foodId = food.id,
            foodNameSnapshot = displayName,
            brandSnapshot = food.brand,
            portionGrams = scaled.portionGrams,
            servingLabelSnapshot = servingLabel,
            servingQuantitySnapshot = if (unit == PortionUnit.SERVING) quantity else null,
            kcal = scaled.kcal,
            proteinG = scaled.proteinG,
            carbsG = scaled.carbsG,
            fatG = scaled.fatG,
            fiberG = scaled.fiberG,
            sugarG = scaled.sugarG,
            photoUrls = photoUrls,
            lastModified = now()
        )
        mealLogDao.upsert(entry)

        val previousMem = portionMemoryDao.get(profileId, food.id)
        portionMemoryDao.upsert(
            FoodPortionMemory(
                profileId = profileId,
                foodId = food.id,
                lastQuantity = quantity,
                lastUnit = unit.name,
                lastPortionGrams = scaled.portionGrams,
                useCount = (previousMem?.useCount ?: 0) + 1,
                lastUsedAt = now()
            )
        )
        syncDailyNutritionJournalEntry(profileId, localDate)
        return entry
    }

    suspend fun logQuickAddMeal(
        slot: MealSlot,
        quickAdd: ValidatedQuickAdd,
        timestampMs: Long,
        photoUrls: List<String> = emptyList(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): MealLogEntry {
        val profileId = activeProfile.currentProfileId()
        val localDate = toLocalDateString(timestampMs, zoneId)
        val entry = MealLogEntry(
            profileId = profileId,
            localDate = localDate,
            timestamp = timestampMs,
            mealSlot = slot.name,
            foodId = null,
            foodNameSnapshot = quickAdd.title,
            portionGrams = 0.0,
            kcal = quickAdd.kcal.toDouble(),
            proteinG = quickAdd.proteinG,
            carbsG = quickAdd.carbsG,
            fatG = quickAdd.fatG,
            fiberG = null,
            sugarG = null,
            photoUrls = photoUrls,
            lastModified = now()
        )
        mealLogDao.upsert(entry)
        syncDailyNutritionJournalEntry(profileId, localDate)
        return entry
    }

    suspend fun updateMealEntry(entryId: String, updated: MealLogEntry): Result<MealLogEntry> {
        val profileId = activeProfile.currentProfileId()
        val existing = mealLogDao.getById(profileId, entryId)
            ?: return Result.failure(NoSuchElementException("Meal $entryId not found for profile"))
        if (existing.deletedAt != null) {
            return Result.failure(IllegalStateException("Deleted or tombstoned meals cannot be edited"))
        }
        val persisted = updated.copy(
            id = existing.id,
            profileId = profileId,
            lastModified = now(),
            isSynced = false,
            syncStatus = "PENDING_SYNC"
        )
        mealLogDao.upsert(persisted)
        syncDailyNutritionJournalEntry(profileId, persisted.localDate)
        if (existing.localDate != persisted.localDate) {
            syncDailyNutritionJournalEntry(profileId, existing.localDate)
        }
        return Result.success(persisted)
    }

    suspend fun markMealDeleted(entryId: String, deletedAt: Long = now()): Result<MealLogEntry> {
        val profileId = activeProfile.currentProfileId()
        val existing = mealLogDao.getById(profileId, entryId)
            ?: return Result.failure(NoSuchElementException("Meal $entryId not found"))
        if (existing.deletedAt != null) {
            return Result.failure(IllegalStateException("Meal $entryId is already deleted"))
        }
        mealLogDao.markDeleted(profileId, entryId, deletedAt)
        syncDailyNutritionJournalEntry(profileId, existing.localDate)
        return Result.success(existing.copy(deletedAt = deletedAt, lastModified = deletedAt))
    }

    suspend fun restoreMeal(entryId: String): Result<Unit> {
        val profileId = activeProfile.currentProfileId()
        val existing = mealLogDao.getById(profileId, entryId)
            ?: return Result.failure(NoSuchElementException("Meal $entryId not found"))
        if (existing.deletedAt == null) {
            return Result.failure(IllegalStateException("Meal $entryId is not deleted"))
        }
        mealLogDao.restore(profileId, entryId, lastModified = now())
        syncDailyNutritionJournalEntry(profileId, existing.localDate)
        return Result.success(Unit)
    }

    suspend fun logWater(
        amountMl: Int,
        timestampMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): WaterLogEntry {
        val profileId = activeProfile.currentProfileId()
        val created = now()
        val entry = WaterLogEntry(
            profileId = profileId,
            localDate = toLocalDateString(timestampMs, zoneId),
            timestamp = timestampMs,
            createdAt = created,
            amountMl = amountMl,
            lastModified = created
        )
        waterLogDao.upsert(entry)
        return entry
    }

    suspend fun getLatestActiveWaterForDate(localDate: String): WaterLogEntry? =
        waterLogDao.getLatestActiveForDate(activeProfile.currentProfileId(), localDate)

    suspend fun markWaterDeleted(entryId: String, deletedAt: Long = now()): Result<WaterLogEntry> {
        val profileId = activeProfile.currentProfileId()
        val existing = waterLogDao.getById(profileId, entryId)
            ?: return Result.failure(NoSuchElementException("Water log $entryId not found"))
        if (existing.deletedAt != null) {
            return Result.failure(IllegalStateException("Water log $entryId is already deleted"))
        }
        waterLogDao.markDeleted(profileId, entryId, deletedAt)
        return Result.success(existing.copy(deletedAt = deletedAt, lastModified = deletedAt))
    }

    suspend fun restoreWater(entryId: String): Result<Unit> {
        val profileId = activeProfile.currentProfileId()
        val existing = waterLogDao.getById(profileId, entryId)
            ?: return Result.failure(NoSuchElementException("Water log $entryId not found"))
        if (existing.deletedAt == null) {
            return Result.failure(IllegalStateException("Water log $entryId is not deleted"))
        }
        waterLogDao.restore(profileId, entryId, lastModified = now())
        return Result.success(Unit)
    }

    private suspend fun syncDailyNutritionJournalEntry(profileId: String, localDate: String) {
        val journalRepo = journalRepository ?: return
        val entryId = nutritionEntryId(profileId, localDate)
        val activeMeals = mealLogDao.getActiveForDate(profileId, localDate)
        if (activeMeals.isEmpty()) {
            if (journalRepo.getEntryById(profileId, entryId) != null) {
                journalRepo.delete(profileId, entryId)
            }
            return
        }
        val totalKcal = activeMeals.sumOf { it.kcal }.roundToInt()
        val totalP = activeMeals.sumOf { it.proteinG }.roundToInt()
        val totalC = activeMeals.sumOf { it.carbsG }.roundToInt()
        val totalF = activeMeals.sumOf { it.fatG }.roundToInt()
        val latestTs = activeMeals.maxOf { it.timestamp }
        val mealCount = activeMeals.size
        val photos = activeMeals.flatMap { it.photoUrls }.distinct().take(ValidateEatDiary.MAX_PHOTOS_PER_MEAL)
        val summary = "Nutrition: $totalKcal kcal (P ${totalP}g · C ${totalC}g · F ${totalF}g) · $mealCount ${if (mealCount == 1) "meal" else "meals"}"

        journalRepo.clearDeletedEntry(profileId, entryId)
        journalRepo.insert(
            profileId = profileId,
            entry = JournalEntry(
                entry_id = entryId,
                timestamp = latestTs,
                lastModified = now(),
                description = summary,
                photo_urls = photos,
                isArchived = false,
                isSynced = false,
                syncStatus = "PENDING_SYNC",
                profileId = profileId
            )
        )
        journalRepo.addTag(profileId, entryId, EntryKindTag.forNutrition())
    }

    private fun toLocalDateString(epochMs: Long, zoneId: ZoneId): String =
        LocalDate.ofInstant(Instant.ofEpochMilli(epochMs), zoneId).toString()

    companion object {
        const val CACHE_TTL_MS = 30L * 86_400_000L
        const val NUTRITION_JOURNAL_ID_PREFIX = "nutrition_day_"
        private val NUTRITION_ENTRY_DATE_REGEX = Regex("^nutrition_day_.+_(\\d{4}-\\d{2}-\\d{2})$")

        /**
         * Filters active foods in Kotlin so non-ASCII (e.g. Cyrillic) case folding works
         * uniformly on Android SQLite and literal `%`/`_` characters are not treated as wildcards.
         */
        fun filterActiveFoods(foods: List<FoodCatalogItem>, query: String): List<FoodCatalogItem> {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return foods
            return foods.filter { food ->
                food.name.contains(trimmed, ignoreCase = true) ||
                    (food.nameRu?.contains(trimmed, ignoreCase = true) == true) ||
                    (food.brand?.contains(trimmed, ignoreCase = true) == true)
            }
        }

        fun nutritionEntryId(profileId: String, localDate: String): String =
            "$NUTRITION_JOURNAL_ID_PREFIX${profileId}_$localDate"

        fun parseNutritionEntryDate(entryId: String): String? =
            NUTRITION_ENTRY_DATE_REGEX.matchEntire(entryId)?.groupValues?.getOrNull(1)
    }
}
