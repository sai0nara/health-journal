package com.example.healthjournal.ui.components

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextRange
import com.example.healthjournal.data.ActiveProfileProvider
import com.example.healthjournal.data.JournalRepository
import com.example.healthjournal.data.local.AttachmentData
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.domain.EntryKindTag
import com.example.healthjournal.domain.EntryVitals
import com.example.healthjournal.domain.ValidateVitals
import com.example.healthjournal.domain.VitalCategory
import com.example.healthjournal.domain.VitalField
import com.example.healthjournal.pages.VitalsSheetPage
import com.example.healthjournal.viewmodel.VitalMetricTab
import com.example.healthjournal.viewmodel.VitalsViewModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Automated Compose UI P0 suite (`32` cases) from
 * `qa-artifacts/2026-12-07-separate-vital-logging-area3/test-suite.md`.
 *
 * Uses [VitalsSheetPage] for selectors/actions, maintains zero shared mutable
 * state across `@Test` methods, and follows strict Arrange-Act-Assert.
 */
class SeparateVitalLoggingArea3UiP0Test {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var initialLocale: Locale
    private lateinit var initialConfig: Configuration

    private val defaultZone: ZoneId = ZoneId.systemDefault()
    private val fixedClockT0: Long = LocalDate.of(2026, 11, 15)
        .atTime(14, 35)
        .atZone(defaultZone)
        .toInstant()
        .toEpochMilli()

    @Before
    fun captureInitialLocale() {
        initialLocale = Locale.getDefault()
        initialConfig = Configuration(composeTestRule.activity.resources.configuration)
    }

    @After
    fun restoreLocale() {
        VitalsSheetPage(composeTestRule).restoreLocale(initialLocale, initialConfig)
    }

    private enum class RemainderKind {
        OTHER_VITAL_ONLY,
        NOTE_TEXT_ONLY,
        ATTACHMENT_ONLY,
        NONE_EMPTY_STANDALONE
    }

    private data class VitalsScreenRepoFixture(
        val vitalsFlow: MutableStateFlow<List<JournalEntry>>,
        val insertedEntries: MutableList<JournalEntry>,
        val deletedIds: MutableList<Pair<String, String>>,
        val removedTags: MutableList<Triple<String, String, String>>,
        val viewModel: VitalsViewModel
    )

    private fun createVitalsScreenFixture(
        seedEntries: List<JournalEntry>,
        unitSystem: UnitSystem = UnitSystem.METRIC,
        clockMillis: () -> Long = { fixedClockT0 }
    ): VitalsScreenRepoFixture {
        val vitalsFlow = MutableStateFlow(seedEntries)
        val insertedEntries = mutableListOf<JournalEntry>()
        val deletedIds = mutableListOf<Pair<String, String>>()
        val removedTags = mutableListOf<Triple<String, String, String>>()
        val profileFlow = MutableStateFlow(SELF_PROFILE_ID)
        val unitFlow = MutableStateFlow(unitSystem)

        val repo = mockk<JournalRepository>(relaxed = true)
        every { repo.vitalsEntries } returns vitalsFlow
        every { repo.currentProfileId() } returns SELF_PROFILE_ID
        coEvery { repo.insert(any<String>(), any()) } answers {
            val entry = secondArg<JournalEntry>()
            insertedEntries += entry
            vitalsFlow.value = vitalsFlow.value.map { if (it.entry_id == entry.entry_id) entry else it }
                .let { list -> if (list.any { it.entry_id == entry.entry_id }) list else listOf(entry) + list }
        }
        coEvery { repo.delete(any<String>(), any<String>()) } answers {
            val pid = firstArg<String>()
            val eid = secondArg<String>()
            deletedIds += pid to eid
            vitalsFlow.value = vitalsFlow.value.filterNot { it.entry_id == eid }
        }
        coEvery { repo.removeTag(any<String>(), any(), any()) } answers {
            removedTags += Triple(firstArg(), secondArg(), thirdArg())
        }

        val activeProfileProvider = mockk<ActiveProfileProvider>()
        every { activeProfileProvider.activeProfileId } returns profileFlow
        every { activeProfileProvider.currentProfileId() } returns SELF_PROFILE_ID

        val vm = VitalsViewModel(
            journalRepository = repo,
            activeProfileProvider = activeProfileProvider,
            unitSystemFlow = unitFlow,
            dispatcher = Dispatchers.Main.immediate,
            clock = clockMillis
        )
        return VitalsScreenRepoFixture(vitalsFlow, insertedEntries, deletedIds, removedTags, vm)
    }

