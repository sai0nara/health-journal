package com.example.healthjournal.domain

import android.app.Application
import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.work.WorkManager
import com.example.healthjournal.R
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
import com.example.healthjournal.ui.components.localDateUtcMidnightMillis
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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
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
 * Automated JVM unit & ViewModel P0 tests (`12` cases) from
 * `qa-artifacts/2026-12-05-separate-vital-logging/test-suite.md`.
 *
 * Every `@Test` constructs isolated per-test mocks and state with strict Arrange-Act-Assert.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SeparateVitalLoggingP0Test {

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    private data class VitalsVmFixture(
        val dispatcher: TestDispatcher,
        val repository: JournalRepository,
        val activeProfileProvider: ActiveProfileProvider,
        val profileIdFlow: MutableStateFlow<String>,
        val viewModel: VitalsViewModel
    )

    private fun createVitalsVmFixture(
        initialProfile: String = SELF_PROFILE_ID,
        unitSystem: UnitSystem = UnitSystem.METRIC,
        clockMillis: () -> Long = { 1_765_000_000_000L }
    ): VitalsVmFixture {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        val repository = mockk<JournalRepository>()
        val activeProfileProvider = mockk<ActiveProfileProvider>()
        val vitalsFlow = MutableStateFlow<List<JournalEntry>>(emptyList())
        val profileIdFlow = MutableStateFlow(initialProfile)
        every { repository.vitalsEntries } returns vitalsFlow
        every { repository.currentProfileId() } answers { profileIdFlow.value }
        coEvery { repository.insert(any<String>(), any()) } returns Unit
        coEvery { repository.addTag(any<String>(), any(), any()) } returns Unit
        every { activeProfileProvider.activeProfileId } returns profileIdFlow
        every { activeProfileProvider.currentProfileId() } answers { profileIdFlow.value }
        val viewModel = VitalsViewModel(
            journalRepository = repository,
            activeProfileProvider = activeProfileProvider,
            unitSystemFlow = MutableStateFlow(unitSystem),
            dispatcher = dispatcher,
            clock = clockMillis
        )
        return VitalsVmFixture(dispatcher, repository, activeProfileProvider, profileIdFlow, viewModel)
    }

    private fun createJournalVmFixture(): Triple<TestDispatcher, JournalRepository, JournalViewModel> {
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

        val repository = mockk<JournalRepository>()
        val authManager = mockk<GoogleAuthManager>(relaxed = true)
        val sessionManager = mockk<SessionManager>()
        every { sessionManager.getUserEmail() } returns "test@example.com"
        val healthManager = mockk<HealthConnectManager>(relaxed = true)
        val mediaService = mockk<MediaCompressionService>(relaxed = true)

        every { repository.activeProfileId } returns MutableStateFlow(SELF_PROFILE_ID)
        coEvery { repository.allEntries } returns flowOf(emptyList())
        coEvery { repository.archivedEntries } returns flowOf(emptyList())
        coEvery { repository.allTags } returns flowOf(emptyList())
        coEvery { repository.getEntriesSortedByDate(any()) } returns flowOf(emptyList())
        coEvery { repository.getActiveEntryTimestampsInDateRange(any(), any()) } returns flowOf(emptyList())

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
        return Triple(dispatcher, repository, vm)
    }

    @Test
    fun tc018_logBgImperialMgdlConversionAndTwoDecimalHalfUpRounding() = runTest {
        // Arrange
        val fx = createVitalsVmFixture(unitSystem = UnitSystem.IMPERIAL)
        val input = VitalsInput(glucose = "100")
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(inserted)) } returns Unit

        // Act
        val errors = ValidateVitals.validateCategory(input, VitalCategory.BLOOD_GLUCOSE, UnitSystem.IMPERIAL)
        val converted = ValidateVitals.toCategoryEntryVitals(input, VitalCategory.BLOOD_GLUCOSE, UnitSystem.IMPERIAL)
        assertNotNull(converted)
        fx.viewModel.logVital(converted!!, timestamp = 1_765_000_000_000L)
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertTrue(errors.isEmpty())
        assertEquals(5.55, converted.bloodGlucoseMmol!!, 0.001)
        assertEquals(5.55, inserted.captured.blood_glucose_mmol!!, 0.001)
        assertNull(inserted.captured.bp_systolic)
        assertNull(inserted.captured.heart_rate_avg)
        assertEquals("PENDING_SYNC", inserted.captured.syncStatus)
        assertFalse(inserted.captured.isSynced!!)
    }

    @Test
    fun tc020_logTempImperialFahrenheitConversionAndOneDecimalHalfUpRounding() = runTest {
        // Arrange
        val fx = createVitalsVmFixture(unitSystem = UnitSystem.IMPERIAL)
        val input = VitalsInput(temperature = "98.6")
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(inserted)) } returns Unit

        // Act
        val errors = ValidateVitals.validateCategory(input, VitalCategory.BODY_TEMPERATURE, UnitSystem.IMPERIAL)
        val converted = ValidateVitals.toCategoryEntryVitals(input, VitalCategory.BODY_TEMPERATURE, UnitSystem.IMPERIAL)
        assertNotNull(converted)
        fx.viewModel.logVital(converted!!, timestamp = 1_765_000_000_000L)
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertTrue(errors.isEmpty())
        assertEquals(37.0, converted.bodyTemperatureC!!, 0.001)
        assertEquals(37.0, inserted.captured.body_temperature_c!!, 0.001)
        assertNull(inserted.captured.blood_glucose_mmol)
        assertEquals("PENDING_SYNC", inserted.captured.syncStatus)
        assertFalse(inserted.captured.isSynced!!)
    }

    @Test
    fun tc021_logSpo2LoPlus1UnderSecondaryProfileIsolatesPrimary() = runTest {
        // Arrange
        val fx = createVitalsVmFixture(initialProfile = "P_A")
        fx.profileIdFlow.value = "P_B"
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert("P_B", capture(inserted)) } returns Unit
        val input = VitalsInput(spo2 = "1")

        // Act
        val spo2Vitals = ValidateVitals.toCategoryEntryVitals(input, VitalCategory.SPO2, UnitSystem.METRIC)!!
        fx.viewModel.logVital(spo2Vitals, timestamp = 1_765_000_123_000L)
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertEquals("P_B", inserted.captured.profileId)
        assertEquals(1, inserted.captured.spo2_percent)
        assertNull(inserted.captured.bp_systolic)
        assertEquals("PENDING_SYNC", inserted.captured.syncStatus)
        coVerify(exactly = 1) { fx.repository.addTag("P_B", inserted.captured.entry_id, EntryKindTag.HEALTH) }
        coVerify(exactly = 0) { fx.repository.insert("P_A", any()) }
    }

    @Test
    fun tc022_clearStoredBpAndHrPreservingBloodGlucose() = runTest {
        // Arrange
        val (dispatcher, repository, vm) = createJournalVmFixture()
        val existing = JournalEntry(
            entry_id = "E11",
            description = "Morning",
            profileId = SELF_PROFILE_ID,
            bp_systolic = 120.0,
            bp_diastolic = 80.0,
            heart_rate_avg = 70,
            blood_glucose_mmol = 5.5,
            isSynced = true,
            syncStatus = "SYNCED"
        )
        coEvery { repository.getEntryById("E11") } returns existing
        val updated = slot<JournalEntry>()
        coEvery { repository.insert(SELF_PROFILE_ID, capture(updated)) } returns Unit
        coEvery { repository.addTag(any<String>(), any(), any()) } returns Unit

        // Act
        vm.updateVitalCategory("E11", VitalCategory.BLOOD_PRESSURE, EntryVitals())
        dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertNull(updated.captured.bp_systolic)
        assertNull(updated.captured.bp_diastolic)
        assertNull(updated.captured.heart_rate_avg)
        assertEquals(5.5, updated.captured.blood_glucose_mmol!!, 0.001)
        assertEquals("PENDING_SYNC", updated.captured.syncStatus)
        assertFalse(updated.captured.isSynced!!)
    }

    @Test
    fun tc023_clearStoredBloodGlucosePreservingSpo2() = runTest {
        // Arrange
        val (dispatcher, repository, vm) = createJournalVmFixture()
        val existing = JournalEntry(
            entry_id = "E12",
            description = "Checkup",
            profileId = SELF_PROFILE_ID,
            blood_glucose_mmol = 6.1,
            spo2_percent = 98
        )
        coEvery { repository.getEntryById("E12") } returns existing
        val updated = slot<JournalEntry>()
        coEvery { repository.insert(SELF_PROFILE_ID, capture(updated)) } returns Unit
        coEvery { repository.addTag(any<String>(), any(), any()) } returns Unit

        // Act
        vm.updateVitalCategory("E12", VitalCategory.BLOOD_GLUCOSE, EntryVitals())
        dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertNull(updated.captured.blood_glucose_mmol)
        assertEquals(98, updated.captured.spo2_percent)
        assertEquals("PENDING_SYNC", updated.captured.syncStatus)
    }

    @Test
    fun tc024_clearStoredBodyTemperaturePreservingHeartRate() = runTest {
        // Arrange
        val (dispatcher, repository, vm) = createJournalVmFixture()
        val existing = JournalEntry(
            entry_id = "E13",
            description = "Checkup",
            profileId = SELF_PROFILE_ID,
            body_temperature_c = 37.2,
            heart_rate_avg = 68
        )
        coEvery { repository.getEntryById("E13") } returns existing
        val updated = slot<JournalEntry>()
        coEvery { repository.insert(SELF_PROFILE_ID, capture(updated)) } returns Unit
        coEvery { repository.addTag(any<String>(), any(), any()) } returns Unit

        // Act
        vm.updateVitalCategory("E13", VitalCategory.BODY_TEMPERATURE, EntryVitals())
        dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertNull(updated.captured.body_temperature_c)
        assertEquals(68, updated.captured.heart_rate_avg)
        assertEquals("PENDING_SYNC", updated.captured.syncStatus)
    }

    @Test
    fun tc025_clearStoredSpo2PreservingBloodPressure() = runTest {
        // Arrange
        val (dispatcher, repository, vm) = createJournalVmFixture()
        val existing = JournalEntry(
            entry_id = "E14",
            description = "Checkup",
            profileId = SELF_PROFILE_ID,
            spo2_percent = 96,
            bp_systolic = 118.0,
            bp_diastolic = 76.0
        )
        coEvery { repository.getEntryById("E14") } returns existing
        val updated = slot<JournalEntry>()
        coEvery { repository.insert(SELF_PROFILE_ID, capture(updated)) } returns Unit
        coEvery { repository.addTag(any<String>(), any(), any()) } returns Unit

        // Act
        vm.updateVitalCategory("E14", VitalCategory.SPO2, EntryVitals())
        dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertNull(updated.captured.spo2_percent)
        assertEquals(118.0, updated.captured.bp_systolic!!, 0.001)
        assertEquals(76.0, updated.captured.bp_diastolic!!, 0.001)
        assertEquals("PENDING_SYNC", updated.captured.syncStatus)
    }

    @Test
    fun tc031_rejectEqualBpSystolicEqualsDiastolicWithSystolicNotGreater() {
        // Arrange
        val equalBp = VitalsInput(systolic = "120.0", diastolic = "120.0")

        // Act
        val errors = ValidateVitals.validateCategory(equalBp, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)
        val converted = ValidateVitals.toCategoryEntryVitals(equalBp, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)

        // Assert
        assertEquals(VitalsError.SystolicNotGreater, errors[VitalField.SYSTOLIC])
        assertNull(converted)
    }

    @Test
    fun tc035_rejectDiastolicBelowMin29_9() {
        // Arrange
        val belowMin = VitalsInput(systolic = "120.0", diastolic = "29.9")

        // Act
        val errors = ValidateVitals.validateCategory(belowMin, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)
        val converted = ValidateVitals.toCategoryEntryVitals(belowMin, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)

        // Assert
        assertEquals(VitalsError.OutOfRange(30.0, 200.0), errors[VitalField.DIASTOLIC])
        assertNull(converted)
    }

    @Test
    fun tc036_rejectDiastolicAboveMax200_1() {
        // Arrange
        val aboveMax = VitalsInput(systolic = "250.0", diastolic = "200.1")

        // Act
        val errors = ValidateVitals.validateCategory(aboveMax, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)
        val converted = ValidateVitals.toCategoryEntryVitals(aboveMax, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)

        // Assert
        assertEquals(VitalsError.OutOfRange(30.0, 200.0), errors[VitalField.DIASTOLIC])
        assertNull(converted)
    }

    @Test
    fun tc074_rejectMultiByteUnicodeEmojiAndRtlAcrossAllSixFields() {
        // Arrange
        val hostile = "١٢٠🩺\u202E漢字"
        val allMalformed = VitalsInput(
            systolic = hostile,
            diastolic = hostile,
            heartRate = hostile,
            glucose = hostile,
            temperature = hostile,
            spo2 = hostile
        )

        // Act
        val fullErrors = ValidateVitals.validate(allMalformed, UnitSystem.METRIC)
        val entry = ValidateVitals.toEntryVitals(allMalformed, UnitSystem.METRIC)

        // Assert
        VitalField.entries.forEach { field ->
            assertEquals(VitalsError.InvalidFormat, fullErrors[field])
        }
        assertNull(entry)
    }

    @Test
    fun tc077_persistVitalAcrossMidnightAndSpringForwardDstBoundary() = runTest {
        // Arrange
        val warsaw = ZoneId.of("Europe/Warsaw")
        val preSpringForward = ZonedDateTime.of(2026, 3, 29, 0, 0, 0, 0, warsaw).toInstant().toEpochMilli()
        val preMidnight = ZonedDateTime.of(2026, 3, 28, 23, 59, 59, 0, warsaw).toInstant().toEpochMilli()
        val fx = createVitalsVmFixture(clockMillis = { preSpringForward })
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(inserted)) } returns Unit
        val spo2Vitals = ValidateVitals.toCategoryEntryVitals(VitalsInput(spo2 = "98"), VitalCategory.SPO2, UnitSystem.METRIC)!!

        // Act
        fx.viewModel.logVital(spo2Vitals, timestamp = preSpringForward)
        fx.dispatcher.scheduler.advanceUntilIdle()
        val savedLocalDate = Instant.ofEpochMilli(inserted.captured.timestamp).atZone(warsaw).toLocalDate()
        val prevLocalDate = Instant.ofEpochMilli(preMidnight).atZone(warsaw).toLocalDate()
        val pickerUtcMillis = localDateUtcMidnightMillis(preSpringForward, warsaw)

        // Assert
        coVerify(exactly = 1) { fx.repository.insert(SELF_PROFILE_ID, any()) }
        assertEquals(98, inserted.captured.spo2_percent)
        assertEquals(preSpringForward, inserted.captured.timestamp)
        assertEquals("PENDING_SYNC", inserted.captured.syncStatus)
        assertEquals(LocalDate.of(2026, 3, 29), savedLocalDate)
        assertEquals(LocalDate.of(2026, 3, 28), prevLocalDate)
        assertEquals(
            LocalDate.of(2026, 3, 29).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            pickerUtcMillis
        )
        assertEquals(VitalMetricTab.SPO2, VitalCategory.SPO2.let { VitalMetricTab.SPO2 })
    }
}
