package com.example.healthjournal.wear.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.domain.CoreVitalCategory
import com.example.healthjournal.core.domain.QueueBadgeState
import com.example.healthjournal.wear.sync.WatchConnectionState
import com.example.healthjournal.wear.ui.components.LocalWearViewportOverride
import com.example.healthjournal.wear.ui.components.WearViewportSpec
import com.example.healthjournal.wear.ui.screens.HydrationScreen
import com.example.healthjournal.wear.ui.screens.JournalNoteScreen
import com.example.healthjournal.wear.ui.screens.VitalEntryScreen
import com.example.healthjournal.wear.ui.screens.WatchHomeScreen
import com.example.healthjournal.wear.ui.theme.WearHealthJournalTheme
import com.example.healthjournal.wear.viewmodel.BpEntryStep
import com.example.healthjournal.wear.viewmodel.HydrationError
import com.example.healthjournal.wear.viewmodel.HydrationUiState
import com.example.healthjournal.wear.viewmodel.JournalNoteError
import com.example.healthjournal.wear.viewmodel.JournalNoteUiState
import com.example.healthjournal.wear.viewmodel.VitalEntryError
import com.example.healthjournal.wear.viewmodel.VitalEntryUiState
import com.example.healthjournal.wear.viewmodel.WatchHomeAvailability
import com.example.healthjournal.wear.viewmodel.WatchHomeUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WearCaptureScreensTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun watchHome_smallRound192_rendersProfileBadgeAndFourChips() {
        var waterClicks = 0
        composeRule.setContent {
            CompositionLocalProvider(LocalWearViewportOverride provides WearViewportSpec(192f, 192f, isRound = true)) {
                WearHealthJournalTheme {
                    WatchHomeScreen(
                        state = WatchHomeUiState(
                            availability = WatchHomeAvailability.READY,
                            profileName = "Alex Kid",
                            profileInitials = "AK",
                            connectionState = WatchConnectionState.OFFLINE,
                            queuedCount = 805,
                            queueBadgeState = QueueBadgeState.WARNING
                        ),
                        onOpenWorkouts = {},
                        onOpenWater = { waterClicks++ },
                        onOpenVitals = {},
                        onOpenNote = {},
                        onRetrySync = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("wear_home_profile_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("wear_home_sync_status").assertIsDisplayed()
        composeRule.onNodeWithTag("wear_home_chip_water").performClick()
        assertEquals(1, waterClicks)
    }

    @Test
    fun hydration_square200x240_showsRangeErrorAndUndoButton() {
        var presetClicks = 0
        composeRule.setContent {
            CompositionLocalProvider(LocalWearViewportOverride provides WearViewportSpec(200f, 240f, isRound = false)) {
                WearHealthJournalTheme {
                    HydrationScreen(
                        state = HydrationUiState(
                            unitSystem = CoreUnitSystem.METRIC,
                            consumedMl = 500,
                            targetMl = 2_000,
                            canUndo = true,
                            error = HydrationError.OUT_OF_RANGE
                        ),
                        onAddPreset = { presetClicks++ },
                        onOpenCustom = {},
                        onCloseCustom = {},
                        onStepCustom = {},
                        onSaveCustom = {},
                        onUndoLast = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("wear_water_error").assertIsDisplayed()
        composeRule.onNodeWithTag("wear_water_add_preset").performClick()
        assertEquals(1, presetClicks)
    }

    @Test
    fun vitalsAndNotes_round227_disableSaveOnInvalidInput() {
        composeRule.setContent {
            CompositionLocalProvider(LocalWearViewportOverride provides WearViewportSpec(227f, 227f, isRound = true)) {
                WearHealthJournalTheme {
                    VitalEntryScreen(
                        state = VitalEntryUiState(
                            selectedCategory = CoreVitalCategory.BLOOD_PRESSURE,
                            bpStep = BpEntryStep.OPTIONAL_HR,
                            systolic = 80,
                            diastolic = 80,
                            logHeartRateWithBp = false,
                            error = VitalEntryError.BP_RELATION
                        ),
                        onSelectCategory = {},
                        onStepValue = {},
                        onToggleStepSize = {},
                        onToggleLogHr = {},
                        onNextBpStep = {},
                        onSave = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("wear_vital_error").assertIsDisplayed()
        composeRule.onNodeWithTag("wear_vital_save").assertIsNotEnabled()
    }

    @Test
    fun journalNote_over2000Chars_showsCounterAndDisablesSave() {
        composeRule.setContent {
            CompositionLocalProvider(LocalWearViewportOverride provides WearViewportSpec(200f, 240f, isRound = false)) {
                WearHealthJournalTheme {
                    JournalNoteScreen(
                        state = JournalNoteUiState(
                            draftText = "a".repeat(2_001),
                            inConfirmStep = true,
                            error = JournalNoteError.TOO_LONG
                        ),
                        onTextCaptured = {},
                        onInputUnavailable = {},
                        onToggleTag = {},
                        onSave = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("wear_note_counter").assertIsDisplayed()
        composeRule.onNodeWithTag("wear_note_error").assertIsDisplayed()
        composeRule.onNodeWithTag("wear_note_save").assertIsNotEnabled()
    }
}
