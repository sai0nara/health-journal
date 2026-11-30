package com.example.healthjournal.pages

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft

/**
 * Page Object for `EatDiaryScreen` (`route = "eat_diary"`).
 *
 * Encapsulates all Compose UI selectors and gestures (date navigator, profile switcher,
 * calorie budget ring, macro bars, meal slots, hydration chips, delete gestures, and
 * 5-second Undo Snackbar) so UI test methods contain zero raw selector strings.
 */
class EatDiaryPage(private val rule: ComposeTestRule) {

    // --- Header, Profile & Date Navigation ---
    fun switchProfile(@Suppress("UNUSED_PARAMETER") currentLabel: String, targetName: String) {
        rule.onNodeWithTag("profile_switcher").performClick()
        rule.onNode(hasText(targetName, substring = false)).performClick()
    }

    fun tapPreviousDay() = rule.onNodeWithTag("eat_diary_prev_day").performScrollTo().performClick()

    fun tapNextDay() = rule.onNodeWithTag("eat_diary_next_day").performScrollTo().performClick()

    fun assertNextDayDisabled() =
        rule.onNodeWithTag("eat_diary_next_day").performScrollTo().assertIsNotEnabled()

    fun openCalendarPickerAndAssertDateDisabled(dateTag: String) {
        rule.onNodeWithTag("eat_diary_date_label").performScrollTo().performClick()
        rule.onNodeWithTag("eat_diary_calendar_day_$dateTag").assertIsNotEnabled()
        rule.onNodeWithTag("eat_diary_calendar_dismiss").performClick()
    }

    // --- Daily Calorie Ring & Macro Summary ---
    fun assertConsumedCaloriesText(expected: String) =
        rule.onNodeWithTag("eat_diary_consumed_kcal").performScrollTo()
            .assertTextContains(expected, substring = true)

    fun assertCalorieBudgetStatusText(expected: String) =
        rule.onNodeWithTag("eat_diary_budget_status").performScrollTo()
            .assertTextContains(expected, substring = true)

    fun openGoalsSheet() = rule.onNodeWithTag("eat_diary_edit_goals").performScrollTo().performClick()

    // --- Meal Slots (`BREAKFAST`, `LUNCH`, `DINNER`, `SNACK`) ---
    fun tapAddFoodForSlot(slotKey: String) =
        rule.onNodeWithTag("meal_slot_add_$slotKey").performScrollTo().performClick()

    fun assertSlotSubtotalContains(slotKey: String, expected: String) =
        rule.onNodeWithTag("meal_slot_subtotal_$slotKey").performScrollTo()
            .assertTextContains(expected, substring = true)

