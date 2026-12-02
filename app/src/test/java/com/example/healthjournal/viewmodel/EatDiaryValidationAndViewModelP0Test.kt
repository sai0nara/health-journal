package com.example.healthjournal.viewmodel

import com.example.healthjournal.data.EatDiaryRepository
import com.example.healthjournal.data.FakeActiveProfileProvider
import com.example.healthjournal.data.GoalsRepository
import com.example.healthjournal.data.local.BuiltInFoodCatalog
import com.example.healthjournal.data.local.FakeFoodCatalogDao
import com.example.healthjournal.data.local.FakeFoodPortionMemoryDao
import com.example.healthjournal.data.local.FakeGoalDao
import com.example.healthjournal.data.local.FakeMealLogDao
import com.example.healthjournal.data.local.FakeWaterLogDao
import com.example.healthjournal.data.local.FoodCatalogItem
import com.example.healthjournal.data.local.MealLogEntry
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.domain.EatDiaryError
import com.example.healthjournal.domain.MealSlot
import com.example.healthjournal.domain.PortionUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Isolated JVM test harness wiring the real [EatDiaryViewModel], [EatDiaryRepository],
 * and [GoalsRepository] over in-memory fake DAOs on the test scheduler.
 */
class EatDiaryJvmHarness(
    dispatcher: TestDispatcher,
    initialUnitSystem: UnitSystem = UnitSystem.METRIC,
    initialProfileId: String = SELF_PROFILE_ID
) {
    val todayBaseMs: Long = 1_795_737_600_000L // 2026-11-27T00:00:00Z
    val nowMs: Long = todayBaseMs + 43_200_000L // 2026-11-27T12:00:00Z
    val yesterdayNoonMs: Long = nowMs - 86_400_000L // 2026-11-26T12:00:00Z

    private var clockMs: Long = nowMs
    val deletedPhotoPaths = mutableSetOf<String>()

    private val foodDao = FakeFoodCatalogDao().apply {
        runBlocking { insertAll(BuiltInFoodCatalog.ITEMS) }
    }
    private val mealDao = FakeMealLogDao()
    private val waterDao = FakeWaterLogDao()
    private val portionDao = FakeFoodPortionMemoryDao()
    private val goalDao = FakeGoalDao()
    private val activeProfile = FakeActiveProfileProvider(initialProfileId)
    private val unitSystemFlow = MutableStateFlow(initialUnitSystem)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val repository = EatDiaryRepository(
        foodCatalogDao = foodDao,
        mealLogDao = mealDao,
        waterLogDao = waterDao,
        portionMemoryDao = portionDao,
        activeProfile = activeProfile,
        now = { clockMs }
    )
    private val realGoalsRepo = GoalsRepository(goalDao, activeProfile)
    private val cleaner = object : MealPhotoCleaner {
        override fun deleteSandboxedPhotos(photoUrls: List<String>) {
            deletedPhotoPaths.addAll(photoUrls)
        }
    }

    val viewModel = EatDiaryViewModel(
        repository = repository,
        goalsRepository = realGoalsRepo,
        activeProfileProvider = activeProfile,
        unitSystemFlow = unitSystemFlow,
        photoCleaner = cleaner,
        now = { clockMs },
        zoneId = ZoneOffset.UTC,
        timerDelay = { delay(it) },
        initialDate = LocalDate.of(2026, 11, 27),
        coroutineScopeOverride = scope
    )

    val catalogRepo = CatalogInspector(foodDao)
    val mealRepo = MealInspector(mealDao, viewModel)
    val waterRepo = WaterInspector(waterDao)
    val goalsRepo = GoalsInspector(realGoalsRepo)

    fun setUnitSystem(unitSystem: UnitSystem) {
        unitSystemFlow.value = unitSystem
    }

    fun advanceClockMs(deltaMs: Long) {
        clockMs += deltaMs
    }

    class CatalogInspector(private val dao: FakeFoodCatalogDao) {
        suspend fun findByName(name: String): FoodCatalogItem? =
            dao.searchActiveFoods(name).firstOrNull { it.name == name }

        suspend fun findById(id: String): FoodCatalogItem? = dao.getById(id)

        suspend fun countAll(): Int = dao.countAll()
    }

    class MealInspector(
        private val dao: FakeMealLogDao,
        private val viewModel: EatDiaryViewModel
    ) {
        suspend fun countActive(profileId: String): Int =
            dao.getAllForProfile(profileId).count { it.deletedAt == null }

        suspend fun entriesOnTimestamp(timestampMs: Long, profileId: String = SELF_PROFILE_ID): List<MealLogEntry> =
            dao.getAllForProfile(profileId).filter { it.timestamp == timestampMs && it.deletedAt == null }

        suspend fun findById(entryId: String, profileId: String = SELF_PROFILE_ID): MealLogEntry? =
            dao.getById(profileId, entryId)

        suspend fun stateOf(entryId: String): MealLifecycleState =
            viewModel.lifecycleStateOf(entryId)
    }

    class WaterInspector(private val dao: FakeWaterLogDao) {
        suspend fun activeAmountsMl(profileId: String): List<Int> =
            dao.getAllForProfile(profileId)
                .filter { it.deletedAt == null }
                .sortedWith(compareBy<com.example.healthjournal.data.local.WaterLogEntry> { it.timestamp }.thenBy { it.createdAt })
                .map { it.amountMl }

        suspend fun tombstonedCount(profileId: String): Int =
            dao.getAllForProfile(profileId).count { it.deletedAt != null }
    }

    class GoalsInspector(private val repo: GoalsRepository) {
        suspend fun getCalorieGoal(profileId: String): Int =
            repo.getDailyNutritionGoals(profileId).calorieKcal

        suspend fun getProteinGoal(profileId: String): Double =
            repo.getDailyNutritionGoals(profileId).proteinG

        suspend fun getCarbsGoal(profileId: String): Double =
            repo.getDailyNutritionGoals(profileId).carbsG

        suspend fun getWaterGoalMl(profileId: String): Int =
            repo.getDailyNutritionGoals(profileId).waterMl
    }
}