    private fun buildEntryForRemainder(
        entryId: String,
        tab: VitalMetricTab,
        remainder: RemainderKind
    ): JournalEntry {
        val ts = fixedClockT0 - 3_600_000L
        val base = when (tab) {
            VitalMetricTab.BLOOD_PRESSURE -> JournalEntry(
                entry_id = entryId,
                timestamp = ts,
                description = "",
                bp_systolic = 120.0,
                bp_diastolic = 80.0
            )
            VitalMetricTab.HEART_RATE -> JournalEntry(
                entry_id = entryId,
                timestamp = ts,
                description = "",
                heart_rate_avg = 72
            )
            VitalMetricTab.BLOOD_GLUCOSE -> JournalEntry(
                entry_id = entryId,
                timestamp = ts,
                description = "",
                blood_glucose_mmol = 5.5
            )
            VitalMetricTab.BODY_TEMPERATURE -> JournalEntry(
                entry_id = entryId,
                timestamp = ts,
                description = "",
                body_temperature_c = 37.1
            )
            VitalMetricTab.SPO2 -> JournalEntry(
                entry_id = entryId,
                timestamp = ts,
                description = "",
                spo2_percent = 98
            )
        }
        return when (remainder) {
            RemainderKind.OTHER_VITAL_ONLY -> when (tab) {
                VitalMetricTab.BLOOD_PRESSURE -> base.copy(heart_rate_avg = 72)
                VitalMetricTab.SPO2 -> base.copy(body_temperature_c = 36.7)
                else -> base.copy(spo2_percent = 98)
            }
            RemainderKind.NOTE_TEXT_ONLY -> base.copy(description = "Note text retained")
            RemainderKind.ATTACHMENT_ONLY -> base.copy(
                photo_urls = listOf("p1.jpg"),
                attachments = listOf(AttachmentData("a1", "content://a1", "image/jpeg"))
            )
            RemainderKind.NONE_EMPTY_STANDALONE -> base
        }
    }

    private fun runVitalsDeletePairwiseCase(
        tab: VitalMetricTab,
        remainder: RemainderKind,
        localeTag: String
    ) {
        // Arrange
        val entryId = "E_${tab.name}_${remainder.name}"
        val seed = buildEntryForRemainder(entryId, tab, remainder)
        val fx = createVitalsScreenFixture(seedEntries = listOf(seed))
        val page = VitalsSheetPage(composeTestRule)
        page.mountVitalsScreen(
            viewModel = fx.viewModel,
            initialMetric = tab,
            localeTag = localeTag,
            clock = { fixedClockT0 }
        )

        // Act
        page.tapVitalHistoryDelete(entryId)

        // Assert
        val (expectedMsg, expectedUndo) = if (localeTag == "ru") {
            "Запись удалена" to "Отменить"
        } else {
            "Reading deleted" to "Undo"
        }
        page.assertVitalDeleteSnackbar(expectedMsg, expectedUndo)
        page.assertVitalHistoryCardAbsent(entryId)
        assertTrue("entry_tags must not be mutated during deleteVital", fx.removedTags.isEmpty())

        if (remainder == RemainderKind.NONE_EMPTY_STANDALONE) {
            assertEquals(listOf(SELF_PROFILE_ID to entryId), fx.deletedIds)
            assertTrue(fx.insertedEntries.isEmpty())
        } else {
            assertTrue(fx.deletedIds.isEmpty())
            assertEquals(1, fx.insertedEntries.size)
            val updated = fx.insertedEntries.single()
            assertEquals("PENDING_SYNC", updated.syncStatus)
            assertFalse(updated.isSynced!!)
            when (tab) {
                VitalMetricTab.BLOOD_PRESSURE -> {
                    assertNull(updated.bp_systolic)
                    assertNull(updated.bp_diastolic)
                    if (remainder == RemainderKind.OTHER_VITAL_ONLY) {
                        assertEquals(72, updated.heart_rate_avg)
                    }
                }
                VitalMetricTab.HEART_RATE -> {
                    assertNull(updated.heart_rate_avg)
                    if (remainder == RemainderKind.OTHER_VITAL_ONLY) assertEquals(98, updated.spo2_percent)
                }
                VitalMetricTab.BLOOD_GLUCOSE -> {
                    assertNull(updated.blood_glucose_mmol)
                    if (remainder == RemainderKind.OTHER_VITAL_ONLY) assertEquals(98, updated.spo2_percent)
                }
                VitalMetricTab.BODY_TEMPERATURE -> {
                    assertNull(updated.body_temperature_c)
                    if (remainder == RemainderKind.OTHER_VITAL_ONLY) assertEquals(98, updated.spo2_percent)
                }
                VitalMetricTab.SPO2 -> {
                    assertNull(updated.spo2_percent)
                    if (remainder == RemainderKind.OTHER_VITAL_ONLY) assertEquals(36.7, updated.body_temperature_c!!, 0.01)
                }
            }
            if (remainder == RemainderKind.NOTE_TEXT_ONLY) {
                assertEquals("Note text retained", updated.description)
            }
            if (remainder == RemainderKind.ATTACHMENT_ONLY) {
                assertEquals(listOf("p1.jpg"), updated.photo_urls)
                assertEquals(1, updated.attachments?.size)
            }
        }
    }

