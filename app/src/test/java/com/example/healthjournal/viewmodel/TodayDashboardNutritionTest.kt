package com.example.healthjournal.viewmodel

import com.example.healthjournal.data.DailyNutritionGoals
import com.example.healthjournal.data.EatDiaryRepository
import com.example.healthjournal.data.FakeActiveProfileProvider
import com.example.healthjournal.data.GoalsRepository
import com.example.healthjournal.data.JournalRepository
import com.example.healthjournal.data.PresetRepository
import com.example.healthjournal.data.WorkoutRepository
import com.example.healthjournal.data.BodyMeasurementRepository
import com.example.healthjournal.data.local.BodyMeasurementEntry
import com.example.healthjournal.data.local.FakeFoodCatalogDao
import com.example.healthjournal.data.local.FakeFoodPortionMemoryDao
import com.example.healthjournal.data.local.FakeMealLogDao
import com.example.healthjournal.data.local.FakeWaterLogDao
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.UnitConverter
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.data.local.WorkoutPreset
import com.example.healthjournal.data.local.WorkoutSession
import com.example.healthjournal.domain.MealSlot
import com.example.healthjournal.domain.ValidatedQuickAdd
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class TodayDashboardNutritionTest {

    private val testDispatcher = StandardTestDispatcher()
    private val zoneId = ZoneOffset.UTC
    private val fixedToday = LocalDate.of(2026, 11, 30)
    private var clockMillis = fixedToday.atTime(10, 0).atZone(zoneId).toInstant().toEpochMilli()

    private val vitalsFlow = MutableStateFlow<List<JournalEntry>>(emptyList())
    private val allEntriesFlow = MutableStateFlow<List<JournalEntry>>(emptyList())
    private val sessionsFlow = MutableStateFlow<List<WorkoutSession>>(emptyList())
    private val measurementsFlow = MutableStateFlow<List<BodyMeasurementEntry>>(emptyList())
    private val weeklyTargetFlow = MutableStateFlow(GoalsRepository.DEFAULT_WORKOUT_WEEKLY_TARGET)
    private val dailyGoalsFlow = MutableStateFlow(DailyNutritionGoals())
    private val presetsFlow = MutableStateFlow<List<WorkoutPreset>>(emptyList())
    private val unitSystemFlow = MutableStateFlow(UnitSystem.METRIC)

    private val activeProfile = FakeActiveProfileProvider(SELF_PROFILE_ID)
    private val foodDao = FakeFoodCatalogDao()
    private val mealDao = FakeMealLogDao()
    private val waterDao = FakeWaterLogDao()
    private val portionMemoryDao = FakeFoodPortionMemoryDao()

    private val journalRepository: JournalRepository = mockk(relaxed = true)
    private val workoutRepository: WorkoutRepository = mockk(relaxed = true)
    private val measurementRepository: BodyMeasurementRepository = mockk(relaxed = true)
    private val goalsRepository: GoalsRepository = mockk(relaxed = true)
    private val presetRepository: PresetRepository = mockk(relaxed = true)

    private lateinit var eatDiaryRepository: EatDiaryRepository

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        every { journalRepository.vitalsEntries } returns vitalsFlow
        every { journalRepository.allEntries } returns allEntriesFlow
        every { workoutRepository.completedSessions } returns sessionsFlow
        every { measurementRepository.allEntries } returns measurementsFlow
        every { goalsRepository.workoutWeeklyTarget } returns weeklyTargetFlow
        every { goalsRepository.dailyNutritionGoals } returns dailyGoalsFlow
        every { presetRepository.presets } returns presetsFlow

        eatDiaryRepository = EatDiaryRepository(
            foodCatalogDao = foodDao,
            mealLogDao = mealDao,
            waterLogDao = waterDao,
            portionMemoryDao = portionMemoryDao,
            activeProfile = activeProfile,
            now = { clockMillis }
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(): TodayDashboardViewModel = TodayDashboardViewModel(
        journalRepository = journalRepository,
        workoutRepository = workoutRepository,
        measurementRepository = measurementRepository,
        goalsRepository = goalsRepository,
        presetRepository = presetRepository,
        activeProfileProvider = activeProfile,
        unitSystemFlow = unitSystemFlow,
        zoneIdProvider = { zoneId },
        nowMillisProvider = { clockMillis },
        eatDiaryRepository = eatDiaryRepository
    )

    @Test
    fun `nutrition card defaults to empty state and default targets when nothing logged today`() = runTest {
        val vm = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect() }
        advanceUntilIdle()

        val card = vm.uiState.value.nutritionCard
        assertTrue(card.isEmptyState)
        assertEquals(0, card.consumedKcal)
        assertEquals(GoalsRepository.DEFAULT_CALORIES_DAILY_TARGET_KCAL, card.targetKcal)
        assertEquals(0, card.consumedWaterMl)
        assertEquals(GoalsRepository.DEFAULT_WATER_DAILY_TARGET_ML, card.targetWaterMl)
    }

    @Test
    fun `nutrition card aggregates today meals and water with custom goals`() = runTest {
        val vm = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect() }

        dailyGoalsFlow.value = DailyNutritionGoals(
            calorieKcal = 2400,
            proteinG = 160.0,
            carbsG = 260.0,
            fatG = 80.0,
            waterMl = 2500
        )
        eatDiaryRepository.logQuickAddMeal(
            slot = MealSlot.BREAKFAST,
            quickAdd = ValidatedQuickAdd("Omelette", 420, 32.0, 4.0, 28.0, photoCount = 0),
            timestampMs = clockMillis,
            zoneId = zoneId
        )
        eatDiaryRepository.logWater(amountMl = 300, timestampMs = clockMillis, zoneId = zoneId)
        advanceUntilIdle()

        val card = vm.uiState.value.nutritionCard
        assertFalse(card.isEmptyState)
        assertEquals(420, card.consumedKcal)
        assertEquals(2400, card.targetKcal)
        assertEquals(32.0, card.consumedProteinG, 0.01)
        assertEquals(4.0, card.consumedCarbsG, 0.01)
        assertEquals(28.0, card.consumedFatG, 0.01)
        assertEquals(300, card.consumedWaterMl)
        assertEquals(2500, card.targetWaterMl)
    }

    @Test
    fun `water-only today clears empty state on nutrition card`() = runTest {
        val vm = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect() }

        eatDiaryRepository.logWater(amountMl = 250, timestampMs = clockMillis, zoneId = zoneId)
        advanceUntilIdle()

        val card = vm.uiState.value.nutritionCard
        assertFalse(card.isEmptyState)
        assertEquals(0, card.consumedKcal)
        assertEquals(250, card.consumedWaterMl)
    }

    @Test
    fun `logQuickWaterToday adds 250 ml in metric and 8 fl oz in imperial`() = runTest {
        val vm = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect() }
        advanceUntilIdle()

        vm.logQuickWaterToday()
        advanceUntilIdle()
        assertEquals(250, vm.uiState.value.nutritionCard.consumedWaterMl)

        unitSystemFlow.value = UnitSystem.IMPERIAL
        advanceUntilIdle()
        vm.logQuickWaterToday()
        advanceUntilIdle()
        val expected = 250 + UnitConverter.flOzToMl(8.0)
        assertEquals(expected, vm.uiState.value.nutritionCard.consumedWaterMl)
    }

    @Test
    fun `recent activity classifies consolidated nutrition entry and enforces 5-item cap`() = runTest {
        val vm = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect() }

        val dateStr = "2026-11-30"
        val nutritionId = EatDiaryRepository.nutritionEntryId(SELF_PROFILE_ID, dateStr)
        allEntriesFlow.value = listOf(
            JournalEntry(
                entry_id = nutritionId,
                timestamp = clockMillis,
                description = "Nutrition: 650 kcal (P 40g · C 70g · F 20g) · 2 meals"
            )
        ) + (1..6).map { idx ->
            JournalEntry(
                entry_id = "j_$idx",
                timestamp = clockMillis - idx * 60_000L,
                description = "Note $idx"
            )
        }
        advanceUntilIdle()

        val activity = vm.uiState.value.recentActivity
        assertEquals(5, activity.size)
        val first = activity.first()
        assertEquals(TodayActivityCategory.NUTRITION, first.category)
        assertEquals(dateStr, first.nutritionDate)
    }

    @Test
    fun `currentMealSlot maps wall-clock time-of-day windows accurately`() = runTest {
        val vm = createViewModel()

        fun atHourMinute(hour: Int, minute: Int) {
            clockMillis = fixedToday.atTime(hour, minute).atZone(zoneId).toInstant().toEpochMilli()
        }

        atHourMinute(5, 0)
        assertEquals(MealSlot.BREAKFAST, vm.currentMealSlot())
        atHourMinute(10, 59)
        assertEquals(MealSlot.BREAKFAST, vm.currentMealSlot())

        atHourMinute(11, 0)
        assertEquals(MealSlot.LUNCH, vm.currentMealSlot())
        atHourMinute(15, 59)
        assertEquals(MealSlot.LUNCH, vm.currentMealSlot())

        atHourMinute(16, 0)
        assertEquals(MealSlot.DINNER, vm.currentMealSlot())
        atHourMinute(20, 59)
        assertEquals(MealSlot.DINNER, vm.currentMealSlot())

        atHourMinute(21, 0)
        assertEquals(MealSlot.SNACK, vm.currentMealSlot())
        atHourMinute(23, 59)
        assertEquals(MealSlot.SNACK, vm.currentMealSlot())
        atHourMinute(0, 0)
        assertEquals(MealSlot.SNACK, vm.currentMealSlot())
        atHourMinute(4, 59)
        assertEquals(MealSlot.SNACK, vm.currentMealSlot())
    }
}
