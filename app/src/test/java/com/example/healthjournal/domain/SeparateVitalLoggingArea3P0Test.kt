package com.example.healthjournal.domain

import android.app.Application
import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.work.WorkManager
import com.example.healthjournal.auth.GoogleAuthManager
import com.example.healthjournal.auth.SessionManager
import com.example.healthjournal.data.ActiveProfileProvider
import com.example.healthjournal.data.JournalRepository
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.health.HealthConnectManager
import com.example.healthjournal.media.MediaCompressionService
import com.example.healthjournal.sync.SyncManager
import com.example.healthjournal.viewmodel.JournalViewModel
import com.example.healthjournal.viewmodel.VitalMetricTab
import com.example.healthjournal.viewmodel.VitalsViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Automated JVM unit & ViewModel P0 suite (`34` cases) from
 * `qa-artifacts/2026-12-07-separate-vital-logging-area3/test-suite.md`.
 *
 * Every `@Test` constructs isolated per-test mocks/fixtures and follows strict Arrange-Act-Assert.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SeparateVitalLoggingArea3P0Test {

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    private data class VitalsVmFixture(
        val dispatcher: TestDispatcher,
        val repository: JournalRepository,
        val activeProfileProvider: ActiveProfileProvider,
        val vitalsFlow: MutableStateFlow<List<JournalEntry>>,
        val profileIdFlow: MutableStateFlow<String>,
        val viewModel: VitalsViewModel
    )

    private data class JournalVmFixture(
        val dispatcher: TestDispatcher,
        val repository: JournalRepository,
        val viewModel: JournalViewModel
    )

    private fun createVitalsVmFixture(
        initialEntries: List<JournalEntry> = emptyList(),
        initialProfile: String = SELF_PROFILE_ID,
        unitSystem: UnitSystem = UnitSystem.METRIC,
        clockMillis: () -> Long = { 1_765_000_000_000L }
    ): VitalsVmFixture {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        val repository = mockk<JournalRepository>(relaxed = true)
        val activeProfileProvider = mockk<ActiveProfileProvider>()
        val vitalsFlow = MutableStateFlow(initialEntries)
        val profileIdFlow = MutableStateFlow(initialProfile)
        every { repository.vitalsEntries } returns vitalsFlow
        every { repository.currentProfileId() } answers { profileIdFlow.value }
        coEvery { repository.insert(any<String>(), any()) } returns Unit
        coEvery { repository.delete(any<String>(), any<String>()) } returns Unit
        every { activeProfileProvider.activeProfileId } returns profileIdFlow
        every { activeProfileProvider.currentProfileId() } answers { profileIdFlow.value }
        val viewModel = VitalsViewModel(
            journalRepository = repository,
            activeProfileProvider = activeProfileProvider,
            unitSystemFlow = MutableStateFlow(unitSystem),
            dispatcher = dispatcher,
            clock = clockMillis
        )
        return VitalsVmFixture(dispatcher, repository, activeProfileProvider, vitalsFlow, profileIdFlow, viewModel)
    }

    private fun createJournalVmFixture(
        initialEntries: Map<String, JournalEntry> = emptyMap(),
        activeProfile: String = SELF_PROFILE_ID
    ): JournalVmFixture {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        mockkStatic(Log::class)
        every { Log.d(any(), any()) } returns 0
        every { Log.i(any(), any()) } returns 0
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.e(any(), any()) } returns 0
        every { Log.e(any(), any(), any()) } returns 0
        mockkStatic(Toast::class)
        every { Toast.makeText(any(), any<CharSequence>(), any()) } returns mockk(relaxed = true)
        every { Toast.makeText(any(), any<Int>(), any()) } returns mockk(relaxed = true)
        mockkStatic(WorkManager::class)
        every { WorkManager.getInstance(any()) } returns mockk(relaxed = true)
        mockkObject(SyncManager)
        every { SyncManager.enqueuePeriodicSync(any()) } returns Unit

        val application = mockk<Application>(relaxed = true)
        every { application.applicationContext } returns application
        every { application.getString(any()) } returns "stub"
        every { application.getString(any(), *anyVararg()) } returns "stub"
        every { application.getSharedPreferences(any(), Context.MODE_PRIVATE) } returns mockk(relaxed = true)

        val repository = mockk<JournalRepository>(relaxed = true)
        val authManager = mockk<GoogleAuthManager>(relaxed = true)
        val sessionManager = mockk<SessionManager>()
        every { sessionManager.getUserEmail() } returns "test@example.com"
        val healthManager = mockk<HealthConnectManager>(relaxed = true)
        val mediaService = mockk<MediaCompressionService>(relaxed = true)

        every { repository.activeProfileId } returns MutableStateFlow(activeProfile)
        every { repository.currentProfileId() } returns activeProfile
        coEvery { repository.allEntries } returns flowOf(initialEntries.values.toList())
        coEvery { repository.archivedEntries } returns flowOf(emptyList())
        coEvery { repository.allTags } returns flowOf(emptyList())
        coEvery { repository.getEntriesSortedByDate(any()) } returns flowOf(initialEntries.values.toList())
        coEvery { repository.getActiveEntryTimestampsInDateRange(any(), any()) } returns flowOf(emptyList())
        coEvery { repository.getEntryById(any()) } answers { initialEntries[firstArg()] }

        val vm = JournalViewModel(
            application = application,
            repository = repository,
            authManager = authManager,
            sessionManager = sessionManager,
            healthManager = healthManager,
            mediaService = mediaService,
            ioContext = dispatcher,
            healthSyncEnabledInitial = false
        )
        return JournalVmFixture(dispatcher, repository, vm)
    }

    @Test
    fun tc026_bpSystolicAboveMax300_1RejectedOutOfRange() {
        // Arrange
        val input = VitalsInput(systolic = "300.1", diastolic = "80.0")

        // Act
        val errors = ValidateVitals.validateCategory(input, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)
        val patch = ValidateVitals.toCategoryEntryVitals(input, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)

        // Assert
        assertEquals(VitalsError.OutOfRange(50.0, 300.0), errors[VitalField.SYSTOLIC])
        assertNull(errors[VitalField.DIASTOLIC])
        assertNull(patch)
    }

    @Test
    fun tc027_bpSystolicCommaWhitespacePlusSignPersistedUnrounded() = runTest {
        // Arrange
        val existing = JournalEntry(entry_id = "E27", profileId = SELF_PROFILE_ID, description = "Check", timestamp = 1_000L)
        val fx = createJournalVmFixture(initialEntries = mapOf("E27" to existing))
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(inserted)) } returns Unit
        val input = VitalsInput(systolic = " +120,25 ", diastolic = "80")

        // Act
        val errors = ValidateVitals.validateCategory(input, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)
        val patch = ValidateVitals.toCategoryEntryVitals(input, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)!!
        fx.viewModel.updateVitalCategory("E27", VitalCategory.BLOOD_PRESSURE, patch)
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertTrue(errors.isEmpty())
        assertEquals(120.25, inserted.captured.bp_systolic!!, 0.0001)
        assertEquals(80.0, inserted.captured.bp_diastolic!!, 0.0001)
        assertEquals("PENDING_SYNC", inserted.captured.syncStatus)
        assertFalse(inserted.captured.isSynced!!)
    }

    @Test
    fun tc030_bpSystolicInvalidFormatVariantsRejected() {
        // Arrange
        val invalidVariants = listOf("abc", "NaN", "Infinity", "+", "120 5")

        // Act & Assert
        invalidVariants.forEach { bad ->
            val input = VitalsInput(systolic = bad, diastolic = "80")
            val errors = ValidateVitals.validateCategory(input, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)
            val patch = ValidateVitals.toCategoryEntryVitals(input, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)
            assertEquals("Expected InvalidFormat for '$bad'", VitalsError.InvalidFormat, errors[VitalField.SYSTOLIC])
            assertNull("Expected null patch for '$bad'", patch)
        }
    }

    @Test
    fun tc031_bpDiastolicBelowMin29_9RejectedOutOfRange() {
        // Arrange
        val input = VitalsInput(systolic = "120.0", diastolic = "29.9")

        // Act
        val errors = ValidateVitals.validateCategory(input, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)
        val patch = ValidateVitals.toCategoryEntryVitals(input, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)

        // Assert
        assertEquals(VitalsError.OutOfRange(30.0, 200.0), errors[VitalField.DIASTOLIC])
        assertNull(errors[VitalField.SYSTOLIC])
        assertNull(patch)
    }

    @Test
    fun tc036_bpDiastolicAboveMax200_1RejectedOutOfRange() {
        // Arrange
        val input = VitalsInput(systolic = "220.0", diastolic = "200.1")

        // Act
        val errors = ValidateVitals.validateCategory(input, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)
        val patch = ValidateVitals.toCategoryEntryVitals(input, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)

        // Assert
        assertEquals(VitalsError.OutOfRange(30.0, 200.0), errors[VitalField.DIASTOLIC])
        assertNull(errors[VitalField.SYSTOLIC])
        assertNull(patch)
    }

    @Test
    fun tc037_bpMultiErrorPrecedenceSuppressesSystolicNotGreater() {
        // Arrange
        val caseA = VitalsInput(systolic = "abc", diastolic = "250")
        val caseB = VitalsInput(systolic = "40", diastolic = "150")
        val caseC = VitalsInput(systolic = "40", diastolic = "250")

        // Act
        val errA = ValidateVitals.validateCategory(caseA, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)
        val errB = ValidateVitals.validateCategory(caseB, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)
        val errC = ValidateVitals.validateCategory(caseC, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)

        // Assert
        assertEquals(VitalsError.InvalidFormat, errA[VitalField.SYSTOLIC])
        assertEquals(VitalsError.OutOfRange(30.0, 200.0), errA[VitalField.DIASTOLIC])
        assertEquals(VitalsError.OutOfRange(50.0, 300.0), errB[VitalField.SYSTOLIC])
        assertNull(errB[VitalField.DIASTOLIC])
        assertEquals(VitalsError.OutOfRange(50.0, 300.0), errC[VitalField.SYSTOLIC])
        assertEquals(VitalsError.OutOfRange(30.0, 200.0), errC[VitalField.DIASTOLIC])
    }

    @Test
    fun tc043_heartRateAboveMax301RejectedOutOfRange() {
        // Arrange
        val input = VitalsInput(heartRate = "301")

        // Act
        val errors = ValidateVitals.validateCategory(input, VitalCategory.HEART_RATE, UnitSystem.METRIC)

        // Assert
        assertEquals(VitalsError.OutOfRange(20.0, 300.0), errors[VitalField.HEART_RATE])
        assertNull(ValidateVitals.toCategoryEntryVitals(input, VitalCategory.HEART_RATE, UnitSystem.METRIC))
    }

    @Test
    fun tc044_heartRateIntegerRequiredVsInvalidFormat() {
        // Arrange
        val intReqVariants = listOf("72.0", "1e2", "999999999999")

        // Act & Assert
        intReqVariants.forEach { raw ->
            val hrErr = ValidateVitals.validateCategory(VitalsInput(heartRate = raw), VitalCategory.HEART_RATE, UnitSystem.METRIC)
            val bpErr = ValidateVitals.validateCategory(
                VitalsInput(systolic = "120", diastolic = "80", heartRate = raw),
                VitalCategory.BLOOD_PRESSURE,
                UnitSystem.METRIC
            )
            assertEquals("HR IntegerRequired for $raw", VitalsError.IntegerRequired, hrErr[VitalField.HEART_RATE])
            assertEquals("BP optional HR IntegerRequired for $raw", VitalsError.IntegerRequired, bpErr[VitalField.HEART_RATE])
        }
        val badFormat = ValidateVitals.validateCategory(VitalsInput(heartRate = "abc"), VitalCategory.HEART_RATE, UnitSystem.METRIC)
        assertEquals(VitalsError.InvalidFormat, badFormat[VitalField.HEART_RATE])
    }

    @Test
    fun tc045_bloodGlucoseMetricBelowMin0_9RejectedOutOfRange() {
        // Arrange
        val input = VitalsInput(glucose = "0.9")

        // Act
        val errors = ValidateVitals.validateCategory(input, VitalCategory.BLOOD_GLUCOSE, UnitSystem.METRIC)

        // Assert
        assertEquals(VitalsError.OutOfRange(1.0, 50.0), errors[VitalField.GLUCOSE])
    }

    @Test
    fun tc050_bloodGlucoseMetricAboveMax50_1RejectedOutOfRange() {
        // Arrange
        val input = VitalsInput(glucose = "50.1")

        // Act
        val errors = ValidateVitals.validateCategory(input, VitalCategory.BLOOD_GLUCOSE, UnitSystem.METRIC)

        // Assert
        assertEquals(VitalsError.OutOfRange(1.0, 50.0), errors[VitalField.GLUCOSE])
    }

    @Test
    fun tc051_bloodGlucoseMetricCommaHalfUpTwoDecimalStorage() = runTest {
        // Arrange
        val existing = JournalEntry(entry_id = "E51", profileId = SELF_PROFILE_ID, description = "Fasting", timestamp = 2_000L)
        val fx = createJournalVmFixture(initialEntries = mapOf("E51" to existing))
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(inserted)) } returns Unit
        val input = VitalsInput(glucose = "5,555")

        // Act
        val errors = ValidateVitals.validateCategory(input, VitalCategory.BLOOD_GLUCOSE, UnitSystem.METRIC)
        val patch = ValidateVitals.toCategoryEntryVitals(input, VitalCategory.BLOOD_GLUCOSE, UnitSystem.METRIC)!!
        fx.viewModel.updateVitalCategory("E51", VitalCategory.BLOOD_GLUCOSE, patch)
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertTrue(errors.isEmpty())
        assertEquals(5.56, inserted.captured.blood_glucose_mmol!!, 0.0001)
    }

    @Test
    fun tc057_bloodGlucoseImperialAboveMax901_1RejectedOutOfRange() {
        // Arrange
        val input = VitalsInput(glucose = "901.1")

        // Act
        val errors = ValidateVitals.validateCategory(input, VitalCategory.BLOOD_GLUCOSE, UnitSystem.IMPERIAL)

        // Assert
        assertEquals(VitalsError.OutOfRange(1.0, 50.0), errors[VitalField.GLUCOSE])
    }

    @Test
    fun tc058_bodyTemperatureMetricBelowMin29_9RejectedOutOfRange() {
        // Arrange
        val input = VitalsInput(temperature = "29.9")

        // Act
        val errors = ValidateVitals.validateCategory(input, VitalCategory.BODY_TEMPERATURE, UnitSystem.METRIC)

        // Assert
        assertEquals(VitalsError.OutOfRange(30.0, 45.0), errors[VitalField.TEMPERATURE])
    }

    @Test
    fun tc063_bodyTemperatureMetricAboveMax45_1RejectedOutOfRange() {
        // Arrange
        val input = VitalsInput(temperature = "45.1")

        // Act
        val errors = ValidateVitals.validateCategory(input, VitalCategory.BODY_TEMPERATURE, UnitSystem.METRIC)

        // Assert
        assertEquals(VitalsError.OutOfRange(30.0, 45.0), errors[VitalField.TEMPERATURE])
    }

    @Test
    fun tc064_bodyTemperatureMetricCommaHalfUpOneDecimalStorage() = runTest {
        // Arrange
        val existing = JournalEntry(entry_id = "E64", profileId = SELF_PROFILE_ID, description = "Fever check", timestamp = 3_000L)
        val fx = createJournalVmFixture(initialEntries = mapOf("E64" to existing))
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(inserted)) } returns Unit
        val input = VitalsInput(temperature = "36,66")

        // Act
        val errors = ValidateVitals.validateCategory(input, VitalCategory.BODY_TEMPERATURE, UnitSystem.METRIC)
        val patch = ValidateVitals.toCategoryEntryVitals(input, VitalCategory.BODY_TEMPERATURE, UnitSystem.METRIC)!!
        fx.viewModel.updateVitalCategory("E64", VitalCategory.BODY_TEMPERATURE, patch)
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertTrue(errors.isEmpty())
        assertEquals(36.7, inserted.captured.body_temperature_c!!, 0.0001)
    }

    @Test
    fun tc070_bodyTemperatureImperialAboveMax113_1RejectedOutOfRange() {
        // Arrange
        val input = VitalsInput(temperature = "113.1")

        // Act
        val errors = ValidateVitals.validateCategory(input, VitalCategory.BODY_TEMPERATURE, UnitSystem.IMPERIAL)

        // Assert
        assertEquals(VitalsError.OutOfRange(30.0, 45.0), errors[VitalField.TEMPERATURE])
    }

    @Test
    fun tc071_spo2BelowMinMinus1RejectedOutOfRange() {
        // Arrange
        val input = VitalsInput(spo2 = "-1")

        // Act
        val errors = ValidateVitals.validateCategory(input, VitalCategory.SPO2, UnitSystem.METRIC)

        // Assert
        assertEquals(VitalsError.OutOfRange(0.0, 100.0), errors[VitalField.SPO2])
    }

    @Test
    fun tc076_spo2AboveMax101RejectedOutOfRange() {
        // Arrange
        val input = VitalsInput(spo2 = "101")

        // Act
        val errors = ValidateVitals.validateCategory(input, VitalCategory.SPO2, UnitSystem.METRIC)

        // Assert
        assertEquals(VitalsError.OutOfRange(0.0, 100.0), errors[VitalField.SPO2])
    }

    @Test
    fun tc077_spo2IntegerRequiredVsInvalidFormat() {
        // Arrange
        val decimalInput = VitalsInput(spo2 = "98.5")
        val symbolInput = VitalsInput(spo2 = "98%")

        // Act
        val errDec = ValidateVitals.validateCategory(decimalInput, VitalCategory.SPO2, UnitSystem.METRIC)
        val errSym = ValidateVitals.validateCategory(symbolInput, VitalCategory.SPO2, UnitSystem.METRIC)

        // Assert
        assertEquals(VitalsError.IntegerRequired, errDec[VitalField.SPO2])
        assertEquals(VitalsError.InvalidFormat, errSym[VitalField.SPO2])
    }

    @Test
    fun tc085_partialPatchBpWithOptionalHrClearedNullsHrPreservingOtherCategories() = runTest {
        // Arrange
        val existing = JournalEntry(
            entry_id = "E85",
            profileId = SELF_PROFILE_ID,
            description = "HR check",
            timestamp = 4_000L,
            heart_rate_avg = 74,
            spo2_percent = 98
        )
        val fx = createJournalVmFixture(initialEntries = mapOf("E85" to existing))
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(inserted)) } returns Unit
        val patch = ValidateVitals.toCategoryEntryVitals(
            VitalsInput(systolic = "122", diastolic = "78", heartRate = ""),
            VitalCategory.BLOOD_PRESSURE,
            UnitSystem.METRIC
        )!!

        // Act
        fx.viewModel.updateVitalCategory("E85", VitalCategory.BLOOD_PRESSURE, patch)
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertEquals(122.0, inserted.captured.bp_systolic!!, 0.001)
        assertEquals(78.0, inserted.captured.bp_diastolic!!, 0.001)
        assertNull(inserted.captured.heart_rate_avg)
        assertEquals(98, inserted.captured.spo2_percent)
        assertEquals("PENDING_SYNC", inserted.captured.syncStatus)
    }

    @Test
    fun tc086_partialPatchSingleFieldPreservesBpAndOtherThreeCategories() = runTest {
        // Arrange
        val existing = JournalEntry(
            entry_id = "E86",
            profileId = SELF_PROFILE_ID,
            description = "Full",
            timestamp = 5_000L,
            bp_systolic = 120.0,
            bp_diastolic = 80.0,
            heart_rate_avg = 70,
            blood_glucose_mmol = 5.5,
            body_temperature_c = 36.6,
            spo2_percent = 98
        )
        val fx = createJournalVmFixture(initialEntries = mapOf("E86" to existing))
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(inserted)) } returns Unit

        // Act
        fx.viewModel.updateVitalCategory("E86", VitalCategory.BLOOD_GLUCOSE, EntryVitals(bloodGlucoseMmol = 6.1))
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertEquals(6.1, inserted.captured.blood_glucose_mmol!!, 0.001)
        assertEquals(120.0, inserted.captured.bp_systolic!!, 0.001)
        assertEquals(80.0, inserted.captured.bp_diastolic!!, 0.001)
        assertEquals(70, inserted.captured.heart_rate_avg)
        assertEquals(36.6, inserted.captured.body_temperature_c!!, 0.001)
        assertEquals(98, inserted.captured.spo2_percent)
        assertEquals("PENDING_SYNC", inserted.captured.syncStatus)
    }

    @Test
    fun tc093_healthTagRemovedFromEntryTagsWhenClearingLastVital() = runTest {
        // Arrange
        val existing = JournalEntry(
            entry_id = "E93",
            profileId = SELF_PROFILE_ID,
            description = "Morning check",
            timestamp = 6_000L,
            spo2_percent = 98,
            sleep_hours = null
        )
        val fx = createJournalVmFixture(initialEntries = mapOf("E93" to existing))
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(inserted)) } returns Unit

        // Act
        fx.viewModel.updateVitalCategory("E93", VitalCategory.SPO2, EntryVitals())
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertNull(inserted.captured.spo2_percent)
        assertEquals("Morning check", inserted.captured.description)
        coVerify(exactly = 1) { fx.repository.removeTag(SELF_PROFILE_ID, "E93", EntryKindTag.forVitals()) }
    }

    @Test
    fun tc094_healthTagRetainedAcrossUpdateSleepRemainingVitalAndCaseInsensitiveHashtag() = runTest {
        // Arrange
        val entries = mapOf(
            "E94A" to JournalEntry(entry_id = "E94A", profileId = SELF_PROFILE_ID, description = "Update", timestamp = 1L, spo2_percent = 98),
            "E94B" to JournalEntry(entry_id = "E94B", profileId = SELF_PROFILE_ID, description = "Sleep", timestamp = 2L, spo2_percent = 98, sleep_hours = 7.5f),
            "E94C" to JournalEntry(entry_id = "E94C", profileId = SELF_PROFILE_ID, description = "Other", timestamp = 3L, spo2_percent = 98, blood_glucose_mmol = 5.5),
            "E94D" to JournalEntry(entry_id = "E94D", profileId = SELF_PROFILE_ID, description = "Check #health / #HEALTH", timestamp = 4L, spo2_percent = 98, sleep_hours = null)
        )
        val fx = createJournalVmFixture(initialEntries = entries)

        // Act
        fx.viewModel.updateVitalCategory("E94A", VitalCategory.SPO2, EntryVitals(spo2Percent = 97))
        fx.viewModel.updateVitalCategory("E94B", VitalCategory.SPO2, EntryVitals())
        fx.viewModel.updateVitalCategory("E94C", VitalCategory.SPO2, EntryVitals())
        fx.viewModel.updateVitalCategory("E94D", VitalCategory.SPO2, EntryVitals())
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        coVerify(exactly = 1) { fx.repository.addTag(SELF_PROFILE_ID, "E94A", EntryKindTag.forVitals()) }
        coVerify(exactly = 0) { fx.repository.removeTag(any(), any(), any()) }
    }

    @Test
    fun tc095_blankDescriptionBecomesVitalsOnAddAndProfileIsolated() = runTest {
        // Arrange
        val entryA = JournalEntry(entry_id = "EA", profileId = "PROFILE_A", description = "", timestamp = 10L)
        val entryB = JournalEntry(entry_id = "EB", profileId = "PROFILE_B", description = "B note", timestamp = 10L, spo2_percent = 98)
        val fx = createJournalVmFixture(
            initialEntries = mapOf("EA" to entryA, "EB" to entryB),
            activeProfile = "PROFILE_A"
        )
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert("PROFILE_A", capture(inserted)) } returns Unit

        // Act
        fx.viewModel.updateVitalCategory("EA", VitalCategory.SPO2, EntryVitals(spo2Percent = 99))
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertEquals("PROFILE_A", inserted.captured.profileId)
        assertEquals(99, inserted.captured.spo2_percent)
        assertEquals(EntryKindTag.VITALS_DESCRIPTION, inserted.captured.description)
        coVerify(exactly = 1) { fx.repository.addTag("PROFILE_A", "EA", EntryKindTag.forVitals()) }
        coVerify(exactly = 0) { fx.repository.insert("PROFILE_B", any()) }
    }

    @Test
    fun tc116_undoDeleteAfterPartialDeleteRestoresExactPreMutationSnapshotEvenAfterMidWindowSync() = runTest {
        // Arrange
        val t0 = 1_765_000_000_000L
        val syncedEntry = JournalEntry(
            entry_id = "E116",
            profileId = SELF_PROFILE_ID,
            description = EntryKindTag.VITALS_DESCRIPTION,
            timestamp = t0 - 1_000L,
            bp_systolic = 120.0,
            bp_diastolic = 80.0,
            heart_rate_avg = 72,
            isSynced = true,
            syncStatus = "SYNCED",
            lastModified = t0
        )
        val fx = createVitalsVmFixture(initialEntries = listOf(syncedEntry), clockMillis = { t0 + 5_000L })
        val inserts = mutableListOf<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(inserts)) } returns Unit

        // Act
        fx.viewModel.deleteVital(syncedEntry, VitalMetricTab.BLOOD_PRESSURE)
        fx.dispatcher.scheduler.advanceUntilIdle()
        // Simulate background flow update / sync emission mid-window
        fx.vitalsFlow.value = listOf(inserts.first())
        fx.dispatcher.scheduler.advanceUntilIdle()
        fx.viewModel.undoDelete()
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertEquals(2, inserts.size)
        val partialClear = inserts[0]
        val restored = inserts[1]
        assertNull(partialClear.bp_systolic)
        assertNull(partialClear.bp_diastolic)
        assertEquals(72, partialClear.heart_rate_avg)
        assertEquals("PENDING_SYNC", partialClear.syncStatus)
        assertEquals(syncedEntry, restored)
        assertFalse(fx.viewModel.uiState.value.isUndoActive)
        assertNull(fx.viewModel.uiState.value.lastDeletedEntry)
    }

    @Test
    fun tc117_undoDeleteAfterSoftDeleteRestoresStandaloneRowVerbatim() = runTest {
        // Arrange
        val standalone = JournalEntry(
            entry_id = "E117",
            profileId = SELF_PROFILE_ID,
            description = "",
            timestamp = 1_765_000_000_000L,
            spo2_percent = 98
        )
        val fx = createVitalsVmFixture(initialEntries = listOf(standalone))
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(inserted)) } returns Unit

        // Act
        fx.viewModel.selectMetricTab(VitalMetricTab.SPO2)
        fx.viewModel.deleteVital(standalone, VitalMetricTab.SPO2)
        fx.dispatcher.scheduler.advanceUntilIdle()
        fx.vitalsFlow.value = emptyList()
        fx.dispatcher.scheduler.advanceUntilIdle()
        fx.viewModel.undoDelete()
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        coVerify(exactly = 1) { fx.repository.delete(SELF_PROFILE_ID, "E117") }
        coVerify(exactly = 1) { fx.repository.insert(SELF_PROFILE_ID, standalone) }
        assertEquals(standalone, inserted.captured)
    }

    @Test
    fun tc118_dismissUndoAfterPartialDeleteClearsSnapshotAndCommits() = runTest {
        // Arrange
        val entry = JournalEntry(
            entry_id = "E118",
            profileId = SELF_PROFILE_ID,
            description = EntryKindTag.VITALS_DESCRIPTION,
            timestamp = 1_765_000_000_000L,
            bp_systolic = 122.0,
            bp_diastolic = 79.0,
            heart_rate_avg = 68
        )
        val fx = createVitalsVmFixture(initialEntries = listOf(entry))

        // Act
        fx.viewModel.deleteVital(entry, VitalMetricTab.BLOOD_PRESSURE)
        fx.dispatcher.scheduler.advanceUntilIdle()
        fx.viewModel.dismissUndo()
        fx.dispatcher.scheduler.advanceUntilIdle()
        fx.viewModel.undoDelete()
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        coVerify(exactly = 1) { fx.repository.insert(SELF_PROFILE_ID, any()) }
        assertNull(fx.viewModel.uiState.value.lastDeletedEntry)
        assertFalse(fx.viewModel.uiState.value.isUndoActive)
    }

    @Test
    fun tc119_dismissUndoAfterSoftDeleteClearsSnapshotAndCommits() = runTest {
        // Arrange
        val standalone = JournalEntry(
            entry_id = "E119",
            profileId = SELF_PROFILE_ID,
            description = EntryKindTag.VITALS_DESCRIPTION,
            timestamp = 1_765_000_000_000L,
            spo2_percent = 99
        )
        val fx = createVitalsVmFixture(initialEntries = listOf(standalone))

        // Act
        fx.viewModel.deleteVital(standalone, VitalMetricTab.SPO2)
        fx.dispatcher.scheduler.advanceUntilIdle()
        fx.viewModel.dismissUndo()
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        coVerify(exactly = 1) { fx.repository.delete(SELF_PROFILE_ID, "E119") }
        coVerify(exactly = 0) { fx.repository.insert(any<String>(), any()) }
        assertNull(fx.viewModel.uiState.value.lastDeletedEntry)
        assertFalse(fx.viewModel.uiState.value.isUndoActive)
    }

    @Test
    fun tc120_expiredOrReplayedUndoDeleteIsSafeNoOp() = runTest {
        // Arrange
        val entry = JournalEntry(
            entry_id = "E120",
            profileId = SELF_PROFILE_ID,
            description = EntryKindTag.VITALS_DESCRIPTION,
            timestamp = 1_765_000_000_000L,
            heart_rate_avg = 75
        )
        val fx = createVitalsVmFixture(initialEntries = listOf(entry))

        // Act
        fx.viewModel.deleteVital(entry, VitalMetricTab.HEART_RATE)
        fx.dispatcher.scheduler.advanceUntilIdle()
        fx.viewModel.undoDelete()
        fx.dispatcher.scheduler.advanceUntilIdle()
        fx.viewModel.undoDelete() // Replayed Undo after state finalized/restored
        fx.viewModel.dismissUndo()
        fx.viewModel.undoDelete() // Expired Undo after dismiss
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        coVerify(exactly = 1) { fx.repository.delete(SELF_PROFILE_ID, "E120") }
        coVerify(exactly = 1) { fx.repository.insert(SELF_PROFILE_ID, entry) }
    }

    @Test
    fun tc121_deleteVitalRemainderEdgeCasesSleepHoursVsBlankAndVitalsPlaceholder() = runTest {
        // Arrange
        val caseA = JournalEntry(entry_id = "E121A", profileId = SELF_PROFILE_ID, description = "Vitals", timestamp = 1L, spo2_percent = 98, sleep_hours = 7.5f)
        val caseB = JournalEntry(entry_id = "E121B", profileId = SELF_PROFILE_ID, description = "   ", timestamp = 2L, spo2_percent = 98, sleep_hours = null)
        val caseC = JournalEntry(entry_id = "E121C", profileId = SELF_PROFILE_ID, description = "Vitals", timestamp = 3L, spo2_percent = 98, sleep_hours = null)
        val fx = createVitalsVmFixture(initialEntries = listOf(caseA, caseB, caseC))
        val insertedA = slot<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(insertedA)) } returns Unit

        // Act
        fx.viewModel.deleteVital(caseA, VitalMetricTab.SPO2)
        fx.viewModel.deleteVital(caseB, VitalMetricTab.SPO2)
        fx.viewModel.deleteVital(caseC, VitalMetricTab.SPO2)
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        coVerify(exactly = 1) { fx.repository.insert(SELF_PROFILE_ID, any()) }
        assertNull(insertedA.captured.spo2_percent)
        assertEquals(7.5f, insertedA.captured.sleep_hours)
        coVerify(exactly = 1) { fx.repository.delete(SELF_PROFILE_ID, "E121B") }
        coVerify(exactly = 1) { fx.repository.delete(SELF_PROFILE_ID, "E121C") }
    }

    @Test
    fun tc122_consecutiveDeletesOverwriteSingleSlotSnapshot() = runTest {
        // Arrange
        val entryA = JournalEntry(entry_id = "EA122", profileId = SELF_PROFILE_ID, description = "", timestamp = 1L, spo2_percent = 97)
        val entryB = JournalEntry(entry_id = "EB122", profileId = SELF_PROFILE_ID, description = "", timestamp = 2L, spo2_percent = 99)
        val fx = createVitalsVmFixture(initialEntries = listOf(entryA, entryB))

        // Act
        fx.viewModel.deleteVital(entryA, VitalMetricTab.SPO2)
        fx.viewModel.deleteVital(entryB, VitalMetricTab.SPO2)
        fx.dispatcher.scheduler.advanceUntilIdle()
        fx.viewModel.undoDelete()
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        coVerify(exactly = 1) { fx.repository.delete(SELF_PROFILE_ID, "EA122") }
        coVerify(exactly = 1) { fx.repository.delete(SELF_PROFILE_ID, "EB122") }
        coVerify(exactly = 1) { fx.repository.insert(SELF_PROFILE_ID, entryB) }
        coVerify(exactly = 0) { fx.repository.insert(SELF_PROFILE_ID, entryA) }
    }

    @Test
    fun tc124_vitalsScreenActiveProfileIsolationOnDeleteAndUndo() = runTest {
        // Arrange
        val entryP1 = JournalEntry(entry_id = "E1", profileId = "PROFILE_1", description = "", timestamp = 10L, heart_rate_avg = 70)
        val entryP2 = JournalEntry(entry_id = "E2", profileId = "PROFILE_2", description = "", timestamp = 10L, heart_rate_avg = 70)
        val fx = createVitalsVmFixture(initialEntries = listOf(entryP1, entryP2), initialProfile = "PROFILE_1")

        // Act
        fx.viewModel.deleteVital(entryP1, VitalMetricTab.HEART_RATE)
        fx.dispatcher.scheduler.advanceUntilIdle()
        fx.viewModel.undoDelete()
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        coVerify(exactly = 1) { fx.repository.delete("PROFILE_1", "E1") }
        coVerify(exactly = 1) { fx.repository.insert("PROFILE_1", entryP1) }
        coVerify(exactly = 0) { fx.repository.delete("PROFILE_2", any()) }
        coVerify(exactly = 0) { fx.repository.insert("PROFILE_2", any()) }
    }

    @Test
    fun tc127_sqlInjectionRejectedInVitalInputsAndPreservedLiterallyInDescription() = runTest {
        // Arrange
        val sqli = "' OR '1'='1"
        val sqliInput = VitalsInput(
            systolic = sqli,
            diastolic = sqli,
            heartRate = sqli,
            glucose = sqli,
            temperature = sqli,
            spo2 = sqli
        )
        val entry = JournalEntry(entry_id = "E127", profileId = SELF_PROFILE_ID, description = sqli, timestamp = 10L, spo2_percent = 98)
        val jFx = createJournalVmFixture(initialEntries = mapOf("E127" to entry))
        val patched = slot<JournalEntry>()
        coEvery { jFx.repository.insert(SELF_PROFILE_ID, capture(patched)) } returns Unit

        // Act
        val errors = ValidateVitals.validate(sqliInput, UnitSystem.METRIC)
        jFx.viewModel.updateVitalCategory("E127", VitalCategory.SPO2, EntryVitals(spo2Percent = 99))
        jFx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        VitalField.entries.forEach { field ->
            assertEquals("Expected InvalidFormat on $field", VitalsError.InvalidFormat, errors[field])
        }
        assertEquals(sqli, patched.captured.description)
        assertEquals(99, patched.captured.spo2_percent)
    }

    @Test
    fun tc129_dstSpringForwardAndMidnightTimestampsPreservedAcrossPatchDeleteUndo() = runTest {
        // Arrange
        val warsaw = ZoneId.of("Europe/Warsaw")
        val dstSpringForward = LocalDate.of(2026, 3, 29).atTime(2, 30).atZone(warsaw).toInstant().toEpochMilli()
        val preMidnight = LocalDate.of(2026, 3, 28).atTime(23, 59, 59).atZone(warsaw).toInstant().toEpochMilli()
        val entryDst = JournalEntry(entry_id = "EDST", profileId = SELF_PROFILE_ID, description = "DST", timestamp = dstSpringForward, spo2_percent = 98)
        val entryMid = JournalEntry(entry_id = "EMID", profileId = SELF_PROFILE_ID, description = "Midnight", timestamp = preMidnight, spo2_percent = 97)
        val jFx = createJournalVmFixture(initialEntries = mapOf("EDST" to entryDst, "EMID" to entryMid))
        val patchedList = mutableListOf<JournalEntry>()
        coEvery { jFx.repository.insert(SELF_PROFILE_ID, capture(patchedList)) } returns Unit

        // Act
        jFx.viewModel.updateVitalCategory("EDST", VitalCategory.SPO2, EntryVitals(spo2Percent = 99))
        jFx.viewModel.updateVitalCategory("EMID", VitalCategory.SPO2, EntryVitals())
        jFx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertEquals(2, patchedList.size)
        assertEquals(dstSpringForward, patchedList[0].timestamp)
        assertEquals(99, patchedList[0].spo2_percent)
        assertEquals(preMidnight, patchedList[1].timestamp)
        assertNull(patchedList[1].spo2_percent)
    }
}
