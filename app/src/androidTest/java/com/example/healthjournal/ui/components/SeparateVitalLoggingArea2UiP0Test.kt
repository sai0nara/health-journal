package com.example.healthjournal.ui.components

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.text.TextRange
import com.example.healthjournal.data.ActiveProfileProvider
import com.example.healthjournal.data.BodyMeasurementRepository
import com.example.healthjournal.data.GoalsRepository
import com.example.healthjournal.data.JournalRepository
import com.example.healthjournal.data.PresetRepository
import com.example.healthjournal.data.WorkoutRepository
import com.example.healthjournal.data.local.BodyMeasurementEntry
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.data.local.WorkoutPreset
import com.example.healthjournal.data.local.WorkoutSession
import com.example.healthjournal.domain.EntryKindTag
import com.example.healthjournal.domain.EntryVitals
import com.example.healthjournal.domain.VitalCategory
import com.example.healthjournal.domain.VitalField
import com.example.healthjournal.pages.VitalsSheetPage
import com.example.healthjournal.viewmodel.TodayDashboardViewModel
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Automated Compose UI P0 suite (`32` cases) from
 * `qa-artifacts/2026-12-06-separate-vital-logging-area2/test-suite.md`.
 *
 * Uses [VitalsSheetPage] for selectors/actions, maintains zero shared mutable
 * state across `@Test` methods, and follows strict Arrange-Act-Assert.
 */
class SeparateVitalLoggingArea2UiP0Test {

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

    private enum class PairwiseEntryPoint {
        FAB,
        EMPTY_CTA,
        QUICK_LOG
    }

    private data class InMemoryRepoFixture(
        val journalRepository: JournalRepository,
        val vitalsFlow: MutableStateFlow<List<JournalEntry>>,
        val allEntriesFlow: MutableStateFlow<List<JournalEntry>>,
        val insertedEntries: MutableList<JournalEntry>,
        val addedTags: MutableList<Triple<String, String, String>>,
        val vitalsViewModel: VitalsViewModel,
        val todayViewModel: TodayDashboardViewModel
    )

    private fun createInMemoryFixture(
        seedEntries: List<JournalEntry> = emptyList(),
        clockMillis: () -> Long = { fixedClockT0 }
    ): InMemoryRepoFixture {
        val vitalsFlow = MutableStateFlow(seedEntries)
        val allEntriesFlow = MutableStateFlow(seedEntries)
        val insertedEntries = mutableListOf<JournalEntry>()
        val addedTags = mutableListOf<Triple<String, String, String>>()
        val profileFlow = MutableStateFlow(SELF_PROFILE_ID)
        val unitFlow = MutableStateFlow(UnitSystem.METRIC)

        val journalRepository = mockk<JournalRepository>(relaxed = true)
        every { journalRepository.vitalsEntries } returns vitalsFlow
        every { journalRepository.allEntries } returns allEntriesFlow
        every { journalRepository.currentProfileId() } returns SELF_PROFILE_ID
        coEvery { journalRepository.insert(any<String>(), any()) } answers {
            val entry = secondArg<JournalEntry>()
            insertedEntries += entry
            val updated = listOf(entry) + vitalsFlow.value
            vitalsFlow.value = updated
            allEntriesFlow.value = listOf(entry) + allEntriesFlow.value
        }
        coEvery { journalRepository.addTag(any<String>(), any(), any()) } answers {
            addedTags += Triple(firstArg(), secondArg(), thirdArg())
        }

        val activeProfileProvider = mockk<ActiveProfileProvider>()
        every { activeProfileProvider.activeProfileId } returns profileFlow
        every { activeProfileProvider.currentProfileId() } returns SELF_PROFILE_ID

        val workoutRepository = mockk<WorkoutRepository>(relaxed = true)
        every { workoutRepository.completedSessions } returns MutableStateFlow(emptyList<WorkoutSession>())

        val measurementRepository = mockk<BodyMeasurementRepository>(relaxed = true)
        every { measurementRepository.allEntries } returns MutableStateFlow(emptyList<BodyMeasurementEntry>())

        val goalsRepository = mockk<GoalsRepository>(relaxed = true)
        every { goalsRepository.workoutWeeklyTarget } returns MutableStateFlow(GoalsRepository.DEFAULT_WORKOUT_WEEKLY_TARGET)

        val presetRepository = mockk<PresetRepository>(relaxed = true)
        every { presetRepository.presets } returns MutableStateFlow(emptyList<WorkoutPreset>())

        val vitalsVm = VitalsViewModel(
            journalRepository = journalRepository,
            activeProfileProvider = activeProfileProvider,
            unitSystemFlow = unitFlow,
            dispatcher = Dispatchers.Main.immediate,
            clock = clockMillis
        )
        val todayVm = TodayDashboardViewModel(
            journalRepository = journalRepository,
            workoutRepository = workoutRepository,
            measurementRepository = measurementRepository,
            goalsRepository = goalsRepository,
            presetRepository = presetRepository,
            activeProfileProvider = activeProfileProvider,
            unitSystemFlow = unitFlow,
            zoneIdProvider = { defaultZone },
            nowMillisProvider = clockMillis
        )
        return InMemoryRepoFixture(
            journalRepository = journalRepository,
            vitalsFlow = vitalsFlow,
            allEntriesFlow = allEntriesFlow,
            insertedEntries = insertedEntries,
            addedTags = addedTags,
            vitalsViewModel = vitalsVm,
            todayViewModel = todayVm
        )
    }