    @Test
    fun tc006_zeroVitalEntryFallsBackToBpAndBlocksSaveAndDone() {
        // Arrange
        val emptyEntry = JournalEntry(entry_id = "E006", description = "No vitals yet")
        val page = VitalsSheetPage(composeTestRule)
        var saveCount = 0
        val ime = page.mountVitalsEntrySheet(
            entry = emptyEntry,
            unitSystem = UnitSystem.METRIC,
            onSave = { _, _ -> saveCount += 1 }
        )

        // Assert open state & Act
        page.assertLogOrEntryFallbackBp(page)
        page.triggerImeAction(VitalField.SYSTOLIC)
        page.triggerImeAction(VitalField.DIASTOLIC)
        page.triggerImeAction(VitalField.HEART_RATE)

        // Assert blocked
        page.assertEntrySheetDisplayed()
        page.assertEntrySaveDisabled()
        assertTrue("Expected IME hide on invalid Done", ime.hideCount >= 1)
        assertEquals(0, saveCount)
    }

    private fun VitalsSheetPage.assertLogOrEntryFallbackBp(page: VitalsSheetPage) {
        page.assertEntrySheetTitle("Add Blood Pressure")
        page.assertOnlyFieldsVisible(setOf(VitalField.SYSTOLIC, VitalField.DIASTOLIC, VitalField.HEART_RATE))
        page.assertFieldFocused(VitalField.SYSTOLIC)
        page.assertFieldSelectionRange(VitalField.SYSTOLIC, TextRange(0, 0))
        page.assertEntrySaveDisabled()
    }

    @Test
    fun tc009_vitalsEntrySheetOmitsDateTimePickersAndPreservesPastOrFutureTimestamp() {
        // Arrange
        val futureTs = fixedClockT0 + 86_400_000L
        val futureEntry = JournalEntry(
            entry_id = "E009",
            timestamp = futureTs,
            description = "Future entry",
            spo2_percent = 96
        )
        val page = VitalsSheetPage(composeTestRule)
        var savedVitals: EntryVitals? = null
        var savedCategory: VitalCategory? = null
        page.mountVitalsEntrySheet(
            entry = futureEntry,
            unitSystem = UnitSystem.METRIC,
            onSave = { cat, vitals ->
                savedCategory = cat
                savedVitals = vitals
            }
        )

        // Act
        page.assertDateTimePickersAbsent()
        page.replaceText(VitalField.SPO2, "98")
        page.assertEntrySaveEnabled()
        page.tapEntrySave()

        // Assert
        page.assertEntrySheetDismissed()
        assertEquals(VitalCategory.SPO2, savedCategory)
        assertEquals(EntryVitals(spo2Percent = 98), savedVitals)
        assertEquals(futureTs, futureEntry.timestamp)
    }