    fun assertMealRowVisible(mealTitle: String) =
        rule.onNode(mealTextMatcher(mealTitle), useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()

    fun assertMealRowCount(slotKey: String, expectedCount: Int) =
        rule.onAllNodesWithTag("meal_row_$slotKey").assertCountEquals(expectedCount)

    fun assertMealPhotoThumbnailCount(entryId: String, expectedCount: Int) =
        rule.onAllNodesWithTag("meal_photo_thumb_$entryId", useUnmergedTree = true)
            .assertCountEquals(expectedCount)

    fun tapMealRow(mealTitle: String) =
        rule.onNode(mealTextMatcher(mealTitle), useUnmergedTree = true)
            .performScrollTo()
            .performClick()

    fun swipeDeleteMealRow(mealTitle: String) =
        rule.onNode(mealTextMatcher(mealTitle), useUnmergedTree = true)
            .performScrollTo()
            .performTouchInput { swipeLeft() }

    fun tapDeleteButtonForMeal(entryId: String) =
        rule.onNodeWithTag("meal_row_delete_$entryId", useUnmergedTree = true)
            .performScrollTo()
            .performClick()

    // --- Hydration Card ---
    fun tapQuickWaterChip(amountTag: String) =
        rule.onNodeWithTag("water_quick_add_$amountTag").performScrollTo().performClick()

    fun tapUndoLastWater() =
        rule.onNodeWithTag("water_undo_last").performScrollTo().performClick()

    fun assertUndoLastWaterAbsent() =
        rule.onNodeWithTag("water_undo_last").assertDoesNotExist()

    // --- 5-Second Undo Snackbar ---
    fun assertUndoSnackbarVisible() =
        rule.onNodeWithTag("eat_diary_undo_snackbar").assertIsDisplayed()

    fun assertUndoSnackbarCount(expectedCount: Int) =
        rule.onAllNodesWithTag("eat_diary_undo_snackbar").assertCountEquals(expectedCount)

    fun assertUndoSnackbarAbsent() =
        rule.onNodeWithTag("eat_diary_undo_snackbar").assertDoesNotExist()

    fun tapSnackbarUndo() =
        rule.onNodeWithTag("eat_diary_undo_action").performClick()

    private fun mealTextMatcher(text: String): SemanticsMatcher {
        val base = hasTestTag("meal_row_text")
        val exact = base and hasText(text, substring = false)
        val exactCount = rule.onAllNodes(exact, useUnmergedTree = true).fetchSemanticsNodes().size
        return if (exactCount > 0) exact else (base and hasText(text, substring = true))
    }
}

/**
 * Page Object for the unified `Add Food`, `Quick Add`, `Custom Food`, and `Portion Adjuster`
 * sheets/forms (`FR-7`, `FR-8`, `FR-9`, `FR-13`).
 */
class AddFoodSheetPage(private val rule: ComposeTestRule) {

    // --- Slot & Timestamp Controls ---
    fun selectMealSlotChip(slotKey: String) =
        rule.onNodeWithTag("add_food_slot_chip_$slotKey").performScrollTo().performClick()

    fun assertTimestampDisplay(expectedTime: String) =
        rule.onNodeWithTag("add_food_timestamp").performScrollTo()
            .assertTextContains(expectedTime, substring = true)

    fun setEpochTimestamp(epochMs: Long) {
        val node = rule.onNodeWithTag("add_food_timestamp_epoch_input")
        node.performScrollTo()
        node.performTextClearance()
        node.performTextInput(epochMs.toString())
    }

    // --- Tabs & Catalog Search ---
    fun assertActiveTab(tabKey: String) =
        rule.onNodeWithTag("add_food_tab_$tabKey").performScrollTo().assertIsDisplayed()

    fun selectTab(tabKey: String) =
        rule.onNodeWithTag("add_food_tab_$tabKey").performScrollTo().performClick()

    fun enterSearchQuery(query: String) {
        val node = rule.onNodeWithTag("add_food_search_input")
        node.performScrollTo()
        node.performTextClearance()
        node.performTextInput(query)
    }

    fun selectCatalogOrRecentFood(foodName: String) {
        val base = hasTestTag("catalog_food_name")
        val exact = base and hasText(foodName, substring = false)
        val exactCount = rule.onAllNodes(exact, useUnmergedTree = true).fetchSemanticsNodes().size
        val matcher = if (exactCount > 0) exact else (base and hasText(foodName, substring = true))
        rule.onNode(matcher, useUnmergedTree = true).performScrollTo().performClick()
    }

    // --- Custom Food Creation ---
    fun openCreateCustomFood() =
        rule.onNodeWithTag("add_food_create_custom").performScrollTo().performClick()

    fun fillCustomFoodForm(
        name: String,
        brand: String = "",
        kcalPer100g: String,
        proteinPer100g: String,
        carbsPer100g: String,
        fatPer100g: String,
        fiberPer100g: String = "",
        sugarPer100g: String = "",
        servingLabel: String = "",
        servingWeightG: String = ""
    ) {
        replaceText("custom_food_name", name)
        replaceText("custom_food_brand", brand)
        replaceText("custom_food_kcal_100g", kcalPer100g)
        replaceText("custom_food_protein_100g", proteinPer100g)
        replaceText("custom_food_carbs_100g", carbsPer100g)
        replaceText("custom_food_fat_100g", fatPer100g)
        if (fiberPer100g.isNotEmpty()) replaceText("custom_food_fiber_100g", fiberPer100g)
        if (sugarPer100g.isNotEmpty()) replaceText("custom_food_sugar_100g", sugarPer100g)
        if (servingLabel.isNotEmpty()) replaceText("custom_food_serving_label", servingLabel)
        if (servingWeightG.isNotEmpty()) replaceText("custom_food_serving_weight_g", servingWeightG)
    }

