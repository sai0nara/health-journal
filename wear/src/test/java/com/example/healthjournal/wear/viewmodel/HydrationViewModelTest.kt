package com.example.healthjournal.wear.viewmodel

import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.wear.data.CaptureWriteResult
import com.example.healthjournal.wear.data.InMemoryWearCaptureStore
import com.example.healthjournal.wear.data.WearCaptureRepository
import com.example.healthjournal.wear.data.local.WearBindingStateEntity
import com.example.healthjournal.wear.sync.FakeWearQueuePersistence
import com.example.healthjournal.wear.sync.OutboundMutationQueue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class HydrationViewModelTest {

    @Test
    fun presetAddCustomValidationAndUndoLast_workAcrossUnits() = runTest {
        val qStore = FakeWearQueuePersistence()
        val binding = WearBindingStateEntity(
            boundProfileId = "self",
            boundProfileName = "Me",
            watchBindingEpoch = 1L,
            unitSystem = CoreUnitSystem.IMPERIAL.name,
            dailyWaterTargetMl = 2_000,
            weeklyWorkoutTarget = 4,
            lastPhoneSyncAtMs = 100L
        )
        qStore.binding = binding
        val cStore = InMemoryWearCaptureStore(binding)
        val queue = OutboundMutationQueue(qStore)
        var counter = 0
        var commits = 0
        var clock = 1_766_570_000_000L
        val repo = WearCaptureRepository(
            store = cStore,
            queue = queue,
            onLocalMutationCommitted = { commits++ },
            nowMs = { clock += 1_000L; clock },
            zoneId = { ZoneId.of("UTC") },
            idGenerator = { "w-${++counter}" }
        )
        val vm = HydrationViewModel(repo)
        val job = launch { vm.observeState() }
        advanceUntilIdle()

        assertFalse(vm.uiState.value.canUndo)
        assertTrue(vm.addPreset() is CaptureWriteResult.Success)
        advanceUntilIdle()
        assertEquals(237, vm.uiState.value.consumedMl)
        assertTrue(vm.uiState.value.canUndo)
        assertEquals(1, commits)

        vm.openCustomPicker()
        vm.stepCustomAmount(-300) // negative/zero invalid
        assertTrue(vm.saveCustomAmount() is CaptureWriteResult.InvalidInput)
        assertEquals(HydrationError.OUT_OF_RANGE, vm.uiState.value.error)
        assertTrue(vm.uiState.value.customPickerOpen)

        vm.stepCustomAmount(500)
        assertTrue(vm.saveCustomAmount() is CaptureWriteResult.Success)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.customPickerOpen)
        assertTrue(vm.uiState.value.consumedMl > 237)

        assertTrue(vm.undoLast() is CaptureWriteResult.Success)
        advanceUntilIdle()
        assertEquals(237, vm.uiState.value.consumedMl)
        assertTrue(vm.undoLast() is CaptureWriteResult.Success)
        advanceUntilIdle()
        assertEquals(0, vm.uiState.value.consumedMl)
        assertFalse(vm.uiState.value.canUndo)
        job.cancel()
    }

    @Test
    fun queueFull_blocksNewWaterButPermitsUndoLastCoalescing() = runTest {
        val qStore = FakeWearQueuePersistence()
        val binding = WearBindingStateEntity(
            boundProfileId = "self",
            boundProfileName = "Me",
            watchBindingEpoch = 1L,
            unitSystem = CoreUnitSystem.METRIC.name,
            dailyWaterTargetMl = 2_000,
            weeklyWorkoutTarget = 4,
            lastPhoneSyncAtMs = 100L
        )
        qStore.binding = binding
        val cStore = InMemoryWearCaptureStore(binding)
        val queue = OutboundMutationQueue(qStore)
        var counter = 0
        val repo = WearCaptureRepository(
            store = cStore,
            queue = queue,
            nowMs = { 1_766_570_000_000L },
            zoneId = { ZoneId.of("UTC") },
            idGenerator = { "w-${++counter}" }
        )
        val vm = HydrationViewModel(repo)
        repeat(1_000) { assertTrue(vm.addPreset() is CaptureWriteResult.Success) }

        val blocked = vm.addPreset()
        assertEquals(CaptureWriteResult.QueueFull, blocked)
        assertEquals(HydrationError.QUEUE_FULL, vm.uiState.value.error)

        // Undo Last coalesces the already-queued UUID w-1000 cleanly!
        assertTrue(vm.undoLast() is CaptureWriteResult.Success)
        assertEquals(HydrationError.NONE, vm.uiState.value.error)
        assertEquals(1_000, qStore.getQueueCount())
    }
}