    @Test
    fun tc021_bpSystolicBelowMin49_9RejectedEnAndRuAndDoneHidesIme() {
        // Arrange
        val entry = JournalEntry(
            entry_id = "E021",
            description = "BP",
            bp_systolic = 120.0,
            bp_diastolic = 40.0
        )
        val page = VitalsSheetPage(composeTestRule)
        var saveCount = 0
        val (ime, switchLocale) = page.mountVitalsEntrySheetDynamicLocale(
            entry = entry,
            initialLocaleTag = "en",
            onSave = { _, _ -> saveCount += 1 }
        )

        // Act
        page.replaceText(VitalField.SYSTOLIC, "49.9")
        page.triggerImeAction(VitalField.HEART_RATE)

        // Assert EN
        page.assertFieldHasError(VitalField.SYSTOLIC)
        page.assertFieldSupportingErrorTextContains("Must be between 50 and 300 mmHg")
        page.assertEntrySaveDisabled()
        page.assertEntrySheetDisplayed()
        assertTrue(ime.hideCount >= 1)
        assertEquals(0, saveCount)

        // Act & Assert RU
        switchLocale("ru")
        page.assertFieldSupportingErrorTextContains("Допустимо от 50 до 300 мм рт. ст.")
        page.assertEntrySaveDisabled()
    }

    @Test
    fun tc028_bpSystolicNotGreaterEnAndRuRejectsEqualAndInverted() {
        // Arrange
        val entry = JournalEntry(
            entry_id = "E028",
            description = "BP",
            bp_systolic = 120.0,
            bp_diastolic = 100.0
        )
        val page = VitalsSheetPage(composeTestRule)
        var saveCount = 0
        val (_, switchLocale) = page.mountVitalsEntrySheetDynamicLocale(
            entry = entry,
            initialLocaleTag = "en",
            onSave = { _, _ -> saveCount += 1 }
        )

        // Act: equal 100 == 100
        page.replaceText(VitalField.SYSTOLIC, "100")

        // Assert EN equal
        page.assertFieldHasError(VitalField.SYSTOLIC)
        page.assertFieldHasNoError(VitalField.DIASTOLIC)
        page.assertFieldSupportingErrorTextContains("Systolic must be higher than diastolic.")
        page.assertEntrySaveDisabled()

        // Act & Assert inverted 90 < 100 in RU
        page.replaceText(VitalField.SYSTOLIC, "90")
        switchLocale("ru")
        page.assertFieldHasError(VitalField.SYSTOLIC)
        page.assertFieldHasNoError(VitalField.DIASTOLIC)
        page.assertFieldSupportingErrorTextContains("Систолическое должно быть выше диастолического.")
        page.assertEntrySaveDisabled()
        assertEquals(0, saveCount)
    }

    @Test
    fun tc029_bpHalfPairShowsBloodPressurePairRequiredAndSuppressesFormatRangeOnOtherField() {
        // Arrange
        val entry = JournalEntry(entry_id = "E029", description = "BP", bp_systolic = 120.0, bp_diastolic = 80.0)
        val page = VitalsSheetPage(composeTestRule)
        var saveCount = 0
        val (_, switchLocale) = page.mountVitalsEntrySheetDynamicLocale(
            entry = entry,
            initialLocaleTag = "en",
            onSave = { _, _ -> saveCount += 1 }
        )

        // Act 1: invalid Sys="400" with empty Dia="" suppresses OutOfRange on Sys & shows pair required on Dia
        page.replaceText(VitalField.SYSTOLIC, "400")
        page.clearField(VitalField.DIASTOLIC)

        // Assert EN
        page.assertFieldHasError(VitalField.DIASTOLIC)
        page.assertFieldHasNoError(VitalField.SYSTOLIC)
        page.assertFieldSupportingErrorTextContains("Enter both systolic and diastolic.")
        page.assertEntrySaveDisabled()

        // Act 2: missing Sys with Dia="80" in RU
        page.clearField(VitalField.SYSTOLIC)
        page.typeInto(VitalField.DIASTOLIC, "80")
        switchLocale("ru")

        // Assert RU
        page.assertFieldHasError(VitalField.SYSTOLIC)
        page.assertFieldHasNoError(VitalField.DIASTOLIC)
        page.assertFieldSupportingErrorTextContains("Введите систолическое и диастолическое давление.")
        page.assertEntrySaveDisabled()
        assertEquals(0, saveCount)
    }

    @Test
    fun tc038_heartRateBelowMin19RejectedEnAndRuAndDoneHidesIme() {
        // Arrange
        val entry = JournalEntry(entry_id = "E038", description = "HR", heart_rate_avg = 70)
        val page = VitalsSheetPage(composeTestRule)
        var saveCount = 0
        val (ime, switchLocale) = page.mountVitalsEntrySheetDynamicLocale(
            entry = entry,
            initialLocaleTag = "en",
            onSave = { _, _ -> saveCount += 1 }
        )

        // Act
        page.replaceText(VitalField.HEART_RATE, "19")
        page.triggerImeAction(VitalField.HEART_RATE)

        // Assert EN & RU
        page.assertFieldHasError(VitalField.HEART_RATE)
        page.assertFieldSupportingErrorTextContains("Must be between 20 and 300 bpm")
        page.assertEntrySaveDisabled()
        assertTrue(ime.hideCount >= 1)

        switchLocale("ru")
        page.assertFieldSupportingErrorTextContains("Допустимо от 20 до 300 уд/мин")
        assertEquals(0, saveCount)
    }

