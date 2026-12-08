package com.example.healthjournal.domain

import com.example.healthjournal.data.ActiveProfileProvider
import com.example.healthjournal.data.JournalRepository
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.ui.components.combineLocalDateWithPickedTime
import com.example.healthjournal.ui.components.combinePickedUtcDateWithLocalTime
import com.example.healthjournal.ui.components.isTimestampInFuture
import com.example.healthjournal.ui.components.localDateUtcMidnightMillis
import com.example.healthjournal.viewmodel.VitalsViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.unmockkAll
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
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
 * Automated JVM unit & ViewModel P0 tests (`11` cases) from
 * `qa-artifacts/2026-12-06-separate-vital-logging-area2/test-suite.md`.
 *
 * Every `@Test` builds fresh isolated mocks/fixtures and follows strict Arrange-Act-Assert.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SeparateVitalLoggingArea2P0Test {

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

    @Test
    fun tc001_preEpochTimestampMinus1AcceptedAndPersisted() = runTest {
        // Arrange
        val t0 = 1_765_000_000_000L
        val fx = createVitalsVmFixture(clockMillis = { t0 })
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(inserted)) } returns Unit
        val input = VitalsInput(heartRate = "72")

        // Act
        val isFuture = isTimestampInFuture(timestampMillis = -1L, nowMillis = t0)
        val vitals = ValidateVitals.toCategoryEntryVitals(input, VitalCategory.HEART_RATE, UnitSystem.METRIC)!!
        fx.viewModel.logVital(vitals, timestamp = -1L)
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertFalse(isFuture)
        coVerify(exactly = 1) { fx.repository.insert(SELF_PROFILE_ID, any()) }
        coVerify(exactly = 1) { fx.repository.addTag(SELF_PROFILE_ID, inserted.captured.entry_id, EntryKindTag.forVitals()) }
        assertNotNull(UUID.fromString(inserted.captured.entry_id))
        assertEquals(-1L, inserted.captured.timestamp)
        assertEquals(72, inserted.captured.heart_rate_avg)
        assertEquals("PENDING_SYNC", inserted.captured.syncStatus)
        assertFalse(inserted.captured.isSynced!!)
    }

    @Test
    fun tc002_epochBoundary0LAcceptedAndPersisted() = runTest {
        // Arrange
        val t0 = 1_765_000_000_000L
        val fx = createVitalsVmFixture(clockMillis = { t0 })
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(inserted)) } returns Unit
        val input = VitalsInput(heartRate = "72")

        // Act
        val isFuture = isTimestampInFuture(timestampMillis = 0L, nowMillis = t0)
        val vitals = ValidateVitals.toCategoryEntryVitals(input, VitalCategory.HEART_RATE, UnitSystem.METRIC)!!
        fx.viewModel.logVital(vitals, timestamp = 0L)
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertFalse(isFuture)
        coVerify(exactly = 1) { fx.repository.insert(SELF_PROFILE_ID, any()) }
        assertEquals(0L, inserted.captured.timestamp)
        assertEquals(72, inserted.captured.heart_rate_avg)
        assertEquals("PENDING_SYNC", inserted.captured.syncStatus)
    }

    @Test
    fun tc003_postEpoch1LAcceptedAndPersisted() = runTest {
        // Arrange
        val t0 = 1_765_000_000_000L
        val fx = createVitalsVmFixture(clockMillis = { t0 })
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(inserted)) } returns Unit
        val input = VitalsInput(heartRate = "72")

        // Act
        val isFuture = isTimestampInFuture(timestampMillis = 1L, nowMillis = t0)
        val vitals = ValidateVitals.toCategoryEntryVitals(input, VitalCategory.HEART_RATE, UnitSystem.METRIC)!!
        fx.viewModel.logVital(vitals, timestamp = 1L)
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertFalse(isFuture)
        coVerify(exactly = 1) { fx.repository.insert(SELF_PROFILE_ID, any()) }
        assertEquals(1L, inserted.captured.timestamp)
        assertEquals(72, inserted.captured.heart_rate_avg)
        assertEquals("PENDING_SYNC", inserted.captured.syncStatus)
    }

    @Test
    fun tc004_futureGraceBMinus1AcceptedAndPreservesLocalDate() = runTest {
        // Arrange
        val zone = ZoneId.of("UTC")
        val t0 = LocalDate.of(2026, 11, 15).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val targetTimestamp = t0 + 59_999L
        val fx = createVitalsVmFixture(clockMillis = { t0 })
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(inserted)) } returns Unit
        val input = VitalsInput(heartRate = "72")

        // Act
        val isFuture = isTimestampInFuture(timestampMillis = targetTimestamp, nowMillis = t0)
        val vitals = ValidateVitals.toCategoryEntryVitals(input, VitalCategory.HEART_RATE, UnitSystem.METRIC)!!
        fx.viewModel.logVital(vitals, timestamp = targetTimestamp)
        fx.dispatcher.scheduler.advanceUntilIdle()
        val persistedDate = Instant.ofEpochMilli(inserted.captured.timestamp).atZone(zone).toLocalDate()

        // Assert
        assertFalse(isFuture)
        assertEquals(targetTimestamp, inserted.captured.timestamp)
        assertEquals(LocalDate.of(2026, 11, 15), persistedDate)
        assertEquals(72, inserted.captured.heart_rate_avg)
        assertEquals("PENDING_SYNC", inserted.captured.syncStatus)
    }

    @Test
    fun tc005_futureGraceInclusive60000MsAcceptedAndPersisted() = runTest {
        // Arrange
        val t0 = 1_765_000_000_000L
        val graceBoundary = t0 + 60_000L
        val fx = createVitalsVmFixture(clockMillis = { t0 })
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(inserted)) } returns Unit
        val input = VitalsInput(heartRate = "72")

        // Act
        val isFutureAtBoundary = isTimestampInFuture(timestampMillis = graceBoundary, nowMillis = t0)
        val isFutureAbove = isTimestampInFuture(timestampMillis = graceBoundary + 1L, nowMillis = t0)
        val vitals = ValidateVitals.toCategoryEntryVitals(input, VitalCategory.HEART_RATE, UnitSystem.METRIC)!!
        fx.viewModel.logVital(vitals, timestamp = graceBoundary)
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertFalse(isFutureAtBoundary)
        assertTrue(isFutureAbove)
        coVerify(exactly = 1) { fx.repository.insert(SELF_PROFILE_ID, any()) }
        assertEquals(graceBoundary, inserted.captured.timestamp)
        assertEquals(72, inserted.captured.heart_rate_avg)
    }

    @Test
    fun tc055_multiProfileIsolationUsesActiveProfileProviderSolely() = runTest {
        // Arrange
        val fx = createVitalsVmFixture(initialProfile = "PROFILE_A")
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert("PROFILE_A", capture(inserted)) } returns Unit
        val vitals = ValidateVitals.toCategoryEntryVitals(
            VitalsInput(heartRate = "68"),
            VitalCategory.HEART_RATE,
            UnitSystem.METRIC
        )!!

        // Act
        fx.viewModel.logVital(vitals, timestamp = 1_765_000_100_000L)
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertEquals("PROFILE_A", inserted.captured.profileId)
        assertEquals(68, inserted.captured.heart_rate_avg)
        coVerify(exactly = 1) { fx.repository.insert("PROFILE_A", any()) }
        coVerify(exactly = 1) { fx.repository.addTag("PROFILE_A", inserted.captured.entry_id, EntryKindTag.forVitals()) }
        coVerify(exactly = 0) { fx.repository.insert("PROFILE_B", any()) }
        coVerify(exactly = 0) { fx.repository.addTag("PROFILE_B", any(), any()) }
    }

    @Test
    fun tc056_r1c1_bpWithOptionalHrAndInactiveDraftsSavesOnlyBpAndHr() = runTest {
        // Arrange
        val fx = createVitalsVmFixture()
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(inserted)) } returns Unit
        val inputWithInactiveDrafts = VitalsInput(
            systolic = "120",
            diastolic = "80",
            heartRate = "72",
            glucose = "6.2",
            spo2 = "98"
        )

        // Act
        val errors = ValidateVitals.validateCategory(inputWithInactiveDrafts, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)
        val serialized = ValidateVitals.toCategoryEntryVitals(
            inputWithInactiveDrafts,
            VitalCategory.BLOOD_PRESSURE,
            UnitSystem.METRIC
        )!!
        fx.viewModel.logVital(serialized, timestamp = 1_765_000_200_000L)
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertTrue(errors.isEmpty())
        assertEquals(120.0, inserted.captured.bp_systolic!!, 0.001)
        assertEquals(80.0, inserted.captured.bp_diastolic!!, 0.001)
        assertEquals(72, inserted.captured.heart_rate_avg)
        assertNull(inserted.captured.blood_glucose_mmol)
        assertNull(inserted.captured.body_temperature_c)
        assertNull(inserted.captured.spo2_percent)
        assertEquals("PENDING_SYNC", inserted.captured.syncStatus)
        coVerify(exactly = 1) { fx.repository.addTag(SELF_PROFILE_ID, inserted.captured.entry_id, EntryKindTag.forVitals()) }
    }

    @Test
    fun tc058_r1c3_bpWithoutOptionalHrAndInactiveTempDraftSavesOnlyBp() = runTest {
        // Arrange
        val fx = createVitalsVmFixture()
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(inserted)) } returns Unit
        val inputWithInactiveTemp = VitalsInput(
            systolic = "122",
            diastolic = "78",
            heartRate = "",
            temperature = "37.2"
        )

        // Act
        val errors = ValidateVitals.validateCategory(inputWithInactiveTemp, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)
        val serialized = ValidateVitals.toCategoryEntryVitals(
            inputWithInactiveTemp,
            VitalCategory.BLOOD_PRESSURE,
            UnitSystem.METRIC
        )!!
        fx.viewModel.logVital(serialized, timestamp = 1_765_000_300_000L)
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertTrue(errors.isEmpty())
        assertEquals(122.0, inserted.captured.bp_systolic!!, 0.001)
        assertEquals(78.0, inserted.captured.bp_diastolic!!, 0.001)
        assertNull(inserted.captured.heart_rate_avg)
        assertNull(inserted.captured.blood_glucose_mmol)
        assertNull(inserted.captured.body_temperature_c)
        assertNull(inserted.captured.spo2_percent)
    }

    @Test
    fun tc059_r1c4_bpWithoutOptionalHrAndEmptyInactiveDraftsSavesOnlyBp() = runTest {
        // Arrange
        val fx = createVitalsVmFixture()
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(inserted)) } returns Unit
        val input = VitalsInput(systolic = "120", diastolic = "80", heartRate = "")

        // Act
        val errors = ValidateVitals.validateCategory(input, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)
        val serialized = ValidateVitals.toCategoryEntryVitals(input, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)!!
        fx.viewModel.logVital(serialized, timestamp = 1_765_000_400_000L)
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertTrue(errors.isEmpty())
        assertEquals(120.0, inserted.captured.bp_systolic!!, 0.001)
        assertEquals(80.0, inserted.captured.bp_diastolic!!, 0.001)
        assertNull(inserted.captured.heart_rate_avg)
        assertNull(inserted.captured.blood_glucose_mmol)
        assertNull(inserted.captured.body_temperature_c)
        assertNull(inserted.captured.spo2_percent)
    }

    @Test
    fun tc061_r1c6_singleFieldHeartRateWithEmptyInactiveDraftsSavesOnlyHr() = runTest {
        // Arrange
        val fx = createVitalsVmFixture()
        val inserted = slot<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(inserted)) } returns Unit
        val input = VitalsInput(heartRate = "65")

        // Act
        val errors = ValidateVitals.validateCategory(input, VitalCategory.HEART_RATE, UnitSystem.METRIC)
        val serialized = ValidateVitals.toCategoryEntryVitals(input, VitalCategory.HEART_RATE, UnitSystem.METRIC)!!
        fx.viewModel.logVital(serialized, timestamp = 1_765_000_500_000L)
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertTrue(errors.isEmpty())
        assertEquals(65, inserted.captured.heart_rate_avg)
        assertNull(inserted.captured.bp_systolic)
        assertNull(inserted.captured.bp_diastolic)
        assertNull(inserted.captured.blood_glucose_mmol)
        assertNull(inserted.captured.body_temperature_c)
        assertNull(inserted.captured.spo2_percent)
    }

    @Test
    fun tc101_dstSpringForward0230AndMidnightBoundaryAndClockSkew() = runTest {
        // Arrange
        val warsaw = ZoneId.of("Europe/Warsaw")
        val dstDayUtcMidnight = LocalDate.of(2026, 3, 29).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val midnightUtc = LocalDate.of(2026, 3, 28).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val baseStamp = LocalDate.of(2026, 3, 28).atTime(10, 0).atZone(warsaw).toInstant().toEpochMilli()
        val clockAfterDst = LocalDate.of(2026, 3, 30).atTime(12, 0).atZone(warsaw).toInstant().toEpochMilli()
        val fx = createVitalsVmFixture(clockMillis = { clockAfterDst })
        val insertedEntries = mutableListOf<JournalEntry>()
        coEvery { fx.repository.insert(SELF_PROFILE_ID, capture(insertedEntries)) } returns Unit
        val spo2Vitals = ValidateVitals.toCategoryEntryVitals(VitalsInput(spo2 = "98"), VitalCategory.SPO2, UnitSystem.METRIC)!!

        // Act
        val with0230Time = combineLocalDateWithPickedTime(baseStamp, hour = 2, minute = 30, zone = warsaw)
        val springForward0230Epoch = combinePickedUtcDateWithLocalTime(dstDayUtcMidnight, with0230Time, warsaw)
        val with2359Time = combineLocalDateWithPickedTime(baseStamp, hour = 23, minute = 59, zone = warsaw)
        val midnightPrevDayEpoch = combinePickedUtcDateWithLocalTime(midnightUtc, with2359Time, warsaw)

        fx.viewModel.logVital(spo2Vitals, timestamp = springForward0230Epoch)
        fx.viewModel.logVital(spo2Vitals, timestamp = midnightPrevDayEpoch)
        fx.dispatcher.scheduler.advanceUntilIdle()

        // Assert
        assertEquals(2, insertedEntries.size)
        assertEquals(springForward0230Epoch, insertedEntries[0].timestamp)
        assertEquals(midnightPrevDayEpoch, insertedEntries[1].timestamp)
        assertEquals(98, insertedEntries[0].spo2_percent)
        assertEquals(dstDayUtcMidnight, localDateUtcMidnightMillis(springForward0230Epoch, warsaw))
        assertEquals(
            LocalTime.of(23, 59),
            Instant.ofEpochMilli(midnightPrevDayEpoch).atZone(warsaw).toLocalTime()
        )
        assertFalse(isTimestampInFuture(springForward0230Epoch, clockAfterDst))
        assertFalse(isTimestampInFuture(clockAfterDst + 60_000L, clockAfterDst))
        assertTrue(isTimestampInFuture(clockAfterDst + 60_001L, clockAfterDst))
    }
}
