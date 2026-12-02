package com.example.healthjournal.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.healthjournal.data.ActiveProfileProvider
import com.example.healthjournal.data.BarcodeLookupOutcome
import com.example.healthjournal.data.DailyNutritionGoals
import com.example.healthjournal.data.EatDiaryRepository
import com.example.healthjournal.data.GoalsRepository
import com.example.healthjournal.data.local.FoodCatalogItem
import com.example.healthjournal.data.local.FoodPortionMemory
import com.example.healthjournal.data.local.MealLogEntry
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.data.local.WaterLogEntry
import com.example.healthjournal.data.remote.OffSearchResult
import com.example.healthjournal.domain.EatDiaryError
import com.example.healthjournal.domain.EatDiaryValidationResult
import com.example.healthjournal.domain.MealSlot
import com.example.healthjournal.domain.PortionUnit
import com.example.healthjournal.domain.ValidateEatDiary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URLDecoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

enum class MealLifecycleState {
    ACTIVE,
    PENDING_DELETE_UNDO,
    TOMBSTONED
}

enum class PendingDeletionKind {
    MEAL,
    WATER,
    CUSTOM_FOOD
}

data class PendingUndoDeletion(
    val token: String,
    val kind: PendingDeletionKind,
    val targetId: String,
    val label: String,
    val photoUrls: List<String> = emptyList(),
    val amountMl: Int? = null
)

data class MealSaveResult(
    val isSuccess: Boolean,
    val entryId: String? = null,
    val error: EatDiaryError? = null
)

data class FoodSaveResult(
    val isSuccess: Boolean,
    val foodId: String? = null,
    val error: EatDiaryError? = null
)

data class DeleteActionResult(
    val isSuccess: Boolean,
    val undoToken: String? = null
)

sealed interface BarcodeLookupUiState {
    data object Idle : BarcodeLookupUiState
    data class Loading(val barcode: String) : BarcodeLookupUiState
    data class Found(val item: FoodCatalogItem) : BarcodeLookupUiState
    data class NotFoundOrOffline(val barcode: String, val isOffline: Boolean) : BarcodeLookupUiState
}

interface MealPhotoCleaner {
    fun deleteSandboxedPhotos(photoUrls: List<String>)
}

/**
 * Deletes only files that resolve strictly inside [filesDir] so external gallery URIs
 * or path-traversal targets are never touched.
 */
class AndroidMealPhotoCleaner(private val filesDir: File) : MealPhotoCleaner {
    override fun deleteSandboxedPhotos(photoUrls: List<String>) {
        val sandboxRoot = runCatching { filesDir.canonicalFile }.getOrNull() ?: return
        val sandboxPrefix = sandboxRoot.path + File.separator
        photoUrls.forEach { uriString ->
            runCatching {
                val rawPath = if (uriString.startsWith("file://")) {
                    uriString.removePrefix("file://")
                } else {
                    uriString
                }
                val decoded = URLDecoder.decode(rawPath, "UTF-8")
                val candidate = File(decoded).canonicalFile
                if (candidate.path.startsWith(sandboxPrefix) && candidate.exists()) {
                    candidate.delete()
                }
            }
        }
    }
}

data class EatDiaryUiState(
    val selectedDate: LocalDate = LocalDate.now(),
    val today: LocalDate = LocalDate.now(),
    val canGoNextDay: Boolean = false,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val mealsBySlot: Map<MealSlot, List<MealLogEntry>> = MealSlot.entries.associateWith { emptyList() },
    val slotKcalTotals: Map<MealSlot, Int> = MealSlot.entries.associateWith { 0 },
    val consumedKcal: Int = 0,
    val targetKcal: Int = GoalsRepository.DEFAULT_CALORIES_DAILY_TARGET_KCAL,
    val remainingKcal: Int = GoalsRepository.DEFAULT_CALORIES_DAILY_TARGET_KCAL,
    val overTargetKcal: Int = 0,
    val calorieRingFill: Float = 0f,
    val consumedProteinG: Double = 0.0,
    val targetProteinG: Double = GoalsRepository.DEFAULT_PROTEIN_DAILY_TARGET_G,
    val consumedCarbsG: Double = 0.0,
    val targetCarbsG: Double = GoalsRepository.DEFAULT_CARBS_DAILY_TARGET_G,
    val consumedFatG: Double = 0.0,
    val targetFatG: Double = GoalsRepository.DEFAULT_FAT_DAILY_TARGET_G,
    val consumedWaterMl: Int = 0,
    val targetWaterMl: Int = GoalsRepository.DEFAULT_WATER_DAILY_TARGET_ML,
    val waterEntries: List<WaterLogEntry> = emptyList(),
    val hasWaterEntries: Boolean = false,
    val myFoods: List<FoodCatalogItem> = emptyList(),
    val recentFoods: List<Pair<FoodCatalogItem, FoodPortionMemory>> = emptyList(),
    val searchQuery: String = "",
    val searchResults: List<FoodCatalogItem> = emptyList(),
    val activeUndoBanner: PendingUndoDeletion? = null,
    val validationError: EatDiaryError? = null,
    val isSaving: Boolean = false,
    val onlineSearchResults: List<FoodCatalogItem> = emptyList(),
    val isSearchingOnline: Boolean = false,
    val onlineSearchError: Boolean = false,
    val barcodeLookupState: BarcodeLookupUiState = BarcodeLookupUiState.Idle
)

