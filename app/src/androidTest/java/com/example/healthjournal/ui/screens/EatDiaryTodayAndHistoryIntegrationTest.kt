package com.example.healthjournal.ui.screens

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.healthjournal.data.EatDiaryRepository
import com.example.healthjournal.data.JournalRepository
import com.example.healthjournal.data.local.JournalDatabase
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.domain.MealSlot
import com.example.healthjournal.domain.ValidatedQuickAdd
import com.example.healthjournal.ui.theme.HealthJournalTheme
import com.example.healthjournal.util.FakeActiveProfileProvider
import com.example.healthjournal.util.FakeJournalViewModel
import com.example.healthjournal.viewmodel.TodayDashboardUiState
import com.example.healthjournal.viewmodel.TodayNutritionCardState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class EatDiaryTodayAndHistoryIntegrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var db: JournalDatabase? = null

    @After
    fun tearDown() {
        db?.let { runCatching { it.close() } }
    }

    @Test
    fun mainScreen_nutritionCard_emptyState_showsPromptQuickWaterAndOpensEatDiary() {
        var openedEatDiary = false
        var quickWaterTapped = false

        composeRule.setContent {
            HealthJournalTheme {
                MainScreen(
                    state = TodayDashboardUiState(
                        nutritionCard = TodayNutritionCardState(isEmptyState = true)
                    ),
                    onOpenEatDiary = { openedEatDiary = true },
                    onQuickWaterToday = { quickWaterTapped = true }
                )
            }
        }

        composeRule.onNodeWithTag("overview_nutrition_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("No meals yet • Tap to log").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("overview_nutrition_quick_water_btn").performScrollTo().performClick()
        assertTrue(quickWaterTapped)

        composeRule.onNodeWithTag("overview_nutrition_card").performScrollTo().performClick()
        assertTrue(openedEatDiary)
    }

    @Test
    fun mainScreen_nutritionCard_populatedMetricAndImperial_rendersMacrosAndTriggersQuickWater() {
        val stateFlow = mutableStateOf(
            TodayDashboardUiState(
                unitSystem = UnitSystem.METRIC,
                nutritionCard = TodayNutritionCardState(
                    consumedKcal = 1350,
                    targetKcal = 2000,
                    consumedProteinG = 95.0,
                    consumedCarbsG = 140.0,
                    consumedFatG = 42.0,
                    consumedWaterMl = 750,
                    targetWaterMl = 2000,
                    latestTimestampMillis = System.currentTimeMillis(),
                    isEmptyState = false
                )
            )
        )
        var waterClicks = 0

        composeRule.setContent {
            HealthJournalTheme {
                MainScreen(
                    state = stateFlow.value,
                    onQuickWaterToday = { waterClicks++ }
                )
            }
        }

        composeRule.onNodeWithText("1350 / 2000 kcal", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("750 / 2000 ml", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("P 95 · C 140 · F 42 g", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("+250 ml", substring = true).performScrollTo().performClick()
        assertEquals(1, waterClicks)

        composeRule.runOnUiThread {
            stateFlow.value = stateFlow.value.copy(unitSystem = UnitSystem.IMPERIAL)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("25.4 / 67.6 fl oz", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("+8 fl oz", substring = true).performScrollTo().performClick()
        assertEquals(2, waterClicks)
    }

    @Test
    fun mainScreen_quickLogFab_logMealShortcut_invokesOnLogMeal() {
        var logMealClicked = false

        composeRule.setContent {
            HealthJournalTheme {
                MainScreen(
                    onLogMeal = { logMealClicked = true }
                )
            }
        }

        composeRule.onNodeWithTag("today_quick_log_fab").performClick()
        composeRule.onNodeWithTag("quick_log_bottom_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_log_meal").performClick()

        assertTrue(logMealClicked)
    }

    @Test
    fun moreScreen_eatDiaryRow_invokesOnOpenEatDiary() {
        var openedEatDiary = false

        composeRule.setContent {
            HealthJournalTheme {
                MoreScreen(
                    onOpenSettings = {},
                    onOpenExport = {},
                    onOpenPresets = {},
                    onOpenEatDiary = { openedEatDiary = true }
                )
            }
        }

        composeRule.onNodeWithTag("more_item_eat_diary").performClick()
        assertTrue(openedEatDiary)
    }

    @Test
    fun historyScreen_nutritionTagFilter_displaysConsolidatedDailyEntryAndRemovesOnLastMealDelete() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val database = Room.inMemoryDatabaseBuilder(app, JournalDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        db = database

        val activeProfile = FakeActiveProfileProvider(SELF_PROFILE_ID)
        val journalRepo = JournalRepository(database.journalDao(), activeProfile)
        val today = LocalDate.of(2026, 11, 30)
        val tsMs = today.atTime(12, 30).atZone(ZoneOffset.UTC).toInstant().toEpochMilli()

        val eatDiaryRepo = EatDiaryRepository(
            foodCatalogDao = database.foodCatalogDao(),
            mealLogDao = database.mealLogDao(),
            waterLogDao = database.waterLogDao(),
            portionMemoryDao = database.foodPortionMemoryDao(),
            activeProfile = activeProfile,
            now = { tsMs },
            journalRepository = journalRepo
        )

        val meal = runBlocking {
            journalRepo.insert(
                JournalEntry(
                    entry_id = "regular_walk",
                    timestamp = tsMs - 60_000L,
                    description = "Evening Park Walk",
                    profileId = SELF_PROFILE_ID
                )
            )
            eatDiaryRepo.logQuickAddMeal(
                slot = MealSlot.LUNCH,
                quickAdd = ValidatedQuickAdd("Quinoa Bowl", 480, 22.0, 62.0, 14.0, photoCount = 0),
                timestampMs = tsMs,
                zoneId = ZoneOffset.UTC
            )
        }

        val fakeVm = object : FakeJournalViewModel() {
            fun refreshFromRoom() {
                runBlocking {
                    val tags = selectedTags.value.toList()
                    val queried = journalRepo.searchEntriesWithTags("", tags, isAscending.value).first()
                    allEntries.value = queried
                    tagsByEntry.value = queried.associate { entry ->
                        entry.entry_id to journalRepo.getTagsForEntry(SELF_PROFILE_ID, entry.entry_id)
                    }
                }
            }

            override fun toggleTag(tag: String) {
                super.toggleTag(tag)
                refreshFromRoom()
            }
        }
        fakeVm.refreshFromRoom()

        val clickedEntryIds = mutableListOf<String>()

        composeRule.setContent {
            HealthJournalTheme {
                HistoryScreen(
                    viewModel = fakeVm,
                    onAddEntryClick = {},
                    onEntryClick = { clickedEntryIds += it }
                )
            }
        }

        composeRule.onNodeWithText("Nutrition").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onAllNodesWithText("Evening Park Walk", substring = true).let { nodes ->
            assertEquals(0, nodes.fetchSemanticsNodes().size)
        }
        composeRule.onNodeWithText("Nutrition: 480 kcal", substring = true).assertIsDisplayed().performClick()
        assertEquals(1, clickedEntryIds.size)
        assertEquals(today.toString(), EatDiaryRepository.parseNutritionEntryDate(clickedEntryIds.single()))

        runBlocking {
            eatDiaryRepo.markMealDeleted(meal.id, deletedAt = tsMs + 5_000L)
        }
        composeRule.runOnUiThread {
            fakeVm.refreshFromRoom()
        }
        composeRule.waitForIdle()

        composeRule.onAllNodesWithText("Nutrition: 480 kcal", substring = true).let { nodes ->
            assertEquals(0, nodes.fetchSemanticsNodes().size)
        }
    }
}