    private fun seedEntryForTab(tab: VitalMetricTab): JournalEntry = when (tab) {
        VitalMetricTab.BLOOD_PRESSURE -> JournalEntry(
            entry_id = "seed-bp",
            description = EntryKindTag.VITALS_DESCRIPTION,
            timestamp = fixedClockT0 - 3_600_000L,
            bp_systolic = 118.0,
            bp_diastolic = 76.0
        )
        VitalMetricTab.HEART_RATE -> JournalEntry(
            entry_id = "seed-hr",
            description = EntryKindTag.VITALS_DESCRIPTION,
            timestamp = fixedClockT0 - 3_600_000L,
            heart_rate_avg = 68
        )
        VitalMetricTab.BLOOD_GLUCOSE -> JournalEntry(
            entry_id = "seed-bg",
            description = EntryKindTag.VITALS_DESCRIPTION,
            timestamp = fixedClockT0 - 3_600_000L,
            blood_glucose_mmol = 5.2
        )
        VitalMetricTab.BODY_TEMPERATURE -> JournalEntry(
            entry_id = "seed-temp",
            description = EntryKindTag.VITALS_DESCRIPTION,
            timestamp = fixedClockT0 - 3_600_000L,
            body_temperature_c = 36.5
        )
        VitalMetricTab.SPO2 -> JournalEntry(
            entry_id = "seed-spo2",
            description = EntryKindTag.VITALS_DESCRIPTION,
            timestamp = fixedClockT0 - 3_600_000L,
            spo2_percent = 98
        )
    }

    private fun runPairwiseConfigCase(
        entryPoint: PairwiseEntryPoint,
        tab: VitalMetricTab,
        is24Hour: Boolean,
        localeTag: String,
        touchExploration: Boolean,
        inputValues: Map<VitalField, String>,
        expectedTitle: String,
        assertExtraAccessibilityTargets: Boolean = false,
        assertPersisted: (JournalEntry) -> Unit
    ) {
        // Arrange
        val seed = if (entryPoint == PairwiseEntryPoint.FAB) listOf(seedEntryForTab(tab)) else emptyList()
        val fx = createInMemoryFixture(seedEntries = seed)
        val page = VitalsSheetPage(composeTestRule)
        val ime = when (entryPoint) {
            PairwiseEntryPoint.FAB -> page.mountVitalsScreen(
                viewModel = fx.vitalsViewModel,
                initialMetric = tab,
                localeTag = localeTag,
                touchExploration = touchExploration,
                clock = { fixedClockT0 },
                is24HourOverride = is24Hour
            )
            PairwiseEntryPoint.EMPTY_CTA -> page.mountVitalsScreen(
                viewModel = fx.vitalsViewModel,
                initialMetric = tab,
                localeTag = localeTag,
                touchExploration = touchExploration,
                clock = { fixedClockT0 },
                is24HourOverride = is24Hour
            )
            PairwiseEntryPoint.QUICK_LOG -> page.mountMainScreenWithTodayVm(
                viewModel = fx.todayViewModel,
                localeTag = localeTag,
                touchExploration = touchExploration,
                clock = { fixedClockT0 },
                is24HourOverride = is24Hour
            )
        }

        // Act
        when (entryPoint) {
            PairwiseEntryPoint.FAB -> page.tapVitalsFab()
            PairwiseEntryPoint.EMPTY_CTA -> page.tapVitalsEmptyCta()
            PairwiseEntryPoint.QUICK_LOG -> {
                page.tapTodayQuickLogFab()
                val quickLogLabel = if (localeTag == "ru") "Записать показатели" else "Log Vitals"
                val pickerTitle = if (localeTag == "ru") "Выберите показатель" else "Choose Vital to Log"
                page.assertQuickLogVitalsLabel(quickLogLabel)
                page.tapQuickLogVitals()
                page.assertQuickLogPickerTitle(pickerTitle)
                page.selectQuickLogVital(tab)
                page.assertQuickLogSheetDismissed()
            }
        }

        // Assert open state (title, cursor 0, TalkBack IME suppression/display, timeFormat)
        page.assertLogSheetTitle(expectedTitle)
        val firstField = when (tab) {
            VitalMetricTab.BLOOD_PRESSURE -> VitalField.SYSTOLIC
            VitalMetricTab.HEART_RATE -> VitalField.HEART_RATE
            VitalMetricTab.BLOOD_GLUCOSE -> VitalField.GLUCOSE
            VitalMetricTab.BODY_TEMPERATURE -> VitalField.TEMPERATURE
            VitalMetricTab.SPO2 -> VitalField.SPO2
        }
        page.assertFieldFocused(firstField)
        page.assertFieldSelectionRange(firstField, TextRange(0, 0))
        if (touchExploration) {
            assertEquals(0, ime.showCount)
        } else {
            assertTrue("Expected IME showCount >= 1 when TalkBack is off", ime.showCount >= 1)
        }
        if (assertExtraAccessibilityTargets) {
            page.assertCategoryChipsMinTouchTarget48dp()
            inputValues.keys.forEach { page.assertTouchTargetAtLeast48dp(it) }
        }

        // Verify 12h vs 24h on both timestamp display and TimePicker dialog
        page.openTimePicker()
        page.assertTimePickerDisplayed()
        page.assertTimePickerHasAmPm(expected12h = !is24Hour)
        page.cancelTimePicker()

        // Fill active field(s) and save
        inputValues.forEach { (field, text) ->
            page.typeInto(field, text)
        }
        page.tapLogSave()

        // Assert persistence & UI state
        page.assertLogSheetDismissed()
        assertEquals(1, fx.insertedEntries.size)
        val saved = fx.insertedEntries.single()
        assertEquals("PENDING_SYNC", saved.syncStatus)
        assertFalse(saved.isSynced!!)
        assertEquals(SELF_PROFILE_ID, saved.profileId)
        assertPersisted(saved)
        if (entryPoint == PairwiseEntryPoint.QUICK_LOG) {
            composeTestRule.waitForIdle()
            page.assertTodayCarouselShowsText(
                when (tab) {
                    VitalMetricTab.BLOOD_PRESSURE -> "120/80"
                    VitalMetricTab.HEART_RATE -> "75"
                    VitalMetricTab.BLOOD_GLUCOSE -> "5.8"
                    VitalMetricTab.BODY_TEMPERATURE -> "36.9"
                    VitalMetricTab.SPO2 -> "99"
                }
            )
        }
    }

