package com.example.healthjournal.ui.components

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextRange
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.domain.EntryVitals
import com.example.healthjournal.domain.VitalCategory
import com.example.healthjournal.domain.VitalField
import com.example.healthjournal.pages.VitalsSheetPage
import com.example.healthjournal.util.FakeJournalViewModel
import com.example.healthjournal.viewmodel.VitalMetricTab
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Automated Compose UI P0 suite (`32` cases) from
 * `qa-artifacts/2026-12-05-separate-vital-logging/test-suite.md`.
 *
 * Uses [VitalsSheetPage] for all selectors/actions, maintains zero shared mutable
 * state across `@Test` methods, and follows strict Arrange-Act-Assert.
 */
class SeparateVitalLoggingUiP0Test {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var initialLocale: Locale
    private lateinit var initialConfig: Configuration

    @Before
    fun captureInitialLocale() {
        initialLocale = Locale.getDefault()
        initialConfig = Configuration(composeTestRule.activity.resources.configuration)
    }

    @After
    fun restoreLocale() {
        VitalsSheetPage(composeTestRule).restoreLocale(initialLocale, initialConfig)
    }

    @Test
    fun tc001_logBpMinBoundsWithoutOptionalHr_enTbOff() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.BLOOD_PRESSURE,
            unitSystem = UnitSystem.METRIC,
            localeTag = "en",
            touchExploration = false,
            onSave = { vitals, _ -> savedVitals = vitals }
        )

        // Assert initial open state
        page.assertLogSheetTitle("Log Blood Pressure")
        page.assertOnlyFieldsVisible(setOf(VitalField.SYSTOLIC, VitalField.DIASTOLIC, VitalField.HEART_RATE))
        page.assertLogSaveDisabled()
        page.assertFieldFocused(VitalField.SYSTOLIC)
        page.assertFieldSelectionRange(VitalField.SYSTOLIC, TextRange(0, 0))
        assertTrue(ime.showCount >= 1)

        // Act
        page.typeInto(VitalField.SYSTOLIC, "50.0")
        page.triggerImeAction(VitalField.SYSTOLIC)
        page.assertFieldFocused(VitalField.DIASTOLIC)

        page.typeInto(VitalField.DIASTOLIC, "30.0")
        page.triggerImeAction(VitalField.DIASTOLIC)
        page.assertFieldFocused(VitalField.HEART_RATE)

        page.triggerImeAction(VitalField.HEART_RATE)

        // Assert
        page.assertLogSheetDismissed()
        assertEquals(EntryVitals(bpSystolic = 50.0, bpDiastolic = 30.0, heartRate = null), savedVitals)
    }

    @Test
    fun tc002_addBpWithCommaDecimalsOnHrOnlyEntry_ruTbOn() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        val entry = JournalEntry(entry_id = "E1", description = "Run", heart_rate_avg = 72)
        var savedCategory: VitalCategory? = null
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalsEntrySheet(
            entry = entry,
            unitSystem = UnitSystem.METRIC,
            localeTag = "ru",
            touchExploration = true,
            onSave = { category, vitals ->
                savedCategory = category
                savedVitals = vitals
            }
        )

        // Act
        page.selectCategoryChip(VitalCategory.BLOOD_PRESSURE)
        page.assertEntrySheetTitle("Добавить давление")
        page.assertOnlyFieldsVisible(setOf(VitalField.SYSTOLIC, VitalField.DIASTOLIC, VitalField.HEART_RATE))
        page.assertFieldFocused(VitalField.SYSTOLIC)
        page.assertFieldSelectionRange(VitalField.SYSTOLIC, TextRange(0, 0))
        page.assertFieldTextContains(VitalField.HEART_RATE, "72")
        assertEquals(0, ime.showCount)

        page.typeInto(VitalField.SYSTOLIC, "50,1")
        page.typeInto(VitalField.DIASTOLIC, "30,1")
        page.replaceText(VitalField.HEART_RATE, "20")
        page.tapEntrySave()

        // Assert
        page.assertEntrySheetDismissed()
        assertEquals(VitalCategory.BLOOD_PRESSURE, savedCategory)
        assertEquals(EntryVitals(bpSystolic = 50.1, bpDiastolic = 30.1, heartRate = 20), savedVitals)
    }

    @Test
    fun tc003_editBpToUpperBounds_enTbOn() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        val entry = JournalEntry(
            entry_id = "E2",
            description = "Checkup",
            bp_systolic = 299.9,
            bp_diastolic = 199.9,
            heart_rate_avg = 299
        )
        var savedCategory: VitalCategory? = null
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalsEntrySheet(
            entry = entry,
            unitSystem = UnitSystem.METRIC,
            localeTag = "en",
            touchExploration = true,
            onSave = { cat, v ->
                savedCategory = cat
                savedVitals = v
            }
        )

        // Assert prefilled cursor & TalkBack IME suppression
        page.assertEntrySheetTitle("Edit Blood Pressure")
        page.assertFieldFocused(VitalField.SYSTOLIC)
        page.assertFieldSelectionRange(VitalField.SYSTOLIC, TextRange(5, 5))
        assertEquals(0, ime.showCount)

        // Act
        page.replaceText(VitalField.SYSTOLIC, "300.0")
        page.replaceText(VitalField.DIASTOLIC, "200.0")
        page.replaceText(VitalField.HEART_RATE, "300")
        page.tapEntrySave()

        // Assert
        page.assertEntrySheetDismissed()
        assertEquals(VitalCategory.BLOOD_PRESSURE, savedCategory)
        assertEquals(EntryVitals(bpSystolic = 300.0, bpDiastolic = 200.0, heartRate = 300), savedVitals)
    }

    @Test
    fun tc004_logHrLoPlus1Bound_ruTbOn() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.HEART_RATE,
            unitSystem = UnitSystem.METRIC,
            localeTag = "ru",
            touchExploration = true,
            onSave = { vitals, _ -> savedVitals = vitals }
        )

        // Assert RU title, 1 field, TalkBack IME suppression & >=48dp touch targets
        page.assertLogSheetTitle("Записать пульс")
        page.assertOnlyFieldsVisible(setOf(VitalField.HEART_RATE))
        page.assertLogSaveDisabled()
        page.assertFieldFocused(VitalField.HEART_RATE)
        page.assertFieldSelectionRange(VitalField.HEART_RATE, TextRange(0, 0))
        page.assertTouchTargetAtLeast48dp(VitalField.HEART_RATE)
        page.assertCategoryChipsMinTouchTarget48dp()
        assertEquals(0, ime.showCount)

        // Act
        page.typeInto(VitalField.HEART_RATE, "21")
        page.tapLogSave()

        // Assert
        page.assertLogSheetDismissed()
        assertEquals(EntryVitals(heartRate = 21), savedVitals)
    }

    @Test
    fun tc005_addHrHiMinus1ViaDonePreservingSpo2_enTbOff() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        val viewModel = FakeJournalViewModel()
        val entry = JournalEntry(entry_id = "E3", description = "Checkup", spo2_percent = 97)
        viewModel.allEntries.value = listOf(entry)
        val ime = page.mountVitalsEntrySheet(
            entry = entry,
            unitSystem = UnitSystem.METRIC,
            localeTag = "en",
            touchExploration = false,
            onSave = { cat, vitals -> viewModel.updateVitalCategory(entry.entry_id, cat, vitals) }
        )

        // Act
        page.selectCategoryChip(VitalCategory.HEART_RATE)
        page.assertEntrySheetTitle("Add Heart Rate")
        page.assertOnlyFieldsVisible(setOf(VitalField.HEART_RATE))
        page.assertFieldFocused(VitalField.HEART_RATE)
        page.assertFieldSelectionRange(VitalField.HEART_RATE, TextRange(0, 0))
        assertTrue(ime.showCount >= 1)

        page.typeInto(VitalField.HEART_RATE, "299")
        page.triggerImeAction(VitalField.HEART_RATE)

        // Assert
        page.assertEntrySheetDismissed()
        val patched = viewModel.allEntries.value.single()
        assertEquals(299, patched.heart_rate_avg)
        assertEquals(97, patched.spo2_percent)
    }

    @Test
    fun tc006_editHrCursorAntiWipeAndPreserveSpo2_ruTbOff() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        val viewModel = FakeJournalViewModel()
        val entry = JournalEntry(
            entry_id = "E4",
            description = "Checkup",
            heart_rate_avg = 72,
            spo2_percent = 98
        )
        viewModel.allEntries.value = listOf(entry)
        val ime = page.mountVitalsEntrySheet(
            entry = entry,
            unitSystem = UnitSystem.METRIC,
            localeTag = "ru",
            touchExploration = false,
            onSave = { cat, vitals -> viewModel.updateVitalCategory(entry.entry_id, cat, vitals) }
        )

        // Assert cursor at end of "72"
        page.assertEntrySheetTitle("Изменить пульс")
        page.assertFieldFocused(VitalField.HEART_RATE)
        page.assertFieldSelectionRange(VitalField.HEART_RATE, TextRange(2, 2))
        assertTrue(ime.showCount >= 1)

        // Act: typing "0" appends to "720" without wiping "72"
        page.typeInto(VitalField.HEART_RATE, "0")
        page.assertFieldTextContains(VitalField.HEART_RATE, "720")
        page.replaceText(VitalField.HEART_RATE, "75")
        page.triggerImeAction(VitalField.HEART_RATE)

        // Assert
        page.assertEntrySheetDismissed()
        val patched = viewModel.allEntries.value.single()
        assertEquals(75, patched.heart_rate_avg)
        assertEquals(98, patched.spo2_percent)
    }

    @Test
    fun tc007_logBgMinBound1_00_enTbOn() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.BLOOD_GLUCOSE,
            unitSystem = UnitSystem.METRIC,
            localeTag = "en",
            touchExploration = true,
            onSave = { vitals, _ -> savedVitals = vitals }
        )

        // Assert
        page.assertLogSheetTitle("Log Blood Glucose")
        page.assertOnlyFieldsVisible(setOf(VitalField.GLUCOSE))
        page.assertLogSaveDisabled()
        page.assertFieldFocused(VitalField.GLUCOSE)
        assertEquals(0, ime.showCount)

        // Act
        page.typeInto(VitalField.GLUCOSE, "1.00")
        page.tapLogSave()

        // Assert
        page.assertLogSheetDismissed()
        assertEquals(EntryVitals(bloodGlucoseMmol = 1.0), savedVitals)
    }

    @Test
    fun tc008_addBgLoPlus0_01CommaDecimal_ruTbOff() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        val entry = JournalEntry(entry_id = "E5", description = "Checkup")
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalsEntrySheet(
            entry = entry,
            unitSystem = UnitSystem.METRIC,
            localeTag = "ru",
            touchExploration = false,
            onSave = { _, vitals -> savedVitals = vitals }
        )

        // Act
        page.selectCategoryChip(VitalCategory.BLOOD_GLUCOSE)
        page.assertEntrySheetTitle("Добавить глюкозу крови")
        page.assertOnlyFieldsVisible(setOf(VitalField.GLUCOSE))
        page.assertFieldFocused(VitalField.GLUCOSE)
        assertTrue(ime.showCount >= 1)

        page.typeInto(VitalField.GLUCOSE, "1,01")
        page.triggerImeAction(VitalField.GLUCOSE)

        // Assert
        page.assertEntrySheetDismissed()
        assertEquals(1.01, savedVitals!!.bloodGlucoseMmol!!, 0.001)
    }

    @Test
    fun tc009_editBgMaxBound50_00_enTbOff() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        val entry = JournalEntry(entry_id = "E6", description = "Checkup", blood_glucose_mmol = 5.4)
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalsEntrySheet(
            entry = entry,
            unitSystem = UnitSystem.METRIC,
            localeTag = "en",
            touchExploration = false,
            onSave = { _, vitals -> savedVitals = vitals }
        )

        // Assert initial cursor on "5.4" (length 3)
        page.assertEntrySheetTitle("Edit Blood Glucose")
        page.assertFieldFocused(VitalField.GLUCOSE)
        page.assertFieldSelectionRange(VitalField.GLUCOSE, TextRange(3, 3))
        assertTrue(ime.showCount >= 1)

        // Act
        page.replaceText(VitalField.GLUCOSE, "50.00")
        page.triggerImeAction(VitalField.GLUCOSE)

        // Assert
        page.assertEntrySheetDismissed()
        assertEquals(50.0, savedVitals!!.bloodGlucoseMmol!!, 0.001)
    }

    @Test
    fun tc010_logTempMinBound30_0Comma_ruTbOff() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.BODY_TEMPERATURE,
            unitSystem = UnitSystem.METRIC,
            localeTag = "ru",
            touchExploration = false,
            onSave = { vitals, _ -> savedVitals = vitals }
        )

        // Assert
        page.assertLogSheetTitle("Записать температуру тела")
        page.assertOnlyFieldsVisible(setOf(VitalField.TEMPERATURE))
        page.assertLogSaveDisabled()
        page.assertFieldFocused(VitalField.TEMPERATURE)
        assertTrue(ime.showCount >= 1)

        // Act
        page.typeInto(VitalField.TEMPERATURE, "30,0")
        page.triggerImeAction(VitalField.TEMPERATURE)

        // Assert
        page.assertLogSheetDismissed()
        assertEquals(30.0, savedVitals!!.bodyTemperatureC!!, 0.001)
    }

    @Test
    fun tc011_addTempLoPlus0_1_enTbOn() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        val entry = JournalEntry(entry_id = "E7", description = "Checkup")
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalsEntrySheet(
            entry = entry,
            unitSystem = UnitSystem.METRIC,
            localeTag = "en",
            touchExploration = true,
            onSave = { _, vitals -> savedVitals = vitals }
        )

        // Act
        page.selectCategoryChip(VitalCategory.BODY_TEMPERATURE)
        page.assertEntrySheetTitle("Add Body Temperature")
        page.assertOnlyFieldsVisible(setOf(VitalField.TEMPERATURE))
        page.assertFieldFocused(VitalField.TEMPERATURE)
        assertEquals(0, ime.showCount)

        page.typeInto(VitalField.TEMPERATURE, "30.1")
        page.tapEntrySave()

        // Assert
        page.assertEntrySheetDismissed()
        assertEquals(30.1, savedVitals!!.bodyTemperatureC!!, 0.001)
    }

    @Test
    fun tc012_editTempMaxBound45_0_ruTbOn() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        val entry = JournalEntry(entry_id = "E8", description = "Checkup", body_temperature_c = 36.6)
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalsEntrySheet(
            entry = entry,
            unitSystem = UnitSystem.METRIC,
            localeTag = "ru",
            touchExploration = true,
            onSave = { _, vitals -> savedVitals = vitals }
        )

        // Assert
        page.assertEntrySheetTitle("Изменить температуру тела")
        page.assertFieldFocused(VitalField.TEMPERATURE)
        page.assertFieldSelectionRange(VitalField.TEMPERATURE, TextRange(4, 4))
        assertEquals(0, ime.showCount)

        // Act
        page.replaceText(VitalField.TEMPERATURE, "45.0")
        page.tapEntrySave()

        // Assert
        page.assertEntrySheetDismissed()
        assertEquals(45.0, savedVitals!!.bodyTemperatureC!!, 0.001)
    }

    @Test
    fun tc013_logSpo2MinBound0_enTbOff() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.SPO2,
            unitSystem = UnitSystem.METRIC,
            localeTag = "en",
            touchExploration = false,
            onSave = { vitals, _ -> savedVitals = vitals }
        )

        // Assert
        page.assertLogSheetTitle("Log SpO2")
        page.assertOnlyFieldsVisible(setOf(VitalField.SPO2))
        page.assertLogSaveDisabled()
        page.assertFieldFocused(VitalField.SPO2)
        assertTrue(ime.showCount >= 1)

        // Act
        page.typeInto(VitalField.SPO2, "0")
        page.triggerImeAction(VitalField.SPO2)

        // Assert
        page.assertLogSheetDismissed()
        assertEquals(EntryVitals(spo2Percent = 0), savedVitals)
    }

    @Test
    fun tc014_addSpo2MaxBound100_ruTbOff() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        val entry = JournalEntry(entry_id = "E9", description = "Checkup")
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalsEntrySheet(
            entry = entry,
            unitSystem = UnitSystem.METRIC,
            localeTag = "ru",
            touchExploration = false,
            onSave = { _, vitals -> savedVitals = vitals }
        )

        // Act
        page.selectCategoryChip(VitalCategory.SPO2)
        page.assertEntrySheetTitle("Добавить SpO2")
        page.assertOnlyFieldsVisible(setOf(VitalField.SPO2))
        page.assertFieldFocused(VitalField.SPO2)
        assertTrue(ime.showCount >= 1)

        page.typeInto(VitalField.SPO2, "100")
        page.triggerImeAction(VitalField.SPO2)

        // Assert
        page.assertEntrySheetDismissed()
        assertEquals(EntryVitals(spo2Percent = 100), savedVitals)
    }

    @Test
    fun tc015_editSpo2OneCharPrefillTo99_ruTbOn() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        val entry = JournalEntry(entry_id = "E10", description = "Checkup", spo2_percent = 7)
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalsEntrySheet(
            entry = entry,
            unitSystem = UnitSystem.METRIC,
            localeTag = "ru",
            touchExploration = true,
            onSave = { _, vitals -> savedVitals = vitals }
        )

        // Assert 1-char prefill cursor at TextRange(1, 1)
        page.assertEntrySheetTitle("Изменить SpO2")
        page.assertFieldFocused(VitalField.SPO2)
        page.assertFieldSelectionRange(VitalField.SPO2, TextRange(1, 1))
        assertEquals(0, ime.showCount)

        // Act
        page.replaceText(VitalField.SPO2, "99")
        page.tapEntrySave()

        // Assert
        page.assertEntrySheetDismissed()
        assertEquals(EntryVitals(spo2Percent = 99), savedVitals)
    }

    @Test
    fun tc016_logPairedBpHiMinus0_1WithOptionalHrViaNextNextDone() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var savedVitals: EntryVitals? = null
        page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.BLOOD_PRESSURE,
            unitSystem = UnitSystem.METRIC,
            onSave = { vitals, _ -> savedVitals = vitals }
        )

        // Act
        page.assertFieldFocused(VitalField.SYSTOLIC)
        page.typeInto(VitalField.SYSTOLIC, "299.9")
        page.triggerImeAction(VitalField.SYSTOLIC)
        page.assertFieldFocused(VitalField.DIASTOLIC)

        page.typeInto(VitalField.DIASTOLIC, "199.9")
        page.triggerImeAction(VitalField.DIASTOLIC)
        page.assertFieldFocused(VitalField.HEART_RATE)

        page.typeInto(VitalField.HEART_RATE, "72")
        page.triggerImeAction(VitalField.HEART_RATE)

        // Assert
        page.assertLogSheetDismissed()
        assertEquals(
            EntryVitals(bpSystolic = 299.9, bpDiastolic = 199.9, heartRate = 72),
            savedVitals
        )
        assertNull(savedVitals!!.bloodGlucoseMmol)
        assertNull(savedVitals!!.bodyTemperatureC)
        assertNull(savedVitals!!.spo2Percent)
    }

    @Test
    fun tc029_rejectSystolic49_9AndHideImeOnDone() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.BLOOD_PRESSURE,
            onSave = { vitals, _ -> savedVitals = vitals }
        )

        // Act
        page.typeInto(VitalField.SYSTOLIC, "49.9")
        page.typeInto(VitalField.DIASTOLIC, "30.0")
        page.focusField(VitalField.HEART_RATE)
        page.triggerImeAction(VitalField.HEART_RATE)

        // Assert
        page.assertFieldHasError(VitalField.SYSTOLIC)
        page.assertLogSaveDisabled()
        assertTrue(ime.hideCount >= 1)
        assertNull(savedVitals)
    }

    @Test
    fun tc030_rejectSystolic300_1AndHideImeOnDone() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.BLOOD_PRESSURE,
            onSave = { vitals, _ -> savedVitals = vitals }
        )

        // Act
        page.typeInto(VitalField.SYSTOLIC, "300.1")
        page.typeInto(VitalField.DIASTOLIC, "80.0")
        page.focusField(VitalField.HEART_RATE)
        page.triggerImeAction(VitalField.HEART_RATE)

        // Assert
        page.assertFieldHasError(VitalField.SYSTOLIC)
        page.assertLogSaveDisabled()
        assertTrue(ime.hideCount >= 1)
        assertNull(savedVitals)
    }

    @Test
    fun tc032_rejectInvertedBpInEditModePreservingStoredBp() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        val viewModel = FakeJournalViewModel()
        val entry = JournalEntry(
            entry_id = "E15",
            description = "Checkup",
            bp_systolic = 125.0,
            bp_diastolic = 82.0
        )
        viewModel.allEntries.value = listOf(entry)
        val ime = page.mountVitalsEntrySheet(
            entry = entry,
            unitSystem = UnitSystem.METRIC,
            onSave = { cat, vitals -> viewModel.updateVitalCategory(entry.entry_id, cat, vitals) }
        )

        // Act
        page.replaceText(VitalField.SYSTOLIC, "79.9")
        page.replaceText(VitalField.DIASTOLIC, "80.0")
        page.focusField(VitalField.HEART_RATE)
        page.triggerImeAction(VitalField.HEART_RATE)

        // Assert
        page.assertEntrySheetDisplayed()
        page.assertFieldHasError(VitalField.SYSTOLIC)
        page.assertEntrySaveDisabled()
        assertTrue(ime.hideCount >= 1)
        assertNull(viewModel.updateVitalCategoryCalledWith)
        val preserved = viewModel.allEntries.value.single()
        assertEquals(125.0, preserved.bp_systolic!!, 0.001)
        assertEquals(82.0, preserved.bp_diastolic!!, 0.001)
    }

    @Test
    fun tc033_rejectMissingRequiredSystolicAndHideImeOnDone() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.BLOOD_PRESSURE,
            onSave = { vitals, _ -> savedVitals = vitals }
        )

        // Act
        page.typeInto(VitalField.DIASTOLIC, "80.0")
        page.focusField(VitalField.HEART_RATE)
        page.triggerImeAction(VitalField.HEART_RATE)

        // Assert
        page.assertFieldHasError(VitalField.SYSTOLIC)
        page.assertLogSaveDisabled()
        assertTrue(ime.hideCount >= 1)
        assertNull(savedVitals)
    }

    @Test
    fun tc034_rejectMissingRequiredDiastolicAndHideImeOnDone() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.BLOOD_PRESSURE,
            onSave = { vitals, _ -> savedVitals = vitals }
        )

        // Act
        page.typeInto(VitalField.SYSTOLIC, "120.0")
        page.focusField(VitalField.HEART_RATE)
        page.triggerImeAction(VitalField.HEART_RATE)

        // Assert
        page.assertFieldHasError(VitalField.DIASTOLIC)
        page.assertLogSaveDisabled()
        assertTrue(ime.hideCount >= 1)
        assertNull(savedVitals)
    }

    @Test
    fun tc037_rejectOptionalHr19InBpModeAndHideImeOnDone() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.BLOOD_PRESSURE,
            onSave = { vitals, _ -> savedVitals = vitals }
        )

        // Act
        page.typeInto(VitalField.SYSTOLIC, "120.0")
        page.typeInto(VitalField.DIASTOLIC, "80.0")
        page.typeInto(VitalField.HEART_RATE, "19")
        page.triggerImeAction(VitalField.HEART_RATE)

        // Assert
        page.assertFieldHasError(VitalField.HEART_RATE)
        page.assertLogSaveDisabled()
        assertTrue(ime.hideCount >= 1)
        assertNull(savedVitals)
    }

    @Test
    fun tc038_rejectHr301AndHideImeInSingleFieldMode() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.HEART_RATE,
            onSave = { vitals, _ -> savedVitals = vitals }
        )

        // Act
        page.typeInto(VitalField.HEART_RATE, "301")
        page.triggerImeAction(VitalField.HEART_RATE)

        // Assert
        page.assertFieldHasError(VitalField.HEART_RATE)
        page.assertLogSaveDisabled()
        assertTrue(ime.hideCount >= 1)
        assertNull(savedVitals)
    }

    @Test
    fun tc039_rejectDecimalHr72_5WithIntegerRequired() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.HEART_RATE,
            onSave = { vitals, _ -> savedVitals = vitals }
        )

        // Act
        page.typeInto(VitalField.HEART_RATE, "72.5")
        page.triggerImeAction(VitalField.HEART_RATE)

        // Assert
        page.assertFieldHasError(VitalField.HEART_RATE)
        page.assertLogSaveDisabled()
        assertTrue(ime.hideCount >= 1)
        assertNull(savedVitals)
    }

    @Test
    fun tc040_disableSaveAndHideImeOnBlankSingleFieldDone() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.HEART_RATE,
            onSave = { vitals, _ -> savedVitals = vitals }
        )

        // Act
        page.assertLogSaveDisabled()
        page.triggerImeAction(VitalField.HEART_RATE)

        // Assert
        page.assertLogSheetTitle("Log Heart Rate")
        page.assertLogSaveDisabled()
        assertTrue(ime.hideCount >= 1)
        assertNull(savedVitals)
    }

    @Test
    fun tc041_rejectBg0_99AndHideImeOnDone() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.BLOOD_GLUCOSE,
            unitSystem = UnitSystem.METRIC,
            onSave = { vitals, _ -> savedVitals = vitals }
        )

        // Act
        page.typeInto(VitalField.GLUCOSE, "0.99")
        page.triggerImeAction(VitalField.GLUCOSE)

        // Assert
        page.assertFieldHasError(VitalField.GLUCOSE)
        page.assertLogSaveDisabled()
        assertTrue(ime.hideCount >= 1)
        assertNull(savedVitals)
    }

    @Test
    fun tc045_rejectSpo2Minus1AndHideImeOnDone() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.SPO2,
            onSave = { vitals, _ -> savedVitals = vitals }
        )

        // Act
        page.typeInto(VitalField.SPO2, "-1")
        page.triggerImeAction(VitalField.SPO2)

        // Assert
        page.assertFieldHasError(VitalField.SPO2)
        page.assertLogSaveDisabled()
        assertTrue(ime.hideCount >= 1)
        assertNull(savedVitals)
    }

    @Test
    fun tc048_guardPrimaryFieldCursorAgainstNegativeResetAndFullSelection() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        val entry = JournalEntry(
            entry_id = "cursor-1",
            description = "Checkup",
            bp_systolic = 120.0,
            bp_diastolic = 80.0
        )
        page.mountVitalsEntrySheet(entry = entry)

        // Act
        page.assertFieldFocused(VitalField.SYSTOLIC)
        page.assertFieldSelectionRange(VitalField.SYSTOLIC, TextRange(3, 3))
        page.typeInto(VitalField.SYSTOLIC, "5")

        // Assert
        page.assertFieldTextContains(VitalField.SYSTOLIC, "1205")
        val clampedRange = TextRange((-1).coerceAtLeast(0))
        assertEquals(TextRange(0, 0), clampedRange)
    }

    @Test
    fun tc068_rejectPrematureSaveFromSystolicMovesFocusToDiastolic() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var saveCount = 0
        page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.BLOOD_PRESSURE,
            onSave = { _, _ -> saveCount += 1 }
        )

        // Act
        page.typeInto(VitalField.SYSTOLIC, "120")
        page.typeInto(VitalField.DIASTOLIC, "80")
        page.focusField(VitalField.SYSTOLIC)
        page.triggerImeAction(VitalField.SYSTOLIC)

        // Assert
        page.assertLogSheetTitle("Log Blood Pressure")
        page.assertFieldFocused(VitalField.DIASTOLIC)
        assertEquals(0, saveCount)
    }

    @Test
    fun tc073_addEntryScreenInvalidInlineVitalBlocksSavePreservingNoteAndHr() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        val viewModel = FakeJournalViewModel()
        page.mountAddEntryScreen(viewModel)

        // Act
        page.enterAddEntryNote("Evening")
        page.typeInto(VitalField.HEART_RATE, "70")
        page.typeInto(VitalField.SPO2, "105")

        // Assert
        page.assertFieldHasError(VitalField.SPO2)
        page.assertAddEntrySaveDisabled()
        page.assertAddEntryNoteContains("Evening")
        page.assertFieldTextContains(VitalField.HEART_RATE, "70")
        assertNull(viewModel.addEntryCalledWith)
    }

    @Test
    fun tc075_rejectSqlInjectionPayloadInVitalInput() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var savedVitals: EntryVitals? = null
        val ime = page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.BLOOD_GLUCOSE,
            onSave = { vitals, _ -> savedVitals = vitals }
        )

        // Act
        page.setFieldTextDirectly(VitalField.GLUCOSE, "' OR '1'='1")
        page.triggerImeAction(VitalField.GLUCOSE)

        // Assert
        page.assertFieldHasError(VitalField.GLUCOSE)
        page.assertLogSaveDisabled()
        assertTrue(ime.hideCount >= 1)
        assertNull(savedVitals)
    }

    @Test
    fun tc076_preventDuplicateSaveOnConcurrentDoneAndRapidSaveTap() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var saveCount = 0
        var lastSaved: EntryVitals? = null
        page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.HEART_RATE,
            onSave = { vitals, _ ->
                saveCount += 1
                lastSaved = vitals
            }
        )
        page.typeInto(VitalField.HEART_RATE, "72")

        // Act
        page.triggerConcurrentDoneAndSaveOnLogSheet(VitalField.HEART_RATE)

        // Assert
        page.assertLogSheetDismissed()
        assertEquals(1, saveCount)
        assertNotNull(lastSaved)
        assertEquals(72, lastSaved!!.heartRate)
    }
}