/**
 * TDD Red-Phase JVM Unit & ViewModel P0 Suite for Eat Diary (Primary Area A).
 *
 * Source suite: `qa-artifacts/2026-11-27-eat-diary/test-suite.md`
 * Automates 50 P0 test cases (`TC-017`–`TC-043`, `TC-045`, `TC-052`–`TC-055`,
 * `TC-057`–`TC-058`, `TC-060`–`TC-061`, `TC-065`–`TC-067`, `TC-070`, `TC-072`–`TC-076`,
 * `TC-083`–`TC-087`) + Undo tie-breaking unit verification:
 * - Strict Arrange–Act–Assert (AAA) structure per test.
 * - Multi-layer assertions (UI/ViewModel validation & budget state + persisted repository/tombstone state).
 * - Zero shared mutable state between tests: every `@Test` builds its own isolated `EatDiaryJvmHarness`.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EatDiaryValidationAndViewModelP0Test {

    // =========================================================================
    // Custom Food Catalog Validation & Upper Bounds (`TC-017`–`TC-033` — R1, P1..P7)
    // =========================================================================

    @Test
    fun `TC-017 P0 create custom food at exact upper bounds with null serving persists in My Foods`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val brand100 = "B".repeat(100)

        // Act
        val result = h.viewModel.saveCustomFood(
            name = "LipidMix",
            brand = brand100,
            kcalPer100g = "900.00",
            proteinPer100g = "100.00",
            carbsPer100g = "5.00",
            fatPer100g = "0.00",
            fiberPer100g = "100.00",
            sugarPer100g = "5.00",
            servingLabel = null,
            servingWeightG = null
        )
        advanceUntilIdle()

        // Assert (UI state + persisted catalog state)
        assertTrue(result.isSuccess)
        assertNull(h.viewModel.uiState.value.validationError)
        val saved = h.catalogRepo.findByName("LipidMix")
        assertNotNull(saved)
        assertEquals(brand100, saved!!.brand)
        assertEquals(900.00, saved.kcalPer100g, 0.0001)
        assertEquals(100.00, saved.proteinPer100g, 0.0001)
        assertEquals(5.00, saved.carbsPer100g, 0.0001)
        assertEquals(0.00, saved.fatPer100g, 0.0001)
        assertEquals(100.00, saved.fiberPer100g!!, 0.0001)
        assertEquals(5.00, saved.sugarPer100g!!, 0.0001)
        assertNull(saved.defaultServingWeightG)
    }

    @Test
    fun `TC-018 P0 reject custom food with whitespace-only name`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val initialCount = h.catalogRepo.countAll()

        // Act
        val result = h.viewModel.saveCustomFood(
            name = "   ",
            kcalPer100g = "100.00",
            proteinPer100g = "10.00",
            carbsPer100g = "10.00",
            fatPer100g = "2.00"
        )
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.NAME_REQUIRED_OR_TOO_LONG, h.viewModel.uiState.value.validationError)
        assertEquals(initialCount, h.catalogRepo.countAll())
    }

    @Test
    fun `TC-019 P0 reject custom food with 201-character trimmed name`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val initialCount = h.catalogRepo.countAll()

        // Act
        val result = h.viewModel.saveCustomFood(
            name = "A".repeat(201),
            kcalPer100g = "100.00",
            proteinPer100g = "10.00",
            carbsPer100g = "10.00",
            fatPer100g = "2.00"
        )
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.NAME_REQUIRED_OR_TOO_LONG, h.viewModel.uiState.value.validationError)
        assertEquals(initialCount, h.catalogRepo.countAll())
    }

    @Test
    fun `TC-020 P0 reject custom food with 101-character brand`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val initialCount = h.catalogRepo.countAll()

        // Act
        val result = h.viewModel.saveCustomFood(
            name = "Yogurt",
            brand = "B".repeat(101),
            kcalPer100g = "60.00",
            proteinPer100g = "5.00",
            carbsPer100g = "4.00",
            fatPer100g = "2.00"
        )
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.LABEL_TOO_LONG, h.viewModel.uiState.value.validationError)
        assertEquals(initialCount, h.catalogRepo.countAll())
    }

    @Test
    fun `TC-021 P0 reject custom food when defaultServingLabel is set without defaultServingWeightG`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val initialCount = h.catalogRepo.countAll()

        // Act
        val result = h.viewModel.saveCustomFood(
            name = "Milk",
            kcalPer100g = "50.00",
            proteinPer100g = "3.40",
            carbsPer100g = "4.80",
            fatPer100g = "2.00",
            servingLabel = "cup",
            servingWeightG = ""
        )
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.SERVING_WEIGHT_REQUIRED_FOR_LABEL, h.viewModel.uiState.value.validationError)
        assertEquals(initialCount, h.catalogRepo.countAll())
    }

    @Test
    fun `TC-022 P0 reject custom food with kcalPer100g -0_01 below lower bound`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val initialCount = h.catalogRepo.countAll()

        // Act
        val result = h.viewModel.saveCustomFood(
            name = "Test",
            kcalPer100g = "-0.01",
            proteinPer100g = "0.00",
            carbsPer100g = "0.00",
            fatPer100g = "0.00"
        )
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.KCAL_PER_100G_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(initialCount, h.catalogRepo.countAll())
    }

    @Test
    fun `TC-023 P0 reject custom food with kcalPer100g 900_01 above upper bound`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val initialCount = h.catalogRepo.countAll()

        // Act
        val result = h.viewModel.saveCustomFood(
            name = "Test",
            kcalPer100g = "900.01",
            proteinPer100g = "0.00",
            carbsPer100g = "0.00",
            fatPer100g = "100.00"
        )
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.KCAL_PER_100G_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(initialCount, h.catalogRepo.countAll())
    }

    @Test
    fun `TC-024 P0 reject custom food with malformed kcalPer100g 12_3_4`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val initialCount = h.catalogRepo.countAll()

        // Act
        val result = h.viewModel.saveCustomFood(
            name = "Test",
            kcalPer100g = "12.3.4",
            proteinPer100g = "1.00",
            carbsPer100g = "1.00",
            fatPer100g = "1.00"
        )
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.INVALID_DECIMAL_FORMAT, h.viewModel.uiState.value.validationError)
        assertEquals(initialCount, h.catalogRepo.countAll())
    }

    @Test
    fun `TC-025 P0 reject custom food with negative proteinPer100g -0_01`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val initialCount = h.catalogRepo.countAll()

        // Act
        val result = h.viewModel.saveCustomFood(
            name = "Test",
            kcalPer100g = "100.00",
            proteinPer100g = "-0.01",
            carbsPer100g = "10.00",
            fatPer100g = "5.00"
        )
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.MACRO_PER_100G_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(initialCount, h.catalogRepo.countAll())
    }

    @Test
    fun `TC-026 P0 reject custom food with carbsPer100g 100_01 above upper bound`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val initialCount = h.catalogRepo.countAll()

        // Act
        val result = h.viewModel.saveCustomFood(
            name = "Test",
            kcalPer100g = "400.00",
            proteinPer100g = "0.00",
            carbsPer100g = "100.01",
            fatPer100g = "0.00"
        )
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.MACRO_PER_100G_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(initialCount, h.catalogRepo.countAll())
    }

    @Test
    fun `TC-027 P0 reject custom food when macro sum P plus C plus F equals 105_01 g`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val initialCount = h.catalogRepo.countAll()

        // Act
        val result = h.viewModel.saveCustomFood(
            name = "Test",
            kcalPer100g = "545.00",
            proteinPer100g = "40.00",
            carbsPer100g = "40.00",
            fatPer100g = "25.01"
        )
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.MACRO_SUM_EXCEEDS_105G, h.viewModel.uiState.value.validationError)
        assertEquals(initialCount, h.catalogRepo.countAll())
    }

    @Test
    fun `TC-028 P0 reject custom food with fiberPer100g -0_01`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val initialCount = h.catalogRepo.countAll()

        // Act
        val result = h.viewModel.saveCustomFood(
            name = "Test",
            kcalPer100g = "100.00",
            proteinPer100g = "5.00",
            carbsPer100g = "10.00",
            fatPer100g = "2.00",
            fiberPer100g = "-0.01"
        )
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.SUB_MACRO_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(initialCount, h.catalogRepo.countAll())
    }

    @Test
    fun `TC-029 P0 reject custom food with fiberPer100g 100_01`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val initialCount = h.catalogRepo.countAll()

        // Act
        val result = h.viewModel.saveCustomFood(
            name = "Test",
            kcalPer100g = "100.00",
            proteinPer100g = "5.00",
            carbsPer100g = "10.00",
            fatPer100g = "2.00",
            fiberPer100g = "100.01"
        )
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.SUB_MACRO_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(initialCount, h.catalogRepo.countAll())
    }

    @Test
    fun `TC-030 P0 reject custom food when sugarPer100g 5_01 exceeds carbsPer100g 5_00`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val initialCount = h.catalogRepo.countAll()

        // Act
        val result = h.viewModel.saveCustomFood(
            name = "Test",
            kcalPer100g = "100.00",
            proteinPer100g = "5.00",
            carbsPer100g = "5.00",
            fatPer100g = "2.00",
            sugarPer100g = "5.01"
        )
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.SUGAR_EXCEEDS_CARBS, h.viewModel.uiState.value.validationError)
        assertEquals(initialCount, h.catalogRepo.countAll())
    }

    @Test
    fun `TC-031 P0 reject custom food with defaultServingWeightG 0_00`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val initialCount = h.catalogRepo.countAll()

        // Act
        val result = h.viewModel.saveCustomFood(
            name = "Test",
            kcalPer100g = "100.00",
            proteinPer100g = "5.00",
            carbsPer100g = "5.00",
            fatPer100g = "2.00",
            servingWeightG = "0.00"
        )
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.SERVING_WEIGHT_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(initialCount, h.catalogRepo.countAll())
    }

    @Test
    fun `TC-032 P0 reject custom food with defaultServingWeightG -0_01`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val initialCount = h.catalogRepo.countAll()

        // Act
        val result = h.viewModel.saveCustomFood(
            name = "Test",
            kcalPer100g = "100.00",
            proteinPer100g = "5.00",
            carbsPer100g = "5.00",
            fatPer100g = "2.00",
            servingWeightG = "-0.01"
        )
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.SERVING_WEIGHT_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(initialCount, h.catalogRepo.countAll())
    }

    @Test
    fun `TC-033 P0 reject custom food with defaultServingWeightG 5000_01`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val initialCount = h.catalogRepo.countAll()

        // Act
        val result = h.viewModel.saveCustomFood(
            name = "Test",
            kcalPer100g = "100.00",
            proteinPer100g = "5.00",
            carbsPer100g = "5.00",
            fatPer100g = "2.00",
            servingWeightG = "5000.01"
        )
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.SERVING_WEIGHT_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(initialCount, h.catalogRepo.countAll())
    }

    // =========================================================================
    // Portion Weight, Imperial/Serving Caps & Quick-Add Validation (`TC-034`–`TC-043`, `TC-045`)
    // =========================================================================

    @Test
    fun `TC-034 P0 reject catalog meal log when portionWeight is 0_00 g illegal T8`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))

        // Act
        val result = h.viewModel.logCatalogMeal(foodId = "seeded_oats", slot = MealSlot.BREAKFAST, quantity = "0.00", unit = PortionUnit.GRAMS)
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.PORTION_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(0, h.mealRepo.countActive(SELF_PROFILE_ID))
    }

    @Test
    fun `TC-035 P0 reject catalog meal log when portionWeight is -0_01 g illegal T8`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))

        // Act
        val result = h.viewModel.logCatalogMeal(foodId = "seeded_oats", slot = MealSlot.BREAKFAST, quantity = "-0.01", unit = PortionUnit.GRAMS)
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.PORTION_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(0, h.mealRepo.countActive(SELF_PROFILE_ID))
    }

    @Test
    fun `TC-036 P0 reject catalog meal log when portionWeight is 5000_01 g illegal T8`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))

        // Act
        val result = h.viewModel.logCatalogMeal(foodId = "seeded_oats", slot = MealSlot.BREAKFAST, quantity = "5000.01", unit = PortionUnit.GRAMS)
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.PORTION_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(0, h.mealRepo.countActive(SELF_PROFILE_ID))
    }

    @Test
    fun `TC-037 P0 reject Imperial meal log when 176_37 oz exceeds 5000_00 g canonical cap`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler), initialUnitSystem = UnitSystem.IMPERIAL)

        // Act: 176.37 * 28.349523125 = 5000.00539 g > 5000.00 g
        val result = h.viewModel.logCatalogMeal(foodId = "seeded_oats", slot = MealSlot.LUNCH, quantity = "176.37", unit = PortionUnit.OUNCES)
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.PORTION_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(0, h.mealRepo.countActive(SELF_PROFILE_ID))
    }

    @Test
    fun `TC-038 P0 reject Serving meal log when 2_00 times 2500_01 g exceeds 5000_00 g cap`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        h.viewModel.saveCustomFood(
            name = "BulkGainer",
            kcalPer100g = "350.00",
            proteinPer100g = "20.00",
            carbsPer100g = "60.00",
            fatPer100g = "4.00",
            servingLabel = "jug",
            servingWeightG = "2500.01"
        )
        advanceUntilIdle()
        val food = h.catalogRepo.findByName("BulkGainer")!!

        // Act: 2.00 * 2500.01 = 5000.02 g > 5000.00 g
        val result = h.viewModel.logCatalogMeal(foodId = food.id, slot = MealSlot.DINNER, quantity = "2.00", unit = PortionUnit.SERVING)
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.PORTION_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(0, h.mealRepo.countActive(SELF_PROFILE_ID))
    }

    @Test
    fun `TC-039 P0 reject Quick-Add meal when kcal is -1 illegal T8`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))

        // Act
        val result = h.viewModel.logQuickAddMeal(slot = MealSlot.SNACK, title = "Snack", kcal = "-1")
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.QUICK_KCAL_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(0, h.mealRepo.countActive(SELF_PROFILE_ID))
    }

    @Test
    fun `TC-040 P0 reject Quick-Add meal when kcal is 10001 illegal T8`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))

        // Act
        val result = h.viewModel.logQuickAddMeal(slot = MealSlot.SNACK, title = "Snack", kcal = "10001")
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.QUICK_KCAL_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(0, h.mealRepo.countActive(SELF_PROFILE_ID))
    }

    @Test
    fun `TC-041 P0 reject Quick-Add meal when kcal is fractional 100_5`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))

        // Act
        val result = h.viewModel.logQuickAddMeal(slot = MealSlot.SNACK, title = "Snack", kcal = "100.5")
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.INTEGER_REQUIRED, h.viewModel.uiState.value.validationError)
        assertEquals(0, h.mealRepo.countActive(SELF_PROFILE_ID))
    }

    @Test
    fun `TC-042 P0 reject Quick-Add meal when optional protein is -0_01 g`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))

        // Act
        val result = h.viewModel.logQuickAddMeal(slot = MealSlot.SNACK, title = "Snack", kcal = "200", proteinG = "-0.01")
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.QUICK_MACRO_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(0, h.mealRepo.countActive(SELF_PROFILE_ID))
    }

    @Test
    fun `TC-043 P0 reject Quick-Add meal when optional carbs is 2000_01 g`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))

        // Act
        val result = h.viewModel.logQuickAddMeal(slot = MealSlot.SNACK, title = "Snack", kcal = "8000", carbsG = "2000.01")
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.QUICK_MACRO_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(0, h.mealRepo.countActive(SELF_PROFILE_ID))
    }

    @Test
    fun `TC-045 P0 reject pre-epoch timestamp epochMs -1`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))

        // Act
        val result = h.viewModel.logCatalogMeal(
            foodId = "seeded_oats",
            slot = MealSlot.BREAKFAST,
            quantity = "100.00",
            unit = PortionUnit.GRAMS,
            timestampEpochMs = -1L
        )
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.TIMESTAMP_BEFORE_EPOCH, h.viewModel.uiState.value.validationError)
        assertEquals(0, h.mealRepo.countActive(SELF_PROFILE_ID))
    }

    // =========================================================================
    // Daily Budget Ring Cap & Per-Profile Goals (`TC-052`–`TC-055`, `TC-057`–`TC-058`, `TC-060`–`TC-061`)
    // =========================================================================

    @Test
    fun `TC-052 P0 verify fresh profile defaults R5-C1 and save minimum valid goals R5-C4`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        h.viewModel.logQuickAddMeal(slot = MealSlot.LUNCH, title = "Bowl", kcal = "1500")
        advanceUntilIdle()
        assertEquals(2000, h.viewModel.uiState.value.targetKcal)
        assertEquals(500, h.viewModel.uiState.value.remainingKcal)
        assertEquals(0.75f, h.viewModel.uiState.value.calorieRingFill, 0.001f)

        // Act
        val result = h.viewModel.saveDailyGoals(
            kcal = "1",
            proteinG = "0.01",
            carbsG = "0.01",
            fatG = "0.01",
            waterAmount = "1"
        )
        advanceUntilIdle()

        // Assert (UI state + persisted GoalsRepository state)
        assertTrue(result.isSuccess)
        assertEquals(1499, h.viewModel.uiState.value.overTargetKcal)
        assertEquals(1.0f, h.viewModel.uiState.value.calorieRingFill, 0.0001f)
        assertEquals(1, h.goalsRepo.getCalorieGoal(SELF_PROFILE_ID))
        assertEquals(0.01, h.goalsRepo.getProteinGoal(SELF_PROFILE_ID), 0.0001)
        assertEquals(1, h.goalsRepo.getWaterGoalMl(SELF_PROFILE_ID))
    }

    @Test
    fun `TC-053 P0 verify over-default ring cap R5-C3 and save upper valid goals 15000 kcal and 507_21 fl oz`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        h.viewModel.logQuickAddMeal(slot = MealSlot.DINNER, title = "Dinner", kcal = "2500")
        advanceUntilIdle()
        assertEquals(500, h.viewModel.uiState.value.overTargetKcal)
        assertEquals(1.0f, h.viewModel.uiState.value.calorieRingFill, 0.0001f)

        // Act: Metric upper-adjacent + upper, then Imperial 507.21 fl oz (= 15000 ml)
        assertTrue(h.viewModel.saveDailyGoals("14999", "1999.99", "2000.00", "70.00", "14999").isSuccess)
        advanceUntilIdle()
        assertEquals(12499, h.viewModel.uiState.value.remainingKcal)

        h.setUnitSystem(UnitSystem.IMPERIAL)
        val imperialSave = h.viewModel.saveDailyGoals("15000", "1999.99", "2000.00", "70.00", "507.21")
        advanceUntilIdle()

        // Assert
        assertTrue(imperialSave.isSuccess)
        assertEquals(12500, h.viewModel.uiState.value.remainingKcal)
        assertEquals(15000, h.goalsRepo.getCalorieGoal(SELF_PROFILE_ID))
        assertEquals(1999.99, h.goalsRepo.getProteinGoal(SELF_PROFILE_ID), 0.0001)
        assertEquals(2000.00, h.goalsRepo.getCarbsGoal(SELF_PROFILE_ID), 0.0001)
        assertEquals(15000, h.goalsRepo.getWaterGoalMl(SELF_PROFILE_ID))
    }

    @Test
    fun `TC-054 P0 reject dailyCalorieGoalKcal 0`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))

        // Act
        val result = h.viewModel.saveDailyGoals("0", "120.00", "220.00", "70.00", "2000")
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.GOAL_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(2000, h.goalsRepo.getCalorieGoal(SELF_PROFILE_ID))
    }

    @Test
    fun `TC-055 P0 reject dailyCalorieGoalKcal -1`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))

        // Act
        val result = h.viewModel.saveDailyGoals("-1", "120.00", "220.00", "70.00", "2000")
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.GOAL_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(2000, h.goalsRepo.getCalorieGoal(SELF_PROFILE_ID))
    }

    @Test
    fun `TC-057 P0 reject dailyMacroGoalG 0_00`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))

        // Act
        val result = h.viewModel.saveDailyGoals("2000", "0.00", "220.00", "70.00", "2000")
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.GOAL_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(120.0, h.goalsRepo.getProteinGoal(SELF_PROFILE_ID), 0.0001)
    }

    @Test
    fun `TC-058 P0 reject dailyMacroGoalG -0_01`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))

        // Act
        val result = h.viewModel.saveDailyGoals("2000", "120.00", "-0.01", "70.00", "2000")
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.GOAL_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(220.0, h.goalsRepo.getCarbsGoal(SELF_PROFILE_ID), 0.0001)
    }

    @Test
    fun `TC-060 P0 reject dailyWaterGoal 0 ml`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))

        // Act
        val result = h.viewModel.saveDailyGoals("2000", "120.00", "220.00", "70.00", "0")
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.GOAL_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(2000, h.goalsRepo.getWaterGoalMl(SELF_PROFILE_ID))
    }

    @Test
    fun `TC-061 P0 reject dailyWaterGoal -1 ml`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))

        // Act
        val result = h.viewModel.saveDailyGoals("2000", "120.00", "220.00", "70.00", "-1")
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.GOAL_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(2000, h.goalsRepo.getWaterGoalMl(SELF_PROFILE_ID))
    }

    // =========================================================================
    // Hydration Custom Bounds & Water Undo (`TC-065`–`TC-067`, `TC-070`)
    // =========================================================================

    @Test
    fun `TC-065 P0 log custom water at valid boundaries 1, 4999, 5000 ml and Imperial 169,07 fl oz`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))

        // Act
        assertTrue(h.viewModel.logCustomWater("1").isSuccess)
        assertTrue(h.viewModel.logCustomWater("4999").isSuccess)
        assertTrue(h.viewModel.logCustomWater("5000").isSuccess)
        h.setUnitSystem(UnitSystem.IMPERIAL)
        assertTrue(h.viewModel.logCustomWater("169,07").isSuccess)
        advanceUntilIdle()

        // Assert
        assertEquals(15000, h.viewModel.uiState.value.consumedWaterMl)
        assertEquals(listOf(1, 4999, 5000, 5000), h.waterRepo.activeAmountsMl(SELF_PROFILE_ID))
    }

    @Test
    fun `TC-066 P0 reject custom water entry of 0 ml`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))

        // Act
        val result = h.viewModel.logCustomWater("0")
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.WATER_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(0, h.waterRepo.activeAmountsMl(SELF_PROFILE_ID).size)
    }

    @Test
    fun `TC-067 P0 reject custom water entry of -1 ml`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))

        // Act
        val result = h.viewModel.logCustomWater("-1")
        advanceUntilIdle()

        // Assert
        assertFalse(result.isSuccess)
        assertEquals(EatDiaryError.WATER_OUT_OF_RANGE, h.viewModel.uiState.value.validationError)
        assertEquals(0, h.waterRepo.activeAmountsMl(SELF_PROFILE_ID).size)
    }

    @Test
    fun `TC-070 P0 water Undo last deletes latest entry restores within 5s and tombstones after 5s`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        h.viewModel.logCustomWater("200", timestampEpochMs = h.todayBaseMs + 1_000_000L)
        h.viewModel.logCustomWater("500", timestampEpochMs = h.todayBaseMs + 1_300_000L)
        advanceUntilIdle()
        assertEquals(700, h.viewModel.uiState.value.consumedWaterMl)

        // Act 1: Undo last -> tap Snackbar Undo at 2 s
        val token1 = h.viewModel.undoLastWaterOnSelectedDate()
        advanceTimeBy(2_000L)
        h.viewModel.undoPendingDeletion(token1!!)
        advanceUntilIdle()
        assertEquals(700, h.viewModel.uiState.value.consumedWaterMl)

        // Act 2: Undo last -> wait 5.1 s without Undo
        h.viewModel.undoLastWaterOnSelectedDate()
        advanceTimeBy(5_100L)
        advanceUntilIdle()

        // Assert
        assertEquals(200, h.viewModel.uiState.value.consumedWaterMl)
        assertEquals(listOf(200), h.waterRepo.activeAmountsMl(SELF_PROFILE_ID))
        assertEquals(1, h.waterRepo.tombstonedCount(SELF_PROFILE_ID))
    }

    @Test
    fun `water Undo last breaks equal timestamp ties by descending createdAt`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val sharedTs = h.todayBaseMs + 5_000_000L
        h.viewModel.logCustomWater("200", timestampEpochMs = sharedTs)
        h.advanceClockMs(10L)
        h.viewModel.logCustomWater("350", timestampEpochMs = sharedTs)
        advanceUntilIdle()
        assertEquals(550, h.viewModel.uiState.value.consumedWaterMl)

        // Act
        h.viewModel.undoLastWaterOnSelectedDate()
        advanceTimeBy(5_100L)
        advanceUntilIdle()

        // Assert
        assertEquals(200, h.viewModel.uiState.value.consumedWaterMl)
        assertEquals(listOf(200), h.waterRepo.activeAmountsMl(SELF_PROFILE_ID))
    }

    // =========================================================================
    // Snapshot Integrity & Catalog Soft-Archive Rules (`TC-072`–`TC-076` — T4, R3)
    // =========================================================================

    @Test
    fun `TC-072 P0 editing custom food on Day 2 preserves Day 1 MealLogEntry snapshot including fiber and sugar`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val day1Ms = h.yesterdayNoonMs
        h.viewModel.saveCustomFood(
            name = "Granola",
            kcalPer100g = "400.00",
            proteinPer100g = "10.00",
            carbsPer100g = "60.00",
            fatPer100g = "12.00",
            fiberPer100g = "8.00",
            sugarPer100g = "15.00"
        )
        advanceUntilIdle()
        val granola = h.catalogRepo.findByName("Granola")!!
        h.viewModel.logCatalogMeal(granola.id, MealSlot.BREAKFAST, "100.00", PortionUnit.GRAMS, timestampEpochMs = day1Ms)
        advanceUntilIdle()

        // Act: reject invalid kcal=950, then save valid Day 2 catalog update and log Day 2 meal
        assertFalse(h.viewModel.updateCustomFood(granola.id, kcalPer100g = "950.00").isSuccess)
        assertTrue(
            h.viewModel.updateCustomFood(
                id = granola.id,
                kcalPer100g = "500.00",
                proteinPer100g = "15.00",
                carbsPer100g = "65.00",
                fatPer100g = "20.00",
                fiberPer100g = "12.00",
                sugarPer100g = "20.00"
            ).isSuccess
        )
        h.viewModel.logCatalogMeal(granola.id, MealSlot.BREAKFAST, "100.00", PortionUnit.GRAMS, timestampEpochMs = h.nowMs)
        advanceUntilIdle()

        // Assert
        val day1Entry = h.mealRepo.entriesOnTimestamp(day1Ms).single()
        val day2Entry = h.mealRepo.entriesOnTimestamp(h.nowMs).single()
        assertEquals(400.0, day1Entry.kcal, 0.001)
        assertEquals(8.0, day1Entry.fiberG!!, 0.001)
        assertEquals(15.0, day1Entry.sugarG!!, 0.001)
        assertEquals(500.0, day2Entry.kcal, 0.001)
        assertEquals(12.0, day2Entry.fiberG!!, 0.001)
        assertEquals(20.0, day2Entry.sugarG!!, 0.001)
    }

    @Test
    fun `TC-073 P0 strictly reject edit archive and delete on built-in seeded staples R3-C1`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))

        // Act
        val editResult = h.viewModel.updateCustomFood(id = "seeded_chicken_breast", kcalPer100g = "200.00")
        val deleteResult = h.viewModel.deleteCatalogFood(id = "seeded_chicken_breast")
        advanceUntilIdle()

        // Assert
        assertFalse(editResult.isSuccess)
        assertFalse(deleteResult.isSuccess)
        val seeded = h.catalogRepo.findById("seeded_chicken_breast")!!
        assertFalse(seeded.isArchived)
        assertNull(seeded.deletedAt)
    }

    @Test
    fun `TC-074 P0 delete user custom food and Undo within 5 s restores active item R3-C2`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        h.viewModel.saveCustomFood("Protein Pancake", kcalPer100g = "220.00", proteinPer100g = "25.00", carbsPer100g = "20.00", fatPer100g = "4.00")
        advanceUntilIdle()
        val item = h.catalogRepo.findByName("Protein Pancake")!!

        // Act
        val deleteRes = h.viewModel.deleteCatalogFood(item.id)
        advanceTimeBy(3_000L)
        h.viewModel.undoPendingDeletion(deleteRes.undoToken!!)
        advanceUntilIdle()

        // Assert
        val restored = h.catalogRepo.findById(item.id)!!
        assertFalse(restored.isArchived)
        assertNull(restored.deletedAt)
        assertTrue(h.viewModel.uiState.value.myFoods.any { it.id == item.id })
    }

    @Test
    fun `TC-075 P0 soft-archive referenced custom food after 5 s while keeping historical meal log intact R3-C3`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        h.viewModel.saveCustomFood("Granola", kcalPer100g = "400.00", proteinPer100g = "10.00", carbsPer100g = "60.00", fatPer100g = "12.00")
        advanceUntilIdle()
        val granola = h.catalogRepo.findByName("Granola")!!
        h.viewModel.logCatalogMeal(granola.id, MealSlot.BREAKFAST, "100.00", PortionUnit.GRAMS, timestampEpochMs = h.yesterdayNoonMs)
        advanceUntilIdle()

        // Act
        h.viewModel.deleteCatalogFood(granola.id)
        advanceTimeBy(5_100L)
        advanceUntilIdle()

        // Assert
        val archived = h.catalogRepo.findById(granola.id)!!
        assertTrue(archived.isArchived)
        assertNotNull(archived.deletedAt)
        assertFalse(h.viewModel.uiState.value.myFoods.any { it.id == granola.id })
        val historical = h.mealRepo.entriesOnTimestamp(h.yesterdayNoonMs).single()
        assertEquals("Granola", historical.foodNameSnapshot)
        assertEquals(400.0, historical.kcal, 0.001)
    }

    @Test
    fun `TC-076 P0 soft-archive unreferenced custom food with sync tombstone after 5 s R3-C4`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        h.viewModel.saveCustomFood("NeverLoggedBar", kcalPer100g = "350.00", proteinPer100g = "30.00", carbsPer100g = "35.00", fatPer100g = "10.00")
        advanceUntilIdle()
        val bar = h.catalogRepo.findByName("NeverLoggedBar")!!

        // Act
        h.viewModel.deleteCatalogFood(bar.id)
        advanceTimeBy(5_100L)
        advanceUntilIdle()

        // Assert
        val archived = h.catalogRepo.findById(bar.id)
        assertNotNull(archived)
        assertTrue(archived!!.isArchived)
        assertNotNull(archived.deletedAt)
        assertFalse(h.viewModel.uiState.value.myFoods.any { it.id == bar.id })
    }

    // =========================================================================
    // Illegal Lifecycle Transitions (`TC-083`–`TC-087` — T10..T14 on S2/S3/S4)
    // =========================================================================

    @Test
    fun `TC-083 P0 reject illegal edit of Active meal to 0_00 g or future timestamp T10`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val entryId = h.viewModel.logCatalogMeal("seeded_oats", MealSlot.BREAKFAST, "200.00", PortionUnit.GRAMS).entryId!!
        advanceUntilIdle()

        // Act
        val zeroEdit = h.viewModel.updateMeal(entryId, portionGrams = "0.00", timestampEpochMs = h.nowMs)
        val futureEdit = h.viewModel.updateMeal(entryId, portionGrams = "200.00", timestampEpochMs = h.nowMs + 10_000L)
        advanceUntilIdle()

        // Assert
        assertFalse(zeroEdit.isSuccess)
        assertFalse(futureEdit.isSuccess)
        assertEquals(200.00, h.mealRepo.findById(entryId)!!.portionGrams, 0.001)
    }

    @Test
    fun `TC-084 P0 reject illegal edit on PendingDeleteUndo meal S3 T11`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val entryId = h.viewModel.logCatalogMeal("seeded_oats", MealSlot.BREAKFAST, "100.00", PortionUnit.GRAMS).entryId!!
        h.viewModel.deleteMeal(entryId)
        advanceTimeBy(1_000L)

        // Act
        val editRes = h.viewModel.updateMeal(entryId, portionGrams = "250.00", timestampEpochMs = h.nowMs)
        advanceTimeBy(500L)

        // Assert
        assertFalse(editRes.isSuccess)
        assertEquals(MealLifecycleState.PENDING_DELETE_UNDO, h.mealRepo.stateOf(entryId))
    }

    @Test
    fun `TC-085 P0 reject illegal late Undo after 5 s expiration and photo purge S4 T12`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val entryId = h.viewModel.logQuickAddMeal(MealSlot.LUNCH, "Salad", "350", photoUris = listOf("filesDir/photos/a.jpg")).entryId!!
        val delToken = h.viewModel.deleteMeal(entryId).undoToken!!
        advanceTimeBy(5_500L)
        advanceUntilIdle()

        // Act
        val undoRes = h.viewModel.undoPendingDeletion(delToken)
        advanceUntilIdle()

        // Assert
        assertFalse(undoRes)
        assertEquals(MealLifecycleState.TOMBSTONED, h.mealRepo.stateOf(entryId))
        assertNotNull(h.mealRepo.findById(entryId)!!.deletedAt)
        assertTrue(h.deletedPhotoPaths.contains("filesDir/photos/a.jpg"))
    }

    @Test
    fun `TC-086 P0 reject illegal edit on Tombstoned meal S4 T13`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val entryId = h.viewModel.logQuickAddMeal(MealSlot.LUNCH, "Soup", "250").entryId!!
        h.viewModel.deleteMeal(entryId)
        advanceTimeBy(5_500L)
        advanceUntilIdle()

        // Act
        val editRes = h.viewModel.updateMeal(entryId, portionGrams = "300.00", timestampEpochMs = h.nowMs)
        advanceUntilIdle()

        // Assert
        assertFalse(editRes.isSuccess)
        assertEquals(MealLifecycleState.TOMBSTONED, h.mealRepo.stateOf(entryId))
    }

    @Test
    fun `TC-087 P0 reject duplicate delete on Tombstoned meal idempotently S4 T14`() = runTest {
        // Arrange
        val h = EatDiaryJvmHarness(StandardTestDispatcher(testScheduler))
        val entryId = h.viewModel.logQuickAddMeal(MealSlot.DINNER, "Steak", "600").entryId!!
        h.viewModel.deleteMeal(entryId)
        advanceTimeBy(5_500L)
        advanceUntilIdle()
        val originalDeletedAt = h.mealRepo.findById(entryId)!!.deletedAt!!

        // Act
        val secondDelete = h.viewModel.deleteMeal(entryId)
        advanceUntilIdle()

        // Assert
        assertFalse(secondDelete.isSuccess)
        assertNull(secondDelete.undoToken)
        assertEquals(originalDeletedAt, h.mealRepo.findById(entryId)!!.deletedAt)
    }
}