    fun saveCustomFood() {
        rule.onNodeWithTag("custom_food_save_btn").performScrollTo().performClick()
        rule.waitUntil(timeoutMillis = 5_000L) {
            rule.onAllNodesWithTag("custom_food_save_btn", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty() ||
                rule.onAllNodes(hasValidationErrorMatcher, useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
        }
    }

    // --- Portion Adjuster (`100g`, `SERVING`, `GRAMS`, `OUNCES`) ---
    fun assertServingUnitChipAbsent() =
        rule.onNodeWithTag("portion_unit_chip_SERVING").assertDoesNotExist()

    fun assertUnitChipVisible(unitKey: String) =
        rule.onNodeWithTag("portion_unit_chip_$unitKey").performScrollTo().assertIsDisplayed()

    fun selectPortionUnit(unitKey: String) =
        rule.onNodeWithTag("portion_unit_chip_$unitKey").performScrollTo().performClick()

    fun assertPortionQuantityPrefilled(expected: String) =
        rule.onNodeWithTag("portion_quantity_input").performScrollTo()
            .assertTextContains(expected, substring = true)

    fun enterPortionQuantity(amount: String) =
        replaceText("portion_quantity_input", amount)

    // --- Quick Add Mode ---
    fun openQuickAdd() =
        rule.onNodeWithTag("add_food_quick_add_btn").performScrollTo().performClick()

    fun fillQuickAddForm(
        title: String,
        kcal: String,
        proteinG: String = "",
        carbsG: String = "",
        fatG: String = ""
    ) {
        replaceText("quick_add_title", title)
        replaceText("quick_add_kcal", kcal)
        if (proteinG.isNotEmpty()) replaceText("quick_add_protein_g", proteinG)
        if (carbsG.isNotEmpty()) replaceText("quick_add_carbs_g", carbsG)
        if (fatG.isNotEmpty()) replaceText("quick_add_fat_g", fatG)
    }

    // --- Photo Attachments (`0..5`) ---
    fun attachStagedPhotos(count: Int) {
        repeat(count) {
            rule.onNodeWithTag("meal_attach_photo_btn").performScrollTo().performClick()
        }
    }

    // --- Actions & Validation Feedback ---
    fun tapSaveMeal() {
        rule.onNodeWithTag("meal_save_btn").performScrollTo().performClick()
        rule.waitUntil(timeoutMillis = 5_000L) {
            rule.onAllNodesWithTag("meal_save_btn", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty() ||
                rule.onAllNodes(hasValidationErrorMatcher, useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
        }
    }

    private val hasValidationErrorMatcher = SemanticsMatcher("validation_error") { node ->
        node.config.getOrNull(SemanticsProperties.TestTag)
            ?.startsWith("validation_error_") == true
    }

    fun tapCancelDraft() =
        rule.onNodeWithTag("meal_cancel_btn").performScrollTo().performClick()

    fun assertDeleteActionAbsentInDraft() =
        rule.onNodeWithTag("meal_draft_delete_btn").assertDoesNotExist()

    fun assertValidationErrorVisible(errorTagOrCode: String) =
        rule.onNodeWithTag("validation_error_$errorTagOrCode").performScrollTo().assertIsDisplayed()

    private fun replaceText(tag: String, value: String) {
        val node = rule.onNodeWithTag(tag)
        node.performScrollTo()
        node.performTextClearance()
        if (value.isNotEmpty()) {
            node.performTextInput(value)
        }
    }
}