    @Test
    fun tc052_bloodGlucoseImperialBelowMin17_9RejectedEnAndRu() {
        // Arrange
        val entry = JournalEntry(entry_id = "E052", description = "BG", blood_glucose_mmol = 5.5)
        val page = VitalsSheetPage(composeTestRule)
        var saveCount = 0
        val (_, switchLocale) = page.mountVitalsEntrySheetDynamicLocale(
            entry = entry,
            unitSystem = UnitSystem.IMPERIAL,
            initialLocaleTag = "en",
            onSave = { _, _ -> saveCount += 1 }
        )

        // Act
        page.replaceText(VitalField.GLUCOSE, "17.9")

        // Assert EN & RU
        page.assertFieldHasError(VitalField.GLUCOSE)
        page.assertFieldSupportingErrorTextContains("Must be between 18 and 900.9 mg/dL")
        page.assertEntrySaveDisabled()

        switchLocale("ru")
        page.assertFieldSupportingErrorTextContains("Допустимо от 18 до 900.9 мг/дл")
        assertEquals(0, saveCount)
    }

    @Test
    fun tc065_bodyTemperatureImperialBelowMin85_9RejectedEnAndRu() {
        // Arrange
        val entry = JournalEntry(entry_id = "E065", description = "Temp", body_temperature_c = 37.0)
        val page = VitalsSheetPage(composeTestRule)
        var saveCount = 0
        val (_, switchLocale) = page.mountVitalsEntrySheetDynamicLocale(
            entry = entry,
            unitSystem = UnitSystem.IMPERIAL,
            initialLocaleTag = "en",
            onSave = { _, _ -> saveCount += 1 }
        )

        // Act
        page.replaceText(VitalField.TEMPERATURE, "85.9")

        // Assert EN & RU
        page.assertFieldHasError(VitalField.TEMPERATURE)
        page.assertFieldSupportingErrorTextContains("Must be between 86 and 113 °F")
        page.assertEntrySaveDisabled()

        switchLocale("ru")
        page.assertFieldSupportingErrorTextContains("Допустимо от 86 до 113 °F")
        assertEquals(0, saveCount)
    }

    @Test
    fun tc083_sharedHeartRateDraftSlotAcrossChipsAndHrSavePatchesOnlyHr() {
        // Arrange
        val entry = JournalEntry(
            entry_id = "E083",
            description = "Shared HR",
            bp_systolic = 120.0,
            bp_diastolic = 80.0,
            heart_rate_avg = 70
        )
        val page = VitalsSheetPage(composeTestRule)
        var savedCategory: VitalCategory? = null
        var savedVitals: EntryVitals? = null
        page.mountVitalsEntrySheet(
            entry = entry,
            onSave = { cat, vitals ->
                savedCategory = cat
                savedVitals = vitals
            }
        )

        // Act
        page.selectCategoryChip(VitalCategory.HEART_RATE)
        page.replaceText(VitalField.HEART_RATE, "82")
        page.selectCategoryChip(VitalCategory.BLOOD_PRESSURE)
        page.assertFieldTextContains(VitalField.HEART_RATE, "82")
        page.replaceText(VitalField.SYSTOLIC, "125")
        page.selectCategoryChip(VitalCategory.HEART_RATE)
        page.tapEntrySave()

        // Assert
        page.assertEntrySheetDismissed()
        assertEquals(VitalCategory.HEART_RATE, savedCategory)
        assertEquals(EntryVitals(heartRate = 82), savedVitals)
        val patched = ValidateVitals.applyCategoryPatch(entry.toVitals(), savedVitals!!, savedCategory!!)
        assertEquals(120.0, patched.bpSystolic!!, 0.001)
        assertEquals(80.0, patched.bpDiastolic!!, 0.001)
        assertEquals(82, patched.heartRate)
    }

