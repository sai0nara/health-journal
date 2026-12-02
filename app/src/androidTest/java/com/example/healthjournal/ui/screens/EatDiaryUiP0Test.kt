package com.example.healthjournal.ui.screens

import androidx.compose.ui.test.junit4.createComposeRule
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.domain.MealSlot
import com.example.healthjournal.pages.AddFoodSheetPage
import com.example.healthjournal.pages.EatDiaryPage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Compose UI + Instrumented Room/Filesystem P0 Suite for Eat Diary (Primary Area A).
 *
 * Source suite: `qa-artifacts/2026-11-27-eat-diary/test-suite.md`
 * Automates 26 P0 test cases (`TC-001`–`TC-014`, `TC-016`, `TC-046`, `TC-071`,
 * `TC-077`–`TC-082`, `TC-088`–`TC-090`):
 * - All UI selectors and gestures go exclusively through `EatDiaryPage` and `AddFoodSheetPage`.
 * - Strict Arrange–Act–Assert (AAA) with multi-layer verification (Compose UI + Room DAO + `filesDir/photos`).
 * - Zero shared mutable state between tests: every `@Test` creates a fresh `EatDiaryInstrumentedEnv`.
 */
class EatDiaryUiP0Test {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        EatDiaryInstrumentedEnv.closeAll()
    }

    // =========================================================================
    // Pairwise Configuration Array (`TC-001`–`TC-014`, `TC-016` — C1..C5, U1, R1, R2)
    // =========================================================================

    @Test
    fun tc001_p0_pw01_logSeededStapleInBreakfastMetricEnPrimaryWith100gDefaultAnd0Photos() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launch(
            composeRule,
            profileId = SELF_PROFILE_ID,
            unitSystem = UnitSystem.METRIC,
            localeTag = "en"
        )
        val diary = EatDiaryPage(composeRule)
        val sheet = AddFoodSheetPage(composeRule)

        // Act
        diary.tapAddFoodForSlot("BREAKFAST")
        sheet.selectTab("MY_FOODS")
        sheet.selectCatalogOrRecentFood("Oats")
        sheet.assertServingUnitChipAbsent()
        sheet.assertPortionQuantityPrefilled("100")
        sheet.enterPortionQuantity("150.00")
        sheet.tapSaveMeal()

        // Assert (UI + Room DB + portion recall memory)
        diary.assertMealRowVisible("Oats")
        diary.assertSlotSubtotalContains("BREAKFAST", "555 kcal")
        val saved = env.mealDao.activeForProfile(SELF_PROFILE_ID).single()
        assertEquals(150.00, saved.portionGrams, 0.001)
        assertEquals(15.00, saved.fiberG!!, 0.001)
        assertEquals(1.50, saved.sugarG!!, 0.001)
        assertEquals(150.00, env.portionMemoryDao.lastGrams(SELF_PROFILE_ID, "seeded_oats")!!, 0.001)
    }

    @Test
    fun tc002_p0_pw02_createCustomFoodWithServingAndLog1ServingInBreakfastImperialEnSibling() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launch(
            composeRule,
            profileId = "sibling_1",
            unitSystem = UnitSystem.IMPERIAL,
            localeTag = "en",
            seedPrimaryMealKcal = 555
        )
        val diary = EatDiaryPage(composeRule)
        val sheet = AddFoodSheetPage(composeRule)

        // Act
        diary.tapAddFoodForSlot("BREAKFAST")
        sheet.openCreateCustomFood()
        sheet.fillCustomFoodForm(
            name = "Whey",
            kcalPer100g = "380.00",
            proteinPer100g = "80.00",
            carbsPer100g = "8.00",
            fatPer100g = "4.00",
            servingLabel = "scoop",
            servingWeightG = "30.00"
        )
        sheet.saveCustomFood()
        sheet.selectCatalogOrRecentFood("Whey")
        sheet.assertUnitChipVisible("SERVING")
        sheet.assertUnitChipVisible("OUNCES")
        sheet.assertPortionQuantityPrefilled("1")
        sheet.tapSaveMeal()

        // Assert (UI + DB + sibling profile isolation)
        diary.assertSlotSubtotalContains("BREAKFAST", "114 kcal")
        assertEquals(30.00, env.mealDao.activeForProfile("sibling_1").single().portionGrams, 0.001)
        assertEquals(555, env.mealDao.totalKcalForProfile(SELF_PROFILE_ID))
    }

    @Test
    fun tc003_p0_pw03_recallRecentFoodInBreakfastMetricRuPrimaryWith1CompressedPhoto() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launch(
            composeRule,
            profileId = SELF_PROFILE_ID,
            unitSystem = UnitSystem.METRIC,
            localeTag = "ru",
            priorRecentFoodId = "seeded_oats",
            priorPortionGrams = 150.00
        )
        val diary = EatDiaryPage(composeRule)
        val sheet = AddFoodSheetPage(composeRule)

        // Act
        diary.tapAddFoodForSlot("BREAKFAST")
        sheet.assertActiveTab("RECENT")
        sheet.selectCatalogOrRecentFood("Овсянка")
        sheet.assertPortionQuantityPrefilled("150")
        sheet.attachStagedPhotos(1)
        sheet.tapSaveMeal()

        // Assert (UI + DB + compressed JPEG in filesDir/photos)
        diary.assertMealRowVisible("Овсянка")
        val saved = env.mealDao.activeForProfile(SELF_PROFILE_ID).single()
        diary.assertMealPhotoThumbnailCount(saved.id, 1)
        assertEquals(1, env.photoFilesOnDisk().size)
    }

    @Test
    fun tc004_p0_pw04_quickAdd0KcalMealWith4PhotosInBreakfastImperialRuSibling() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launch(
            composeRule,
            profileId = "sibling_1",
            unitSystem = UnitSystem.IMPERIAL,
            localeTag = "ru"
        )
        val initialCatalogCount = env.catalogDao.countAll()
        val diary = EatDiaryPage(composeRule)
        val sheet = AddFoodSheetPage(composeRule)

        // Act
        diary.tapAddFoodForSlot("BREAKFAST")
        sheet.openQuickAdd()
        sheet.fillQuickAddForm(title = "Чай", kcal = "0", proteinG = "0.00", carbsG = "0.00", fatG = "0.00")
        sheet.attachStagedPhotos(4)
        sheet.tapSaveMeal()

        // Assert
        diary.assertMealRowVisible("Чай")
        val saved = env.mealDao.activeForProfile("sibling_1").single()
        assertEquals(0.0, saved.kcal, 0.001)
        assertNull(saved.fiberG)
        assertNull(saved.sugarG)
        assertEquals(4, env.photoFilesOnDisk().size)
        assertEquals(initialCatalogCount, env.catalogDao.countAll())
    }

    @Test
    fun tc005_p0_pw05_logSeededStapleAt0_01OzInLunchImperialEnSiblingAndToggleUnitSystem() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launch(
            composeRule,
            profileId = "sibling_1",
            unitSystem = UnitSystem.IMPERIAL,
            localeTag = "en"
        )
        val diary = EatDiaryPage(composeRule)
        val sheet = AddFoodSheetPage(composeRule)

        // Act
        diary.tapAddFoodForSlot("LUNCH")
        sheet.selectTab("MY_FOODS")
        sheet.selectCatalogOrRecentFood("Olive Oil")
        sheet.selectPortionUnit("OUNCES")
        sheet.enterPortionQuantity("0.01")
        sheet.tapSaveMeal()
        env.toggleUnitSystem(UnitSystem.METRIC)
        env.toggleUnitSystem(UnitSystem.IMPERIAL)

        // Assert
        diary.assertMealRowVisible("0.01 oz")
        val saved = env.mealDao.activeForProfile("sibling_1").single()
        assertEquals(0.28, saved.portionGrams, 0.01)
    }

    @Test
    fun tc006_p0_pw06_customFoodAtLowerValidBoundsAndPastDateLunch1300DefaultMetricEnPrimary() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launch(
            composeRule,
            profileId = SELF_PROFILE_ID,
            unitSystem = UnitSystem.METRIC,
            localeTag = "en"
        )
        val diary = EatDiaryPage(composeRule)
        val sheet = AddFoodSheetPage(composeRule)

        // Act
        diary.tapPreviousDay()
        diary.tapAddFoodForSlot("LUNCH")
        sheet.assertTimestampDisplay("13:00")
        sheet.openCreateCustomFood()
        sheet.fillCustomFoodForm(
            name = "A",
            brand = "",
            kcalPer100g = "0.00",
            proteinPer100g = "0.00",
            carbsPer100g = "0.00",
            fatPer100g = "0.00",
            fiberPer100g = "0.00",
            sugarPer100g = "0.00",
            servingWeightG = "0.01"
        )
        sheet.saveCustomFood()
        sheet.selectCatalogOrRecentFood("A")
        sheet.selectPortionUnit("GRAMS")
        sheet.enterPortionQuantity("0.01")
        sheet.tapSaveMeal()

        // Assert
        diary.assertMealRowVisible("A")
        val saved = env.mealDao.activeForProfile(SELF_PROFILE_ID).single()
        assertEquals(0.01, saved.portionGrams, 0.0001)
        assertEquals(0.0, saved.kcal, 0.0001)
    }

    @Test
    fun tc007_p0_pw07_recallRecentFoodInLunchImperialRuSiblingAtEpoch0AndEditToEpoch1() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launchOnDate(
            composeRule,
            profileId = "sibling_1",
            unitSystem = UnitSystem.IMPERIAL,
            localeTag = "ru",
            isoDate = "1970-01-01",
            priorRecentFoodId = "seeded_olive_oil",
            priorPortionGrams = 14.0
        )
        val diary = EatDiaryPage(composeRule)
        val sheet = AddFoodSheetPage(composeRule)

        // Act
        diary.tapAddFoodForSlot("LUNCH")
        sheet.selectCatalogOrRecentFood("Оливковое масло")
        sheet.setEpochTimestamp(0L)
        sheet.tapSaveMeal()
        diary.tapMealRow("Оливковое масло")
        sheet.setEpochTimestamp(1L)
        sheet.tapSaveMeal()

        // Assert
        val updated = env.mealDao.activeForProfile("sibling_1").single()
        assertEquals(1L, updated.timestamp)
    }

    @Test
    fun tc008_p0_pw08_quickAddAt1KcalCommaProteinAnd5PhotosInLunchMetricRuPrimary() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launch(
            composeRule,
            profileId = SELF_PROFILE_ID,
            unitSystem = UnitSystem.METRIC,
            localeTag = "ru"
        )
        val diary = EatDiaryPage(composeRule)
        val sheet = AddFoodSheetPage(composeRule)

        // Act
        diary.tapAddFoodForSlot("LUNCH")
        sheet.openQuickAdd()
        sheet.fillQuickAddForm(title = "Бульон", kcal = "1", proteinG = "0,01")
        sheet.attachStagedPhotos(5)
        sheet.tapSaveMeal()

        // Assert
        diary.assertMealRowVisible("Бульон")
        val saved = env.mealDao.activeForProfile(SELF_PROFILE_ID).single()
        assertEquals(1.0, saved.kcal, 0.001)
        assertEquals(0.01, saved.proteinG, 0.0001)
        assertEquals(5, env.photoFilesOnDisk().size)
    }

    @Test
    fun tc009_p0_pw09_pastDateDinner1900DefaultOfSeededStapleAt4999_99gMetricRuSibling() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launch(
            composeRule,
            profileId = "sibling_1",
            unitSystem = UnitSystem.METRIC,
            localeTag = "ru"
        )
        val diary = EatDiaryPage(composeRule)
        val sheet = AddFoodSheetPage(composeRule)

        // Act
        diary.tapPreviousDay()
        diary.tapPreviousDay()
        diary.tapAddFoodForSlot("DINNER")
        sheet.assertTimestampDisplay("19:00")
        sheet.selectTab("MY_FOODS")
        sheet.selectCatalogOrRecentFood("Яблоко")
        sheet.selectPortionUnit("GRAMS")
        sheet.enterPortionQuantity("4999.99")
        sheet.tapSaveMeal()

        // Assert
        diary.assertMealRowVisible("Яблоко")
        assertEquals(4999.99, env.mealDao.activeForProfile("sibling_1").single().portionGrams, 0.001)
    }

    @Test
    fun tc010_p0_pw10_customFoodWithCommaDecimalsAnd5000gDinnerLogImperialRuPrimary() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launch(
            composeRule,
            profileId = SELF_PROFILE_ID,
            unitSystem = UnitSystem.IMPERIAL,
            localeTag = "ru"
        )
        val diary = EatDiaryPage(composeRule)
        val sheet = AddFoodSheetPage(composeRule)

        // Act
        diary.tapAddFoodForSlot("DINNER")
        sheet.openCreateCustomFood()
        sheet.fillCustomFoodForm(
            name = "Яй",
            brand = "Б",
            kcalPer100g = "0,01",
            proteinPer100g = "0,01",
            carbsPer100g = "0,00",
            fatPer100g = "0,00",
            fiberPer100g = "0,01",
            sugarPer100g = "0,00",
            servingWeightG = "4999,99"
        )
        sheet.saveCustomFood()
        sheet.selectCatalogOrRecentFood("Яй")
        sheet.selectPortionUnit("PER_100G")
        sheet.enterPortionQuantity("50.00")
        sheet.tapSaveMeal()

        // Assert
        diary.assertMealRowVisible("Яй")
        assertEquals(5000.00, env.mealDao.activeForProfile(SELF_PROFILE_ID).single().portionGrams, 0.001)
    }

    @Test
    fun tc011_p0_pw11_recallRecentFoodInDinnerMetricEnSiblingAtNowMinus1Ms() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launch(
            composeRule,
            profileId = "sibling_1",
            unitSystem = UnitSystem.METRIC,
            localeTag = "en",
            priorRecentFoodId = "seeded_apple",
            priorPortionGrams = 4999.99
        )
        val targetEpoch = env.nowEpochMs - 1L
        val diary = EatDiaryPage(composeRule)
        val sheet = AddFoodSheetPage(composeRule)

        // Act
        diary.tapAddFoodForSlot("DINNER")
        sheet.selectCatalogOrRecentFood("Apple")
        sheet.assertPortionQuantityPrefilled("4999.99")
        sheet.enterPortionQuantity("200.00")
        sheet.setEpochTimestamp(targetEpoch)
        sheet.tapSaveMeal()

        // Assert
        val saved = env.mealDao.activeForProfile("sibling_1").single()
        assertEquals(200.00, saved.portionGrams, 0.001)
        assertEquals(targetEpoch, saved.timestamp)
        assertEquals(200.00, env.portionMemoryDao.lastGrams("sibling_1", "seeded_apple")!!, 0.001)
    }

    @Test
    fun tc012_p0_pw12_quickAddAt9999KcalAndUpperMacroBoundsInDinnerImperialEnPrimary() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launch(
            composeRule,
            profileId = SELF_PROFILE_ID,
            unitSystem = UnitSystem.IMPERIAL,
            localeTag = "en"
        )
        val diary = EatDiaryPage(composeRule)
        val sheet = AddFoodSheetPage(composeRule)

        // Act
        diary.tapAddFoodForSlot("DINNER")
        sheet.openQuickAdd()
        sheet.fillQuickAddForm(title = "Feast", kcal = "9999", proteinG = "1999.99", carbsG = "2000.00", fatG = "0.00")
        sheet.tapSaveMeal()

        // Assert
        diary.assertSlotSubtotalContains("DINNER", "9999 kcal")
        val saved = env.mealDao.activeForProfile(SELF_PROFILE_ID).single()
        assertEquals(9999.0, saved.kcal, 0.001)
        assertEquals(1999.99, saved.proteinG, 0.001)
        assertEquals(2000.00, saved.carbsG, 0.001)
    }

    @Test
    fun tc013_p0_pw13_pastDateSnack1600AndBreakfast0800DefaultSlotHoursImperialRuPrimary() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launch(
            composeRule,
            profileId = SELF_PROFILE_ID,
            unitSystem = UnitSystem.IMPERIAL,
            localeTag = "ru"
        )
        val diary = EatDiaryPage(composeRule)
        val sheet = AddFoodSheetPage(composeRule)

        // Act
        diary.tapPreviousDay()
        diary.tapAddFoodForSlot("SNACK")
        sheet.assertTimestampDisplay("16:00")
        sheet.selectMealSlotChip("BREAKFAST")
        sheet.assertTimestampDisplay("08:00")
        sheet.selectMealSlotChip("SNACK")
        sheet.assertTimestampDisplay("16:00")
        sheet.selectTab("MY_FOODS")
        sheet.selectCatalogOrRecentFood("Банан")
        sheet.selectPortionUnit("OUNCES")
        sheet.enterPortionQuantity("4.00")
        sheet.tapSaveMeal()

        // Assert
        diary.assertMealRowVisible("Банан")
        assertEquals(113.40, env.mealDao.activeForProfile(SELF_PROFILE_ID).single().portionGrams, 0.02)
    }

    @Test
    fun tc014_p0_pw14_customFoodAtUpperAdjacentBoundsAnd1Serving5000gInSnackMetricRuSibling() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launch(
            composeRule,
            profileId = "sibling_1",
            unitSystem = UnitSystem.METRIC,
            localeTag = "ru"
        )
        val name199 = "Я".repeat(199)
        val brand99 = "Б".repeat(99)
        val diary = EatDiaryPage(composeRule)
        val sheet = AddFoodSheetPage(composeRule)

        // Act
        diary.tapAddFoodForSlot("SNACK")
        sheet.openCreateCustomFood()
        sheet.fillCustomFoodForm(
            name = name199,
            brand = brand99,
            kcalPer100g = "899.99",
            proteinPer100g = "99.99",
            carbsPer100g = "5.00",
            fatPer100g = "0.00",
            fiberPer100g = "99.99",
            sugarPer100g = "4.99",
            servingWeightG = "5000.00"
        )
        sheet.saveCustomFood()
        sheet.selectCatalogOrRecentFood(name199)
        sheet.selectPortionUnit("SERVING")
        sheet.enterPortionQuantity("1.00")
        sheet.tapSaveMeal()

        // Assert
        val saved = env.mealDao.activeForProfile("sibling_1").single()
        assertEquals(5000.00, saved.portionGrams, 0.001)
        assertEquals(4999.50, saved.fiberG!!, 0.01)
        assertEquals(249.50, saved.sugarG!!, 0.01)
    }

    @Test
    fun tc016_p0_pw16_quickAdd200CharTitleAnd10000KcalUpperBoundsInSnackMetricEnSibling() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launch(
            composeRule,
            profileId = "sibling_1",
            unitSystem = UnitSystem.METRIC,
            localeTag = "en"
        )
        val title200 = "M".repeat(200)
        val diary = EatDiaryPage(composeRule)
        val sheet = AddFoodSheetPage(composeRule)

        // Act
        diary.tapAddFoodForSlot("SNACK")
        sheet.openQuickAdd()
        sheet.fillQuickAddForm(title = title200, kcal = "10000")
        sheet.tapSaveMeal()

        // Assert
        diary.assertSlotSubtotalContains("SNACK", "10000 kcal")
        val saved = env.mealDao.activeForProfile("sibling_1").single()
        assertEquals(200, saved.foodNameSnapshot.length)
        assertEquals(10000.0, saved.kcal, 0.001)
    }

    // =========================================================================
    // Future Date Navigation, Draft Cancel, R4 Photo Delete/Undo, Encoding & Concurrency
    // =========================================================================

    @Test
    fun tc046_p0_blockFutureTimestampNowPlus1MsAndDisableTomorrowDateNavigation() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launch(composeRule, SELF_PROFILE_ID, UnitSystem.METRIC, "en")
        val diary = EatDiaryPage(composeRule)
        val sheet = AddFoodSheetPage(composeRule)

        // Act & Assert 1: UI forward date navigation disabled on Today
        diary.assertNextDayDisabled()
        diary.openCalendarPickerAndAssertDateDisabled(env.tomorrowIsoDate)

        // Act & Assert 2: timestamp = now() + 1 ms blocked with ERROR_FUTURE_DATE
        diary.tapAddFoodForSlot("BREAKFAST")
        sheet.openQuickAdd()
        sheet.fillQuickAddForm(title = "FutureToast", kcal = "250")
        sheet.setEpochTimestamp(env.nowEpochMs + 1L)
        sheet.tapSaveMeal()

        sheet.assertValidationErrorVisible("ERROR_FUTURE_DATE")
        assertEquals(0, env.mealDao.activeForProfile(SELF_PROFILE_ID).size)
    }

    @Test
    fun tc071_p0_cancelAddFoodDraftWithStagedPhotoCleansUpAndRejectsDraftDeleteT2T9() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launch(composeRule, SELF_PROFILE_ID, UnitSystem.METRIC, "en")
        val diary = EatDiaryPage(composeRule)
        val sheet = AddFoodSheetPage(composeRule)

        // Act
        diary.tapAddFoodForSlot("LUNCH")
        sheet.openQuickAdd()
        sheet.fillQuickAddForm(title = "DraftMeal", kcal = "400")
        sheet.attachStagedPhotos(1)
        sheet.assertDeleteActionAbsentInDraft()
        sheet.tapCancelDraft()

        // Assert
        diary.assertMealRowCount("LUNCH", 0)
        assertEquals(0, env.mealDao.countAllIncludingTombstones())
        assertEquals(0, env.photoFilesOnDisk().size)
    }

    @Test
    fun tc077_p0_deleteMealWithJpegPhotoAndUndoWithin5sRetainsJpegAndRestoresTotalsR4C1() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launchWithMeals(
            composeRule,
            meals = listOf(SeedMeal("Avocado Toast", MealSlot.BREAKFAST, kcal = 500, photoFiles = listOf("avocado.jpg")))
        )
        val diary = EatDiaryPage(composeRule)

        // Act
        diary.swipeDeleteMealRow("Avocado Toast")
        env.advanceVirtualClockMs(2_000L)
        assertTrue(env.photoFileExists("avocado.jpg"))
        diary.assertConsumedCaloriesText("0")
        diary.tapSnackbarUndo()

        // Assert
        diary.assertConsumedCaloriesText("500")
        diary.assertMealRowVisible("Avocado Toast")
        assertNull(env.mealDao.activeForProfile(SELF_PROFILE_ID).single().deletedAt)
        assertTrue(env.photoFileExists("avocado.jpg"))
    }

    @Test
    fun tc078_p0_deletePhotolessMealAndUndoWithin5sRestoresEntryAndTotalsR4C2() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launchWithMeals(
            composeRule,
            meals = listOf(SeedMeal("Plain Rice", MealSlot.LUNCH, kcal = 300, photoFiles = emptyList()))
        )
        val diary = EatDiaryPage(composeRule)

        // Act
        diary.swipeDeleteMealRow("Plain Rice")
        env.advanceVirtualClockMs(4_000L)
        diary.tapSnackbarUndo()

        // Assert
        diary.assertConsumedCaloriesText("300")
        assertNull(env.mealDao.activeForProfile(SELF_PROFILE_ID).single().deletedAt)
    }

    @Test
    fun tc079_p0_deleteSoleMealWithJpegAndWait5_1sPurgesJpegAndResetsDayTo0KcalR4C3() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launchWithMeals(
            composeRule,
            meals = listOf(SeedMeal("Salmon Bowl", MealSlot.DINNER, kcal = 600, photoFiles = listOf("salmon.jpg")))
        )
        val diary = EatDiaryPage(composeRule)

        // Act
        diary.swipeDeleteMealRow("Salmon Bowl")
        env.advanceVirtualClockMs(2_000L)
        assertTrue(env.photoFileExists("salmon.jpg"))
        env.advanceVirtualClockMs(3_100L)

        // Assert
        diary.assertConsumedCaloriesText("0")
        diary.assertUndoSnackbarAbsent()
        assertNotNull(env.mealDao.allForProfileIncludingTombstones(SELF_PROFILE_ID).single().deletedAt)
        assertFalse(env.photoFileExists("salmon.jpg"))
    }

    @Test
    fun tc080_p0_delete1Of2MealsWithJpegsAndWait5_1sPurgesOnlyDeletedMealJpegR4C4() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launchWithMeals(
            composeRule,
            meals = listOf(
                SeedMeal("Meal A", MealSlot.LUNCH, kcal = 400, photoFiles = listOf("a.jpg")),
                SeedMeal("Meal B", MealSlot.DINNER, kcal = 350, photoFiles = listOf("b.jpg"))
            )
        )
        val diary = EatDiaryPage(composeRule)

        // Act
        diary.swipeDeleteMealRow("Meal A")
        env.advanceVirtualClockMs(5_100L)

        // Assert
        diary.assertConsumedCaloriesText("350")
        diary.assertMealRowVisible("Meal B")
        assertFalse(env.photoFileExists("a.jpg"))
        assertTrue(env.photoFileExists("b.jpg"))
    }

    @Test
    fun tc081_p0_deleteSolePhotolessMealAndWait5_1sFinalizesTombstoneAt0KcalR4C5() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launchWithMeals(
            composeRule,
            meals = listOf(SeedMeal("Yogurt Cup", MealSlot.SNACK, kcal = 250, photoFiles = emptyList()))
        )
        val diary = EatDiaryPage(composeRule)

        // Act
        diary.swipeDeleteMealRow("Yogurt Cup")
        env.advanceVirtualClockMs(5_100L)

        // Assert
        diary.assertConsumedCaloriesText("0")
        assertNotNull(env.mealDao.allForProfileIncludingTombstones(SELF_PROFILE_ID).single().deletedAt)
    }

    @Test
    fun tc082_p0_delete1Of2PhotolessMealsAndWait5_1sPreservesSiblingMealTotalsR4C6() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launchWithMeals(
            composeRule,
            meals = listOf(
                SeedMeal("Toast", MealSlot.BREAKFAST, kcal = 250, photoFiles = emptyList()),
                SeedMeal("Pasta", MealSlot.DINNER, kcal = 450, photoFiles = emptyList())
            )
        )
        val diary = EatDiaryPage(composeRule)

        // Act
        diary.swipeDeleteMealRow("Toast")
        env.advanceVirtualClockMs(5_100L)

        // Assert
        diary.assertConsumedCaloriesText("450")
        assertEquals(1, env.mealDao.activeForProfile(SELF_PROFILE_ID).size)
        assertEquals("Pasta", env.mealDao.activeForProfile(SELF_PROFILE_ID).single().foodNameSnapshot)
    }

    @Test
    fun tc088_p0_preserveMultiByteUnicodeEmojiAndRtlStringsAt200And100CharBoundaries() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launch(composeRule, SELF_PROFILE_ID, UnitSystem.METRIC, "en")
        val unicodeName200 = ("🥗 Гречка (שלום) ").repeat(13).take(200)
        val unicodeBrand100 = ("Бренд שלום 🌟 ").repeat(9).take(100)
        val diary = EatDiaryPage(composeRule)
        val sheet = AddFoodSheetPage(composeRule)

        // Act
        diary.tapAddFoodForSlot("LUNCH")
        sheet.openCreateCustomFood()
        sheet.fillCustomFoodForm(
            name = unicodeName200,
            brand = unicodeBrand100,
            kcalPer100g = "340.00",
            proteinPer100g = "12.00",
            carbsPer100g = "68.00",
            fatPer100g = "3.00"
        )
        sheet.saveCustomFood()
        sheet.selectCatalogOrRecentFood(unicodeName200.take(24))
        sheet.tapSaveMeal()

        // Assert
        val savedCatalog = env.catalogDao.findByName(unicodeName200)
        assertNotNull(savedCatalog)
        assertEquals(unicodeName200, savedCatalog!!.name)
        assertEquals(unicodeBrand100, savedCatalog.brand)
        assertEquals(unicodeName200, env.mealDao.activeForProfile(SELF_PROFILE_ID).single().foodNameSnapshot)
    }

    @Test
    fun tc089_p0_safelyParameterizeSqlInjectionPayloadInLocalSearchAndCustomQuickAddSave() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launch(composeRule, SELF_PROFILE_ID, UnitSystem.METRIC, "en")
        val sqli = "' OR '1'='1'; DROP TABLE food_catalog;--"
        val diary = EatDiaryPage(composeRule)
        val sheet = AddFoodSheetPage(composeRule)

        // Act
        diary.tapAddFoodForSlot("DINNER")
        sheet.enterSearchQuery(sqli)
        sheet.openQuickAdd()
        sheet.fillQuickAddForm(title = sqli, kcal = "320")
        sheet.tapSaveMeal()

        // Assert
        diary.assertMealRowVisible(sqli)
        assertTrue(env.catalogDao.countAll() > 0)
        assertEquals(sqli, env.mealDao.activeForProfile(SELF_PROFILE_ID).single().foodNameSnapshot)
    }

    @Test
    fun tc090_p0_rapidDoubleTapOnSaveAndDeleteExecutesIdempotentlyWithoutDuplicateRowsOrSnackbars() {
        // Arrange
        val env = EatDiaryInstrumentedEnv.launch(composeRule, SELF_PROFILE_ID, UnitSystem.METRIC, "en")
        val diary = EatDiaryPage(composeRule)
        val sheet = AddFoodSheetPage(composeRule)

        // Act 1: Rapid double-tap Save (< 30 ms)
        diary.tapAddFoodForSlot("BREAKFAST")
        sheet.openQuickAdd()
        sheet.fillQuickAddForm(title = "Omelette", kcal = "420")
        env.performRapidDoubleTap("meal_save_btn", intervalMs = 15L)

        // Assert 1
        diary.assertMealRowCount("BREAKFAST", 1)
        val saved = env.mealDao.activeForProfile(SELF_PROFILE_ID).single()

        // Act 2: Rapid double-tap Delete (< 30 ms)
        env.performRapidDoubleTap("meal_row_delete_${saved.id}", intervalMs = 15L)

        // Assert 2
        diary.assertUndoSnackbarCount(1)
        assertEquals(0, env.mealDao.activeForProfile(SELF_PROFILE_ID).size)
    }
}
