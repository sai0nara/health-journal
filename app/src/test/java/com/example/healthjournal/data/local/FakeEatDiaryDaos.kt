package com.example.healthjournal.data.local

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class FakeFoodCatalogDao : FoodCatalogDao {
    private val store = linkedMapOf<String, FoodCatalogItem>()
    private val feed = MutableStateFlow<List<FoodCatalogItem>>(emptyList())

    override fun observeActiveFoods(): Flow<List<FoodCatalogItem>> =
        feed.map { list ->
            list.filter { !it.isArchived && it.deletedAt == null }
                .sortedWith(compareByDescending<FoodCatalogItem> { it.isUserAdded }.thenBy { it.name })
        }

    override fun observeUserFoods(): Flow<List<FoodCatalogItem>> =
        feed.map { list ->
            list.filter { it.isUserAdded && !it.isArchived && it.deletedAt == null }
                .sortedBy { it.name }
        }

    override suspend fun getAllActiveFoods(): List<FoodCatalogItem> =
        store.values.filter { !it.isArchived && it.deletedAt == null }
            .sortedWith(compareByDescending<FoodCatalogItem> { it.isUserAdded }.thenBy { it.name })

    override suspend fun searchActiveFoods(query: String): List<FoodCatalogItem> =
        com.example.healthjournal.data.EatDiaryRepository.filterActiveFoods(getAllActiveFoods(), query)

    override suspend fun findByBarcode(barcode: String): FoodCatalogItem? =
        store.values.firstOrNull { it.barcode == barcode && !it.isArchived && it.deletedAt == null }

    override suspend fun getById(id: String): FoodCatalogItem? = store[id]

    override suspend fun getAllUserAdded(): List<FoodCatalogItem> =
        store.values.filter { it.isUserAdded }

    override suspend fun getPendingSyncUserFoods(): List<FoodCatalogItem> =
        store.values.filter { it.isUserAdded && it.syncStatus == "PENDING_SYNC" }

    override suspend fun upsert(item: FoodCatalogItem) {
        store[item.id] = item
        emit()
    }

    override suspend fun insertAll(items: List<FoodCatalogItem>) {
        items.forEach { store[it.id] = it }
        emit()
    }

    override suspend fun softArchive(id: String, deletedAt: Long, lastModified: Long) {
        val current = store[id] ?: return
        if (!current.isUserAdded) return
        store[id] = current.copy(
            isArchived = true,
            deletedAt = deletedAt,
            lastModified = lastModified,
            isSynced = false,
            syncStatus = "PENDING_SYNC"
        )
        emit()
    }

    override suspend fun restore(id: String, lastModified: Long) {
        val current = store[id] ?: return
        if (!current.isUserAdded) return
        store[id] = current.copy(
            isArchived = false,
            deletedAt = null,
            lastModified = lastModified,
            isSynced = false,
            syncStatus = "PENDING_SYNC"
        )
        emit()
    }

    override suspend fun updateSyncStatus(id: String, syncStatus: String, isSynced: Boolean) {
        store[id]?.let { store[id] = it.copy(syncStatus = syncStatus, isSynced = isSynced) }
        emit()
    }

    override suspend fun countAll(): Int = store.size

    override suspend fun clearAllUserAdded() {
        store.entries.removeAll { it.value.isUserAdded }
        emit()
    }

    private fun emit() {
        feed.value = store.values.toList()
    }
}

class FakeMealLogDao : MealLogDao {
    private val store = linkedMapOf<Pair<String, String>, MealLogEntry>()
    private val feed = MutableStateFlow<List<MealLogEntry>>(emptyList())

    override fun observeActiveForDate(profileId: String, localDate: String): Flow<List<MealLogEntry>> =
        feed.map { list ->
            list.filter { it.profileId == profileId && it.localDate == localDate && it.deletedAt == null }
                .sortedBy { it.timestamp }
        }

    override fun observeActiveForProfile(profileId: String): Flow<List<MealLogEntry>> =
        feed.map { list ->
            list.filter { it.profileId == profileId && it.deletedAt == null }
                .sortedByDescending { it.timestamp }
        }

    override suspend fun getActiveForDate(profileId: String, localDate: String): List<MealLogEntry> =
        store.values.filter { it.profileId == profileId && it.localDate == localDate && it.deletedAt == null }
            .sortedBy { it.timestamp }

    override suspend fun getAllForProfile(profileId: String): List<MealLogEntry> =
        store.values.filter { it.profileId == profileId }

    override suspend fun getById(profileId: String, id: String): MealLogEntry? =
        store[profileId to id]

    override suspend fun getPendingSync(profileId: String): List<MealLogEntry> =
        store.values.filter { it.profileId == profileId && it.syncStatus == "PENDING_SYNC" }

    override suspend fun upsert(entry: MealLogEntry) {
        store[entry.profileId to entry.id] = entry
        emit()
    }

    override suspend fun insertAll(entries: List<MealLogEntry>) {
        entries.forEach { store[it.profileId to it.id] = it }
        emit()
    }

    override suspend fun markDeleted(profileId: String, id: String, deletedAt: Long) {
        val current = store[profileId to id] ?: return
        if (current.deletedAt != null) return
        store[profileId to id] = current.copy(
            deletedAt = deletedAt,
            lastModified = deletedAt,
            isSynced = false,
            syncStatus = "PENDING_SYNC"
        )
        emit()
    }

    override suspend fun restore(profileId: String, id: String, lastModified: Long) {
        val current = store[profileId to id] ?: return
        store[profileId to id] = current.copy(
            deletedAt = null,
            lastModified = lastModified,
            isSynced = false,
            syncStatus = "PENDING_SYNC"
        )
        emit()
    }