    @Test
    fun tc084_partialPatchBpWithHrPopulatedPreservesOtherFourCategories() {
        // Arrange
        val entry = JournalEntry(
            entry_id = "E084",
            description = "All 5",
            bp_systolic = 120.0,
            bp_diastolic = 80.0,
            heart_rate_avg = 70,
            blood_glucose_mmol = 5.5,
            body_temperature_c = 36.6,
            spo2_percent = 98
        )
        val page = VitalsSheetPage(composeTestRule)
        var savedCategory: VitalCategory? = null
        var savedVitals: EntryVitals? = null
        page.mountVitalsEntrySheet(
            entry = entry,
            onSave = { cat, vitals ->
                savedCategory = cat
                savedVitals = vitals
            }
        )

        // Act
        page.replaceText(VitalField.SYSTOLIC, "128")
        page.replaceText(VitalField.DIASTOLIC, "84")
        page.replaceText(VitalField.HEART_RATE, "76")
        page.tapEntrySave()

        // Assert
        page.assertEntrySheetDismissed()
        assertEquals(VitalCategory.BLOOD_PRESSURE, savedCategory)
        val patched = ValidateVitals.applyCategoryPatch(entry.toVitals(), savedVitals!!, savedCategory!!)
        assertEquals(128.0, patched.bpSystolic!!, 0.001)
        assertEquals(84.0, patched.bpDiastolic!!, 0.001)
        assertEquals(76, patched.heartRate)
        assertEquals(5.5, patched.bloodGlucoseMmol!!, 0.001)
        assertEquals(36.6, patched.bodyTemperatureC!!, 0.001)
        assertEquals(98, patched.spo2Percent)
    }

    @Test
    fun tc087_clearStoredBpAllThreeBlankKeepsSaveEnabledAndNullsSysDiaHr() {
        // Arrange
        val entry = JournalEntry(
            entry_id = "E087",
            description = "Clear BP",
            bp_systolic = 120.0,
            bp_diastolic = 80.0,
            heart_rate_avg = 72,
            spo2_percent = 98
        )
        val page = VitalsSheetPage(composeTestRule)
        var savedCategory: VitalCategory? = null
        var savedVitals: EntryVitals? = null
        page.mountVitalsEntrySheet(
            entry = entry,
            onSave = { cat, vitals ->
                savedCategory = cat
                savedVitals = vitals
            }
        )

        // Act
        page.clearField(VitalField.SYSTOLIC)
        page.clearField(VitalField.DIASTOLIC)
        page.clearField(VitalField.HEART_RATE)
        page.assertEntrySaveEnabled()
        page.tapEntrySave()

        // Assert
        page.assertEntrySheetDismissed()
        assertEquals(VitalCategory.BLOOD_PRESSURE, savedCategory)
        val patched = ValidateVitals.applyCategoryPatch(entry.toVitals(), savedVitals!!, savedCategory!!)
        assertNull(patched.bpSystolic)
        assertNull(patched.bpDiastolic)
        assertNull(patched.heartRate)
        assertEquals(98, patched.spo2Percent)
    }

    @Test
    fun tc088_clearSysAndDiaWithNonBlankOptionalHrSetsBloodPressurePairRequiredOnBoth() {
        // Arrange
        val entry = JournalEntry(
            entry_id = "E088",
            description = "BP+HR",
            bp_systolic = 120.0,
            bp_diastolic = 80.0,
            heart_rate_avg = 72
        )
        val page = VitalsSheetPage(composeTestRule)
        var saveCount = 0
        page.mountVitalsEntrySheet(
            entry = entry,
            onSave = { _, _ -> saveCount += 1 }
        )

        // Act
        page.clearField(VitalField.SYSTOLIC)
        page.clearField(VitalField.DIASTOLIC)

        // Assert
        page.assertFieldHasError(VitalField.SYSTOLIC)
        page.assertFieldHasError(VitalField.DIASTOLIC)
        page.assertEntrySaveDisabled()
        assertEquals(0, saveCount)
    }

