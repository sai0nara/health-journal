package com.example.healthjournal.wear.viewmodel

import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.domain.CoreVitalCategory
import com.example.healthjournal.wear.data.CaptureWriteResult
import com.example.healthjournal.wear.data.InMemoryWearCaptureStore
import com.example.healthjournal.wear.data.WearCaptureRepository
import com.example.healthjournal.wear.data.local.WearBindingStateEntity
import com.example.healthjournal.wear.sync.FakeWearQueuePersistence
import com.example.healthjournal.wear.sync.OutboundMutationQueue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VitalEntryViewModelTest {

    private fun fixture(unitSystem: CoreUnitSystem): Triple<VitalEntryViewModel, InMemoryWearCaptureStore, FakeWearQueuePersistence> {
        val qStore = FakeWearQueuePersistence()
        val binding = WearBindingStateEntity(
            boundProfileId = "self",
            boundProfileName = "Me",
            watchBindingEpoch = 1L,
            unitSystem = unitSystem.name,
            dailyWaterTargetMl = 2_000,
            weeklyWorkoutTarget = 4,
            lastPhoneSyncAtMs = 100L
        )
        qStore.binding = binding
        val cStore = InMemoryWearCaptureStore(binding)
        val repo = WearCaptureRepository(cStore, OutboundMutationQueue(qStore), nowMs = { 1_766_570_000_000L })
        return Triple(VitalEntryViewModel(repo), cStore, qStore)
    }

    @Test
    fun bpFlow_defaultsSkipHrValidatesRelationAndSavesCanonicalMetric() = runTest {
        val (vm, cStore, _) = fixture(CoreUnitSystem.METRIC)
        vm.selectCategory(CoreVitalCategory.BLOOD_PRESSURE)

        assertEquals(120, vm.uiState.value.systolic)
        assertEquals(80, vm.uiState.value.diastolic)
        assertFalse(vm.uiState.value.logHeartRateWithBp)

        // Make systolic <= diastolic -> Save disabled without losing digits
        vm.toggleStepSize() // ±10
        assertEquals("10", vm.uiState.value.activeStepLabel)
        vm.stepActiveValue(-4) // 120 -> 80
        assertEquals(80, vm.uiState.value.systolic)
        assertFalse(vm.uiState.value.isSaveEnabled)
        assertTrue(vm.save() is CaptureWriteResult.InvalidInput)
        assertEquals(VitalEntryError.BP_RELATION, vm.uiState.value.error)

        vm.stepActiveValue(5) // 80 -> 130
        assertTrue(vm.uiState.value.isSaveEnabled)
        vm.nextBpStep() // DIASTOLIC
        vm.nextBpStep() // OPTIONAL_HR
        assertTrue(vm.save() is CaptureWriteResult.Success)
        val saved = cStore.journalEntries.single()
        assertEquals(130.0, saved.first.bpSystolic!!, 0.01)
        assertEquals(80.0, saved.first.bpDiastolic!!, 0.01)
        assertNull(saved.first.heartRateAvg)
        assertEquals(listOf("health"), saved.second)

        // Toggle Log HR on and verify HR saves
        vm.selectCategory(CoreVitalCategory.BLOOD_PRESSURE)
        vm.toggleLogHeartRateWithBp(true)
        vm.nextBpStep()
        vm.nextBpStep()
        vm.stepActiveValue(2) // 70 -> 72
        assertTrue(vm.save() is CaptureWriteResult.Success)
        assertEquals(72, cStore.journalEntries.last().first.heartRateAvg)
    }

    @Test
    fun imperialGlucoseAndTemp_seedClinicalDefaultsAndConvertToCanonicalMetric() = runTest {
        val (vm, cStore, _) = fixture(CoreUnitSystem.IMPERIAL)

        vm.selectCategory(CoreVitalCategory.BLOOD_GLUCOSE)
        assertEquals(99.0, vm.uiState.value.glucoseDisplay, 0.01)
        assertTrue(vm.save() is CaptureWriteResult.Success)
        assertEquals(5.49, cStore.journalEntries.last().first.bloodGlucoseMmol!!, 0.01)

        vm.selectCategory(CoreVitalCategory.BODY_TEMPERATURE)
        assertEquals(97.9, vm.uiState.value.temperatureDisplay, 0.01)
        assertEquals("0.1", vm.uiState.value.activeStepLabel)
        vm.toggleStepSize()
        assertEquals("1.0", vm.uiState.value.activeStepLabel)
        vm.toggleStepSize()
        vm.stepActiveValue(7) // 97.9 -> 98.6
        assertEquals(98.6, vm.uiState.value.temperatureDisplay, 0.01)
        assertTrue(vm.save() is CaptureWriteResult.Success)
        assertEquals(37.0, cStore.journalEntries.last().first.bodyTemperatureC!!, 0.01)

        vm.selectCategory(CoreVitalCategory.HEART_RATE)
        assertEquals(70, vm.uiState.value.heartRate)
        assertTrue(vm.save() is CaptureWriteResult.Success)

        vm.selectCategory(CoreVitalCategory.SPO2)
        assertEquals(98, vm.uiState.value.spo2)
        assertTrue(vm.save() is CaptureWriteResult.Success)
    }

    @Test
    fun clearCategory_discardsUnsavedDraftWithoutWrites() = runTest {
        val (vm, cStore, qStore) = fixture(CoreUnitSystem.METRIC)
        vm.selectCategory(CoreVitalCategory.BLOOD_PRESSURE)
        vm.toggleStepSize()
        vm.stepActiveValue(-5) // 120 -> 70 (triggers BP_RELATION error)
        assertEquals(VitalEntryError.BP_RELATION, vm.uiState.value.error)

        vm.clearCategory()
        assertNull(vm.uiState.value.selectedCategory)
        assertEquals(VitalEntryError.NONE, vm.uiState.value.error)
        assertTrue(cStore.journalEntries.isEmpty())
        assertEquals(0, qStore.getQueueCount())
    }
}