/**
 * Unidirectional state holder for Eat Diary (`route = "eat_diary"`).
 * Owns daily nutrition budget totals, 4 meal slots, hydration quick/custom logs,
 * searchable local catalog, custom food creation/soft-archive, and the 5-second
 * Undo deletion window with deferred sandboxed photo purging.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EatDiaryViewModel(
    private val repository: EatDiaryRepository,
    private val goalsRepository: GoalsRepository,
    private val activeProfileProvider: ActiveProfileProvider,
    private val unitSystemFlow: StateFlow<UnitSystem>,
    private val photoCleaner: MealPhotoCleaner,
    private val now: () -> Long = System::currentTimeMillis,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val undoWindowMs: Long = UNDO_WINDOW_MS,
    private val timerDelay: suspend (Long) -> Unit = { delay(it) },
    private val searchDebounceDelay: suspend (Long) -> Unit = { delay(it) },
    initialDate: LocalDate? = null,
    private val coroutineScopeOverride: CoroutineScope? = null
) : ViewModel() {

    private data class PendingRecord(
        val banner: PendingUndoDeletion,
        val timerJob: Job
    )

    private val scope: CoroutineScope
        get() = coroutineScopeOverride ?: viewModelScope

    private val _selectedDate = MutableStateFlow(
        initialDate?.let { d ->
            val today = currentToday()
            if (d.isAfter(today)) today else d
        } ?: currentToday()
    )
    private val _searchQuery = MutableStateFlow("")
    private val _validationError = MutableStateFlow<EatDiaryError?>(null)
    private val _activeUndoBanner = MutableStateFlow<PendingUndoDeletion?>(null)
    private val _isSaving = MutableStateFlow(false)
    private val _onlineSearchResults = MutableStateFlow<List<FoodCatalogItem>>(emptyList())
    private val _isSearchingOnline = MutableStateFlow(false)
    private val _onlineSearchError = MutableStateFlow(false)
    private val _barcodeLookupState = MutableStateFlow<BarcodeLookupUiState>(BarcodeLookupUiState.Idle)
    private var onlineSearchJob: Job? = null

    private val inFlightMealSave = AtomicBoolean(false)
    private val inFlightDeleteIds = Collections.synchronizedSet(mutableSetOf<String>())
    private val pendingRecords = ConcurrentHashMap<String, PendingRecord>()

    private val mealsForDateFlow = _selectedDate.flatMapLatest { date ->
        repository.observeMealsForDate(date.toString())
    }

    private val waterForDateFlow = _selectedDate.flatMapLatest { date ->
        repository.observeWaterForDate(date.toString())
    }

    private val searchResultsFlow = combine(_searchQuery, repository.observeActiveFoods()) { query, foods ->
        EatDiaryRepository.filterActiveFoods(foods, query)
    }

    private val foodCatalogSliceFlow = combine(
        repository.observeActiveFoods(),
        repository.observeRecentFoods(),
        _searchQuery,
        searchResultsFlow
    ) { myFoods, recentFoods, query, searchResults ->
        FoodCatalogSlice(myFoods, recentFoods, query, searchResults)
    }

    private val onlineUiSliceFlow = combine(
        _onlineSearchResults,
        _isSearchingOnline,
        _onlineSearchError,
        _barcodeLookupState
    ) { results, searching, error, lookup ->
        OnlineUiSlice(results, searching, error, lookup)
    }

    private val uiFlagsSliceFlow = combine(
        _activeUndoBanner,
        _validationError,
        _isSaving,
        onlineUiSliceFlow
    ) { banner, error, isSaving, onlineSlice ->
        UiFlagsSlice(banner, error, isSaving, onlineSlice)
    }

    val uiState: StateFlow<EatDiaryUiState> = combine(
        _selectedDate,
        unitSystemFlow,
        mealsForDateFlow,
        waterForDateFlow,
        goalsRepository.dailyNutritionGoals,
        foodCatalogSliceFlow,
        uiFlagsSliceFlow,
        activeProfileProvider.activeProfileId
    ) { args ->
        val selectedDate = args[0] as LocalDate
        val unitSystem = args[1] as UnitSystem
        @Suppress("UNCHECKED_CAST")
        val meals = args[2] as List<MealLogEntry>
        @Suppress("UNCHECKED_CAST")
        val water = args[3] as List<WaterLogEntry>
        val goals = args[4] as DailyNutritionGoals
        val catalogSlice = args[5] as FoodCatalogSlice
        val flagsSlice = args[6] as UiFlagsSlice

        val today = currentToday()
        val grouped = MealSlot.entries.associateWith { slot ->
            meals.filter { MealSlot.fromStored(it.mealSlot) == slot }
        }
        val slotTotals = MealSlot.entries.associateWith { slot ->
            roundKcal(grouped[slot].orEmpty().sumOf { it.kcal })
        }
        val consumedKcal = roundKcal(meals.sumOf { it.kcal })
        val targetKcal = goals.calorieKcal
        val remaining = (targetKcal - consumedKcal).coerceAtLeast(0)
        val overTarget = (consumedKcal - targetKcal).coerceAtLeast(0)
        val ringFill = if (targetKcal <= 0) 0f else (consumedKcal.toFloat() / targetKcal.toFloat()).coerceIn(0f, 1f)

        EatDiaryUiState(
            selectedDate = selectedDate,
            today = today,
            canGoNextDay = selectedDate.isBefore(today),
            unitSystem = unitSystem,
            mealsBySlot = grouped,
            slotKcalTotals = slotTotals,
            consumedKcal = consumedKcal,
            targetKcal = targetKcal,
            remainingKcal = remaining,
            overTargetKcal = overTarget,
            calorieRingFill = ringFill,
            consumedProteinG = round2(meals.sumOf { it.proteinG }),
            targetProteinG = goals.proteinG,
            consumedCarbsG = round2(meals.sumOf { it.carbsG }),
            targetCarbsG = goals.carbsG,
            consumedFatG = round2(meals.sumOf { it.fatG }),
            targetFatG = goals.fatG,
            consumedWaterMl = water.sumOf { it.amountMl },
            targetWaterMl = goals.waterMl,
            waterEntries = water,
            hasWaterEntries = water.isNotEmpty(),
            myFoods = catalogSlice.myFoods,
            recentFoods = catalogSlice.recentFoods,
            searchQuery = catalogSlice.searchQuery,
            searchResults = catalogSlice.searchResults,
            activeUndoBanner = flagsSlice.activeUndoBanner,
            validationError = flagsSlice.validationError,
            isSaving = flagsSlice.isSaving,
            onlineSearchResults = flagsSlice.onlineSlice.results,
            isSearchingOnline = flagsSlice.onlineSlice.isSearching,
            onlineSearchError = flagsSlice.onlineSlice.hasError,
            barcodeLookupState = flagsSlice.onlineSlice.barcodeLookupState
        )
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = EatDiaryUiState(
            selectedDate = _selectedDate.value,
            today = currentToday(),
            canGoNextDay = _selectedDate.value.isBefore(currentToday()),
            unitSystem = unitSystemFlow.value
        )
    )

    private data class FoodCatalogSlice(
        val myFoods: List<FoodCatalogItem>,
        val recentFoods: List<Pair<FoodCatalogItem, FoodPortionMemory>>,
        val searchQuery: String,
        val searchResults: List<FoodCatalogItem>
    )

    private data class OnlineUiSlice(
        val results: List<FoodCatalogItem>,
        val isSearching: Boolean,
        val hasError: Boolean,
        val barcodeLookupState: BarcodeLookupUiState
    )

    private data class UiFlagsSlice(
        val activeUndoBanner: PendingUndoDeletion?,
        val validationError: EatDiaryError?,
        val isSaving: Boolean,
        val onlineSlice: OnlineUiSlice
    )

    fun currentNowMs(): Long = now()

    fun selectDate(date: LocalDate) {
        val today = currentToday()
        if (!date.isAfter(today)) {
            _selectedDate.value = date
        }
    }

    fun previousDay() {
        _selectedDate.value = _selectedDate.value.minusDays(1)
    }

    fun nextDay() {
        val today = currentToday()
        if (_selectedDate.value.isBefore(today)) {
            val candidate = _selectedDate.value.plusDays(1)
            _selectedDate.value = if (candidate.isAfter(today)) today else candidate
        }
    }

    fun clearValidationError() {
        _validationError.value = null
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun updateOnlineSearchQuery(query: String) {
        onlineSearchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.length < MIN_ONLINE_QUERY_LENGTH) {
            _onlineSearchResults.value = emptyList()
            _isSearchingOnline.value = false
            _onlineSearchError.value = false
            return
        }
        _onlineSearchError.value = false
        onlineSearchJob = scope.launch {
            searchDebounceDelay(ONLINE_SEARCH_DEBOUNCE_MS)
            _isSearchingOnline.value = true
            when (val res = repository.searchOnlineFoods(trimmed)) {
                is OffSearchResult.Success -> {
                    _onlineSearchResults.value = res.items
                    _onlineSearchError.value = false
                }
                OffSearchResult.NetworkError -> {
                    _onlineSearchError.value = true
                }
            }
            _isSearchingOnline.value = false
        }
    }

    suspend fun selectOnlineFood(item: FoodCatalogItem): FoodCatalogItem =
        repository.cacheOnlineFood(item)

    suspend fun onBarcodeScanned(barcode: String): BarcodeLookupUiState {
        val clean = barcode.trim()
        _barcodeLookupState.value = BarcodeLookupUiState.Loading(clean)
        val next = when (val outcome = repository.lookupBarcode(clean)) {
            is BarcodeLookupOutcome.Hit -> {
                if (outcome.needsBackgroundRefresh) {
                    val refreshBarcode = outcome.item.barcode ?: clean
                    scope.launch {
                        repository.refreshStaleBarcodeInBackground(refreshBarcode)
                    }
                }
                BarcodeLookupUiState.Found(outcome.item)
            }
            is BarcodeLookupOutcome.NotFound ->
                BarcodeLookupUiState.NotFoundOrOffline(outcome.barcode, isOffline = false)
            is BarcodeLookupOutcome.Offline ->
                BarcodeLookupUiState.NotFoundOrOffline(outcome.barcode, isOffline = true)
        }
        _barcodeLookupState.value = next
        return next
    }

    fun onBarcodeDetected(barcode: String) {
        scope.launch { onBarcodeScanned(barcode) }
    }

    fun clearBarcodeLookupState() {
        _barcodeLookupState.value = BarcodeLookupUiState.Idle
    }

    fun defaultTimestampForSelectedDate(slot: MealSlot): Long {
        val selected = _selectedDate.value
        val today = currentToday()
        return ValidateEatDiary.defaultTimestampForDate(
            date = selected,
            slot = slot,
            isToday = (selected == today),
            nowMs = now(),
            zoneId = zoneId
        )
    }

    fun defaultWaterTimestampForSelectedDate(): Long {
        val selected = _selectedDate.value
        val today = currentToday()
        if (selected == today) return now()
        return selected.atTime(12, 0)
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()
            .coerceAtLeast(0L)
    }

    suspend fun getFoodById(foodId: String): FoodCatalogItem? =
        repository.getFoodById(foodId)

    suspend fun getPortionMemory(foodId: String): FoodPortionMemory? =
        repository.getPortionMemory(foodId)

    suspend fun saveCustomFood(
        name: String,
        brand: String? = null,
        kcalPer100g: String,
        proteinPer100g: String,
        carbsPer100g: String,
        fatPer100g: String,
        fiberPer100g: String? = null,
        sugarPer100g: String? = null,
        servingLabel: String? = null,
        servingWeightG: String? = null,
        barcode: String? = null
    ): FoodSaveResult {
        val validation = ValidateEatDiary.validateCustomFood(
            name = name,
            brand = brand,
            kcalPer100g = kcalPer100g,
            proteinPer100g = proteinPer100g,
            carbsPer100g = carbsPer100g,
            fatPer100g = fatPer100g,
            fiberPer100g = fiberPer100g,
            sugarPer100g = sugarPer100g,
            servingLabel = servingLabel,
            servingWeightG = servingWeightG
        )
        return when (validation) {
            is EatDiaryValidationResult.Invalid -> {
                _validationError.value = validation.error
                FoodSaveResult(isSuccess = false, error = validation.error)
            }
            is EatDiaryValidationResult.Valid -> {
                _validationError.value = null
                val saved = repository.addCustomFood(validation.value, barcode = barcode)
                FoodSaveResult(isSuccess = true, foodId = saved.id)
            }
        }
    }

    suspend fun updateCustomFood(
        id: String,
        name: String? = null,
        brand: String? = null,
        kcalPer100g: String? = null,
        proteinPer100g: String? = null,
        carbsPer100g: String? = null,
        fatPer100g: String? = null,
        fiberPer100g: String? = null,
        sugarPer100g: String? = null,
        servingLabel: String? = null,
        servingWeightG: String? = null
    ): FoodSaveResult {
        val existing = repository.getFoodById(id)
            ?: return FoodSaveResult(isSuccess = false)
        if (!existing.isUserAdded) {
            return FoodSaveResult(isSuccess = false)
        }
        val validation = ValidateEatDiary.validateCustomFood(
            name = name ?: existing.name,
            brand = brand ?: existing.brand,
            kcalPer100g = kcalPer100g ?: formatTwoDp(existing.kcalPer100g),
            proteinPer100g = proteinPer100g ?: formatTwoDp(existing.proteinPer100g),
            carbsPer100g = carbsPer100g ?: formatTwoDp(existing.carbsPer100g),
            fatPer100g = fatPer100g ?: formatTwoDp(existing.fatPer100g),
            fiberPer100g = fiberPer100g ?: existing.fiberPer100g?.let(::formatTwoDp),
            sugarPer100g = sugarPer100g ?: existing.sugarPer100g?.let(::formatTwoDp),
            servingLabel = servingLabel ?: existing.defaultServingLabel,
            servingWeightG = servingWeightG ?: existing.defaultServingWeightG?.let(::formatTwoDp)
        )
        return when (validation) {
            is EatDiaryValidationResult.Invalid -> {
                _validationError.value = validation.error
                FoodSaveResult(isSuccess = false, error = validation.error)
            }
            is EatDiaryValidationResult.Valid -> {
                _validationError.value = null
                val res = repository.updateCustomFood(id, validation.value)
                FoodSaveResult(isSuccess = res.isSuccess, foodId = res.getOrNull()?.id)
            }
        }
    }

    suspend fun deleteCatalogFood(id: String): DeleteActionResult {
        if (!inFlightDeleteIds.add("food:$id")) {
            return DeleteActionResult(isSuccess = false)
        }
        try {
            val existing = repository.getFoodById(id) ?: return DeleteActionResult(isSuccess = false)
            if (!existing.isUserAdded || existing.isArchived || existing.deletedAt != null) {
                return DeleteActionResult(isSuccess = false)
            }
            if (isTargetPending(PendingDeletionKind.CUSTOM_FOOD, id)) {
                return DeleteActionResult(isSuccess = false)
            }
            val res = repository.softArchiveCustomFood(id, deletedAt = now())
            if (res.isFailure) return DeleteActionResult(isSuccess = false)
            val token = startPendingUndo(
                kind = PendingDeletionKind.CUSTOM_FOOD,
                targetId = id,
                label = existing.name
            )
            return DeleteActionResult(isSuccess = true, undoToken = token)
        } finally {
            inFlightDeleteIds.remove("food:$id")
        }
    }

    suspend fun logCatalogMeal(
        foodId: String,
        slot: MealSlot,
        quantity: String,
        unit: PortionUnit,
        timestampEpochMs: Long = defaultTimestampForSelectedDate(slot),
        photoUris: List<String> = emptyList(),
        useRuLocale: Boolean = false
    ): MealSaveResult {
        if (!inFlightMealSave.compareAndSet(false, true)) {
            return MealSaveResult(isSuccess = false)
        }
        _isSaving.value = true
        try {
            if (photoUris.size > ValidateEatDiary.MAX_PHOTOS_PER_MEAL) {
                _validationError.value = EatDiaryError.PHOTO_LIMIT_EXCEEDED
                return MealSaveResult(isSuccess = false, error = EatDiaryError.PHOTO_LIMIT_EXCEEDED)
            }
            val tsError = ValidateEatDiary.validateTimestamp(timestampEpochMs, now())
            if (tsError != null) {
                _validationError.value = tsError
                return MealSaveResult(isSuccess = false, error = tsError)
            }
            val food = repository.getFoodById(foodId)
                ?: return MealSaveResult(isSuccess = false)
            val scaledResult = ValidateEatDiary.validateAndScalePortion(
                quantityRaw = quantity,
                unit = unit,
                defaultServingWeightG = food.defaultServingWeightG,
                kcalPer100g = food.kcalPer100g,
                proteinPer100g = food.proteinPer100g,
                carbsPer100g = food.carbsPer100g,
                fatPer100g = food.fatPer100g,
                fiberPer100g = food.fiberPer100g,
                sugarPer100g = food.sugarPer100g
            )
            return when (scaledResult) {
                is EatDiaryValidationResult.Invalid -> {
                    _validationError.value = scaledResult.error
                    MealSaveResult(isSuccess = false, error = scaledResult.error)
                }
                is EatDiaryValidationResult.Valid -> {
                    val qtyDouble = quantity.trim().replace(',', '.').toDouble()
                    _validationError.value = null
                    val entry = repository.logCatalogMeal(
                        food = food,
                        slot = slot,
                        quantity = qtyDouble,
                        unit = unit,
                        scaled = scaledResult.value,
                        timestampMs = timestampEpochMs,
                        photoUrls = photoUris,
                        useRuLocale = useRuLocale,
                        zoneId = zoneId
                    )
                    MealSaveResult(isSuccess = true, entryId = entry.id)
                }
            }
        } finally {
            _isSaving.value = false
            inFlightMealSave.set(false)
        }
    }

    suspend fun logQuickAddMeal(
        slot: MealSlot,
        title: String,
        kcal: String,
        proteinG: String = "",
        carbsG: String = "",
        fatG: String = "",
        timestampEpochMs: Long = defaultTimestampForSelectedDate(slot),
        photoUris: List<String> = emptyList()
    ): MealSaveResult {
        if (!inFlightMealSave.compareAndSet(false, true)) {
            return MealSaveResult(isSuccess = false)
        }
        _isSaving.value = true
        try {
            val tsError = ValidateEatDiary.validateTimestamp(timestampEpochMs, now())
            if (tsError != null) {
                _validationError.value = tsError
                return MealSaveResult(isSuccess = false, error = tsError)
            }
            val validation = ValidateEatDiary.validateQuickAdd(
                title = title,
                kcalRaw = kcal,
                proteinRaw = proteinG,
                carbsRaw = carbsG,
                fatRaw = fatG,
                photoCount = photoUris.size
            )
            return when (validation) {
                is EatDiaryValidationResult.Invalid -> {
                    _validationError.value = validation.error
                    MealSaveResult(isSuccess = false, error = validation.error)
                }
                is EatDiaryValidationResult.Valid -> {
                    _validationError.value = null
                    val entry = repository.logQuickAddMeal(
                        slot = slot,
                        quickAdd = validation.value,
                        timestampMs = timestampEpochMs,
                        photoUrls = photoUris,
                        zoneId = zoneId
                    )
                    MealSaveResult(isSuccess = true, entryId = entry.id)
                }
            }
        } finally {
            _isSaving.value = false
            inFlightMealSave.set(false)
        }
    }

    suspend fun updateMeal(
        entryId: String,
        slot: MealSlot? = null,
        portionGrams: String? = null,
        quantity: String? = null,
        unit: PortionUnit? = null,
        title: String? = null,
        kcal: String? = null,
        proteinG: String? = null,
        carbsG: String? = null,
        fatG: String? = null,
        timestampEpochMs: Long,
        photoUris: List<String>? = null
    ): MealSaveResult {
        if (isTargetPending(PendingDeletionKind.MEAL, entryId)) {
            return MealSaveResult(isSuccess = false)
        }
        val existing = repository.getMealById(entryId)
            ?: return MealSaveResult(isSuccess = false)
        if (existing.deletedAt != null) {
            return MealSaveResult(isSuccess = false)
        }
        val tsError = ValidateEatDiary.validateTimestamp(timestampEpochMs, now())
        if (tsError != null) {
            _validationError.value = tsError
            return MealSaveResult(isSuccess = false, error = tsError)
        }
        val resolvedPhotos = photoUris ?: existing.photoUrls
        if (resolvedPhotos.size > ValidateEatDiary.MAX_PHOTOS_PER_MEAL) {
            _validationError.value = EatDiaryError.PHOTO_LIMIT_EXCEEDED
            return MealSaveResult(isSuccess = false, error = EatDiaryError.PHOTO_LIMIT_EXCEEDED)
        }

        val targetSlot = slot ?: MealSlot.fromStored(existing.mealSlot)
        val newLocalDate = Instant.ofEpochMilli(timestampEpochMs).atZone(zoneId).toLocalDate().toString()

        val updatedEntry = if (existing.foodId != null || portionGrams != null || (quantity != null && unit != null)) {
            val rawQty = quantity ?: portionGrams ?: formatTwoDp(existing.portionGrams)
            val resolvedUnit = unit ?: PortionUnit.GRAMS
            val catalogItem = existing.foodId?.let { repository.getFoodById(it) }
            val scaledResult = if (existing.portionGrams > 0.0) {
                val factor = 100.0 / existing.portionGrams
                ValidateEatDiary.validateAndScalePortion(
                    quantityRaw = rawQty,
                    unit = resolvedUnit,
                    defaultServingWeightG = catalogItem?.defaultServingWeightG,
                    kcalPer100g = existing.kcal * factor,
                    proteinPer100g = existing.proteinG * factor,
                    carbsPer100g = existing.carbsG * factor,
                    fatPer100g = existing.fatG * factor,
                    fiberPer100g = existing.fiberG?.let { it * factor },
                    sugarPer100g = existing.sugarG?.let { it * factor }
                )
            } else if (catalogItem != null) {
                ValidateEatDiary.validateAndScalePortion(
                    quantityRaw = rawQty,
                    unit = resolvedUnit,
                    defaultServingWeightG = catalogItem.defaultServingWeightG,
                    kcalPer100g = catalogItem.kcalPer100g,
                    proteinPer100g = catalogItem.proteinPer100g,
                    carbsPer100g = catalogItem.carbsPer100g,
                    fatPer100g = catalogItem.fatPer100g,
                    fiberPer100g = catalogItem.fiberPer100g,
                    sugarPer100g = catalogItem.sugarPer100g
                )
            } else {
                ValidateEatDiary.validateAndScalePortion(
                    quantityRaw = rawQty,
                    unit = resolvedUnit,
                    defaultServingWeightG = null,
                    kcalPer100g = 0.0,
                    proteinPer100g = 0.0,
                    carbsPer100g = 0.0,
                    fatPer100g = 0.0
                )
            }
            when (scaledResult) {
                is EatDiaryValidationResult.Invalid -> {
                    _validationError.value = scaledResult.error
                    return MealSaveResult(isSuccess = false, error = scaledResult.error)
                }
                is EatDiaryValidationResult.Valid -> {
                    val scaled = scaledResult.value
                    val qtyDouble = rawQty.trim().replace(',', '.').toDouble()
                    existing.copy(
                        localDate = newLocalDate,
                        timestamp = timestampEpochMs,
                        mealSlot = targetSlot.name,
                        portionGrams = scaled.portionGrams,
                        servingQuantitySnapshot = if (resolvedUnit == PortionUnit.SERVING) qtyDouble else existing.servingQuantitySnapshot,
                        kcal = if (existing.portionGrams == 0.0 && catalogItem == null) existing.kcal else scaled.kcal,
                        proteinG = if (existing.portionGrams == 0.0 && catalogItem == null) existing.proteinG else scaled.proteinG,
                        carbsG = if (existing.portionGrams == 0.0 && catalogItem == null) existing.carbsG else scaled.carbsG,
                        fatG = if (existing.portionGrams == 0.0 && catalogItem == null) existing.fatG else scaled.fatG,
                        fiberG = if (existing.portionGrams == 0.0 && catalogItem == null) existing.fiberG else scaled.fiberG,
                        sugarG = if (existing.portionGrams == 0.0 && catalogItem == null) existing.sugarG else scaled.sugarG,
                        photoUrls = resolvedPhotos
                    )
                }
            }
        } else if (title != null || kcal != null || proteinG != null || carbsG != null || fatG != null) {
            val validation = ValidateEatDiary.validateQuickAdd(
                title = title ?: existing.foodNameSnapshot,
                kcalRaw = kcal ?: existing.kcal.toInt().toString(),
                proteinRaw = proteinG ?: formatTwoDp(existing.proteinG),
                carbsRaw = carbsG ?: formatTwoDp(existing.carbsG),
                fatRaw = fatG ?: formatTwoDp(existing.fatG),
                photoCount = resolvedPhotos.size
            )
            when (validation) {
                is EatDiaryValidationResult.Invalid -> {
                    _validationError.value = validation.error
                    return MealSaveResult(isSuccess = false, error = validation.error)
                }
                is EatDiaryValidationResult.Valid -> {
                    val v = validation.value
                    existing.copy(
                        localDate = newLocalDate,
                        timestamp = timestampEpochMs,
                        mealSlot = targetSlot.name,
                        foodNameSnapshot = v.title,
                        kcal = v.kcal.toDouble(),
                        proteinG = v.proteinG,
                        carbsG = v.carbsG,
                        fatG = v.fatG,
                        photoUrls = resolvedPhotos
                    )
                }
            }
        } else {
            existing.copy(
                localDate = newLocalDate,
                timestamp = timestampEpochMs,
                mealSlot = targetSlot.name,
                photoUrls = resolvedPhotos
            )
        }

        _validationError.value = null
        val res = repository.updateMealEntry(entryId, updatedEntry)
        if (res.isSuccess) {
            val removedPhotos = existing.photoUrls.filterNot { it in resolvedPhotos }
            if (removedPhotos.isNotEmpty()) {
                photoCleaner.deleteSandboxedPhotos(removedPhotos)
            }
        }
        return MealSaveResult(isSuccess = res.isSuccess, entryId = res.getOrNull()?.id)
    }

    suspend fun deleteMeal(entryId: String): DeleteActionResult {
        if (!inFlightDeleteIds.add("meal:$entryId")) {
            return DeleteActionResult(isSuccess = false)
        }
        return deleteMealLocked(entryId)
    }

    private suspend fun deleteMealLocked(entryId: String): DeleteActionResult {
        try {
            if (isTargetPending(PendingDeletionKind.MEAL, entryId)) {
                return DeleteActionResult(isSuccess = false)
            }
            val existing = repository.getMealById(entryId)
                ?: return DeleteActionResult(isSuccess = false)
            if (existing.deletedAt != null) {
                return DeleteActionResult(isSuccess = false)
            }
            val res = repository.markMealDeleted(entryId, deletedAt = now())
            if (res.isFailure) return DeleteActionResult(isSuccess = false)
            val token = startPendingUndo(
                kind = PendingDeletionKind.MEAL,
                targetId = entryId,
                label = existing.foodNameSnapshot,
                photoUrls = existing.photoUrls
            )
            return DeleteActionResult(isSuccess = true, undoToken = token)
        } finally {
            inFlightDeleteIds.remove("meal:$entryId")
        }
    }

    suspend fun logQuickWater(amountMl: Int): MealSaveResult {
        val ts = defaultWaterTimestampForSelectedDate()
        val tsError = ValidateEatDiary.validateTimestamp(ts, now())
        if (tsError != null) {
            _validationError.value = tsError
            return MealSaveResult(isSuccess = false, error = tsError)
        }
        if (amountMl <= 0 || amountMl > ValidateEatDiary.MAX_SINGLE_WATER_ML) {
            _validationError.value = EatDiaryError.WATER_OUT_OF_RANGE
            return MealSaveResult(isSuccess = false, error = EatDiaryError.WATER_OUT_OF_RANGE)
        }
        _validationError.value = null
        val saved = repository.logWater(amountMl, timestampMs = ts, zoneId = zoneId)
        return MealSaveResult(isSuccess = true, entryId = saved.id)
    }

    suspend fun logCustomWater(
        rawAmount: String,
        timestampEpochMs: Long = defaultWaterTimestampForSelectedDate()
    ): MealSaveResult {
        val tsError = ValidateEatDiary.validateTimestamp(timestampEpochMs, now())
        if (tsError != null) {
            _validationError.value = tsError
            return MealSaveResult(isSuccess = false, error = tsError)
        }
        val validation = ValidateEatDiary.validateWaterLog(rawAmount, unitSystemFlow.value)
        return when (validation) {
            is EatDiaryValidationResult.Invalid -> {
                _validationError.value = validation.error
                MealSaveResult(isSuccess = false, error = validation.error)
            }
            is EatDiaryValidationResult.Valid -> {
                _validationError.value = null
                val saved = repository.logWater(
                    amountMl = validation.value,
                    timestampMs = timestampEpochMs,
                    zoneId = zoneId
                )
                MealSaveResult(isSuccess = true, entryId = saved.id)
            }
        }
    }

    suspend fun undoLastWaterOnSelectedDate(): String? {
        val latest = repository.getLatestActiveWaterForDate(_selectedDate.value.toString())
            ?: return null
        if (!inFlightDeleteIds.add("water:${latest.id}")) return null
        try {
            if (isTargetPending(PendingDeletionKind.WATER, latest.id)) return null
            val res = repository.markWaterDeleted(latest.id, deletedAt = now())
            if (res.isFailure) return null
            return startPendingUndo(
                kind = PendingDeletionKind.WATER,
                targetId = latest.id,
                label = "${latest.amountMl}",
                amountMl = latest.amountMl
            )
        } finally {
            inFlightDeleteIds.remove("water:${latest.id}")
        }
    }

    suspend fun undoPendingDeletion(token: String): Boolean {
        val record = pendingRecords.remove(token) ?: return false
        record.timerJob.cancel()
        if (_activeUndoBanner.value?.token == token) {
            _activeUndoBanner.value = null
        }
        val restoreRes = when (record.banner.kind) {
            PendingDeletionKind.MEAL -> repository.restoreMeal(record.banner.targetId)
            PendingDeletionKind.WATER -> repository.restoreWater(record.banner.targetId)
            PendingDeletionKind.CUSTOM_FOOD -> repository.restoreCustomFood(record.banner.targetId)
        }
        return restoreRes.isSuccess
    }

    suspend fun saveDailyGoals(
        kcal: String,
        proteinG: String,
        carbsG: String,
        fatG: String,
        waterAmount: String
    ): MealSaveResult {
        val validation = ValidateEatDiary.validateDailyGoals(
            calorieRaw = kcal,
            proteinRaw = proteinG,
            carbsRaw = carbsG,
            fatRaw = fatG,
            waterRaw = waterAmount,
            unitSystem = unitSystemFlow.value
        )
        return when (validation) {
            is EatDiaryValidationResult.Invalid -> {
                _validationError.value = validation.error
                MealSaveResult(isSuccess = false, error = validation.error)
            }
            is EatDiaryValidationResult.Valid -> {
                val g = validation.value
                _validationError.value = null
                goalsRepository.setDailyNutritionGoals(
                    DailyNutritionGoals(
                        calorieKcal = g.calorieKcal,
                        proteinG = g.proteinG,
                        carbsG = g.carbsG,
                        fatG = g.fatG,
                        waterMl = g.waterMl
                    )
                )
                MealSaveResult(isSuccess = true)
            }
        }
    }

    fun discardDraftPhotos(stagedNewPhotoUris: List<String>) {
        if (stagedNewPhotoUris.isNotEmpty()) {
            photoCleaner.deleteSandboxedPhotos(stagedNewPhotoUris)
        }
    }

    suspend fun lifecycleStateOf(mealId: String): MealLifecycleState {
        if (isTargetPending(PendingDeletionKind.MEAL, mealId)) {
            return MealLifecycleState.PENDING_DELETE_UNDO
        }
        val entry = repository.getMealById(mealId) ?: return MealLifecycleState.TOMBSTONED
        return if (entry.deletedAt == null) MealLifecycleState.ACTIVE else MealLifecycleState.TOMBSTONED
    }

    // --- Non-suspending UI action wrappers ---

    fun onDeleteMeal(entryId: String) {
        if (!inFlightDeleteIds.add("meal:$entryId")) return
        scope.launch { deleteMealLocked(entryId) }
    }

    fun onQuickWater(amountMl: Int) {
        scope.launch { logQuickWater(amountMl) }
    }

    fun onUndoLastWater() {
        scope.launch { undoLastWaterOnSelectedDate() }
    }

    fun onUndoPendingDeletion(token: String) {
        scope.launch { undoPendingDeletion(token) }
    }

    private fun startPendingUndo(
        kind: PendingDeletionKind,
        targetId: String,
        label: String,
        photoUrls: List<String> = emptyList(),
        amountMl: Int? = null
    ): String {
        val token = UUID.randomUUID().toString()
        val banner = PendingUndoDeletion(
            token = token,
            kind = kind,
            targetId = targetId,
            label = label,
            photoUrls = photoUrls,
            amountMl = amountMl
        )
        _activeUndoBanner.value = banner
        val job = scope.launch {
            timerDelay(undoWindowMs)
            val finalized = pendingRecords.remove(token) ?: return@launch
            if (_activeUndoBanner.value?.token == token) {
                _activeUndoBanner.value = null
            }
            if (finalized.banner.kind == PendingDeletionKind.MEAL && finalized.banner.photoUrls.isNotEmpty()) {
                photoCleaner.deleteSandboxedPhotos(finalized.banner.photoUrls)
            }
        }
        pendingRecords[token] = PendingRecord(banner, job)
        return token
    }

    private fun isTargetPending(kind: PendingDeletionKind, targetId: String): Boolean =
        pendingRecords.values.any { it.banner.kind == kind && it.banner.targetId == targetId }

    private fun currentToday(): LocalDate =
        Instant.ofEpochMilli(now()).atZone(zoneId).toLocalDate()

    private fun formatTwoDp(value: Double): String =
        BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toPlainString()

    private fun roundKcal(value: Double): Int =
        BigDecimal.valueOf(value).setScale(0, RoundingMode.HALF_UP).toInt()

    private fun round2(value: Double): Double =
        BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toDouble()

    companion object {
        const val UNDO_WINDOW_MS = 5_000L
        const val ONLINE_SEARCH_DEBOUNCE_MS = 350L
        const val MIN_ONLINE_QUERY_LENGTH = 2
    }
}

class EatDiaryViewModelFactory(
    private val repository: EatDiaryRepository,
    private val goalsRepository: GoalsRepository,
    private val activeProfileProvider: ActiveProfileProvider,
    private val unitSystemFlow: StateFlow<UnitSystem>,
    private val photoCleaner: MealPhotoCleaner,
    private val initialDate: LocalDate? = null
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(EatDiaryViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return EatDiaryViewModel(
                repository = repository,
                goalsRepository = goalsRepository,
                activeProfileProvider = activeProfileProvider,
                unitSystemFlow = unitSystemFlow,
                photoCleaner = photoCleaner,
                initialDate = initialDate
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