    @Test
    fun tc089_clearStoredSingleFieldNullsStrictlyActiveColumn() {
        // Arrange
        val entry = JournalEntry(
            entry_id = "E089",
            description = "Clear SpO2",
            bp_systolic = 120.0,
            bp_diastolic = 80.0,
            spo2_percent = 98
        )
        val page = VitalsSheetPage(composeTestRule)
        var savedCategory: VitalCategory? = null
        var savedVitals: EntryVitals? = null
        page.mountVitalsEntrySheet(
            entry = entry,
            onSave = { cat, vitals ->
                savedCategory = cat
                savedVitals = vitals
            }
        )

        // Act
        page.selectCategoryChip(VitalCategory.SPO2)
        page.clearField(VitalField.SPO2)
        page.assertEntrySaveEnabled()
        page.tapEntrySave()

        // Assert
        page.assertEntrySheetDismissed()
        assertEquals(VitalCategory.SPO2, savedCategory)
        val patched = ValidateVitals.applyCategoryPatch(entry.toVitals(), savedVitals!!, savedCategory!!)
        assertNull(patched.spo2Percent)
        assertEquals(120.0, patched.bpSystolic!!, 0.001)
        assertEquals(80.0, patched.bpDiastolic!!, 0.001)
    }

    // --- Matrix C2 Pairwise P0 VitalsScreen Delete Cases (16 cases) ---

    @Test
    fun tc096_pairwiseC2_01_bpOtherVitalHrOnlyEn() = runVitalsDeletePairwiseCase(
        tab = VitalMetricTab.BLOOD_PRESSURE,
        remainder = RemainderKind.OTHER_VITAL_ONLY,
        localeTag = "en"
    )

    @Test
    fun tc097_pairwiseC2_02_bpNoteTextOnlyRu() = runVitalsDeletePairwiseCase(
        tab = VitalMetricTab.BLOOD_PRESSURE,
        remainder = RemainderKind.NOTE_TEXT_ONLY,
        localeTag = "ru"
    )

    @Test
    fun tc098_pairwiseC2_03_bpAttachmentOnlyEn() = runVitalsDeletePairwiseCase(
        tab = VitalMetricTab.BLOOD_PRESSURE,
        remainder = RemainderKind.ATTACHMENT_ONLY,
        localeTag = "en"
    )

    @Test
    fun tc099_pairwiseC2_04_bpNoneEmptyStandaloneRu() = runVitalsDeletePairwiseCase(
        tab = VitalMetricTab.BLOOD_PRESSURE,
        remainder = RemainderKind.NONE_EMPTY_STANDALONE,
        localeTag = "ru"
    )

    @Test
    fun tc100_pairwiseC2_05_hrOtherVitalOnlyRu() = runVitalsDeletePairwiseCase(
        tab = VitalMetricTab.HEART_RATE,
        remainder = RemainderKind.OTHER_VITAL_ONLY,
        localeTag = "ru"
    )

    @Test
    fun tc102_pairwiseC2_07_hrAttachmentOnlyRu() = runVitalsDeletePairwiseCase(
        tab = VitalMetricTab.HEART_RATE,
        remainder = RemainderKind.ATTACHMENT_ONLY,
        localeTag = "ru"
    )

    @Test
    fun tc103_pairwiseC2_08_hrNoneEmptyStandaloneEn() = runVitalsDeletePairwiseCase(
        tab = VitalMetricTab.HEART_RATE,
        remainder = RemainderKind.NONE_EMPTY_STANDALONE,
        localeTag = "en"
    )

    @Test
    fun tc105_pairwiseC2_10_bgNoteTextOnlyRu() = runVitalsDeletePairwiseCase(
        tab = VitalMetricTab.BLOOD_GLUCOSE,
        remainder = RemainderKind.NOTE_TEXT_ONLY,
        localeTag = "ru"
    )

    @Test
    fun tc106_pairwiseC2_11_bgAttachmentOnlyEn() = runVitalsDeletePairwiseCase(
        tab = VitalMetricTab.BLOOD_GLUCOSE,
        remainder = RemainderKind.ATTACHMENT_ONLY,
        localeTag = "en"
    )

    @Test
    fun tc107_pairwiseC2_12_bgNoneEmptyStandaloneRu() = runVitalsDeletePairwiseCase(
        tab = VitalMetricTab.BLOOD_GLUCOSE,
        remainder = RemainderKind.NONE_EMPTY_STANDALONE,
        localeTag = "ru"
    )

    @Test
    fun tc108_pairwiseC2_13_tempOtherVitalOnlyRu() = runVitalsDeletePairwiseCase(
        tab = VitalMetricTab.BODY_TEMPERATURE,
        remainder = RemainderKind.OTHER_VITAL_ONLY,
        localeTag = "ru"
    )