    @Test
    fun tc006_futureGraceBPlus1RejectedReactively() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var saveCount = 0
        page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.HEART_RATE,
            clock = { fixedClockT0 },
            initialTimestampMillis = fixedClockT0 + 60_001L,
            onSave = { _, _ -> saveCount += 1 }
        )

        // Act
        page.typeInto(VitalField.HEART_RATE, "72")

        // Assert
        page.assertFutureDateErrorDisplayed("Date cannot be in the future")
        page.assertLogSaveDisabled()
        page.assertFieldTextContains(VitalField.HEART_RATE, "72")
        assertEquals(0, saveCount)
    }

    @Test
    fun tc007_systolicBelowMin49_9RejectedOutOfRange() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var saveCount = 0
        page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.BLOOD_PRESSURE,
            clock = { fixedClockT0 },
            onSave = { _, _ -> saveCount += 1 }
        )

        // Act
        page.typeInto(VitalField.SYSTOLIC, "49.9")
        page.typeInto(VitalField.DIASTOLIC, "40.0")

        // Assert
        page.assertFieldHasError(VitalField.SYSTOLIC)
        page.assertFieldSupportingErrorTextContains("50")
        page.assertLogSaveDisabled()
        assertEquals(0, saveCount)
    }

    @Test
    fun tc057_r1c2_bpWithOptionalHrViaVitalsScreenFab() {
        // Arrange
        val fx = createInMemoryFixture(seedEntries = listOf(seedEntryForTab(VitalMetricTab.BLOOD_PRESSURE)))
        val page = VitalsSheetPage(composeTestRule)
        page.mountVitalsScreen(
            viewModel = fx.vitalsViewModel,
            initialMetric = VitalMetricTab.BLOOD_PRESSURE,
            clock = { fixedClockT0 }
        )

        // Act
        page.tapVitalsFab()
        page.typeInto(VitalField.SYSTOLIC, "118")
        page.typeInto(VitalField.DIASTOLIC, "76")
        page.typeInto(VitalField.HEART_RATE, "64")
        page.tapLogSave()

        // Assert
        page.assertLogSheetDismissed()
        assertEquals(1, fx.insertedEntries.size)
        val entry = fx.insertedEntries.single()
        assertEquals(118.0, entry.bp_systolic!!, 0.001)
        assertEquals(76.0, entry.bp_diastolic!!, 0.001)
        assertEquals(64, entry.heart_rate_avg)
        assertNull(entry.blood_glucose_mmol)
        assertNull(entry.body_temperature_c)
        assertNull(entry.spo2_percent)
        assertEquals("PENDING_SYNC", entry.syncStatus)
        assertEquals(EntryKindTag.forVitals(), fx.addedTags.single().third)
    }

    @Test
    fun tc060_r1c5_singleFieldSaveIgnoresInactiveDraftsAcrossChips() {
        // Arrange
        val fx = createInMemoryFixture()
        val page = VitalsSheetPage(composeTestRule)
        page.mountVitalsScreen(
            viewModel = fx.vitalsViewModel,
            initialMetric = VitalMetricTab.BLOOD_PRESSURE,
            clock = { fixedClockT0 }
        )

        // Act
        page.tapVitalsEmptyCta()
        page.typeInto(VitalField.SYSTOLIC, "130")
        page.typeInto(VitalField.DIASTOLIC, "85")
        page.selectCategoryChip(VitalCategory.HEART_RATE)
        page.typeInto(VitalField.HEART_RATE, "75")
        page.selectCategoryChip(VitalCategory.BLOOD_PRESSURE)
        page.assertFieldTextContains(VitalField.SYSTOLIC, "130")
        page.selectCategoryChip(VitalCategory.SPO2)
        page.typeInto(VitalField.SPO2, "98")
        page.tapLogSave()

        // Assert
        page.assertLogSheetDismissed()
        assertEquals(1, fx.insertedEntries.size)
        val entry = fx.insertedEntries.single()
        assertEquals(98, entry.spo2_percent)
        assertNull(entry.bp_systolic)
        assertNull(entry.bp_diastolic)
        assertNull(entry.heart_rate_avg)
        assertNull(entry.blood_glucose_mmol)
        assertNull(entry.body_temperature_c)
    }

    @Test
    fun tc062_r1c9_simultaneousInvalidVitalAndFutureTimestampShowsBothErrors() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var saveCount = 0
        page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.SPO2,
            clock = { fixedClockT0 },
            initialTimestampMillis = fixedClockT0 + 120_000L,
            onSave = { _, _ -> saveCount += 1 }
        )

        // Act
        page.typeInto(VitalField.SPO2, "105")

        // Assert
        page.assertFutureDateErrorDisplayed("Date cannot be in the future")
        page.assertFieldHasError(VitalField.SPO2)
        page.assertFieldSupportingErrorTextContains("100")
        page.assertLogSaveDisabled()
        assertEquals(0, saveCount)
    }

    @Test
    fun tc063_r2c1_defaultClockDateAndTimeSavedUntouched() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var savedTimestamp: Long? = null
        var savedVitals: EntryVitals? = null
        page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.SPO2,
            clock = { fixedClockT0 },
            is24HourOverride = true,
            onSave = { vitals, ts ->
                savedVitals = vitals
                savedTimestamp = ts
            }
        )

        // Act
        page.assertTimestampTextContains("15 Nov 2026")
        page.assertTimestampTextContains("14:35")
        page.typeInto(VitalField.SPO2, "97")
        page.tapLogSave()

        // Assert
        page.assertLogSheetDismissed()
        assertEquals(97, savedVitals?.spo2Percent)
        assertEquals(fixedClockT0, savedTimestamp)
    }

    @Test
    fun tc064_r2c2_dateChangedViaDatePickerPreservingDefaultLocalTimeAndCancel() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var savedTimestamp: Long? = null
        page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.HEART_RATE,
            clock = { fixedClockT0 },
            is24HourOverride = true,
            onSave = { _, ts -> savedTimestamp = ts }
        )
        page.typeInto(VitalField.HEART_RATE, "70")

        // Act 1: Cancel path preserves existing date & time & draft
        page.openDatePicker()
        page.selectCalendarDay(14)
        page.cancelDatePicker()
        page.assertTimestampTextContains("15 Nov 2026")
        page.assertTimestampTextContains("14:35")
        page.assertFieldTextContains(VitalField.HEART_RATE, "70")

        // Act 2: Confirm yesterday preserves default LocalTime 14:35
        page.openDatePicker()
        page.selectCalendarDay(14)
        page.confirmDatePicker()
        page.assertTimestampTextContains("14 Nov 2026")
        page.assertTimestampTextContains("14:35")
        page.assertFieldTextContains(VitalField.HEART_RATE, "70")
        page.tapLogSave()

        // Assert
        val expectedMillis = LocalDate.of(2026, 11, 14)
            .atTime(14, 35)
            .atZone(defaultZone)
            .toInstant()
            .toEpochMilli()
        assertEquals(expectedMillis, savedTimestamp)
    }

    @Test
    fun tc065_r2c4_customLocalTimePreservedAcrossLocalDateChange() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var savedTimestamp: Long? = null
        page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.SPO2,
            clock = { fixedClockT0 },
            is24HourOverride = true,
            onSave = { _, ts -> savedTimestamp = ts }
        )
        page.typeInto(VitalField.SPO2, "99")

        // Act 1: Cancel TimePicker preserves 14:35
        page.openTimePicker()
        page.selectTimeOnDial(hour24 = 8, minute = 15)
        page.cancelTimePicker()
        page.assertTimestampTextContains("14:35")

        // Act 2: Confirm custom Time 08:15, then change Date to 13 Nov -> 08:15 preserved
        page.openTimePicker()
        page.selectTimeOnDial(hour24 = 8, minute = 15)
        page.confirmTimePicker()
        page.assertTimestampTextContains("08:15")

        page.openDatePicker()
        page.selectCalendarDay(13)
        page.confirmDatePicker()

        page.assertTimestampTextContains("13 Nov 2026")
        page.assertTimestampTextContains("08:15")
        page.assertFieldTextContains(VitalField.SPO2, "99")
        page.tapLogSave()

        // Assert
        val expectedMillis = LocalDate.of(2026, 11, 13)
            .atTime(8, 15)
            .atZone(defaultZone)
            .toInstant()
            .toEpochMilli()
        assertEquals(expectedMillis, savedTimestamp)
    }

    @Test
    fun tc070_todayQuickLogEndToEndSaveCanonicalCarouselNoAutoScrollAndRecentActivity() {
        // Arrange
        val fx = createInMemoryFixture(seedEntries = listOf(seedEntryForTab(VitalMetricTab.BLOOD_PRESSURE)))
        val page = VitalsSheetPage(composeTestRule)
        page.mountMainScreenWithTodayVm(
            viewModel = fx.todayViewModel,
            clock = { fixedClockT0 }
        )
        page.assertTodayCarouselShowsText("118/76")

        // Act
        page.tapTodayQuickLogFab()
        page.assertQuickLogVitalsLabel("Log Vitals")
        page.tapQuickLogVitals()
        page.assertQuickLogPickerTitle("Choose Vital to Log")
        page.selectQuickLogVital(VitalMetricTab.BODY_TEMPERATURE)
        page.assertQuickLogSheetDismissed()
        page.assertLogSheetTitle("Log Body Temperature")
        page.typeInto(VitalField.TEMPERATURE, "36.8")
        page.tapLogSave()

        // Assert
        page.assertLogSheetDismissed()
        composeTestRule.waitForIdle()
        assertEquals(1, fx.insertedEntries.size)
        val saved = fx.insertedEntries.single()
        assertEquals(36.8, saved.body_temperature_c!!, 0.001)
        assertEquals("PENDING_SYNC", saved.syncStatus)
        assertEquals(EntryKindTag.forVitals(), fx.addedTags.single().third)
        // Canonical order [BLOOD_PRESSURE, BODY_TEMPERATURE] -> 2 slides, no auto-scroll away from slide 0
        composeTestRule.onAllNodesWithTag("vitals_pager_dot").assertCountEquals(2)
        page.assertTodayCarouselShowsText("118/76")
        page.assertRecentActivityRowContains(0, "36.8")
    }

    @Test
    fun tc073_todayQuickLogChipSwitchRetainsDraftAndSavesActiveVitalOnly() {
        // Arrange
        val fx = createInMemoryFixture()
        val page = VitalsSheetPage(composeTestRule)
        page.mountMainScreenWithTodayVm(
            viewModel = fx.todayViewModel,
            clock = { fixedClockT0 }
        )

        // Act
        page.tapTodayQuickLogFab()
        page.tapQuickLogVitals()
        page.selectQuickLogVital(VitalMetricTab.HEART_RATE)
        page.typeInto(VitalField.HEART_RATE, "70")
        page.selectCategoryChip(VitalCategory.SPO2)
        page.typeInto(VitalField.SPO2, "99")
        page.tapLogSave()

        // Assert
        page.assertLogSheetDismissed()
        composeTestRule.waitForIdle()
        assertEquals(1, fx.insertedEntries.size)
        val saved = fx.insertedEntries.single()
        assertEquals(99, saved.spo2_percent)
        assertNull(saved.heart_rate_avg)
        page.assertTodayCarouselShowsText("99")
        page.assertRecentActivityRowContains(0, "99")
    }

    @Test
    fun tc074_todayQuickLogOfflineSaveWritesLocalRoomRowPendingSync() {
        // Arrange
        val fx = createInMemoryFixture()
        val page = VitalsSheetPage(composeTestRule)
        page.mountMainScreenWithTodayVm(
            viewModel = fx.todayViewModel,
            clock = { fixedClockT0 }
        )

        // Act
        page.tapTodayQuickLogFab()
        page.tapQuickLogVitals()
        page.selectQuickLogVital(VitalMetricTab.BLOOD_GLUCOSE)
        page.typeInto(VitalField.GLUCOSE, "5.6")
        page.tapLogSave()

        // Assert
        page.assertLogSheetDismissed()
        composeTestRule.waitForIdle()
        assertEquals(1, fx.insertedEntries.size)
        val saved = fx.insertedEntries.single()
        assertEquals(5.6, saved.blood_glucose_mmol!!, 0.001)
        assertEquals("PENDING_SYNC", saved.syncStatus)
        assertFalse(saved.isSynced!!)
        assertEquals(SELF_PROFILE_ID, saved.profileId)
        page.assertTodayCarouselShowsText("5.6")
        page.assertRecentActivityRowContains(0, "5.6")
    }

    @Test
    fun tc075_todayQuickLogFutureTimestampRejectedWithoutWrite() {
        // Arrange
        val fx = createInMemoryFixture()
        val page = VitalsSheetPage(composeTestRule)
        page.mountMainScreenWithTodayVm(
            viewModel = fx.todayViewModel,
            clock = { fixedClockT0 },
            initialTimestampMillis = fixedClockT0 + 90_000L
        )

        // Act
        page.tapTodayQuickLogFab()
        page.tapQuickLogVitals()
        page.selectQuickLogVital(VitalMetricTab.SPO2)
        page.typeInto(VitalField.SPO2, "98")

        // Assert
        page.assertFutureDateErrorDisplayed("Date cannot be in the future")
        page.assertLogSaveDisabled()
        assertTrue(fx.insertedEntries.isEmpty())
    }

    @Test
    fun tc076_todayQuickLogInvalidVitalRejectedWithoutWrite() {
        // Arrange
        val fx = createInMemoryFixture()
        val page = VitalsSheetPage(composeTestRule)
        page.mountMainScreenWithTodayVm(
            viewModel = fx.todayViewModel,
            clock = { fixedClockT0 }
        )

        // Act
        page.tapTodayQuickLogFab()
        page.tapQuickLogVitals()
        page.selectQuickLogVital(VitalMetricTab.SPO2)
        page.typeInto(VitalField.SPO2, "105")

        // Assert
        page.assertFieldHasError(VitalField.SPO2)
        page.assertFieldSupportingErrorTextContains("100")
        page.assertLogSaveDisabled()
        assertTrue(fx.insertedEntries.isEmpty())
    }

    // --- Pairwise C1-01..C1-15 (TC-083..TC-097) ---

    @Test
    fun tc083_pairwiseC1_01_fabBp12hEnTbOff() = runPairwiseConfigCase(
        entryPoint = PairwiseEntryPoint.FAB,
        tab = VitalMetricTab.BLOOD_PRESSURE,
        is24Hour = false,
        localeTag = "en",
        touchExploration = false,
        inputValues = mapOf(VitalField.SYSTOLIC to "120", VitalField.DIASTOLIC to "80"),
        expectedTitle = "Log Blood Pressure",
        assertExtraAccessibilityTargets = true
    ) { saved ->
        assertEquals(120.0, saved.bp_systolic!!, 0.001)
        assertEquals(80.0, saved.bp_diastolic!!, 0.001)
    }

    @Test
    fun tc084_pairwiseC1_02_emptyCtaBp24hRuTbOn() = runPairwiseConfigCase(
        entryPoint = PairwiseEntryPoint.EMPTY_CTA,
        tab = VitalMetricTab.BLOOD_PRESSURE,
        is24Hour = true,
        localeTag = "ru",
        touchExploration = true,
        inputValues = mapOf(VitalField.SYSTOLIC to "120", VitalField.DIASTOLIC to "80"),
        expectedTitle = "Записать давление"
    ) { saved ->
        assertEquals(120.0, saved.bp_systolic!!, 0.001)
        assertEquals(80.0, saved.bp_diastolic!!, 0.001)
    }

    @Test
    fun tc085_pairwiseC1_03_quickLogBp12hRuTbOff() = runPairwiseConfigCase(
        entryPoint = PairwiseEntryPoint.QUICK_LOG,
        tab = VitalMetricTab.BLOOD_PRESSURE,
        is24Hour = false,
        localeTag = "ru",
        touchExploration = false,
        inputValues = mapOf(VitalField.SYSTOLIC to "120", VitalField.DIASTOLIC to "80"),
        expectedTitle = "Записать давление"
    ) { saved ->
        assertEquals(120.0, saved.bp_systolic!!, 0.001)
        assertEquals(80.0, saved.bp_diastolic!!, 0.001)
    }

    @Test
    fun tc086_pairwiseC1_04_fabHr24hRuTbOn() = runPairwiseConfigCase(
        entryPoint = PairwiseEntryPoint.FAB,
        tab = VitalMetricTab.HEART_RATE,
        is24Hour = true,
        localeTag = "ru",
        touchExploration = true,
        inputValues = mapOf(VitalField.HEART_RATE to "70"),
        expectedTitle = "Записать пульс"
    ) { saved ->
        assertEquals(70, saved.heart_rate_avg)
    }

    @Test
    fun tc087_pairwiseC1_05_emptyCtaHr12hEnTbOff() = runPairwiseConfigCase(
        entryPoint = PairwiseEntryPoint.EMPTY_CTA,
        tab = VitalMetricTab.HEART_RATE,
        is24Hour = false,
        localeTag = "en",
        touchExploration = false,
        inputValues = mapOf(VitalField.HEART_RATE to "72"),
        expectedTitle = "Log Heart Rate"
    ) { saved ->
        assertEquals(72, saved.heart_rate_avg)
    }

    @Test
    fun tc088_pairwiseC1_06_quickLogHr24hEnTbOn() = runPairwiseConfigCase(
        entryPoint = PairwiseEntryPoint.QUICK_LOG,
        tab = VitalMetricTab.HEART_RATE,
        is24Hour = true,
        localeTag = "en",
        touchExploration = true,
        inputValues = mapOf(VitalField.HEART_RATE to "75"),
        expectedTitle = "Log Heart Rate"
    ) { saved ->
        assertEquals(75, saved.heart_rate_avg)
    }

    @Test
    fun tc089_pairwiseC1_07_fabBg12hRuTbOn() = runPairwiseConfigCase(
        entryPoint = PairwiseEntryPoint.FAB,
        tab = VitalMetricTab.BLOOD_GLUCOSE,
        is24Hour = false,
        localeTag = "ru",
        touchExploration = true,
        inputValues = mapOf(VitalField.GLUCOSE to "5.4"),
        expectedTitle = "Записать глюкозу крови"
    ) { saved ->
        assertEquals(5.4, saved.blood_glucose_mmol!!, 0.001)
    }

    @Test
    fun tc090_pairwiseC1_08_emptyCtaBg24hEnTbOff() = runPairwiseConfigCase(
        entryPoint = PairwiseEntryPoint.EMPTY_CTA,
        tab = VitalMetricTab.BLOOD_GLUCOSE,
        is24Hour = true,
        localeTag = "en",
        touchExploration = false,
        inputValues = mapOf(VitalField.GLUCOSE to "5.6"),
        expectedTitle = "Log Blood Glucose"
    ) { saved ->
        assertEquals(5.6, saved.blood_glucose_mmol!!, 0.001)
    }

    @Test
    fun tc091_pairwiseC1_09_quickLogBg12hEnTbOn() = runPairwiseConfigCase(
        entryPoint = PairwiseEntryPoint.QUICK_LOG,
        tab = VitalMetricTab.BLOOD_GLUCOSE,
        is24Hour = false,
        localeTag = "en",
        touchExploration = true,
        inputValues = mapOf(VitalField.GLUCOSE to "5.8"),
        expectedTitle = "Log Blood Glucose"
    ) { saved ->
        assertEquals(5.8, saved.blood_glucose_mmol!!, 0.001)
    }

    @Test
    fun tc092_pairwiseC1_10_fabTemp24hEnTbOff() = runPairwiseConfigCase(
        entryPoint = PairwiseEntryPoint.FAB,
        tab = VitalMetricTab.BODY_TEMPERATURE,
        is24Hour = true,
        localeTag = "en",
        touchExploration = false,
        inputValues = mapOf(VitalField.TEMPERATURE to "36.6"),
        expectedTitle = "Log Body Temperature"
    ) { saved ->
        assertEquals(36.6, saved.body_temperature_c!!, 0.001)
    }

    @Test
    fun tc093_pairwiseC1_11_emptyCtaTemp12hRuTbOn() = runPairwiseConfigCase(
        entryPoint = PairwiseEntryPoint.EMPTY_CTA,
        tab = VitalMetricTab.BODY_TEMPERATURE,
        is24Hour = false,
        localeTag = "ru",
        touchExploration = true,
        inputValues = mapOf(VitalField.TEMPERATURE to "36.7"),
        expectedTitle = "Записать температуру тела"
    ) { saved ->
        assertEquals(36.7, saved.body_temperature_c!!, 0.001)
    }

    @Test
    fun tc094_pairwiseC1_12_quickLogTemp24hRuTbOff() = runPairwiseConfigCase(
        entryPoint = PairwiseEntryPoint.QUICK_LOG,
        tab = VitalMetricTab.BODY_TEMPERATURE,
        is24Hour = true,
        localeTag = "ru",
        touchExploration = false,
        inputValues = mapOf(VitalField.TEMPERATURE to "36.9"),
        expectedTitle = "Записать температуру тела"
    ) { saved ->
        assertEquals(36.9, saved.body_temperature_c!!, 0.001)
    }

    @Test
    fun tc095_pairwiseC1_13_fabSpo212hEnTbOn() = runPairwiseConfigCase(
        entryPoint = PairwiseEntryPoint.FAB,
        tab = VitalMetricTab.SPO2,
        is24Hour = false,
        localeTag = "en",
        touchExploration = true,
        inputValues = mapOf(VitalField.SPO2 to "98"),
        expectedTitle = "Log SpO2"
    ) { saved ->
        assertEquals(98, saved.spo2_percent)
    }

    @Test
    fun tc096_pairwiseC1_14_emptyCtaSpo224hRuTbOff() = runPairwiseConfigCase(
        entryPoint = PairwiseEntryPoint.EMPTY_CTA,
        tab = VitalMetricTab.SPO2,
        is24Hour = true,
        localeTag = "ru",
        touchExploration = false,
        inputValues = mapOf(VitalField.SPO2 to "97"),
        expectedTitle = "Записать SpO2"
    ) { saved ->
        assertEquals(97, saved.spo2_percent)
    }

    @Test
    fun tc097_pairwiseC1_15_quickLogSpo212hRuTbOn() = runPairwiseConfigCase(
        entryPoint = PairwiseEntryPoint.QUICK_LOG,
        tab = VitalMetricTab.SPO2,
        is24Hour = false,
        localeTag = "ru",
        touchExploration = true,
        inputValues = mapOf(VitalField.SPO2 to "99"),
        expectedTitle = "Записать SpO2"
    ) { saved ->
        assertEquals(99, saved.spo2_percent)
    }

    @Test
    fun tc098_multiByteUnicodeRtlStringRetainedAndRejectedSafely() {
        // Arrange
        val hostile = "❤️120中文\u200F"
        val page = VitalsSheetPage(composeTestRule)
        var saveCount = 0
        page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.BLOOD_GLUCOSE,
            clock = { fixedClockT0 },
            onSave = { _, _ -> saveCount += 1 }
        )

        // Act
        page.setFieldTextDirectly(VitalField.GLUCOSE, hostile)
        page.selectCategoryChip(VitalCategory.SPO2)
        page.selectCategoryChip(VitalCategory.BLOOD_GLUCOSE)

        // Assert
        page.assertFieldTextContains(VitalField.GLUCOSE, hostile)
        page.assertFieldHasError(VitalField.GLUCOSE)
        page.assertLogSaveDisabled()
        assertEquals(0, saveCount)
    }

    @Test
    fun tc099_sqlInjectionStringRetainedAndRejectedSafely() {
        // Arrange
        val sqli = "' OR '1'='1"
        val page = VitalsSheetPage(composeTestRule)
        var saveCount = 0
        page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.BLOOD_GLUCOSE,
            clock = { fixedClockT0 },
            onSave = { _, _ -> saveCount += 1 }
        )

        // Act
        page.setFieldTextDirectly(VitalField.GLUCOSE, sqli)

        // Assert
        page.assertFieldTextContains(VitalField.GLUCOSE, sqli)
        page.assertFieldHasError(VitalField.GLUCOSE)
        page.assertLogSaveDisabled()
        assertEquals(0, saveCount)
    }

    @Test
    fun tc100_doubleSubmitSaveCreatesAtMostOneEntry() {
        // Arrange
        val fx = createInMemoryFixture()
        val page = VitalsSheetPage(composeTestRule)
        page.mountVitalsScreen(
            viewModel = fx.vitalsViewModel,
            initialMetric = VitalMetricTab.HEART_RATE,
            clock = { fixedClockT0 }
        )
        page.tapVitalsEmptyCta()
        page.typeInto(VitalField.HEART_RATE, "74")

        // Act
        page.rapidDoubleTapLogSave()

        // Assert
        page.assertLogSheetDismissed()
        assertEquals(1, fx.insertedEntries.size)
        val saved = fx.insertedEntries.single()
        assertNotNull(saved.entry_id)
        assertEquals(74, saved.heart_rate_avg)
    }

    @Test
    fun tc102_datePickerPermitsFutureDateSelectionAndShowsReactiveError() {
        // Arrange
        val page = VitalsSheetPage(composeTestRule)
        var saveCount = 0
        page.mountVitalLogSheet(
            initialMetric = VitalMetricTab.HEART_RATE,
            clock = { fixedClockT0 },
            onSave = { _, _ -> saveCount += 1 }
        )
        page.typeInto(VitalField.HEART_RATE, "72")
        page.assertFutureDateErrorNotDisplayed()

        // Act
        page.openDatePicker()
        page.selectCalendarDay(16)
        page.confirmDatePicker()

        // Assert
        page.assertTimestampTextContains("16 Nov 2026")
        page.assertFutureDateErrorDisplayed("Date cannot be in the future")
        page.assertLogSaveDisabled()
        page.assertFieldTextContains(VitalField.HEART_RATE, "72")
        assertEquals(0, saveCount)
    }
}
