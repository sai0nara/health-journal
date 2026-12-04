package com.example.healthjournal.ui.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.domain.EntryVitals
import com.example.healthjournal.domain.VitalCategory
import com.example.healthjournal.ui.theme.HealthJournalTheme
import com.example.healthjournal.viewmodel.VitalMetricTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class VitalLogSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun sheetRenders_saveInitiallyDisabledWhenFieldsBlank() {
        composeTestRule.setContent {
            HealthJournalTheme {
                VitalLogSheet(
                    initialMetric = VitalMetricTab.BLOOD_PRESSURE,
                    unitSystem = UnitSystem.METRIC,
                    onDismiss = {},
                    onSave = { _, _ -> }
                )
            }
        }

        composeTestRule.onNodeWithTag("vital_log_sheet_title").assertIsDisplayed()
        composeTestRule.onNodeWithTag("vital_log_sheet_title").assertTextContains("Log Blood Pressure")
        VitalCategory.entries.forEach { cat ->
            composeTestRule.onNodeWithTag("vital_category_chip_${cat.name}").assertExists()
        }
        composeTestRule.onNodeWithTag("vitals_field_systolic").assertIsDisplayed().assertIsFocused()
        composeTestRule.onNodeWithTag("vitals_field_diastolic").assertExists()
        composeTestRule.onNodeWithTag("vitals_field_hr").assertExists()
        composeTestRule.onNodeWithTag("vitals_field_glucose").assertDoesNotExist()
        composeTestRule.onNodeWithTag("vitals_field_temperature").assertDoesNotExist()
        composeTestRule.onNodeWithTag("vitals_field_spo2").assertDoesNotExist()
        composeTestRule.onNodeWithTag("vital_log_pick_date").assertExists()
        composeTestRule.onNodeWithTag("vital_log_pick_time").assertExists()
        composeTestRule.onNodeWithTag("vital_log_save").assertIsNotEnabled()
    }

    @Test
    fun openingOnGlucose_showsSingleField_andFocusesGlucose() {
        composeTestRule.setContent {
            HealthJournalTheme {
                VitalLogSheet(
                    initialMetric = VitalMetricTab.BLOOD_GLUCOSE,
                    unitSystem = UnitSystem.METRIC,
                    onDismiss = {},
                    onSave = { _, _ -> }
                )
            }
        }

        composeTestRule.onNodeWithTag("vital_log_sheet_title").assertTextContains("Log Blood Glucose")
        composeTestRule.onNodeWithTag("vitals_field_glucose").assertIsDisplayed().assertIsFocused()
        composeTestRule.onNodeWithTag("vitals_field_systolic").assertDoesNotExist()
        composeTestRule.onNodeWithTag("vitals_field_diastolic").assertDoesNotExist()
        composeTestRule.onNodeWithTag("vitals_field_hr").assertDoesNotExist()
        composeTestRule.onNodeWithTag("vitals_field_temperature").assertDoesNotExist()
        composeTestRule.onNodeWithTag("vitals_field_spo2").assertDoesNotExist()
    }

    @Test
    fun switchingCategoryChip_retainsDraft_movesFocus_andSavesOnlyActiveCategory() {
        var savedVitals: EntryVitals? = null

        composeTestRule.setContent {
            HealthJournalTheme {
                VitalLogSheet(
                    initialMetric = VitalMetricTab.BLOOD_PRESSURE,
                    unitSystem = UnitSystem.METRIC,
                    onDismiss = {},
                    onSave = { vitals, _ -> savedVitals = vitals }
                )
            }
        }

        composeTestRule.onNodeWithTag("vitals_field_systolic").performTextInput("122")
        composeTestRule.onNodeWithTag("vital_category_chip_BLOOD_GLUCOSE").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("vital_log_sheet_title").assertTextContains("Log Blood Glucose")
        composeTestRule.onNodeWithTag("vitals_field_glucose").assertIsFocused()
        composeTestRule.onNodeWithTag("vitals_field_systolic").assertDoesNotExist()

        // Switch back to BP temporarily to verify draft retention, then return to Glucose
        composeTestRule.onNodeWithTag("vital_category_chip_BLOOD_PRESSURE").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("vitals_field_systolic").assertTextContains("122")
        composeTestRule.onNodeWithTag("vitals_field_systolic").assertIsFocused()

        composeTestRule.onNodeWithTag("vital_category_chip_BLOOD_GLUCOSE").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("vitals_field_glucose").performTextInput("5.6")

        composeTestRule.onNodeWithTag("vital_log_save").performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithTag("vital_log_save").performClick()

        assertNotNull(savedVitals)
        assertEquals(5.6, savedVitals!!.bloodGlucoseMmol!!, 0.001)
        assertNull(savedVitals!!.bpSystolic)
        assertNull(savedVitals!!.bpDiastolic)
        assertNull(savedVitals!!.heartRate)
    }

    @Test
    fun validVitalsEntered_enablesSaveAndInvokesCallback() {
        var savedVitals: EntryVitals? = null
        var savedTimestamp: Long? = null

        composeTestRule.setContent {
            HealthJournalTheme {
                VitalLogSheet(
                    initialMetric = VitalMetricTab.BLOOD_PRESSURE,
                    unitSystem = UnitSystem.METRIC,
                    onDismiss = {},
                    onSave = { vitals, ts ->
                        savedVitals = vitals
                        savedTimestamp = ts
                    }
                )
            }
        }

        // Type systolic and diastolic
        composeTestRule.onNodeWithTag("vitals_field_systolic").performTextInput("122")
        composeTestRule.onNodeWithTag("vitals_field_diastolic").performTextInput("82")

        composeTestRule.onNodeWithTag("vital_log_save").performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithTag("vital_log_save").performClick()

        assertNotNull(savedVitals)
        assertEquals(122.0, savedVitals?.bpSystolic)
        assertEquals(82.0, savedVitals?.bpDiastolic)
        assertTrue(savedTimestamp != null && savedTimestamp!! > 0L)
    }

    @Test
    fun cancelClick_invokesDismissCallback() {
        var dismissed = false

        composeTestRule.setContent {
            HealthJournalTheme {
                VitalLogSheet(
                    initialMetric = VitalMetricTab.HEART_RATE,
                    unitSystem = UnitSystem.METRIC,
                    onDismiss = { dismissed = true },
                    onSave = { _, _ -> }
                )
            }
        }

        composeTestRule.onNodeWithTag("vital_log_cancel").performClick()
        assertTrue(dismissed)
    }
}