    override suspend fun updateSyncStatus(profileId: String, id: String, syncStatus: String, isSynced: Boolean) {
        store[profileId to id]?.let { store[profileId to id] = it.copy(syncStatus = syncStatus, isSynced = isSynced) }
        emit()
    }

    override suspend fun clearAll(profileId: String) {
        store.keys.removeAll { it.first == profileId }
        emit()
    }

    private fun emit() {
        feed.value = store.values.toList()
    }
}

class FakeWaterLogDao : WaterLogDao {
    private val store = linkedMapOf<Pair<String, String>, WaterLogEntry>()
    private val feed = MutableStateFlow<List<WaterLogEntry>>(emptyList())

    override fun observeActiveForDate(profileId: String, localDate: String): Flow<List<WaterLogEntry>> =
        feed.map { list ->
            list.filter { it.profileId == profileId && it.localDate == localDate && it.deletedAt == null }
                .sortedWith(compareByDescending<WaterLogEntry> { it.timestamp }.thenByDescending { it.createdAt })
        }

    override suspend fun getActiveForDate(profileId: String, localDate: String): List<WaterLogEntry> =
        store.values.filter { it.profileId == profileId && it.localDate == localDate && it.deletedAt == null }
            .sortedWith(compareByDescending<WaterLogEntry> { it.timestamp }.thenByDescending { it.createdAt })

    override suspend fun getLatestActiveForDate(profileId: String, localDate: String): WaterLogEntry? =
        getActiveForDate(profileId, localDate).firstOrNull()

    override suspend fun getAllForProfile(profileId: String): List<WaterLogEntry> =
        store.values.filter { it.profileId == profileId }

    override suspend fun getById(profileId: String, id: String): WaterLogEntry? =
        store[profileId to id]

    override suspend fun getPendingSync(profileId: String): List<WaterLogEntry> =
        store.values.filter { it.profileId == profileId && it.syncStatus == "PENDING_SYNC" }

    override suspend fun upsert(entry: WaterLogEntry) {
        store[entry.profileId to entry.id] = entry
        emit()
    }

    override suspend fun insertAll(entries: List<WaterLogEntry>) {
        entries.forEach { store[it.profileId to it.id] = it }
        emit()
    }

    override suspend fun markDeleted(profileId: String, id: String, deletedAt: Long) {
        val current = store[profileId to id] ?: return
        if (current.deletedAt != null) return
        store[profileId to id] = current.copy(
            deletedAt = deletedAt,
            lastModified = deletedAt,
            isSynced = false,
            syncStatus = "PENDING_SYNC"
        )
        emit()
    }

    override suspend fun restore(profileId: String, id: String, lastModified: Long) {
        val current = store[profileId to id] ?: return
        store[profileId to id] = current.copy(
            deletedAt = null,
            lastModified = lastModified,
            isSynced = false,
            syncStatus = "PENDING_SYNC"
        )
        emit()
    }

    override suspend fun updateSyncStatus(profileId: String, id: String, syncStatus: String, isSynced: Boolean) {
        store[profileId to id]?.let { store[profileId to id] = it.copy(syncStatus = syncStatus, isSynced = isSynced) }
        emit()
    }

    override suspend fun clearAll(profileId: String) {
        store.keys.removeAll { it.first == profileId }
        emit()
    }

    private fun emit() {
        feed.value = store.values.toList()
    }
}

class FakeFoodPortionMemoryDao : FoodPortionMemoryDao {
    private val store = linkedMapOf<Pair<String, String>, FoodPortionMemory>()
    private val feed = MutableStateFlow<List<FoodPortionMemory>>(emptyList())

    override fun observeRecentForProfile(profileId: String): Flow<List<FoodPortionMemory>> =
        feed.map { list ->
            list.filter { it.profileId == profileId }.sortedByDescending { it.lastUsedAt }
        }

    override suspend fun get(profileId: String, foodId: String): FoodPortionMemory? =
        store[profileId to foodId]

    override suspend fun getAllForProfile(profileId: String): List<FoodPortionMemory> =
        store.values.filter { it.profileId == profileId }

    override suspend fun upsert(memory: FoodPortionMemory) {
        store[memory.profileId to memory.foodId] = memory
        emit()
    }

    override suspend fun insertAll(memories: List<FoodPortionMemory>) {
        memories.forEach { store[it.profileId to it.foodId] = it }
        emit()
    }

    override suspend fun clearAll(profileId: String) {
        store.keys.removeAll { it.first == profileId }
        emit()
    }

    private fun emit() {
        feed.value = store.values.toList()
    }
}

class FakeGoalDao : GoalDao {
    private val store = linkedMapOf<Pair<String, String>, GoalEntity>()
    private val feed = MutableStateFlow<List<GoalEntity>>(emptyList())

    override suspend fun upsertGoal(goal: GoalEntity) {
        store[goal.profileId to goal.parameterId] = goal
        emit()
    }

    override suspend fun getAll(profileId: String): List<GoalEntity> =
        store.values.filter { it.profileId == profileId }

    override fun observeAll(profileId: String): Flow<List<GoalEntity>> =
        feed.map { list -> list.filter { it.profileId == profileId } }

    override suspend fun deleteById(profileId: String, parameterId: String) {
        store.remove(profileId to parameterId)
        emit()
    }

    override suspend fun clear(profileId: String) {
        store.keys.removeAll { it.first == profileId }
        emit()
    }

    private fun emit() {
        feed.value = store.values.toList()
    }
}