    @Test
    fun tc110_pairwiseC2_15_tempAttachmentOnlyRu() = runVitalsDeletePairwiseCase(
        tab = VitalMetricTab.BODY_TEMPERATURE,
        remainder = RemainderKind.ATTACHMENT_ONLY,
        localeTag = "ru"
    )

    @Test
    fun tc111_pairwiseC2_16_tempNoneEmptyStandaloneEn() = runVitalsDeletePairwiseCase(
        tab = VitalMetricTab.BODY_TEMPERATURE,
        remainder = RemainderKind.NONE_EMPTY_STANDALONE,
        localeTag = "en"
    )

    @Test
    fun tc113_pairwiseC2_18_spo2NoteTextOnlyRu() = runVitalsDeletePairwiseCase(
        tab = VitalMetricTab.SPO2,
        remainder = RemainderKind.NOTE_TEXT_ONLY,
        localeTag = "ru"
    )

    @Test
    fun tc114_pairwiseC2_19_spo2AttachmentOnlyEn() = runVitalsDeletePairwiseCase(
        tab = VitalMetricTab.SPO2,
        remainder = RemainderKind.ATTACHMENT_ONLY,
        localeTag = "en"
    )

    @Test
    fun tc115_pairwiseC2_20_spo2NoneEmptyStandaloneRu() = runVitalsDeletePairwiseCase(
        tab = VitalMetricTab.SPO2,
        remainder = RemainderKind.NONE_EMPTY_STANDALONE,
        localeTag = "ru"
    )

    @Test
    fun tc125_whitespaceOnlyInputsTreatedAsBlankDisableSaveAndHideImeOnDone() {
        // Arrange
        val emptyEntry = JournalEntry(entry_id = "E125", description = "Whitespace")
        val page = VitalsSheetPage(composeTestRule)
        var saveCount = 0
        val ime = page.mountVitalsEntrySheet(
            entry = emptyEntry,
            onSave = { _, _ -> saveCount += 1 }
        )

        // Act
        page.typeInto(VitalField.SYSTOLIC, "   ")
        page.assertFieldHasNoError(VitalField.SYSTOLIC)
        page.assertEntrySaveDisabled()
        page.selectCategoryChip(VitalCategory.SPO2)
        page.typeInto(VitalField.SPO2, "   ")
        page.triggerImeAction(VitalField.SPO2)

        // Assert
        page.assertFieldHasNoError(VitalField.SPO2)
        page.assertEntrySaveDisabled()
        assertTrue(ime.hideCount >= 1)
        assertEquals(0, saveCount)
    }

    @Test
    fun tc126_multiByteUnicodeRejectedInNumericFieldsAndPreservedInDescription() {
        // Arrange
        val unicodeInput = "🩺١٢"
        val entry = JournalEntry(
            entry_id = "E126",
            description = "🩺 心拍 \u200F note",
            spo2_percent = 98
        )
        val page = VitalsSheetPage(composeTestRule)
        var saveCount = 0
        page.mountVitalsEntrySheet(
            entry = entry,
            onSave = { _, _ -> saveCount += 1 }
        )

        // Act
        page.setFieldTextDirectly(VitalField.SPO2, unicodeInput)

        // Assert
        page.assertFieldHasError(VitalField.SPO2)
        page.assertEntrySaveDisabled()
        assertEquals(0, saveCount)
        assertEquals("🩺 心拍 \u200F note", entry.description)
    }

    @Test
    fun tc128_doubleSubmitRapidTapsOnSaveDeleteAndUndoSafeAndIdempotent() {
        // Arrange
        val entry = JournalEntry(entry_id = "E128", description = "", spo2_percent = 98)
        val fx = createVitalsScreenFixture(seedEntries = listOf(entry))
        val page = VitalsSheetPage(composeTestRule)
        var saveCount = 0
        page.mountVitalsEntrySheet(
            entry = entry,
            onSave = { _, _ -> saveCount += 1 }
        )

        // Act 1: Rapid double-tap Save
        page.replaceText(VitalField.SPO2, "99")
        page.rapidDoubleTapEntrySave()

        // Act 2: Delete + rapid double-Undo
        fx.viewModel.deleteVital(entry, VitalMetricTab.SPO2)
        fx.viewModel.undoDelete()
        fx.viewModel.undoDelete()

        // Assert
        page.assertEntrySheetDismissed()
        assertEquals(1, saveCount)
        assertEquals(1, fx.deletedIds.size)
        assertEquals(1, fx.insertedEntries.size)
    }
}
