package com.example.healthjournal.wear.viewmodel

import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.domain.QueueBadgeState
import com.example.healthjournal.wear.data.InMemoryWearCaptureStore
import com.example.healthjournal.wear.data.WearCaptureRepository
import com.example.healthjournal.wear.data.local.WearBindingStateEntity
import com.example.healthjournal.wear.sync.FakeWearQueuePersistence
import com.example.healthjournal.wear.sync.OutboundMutationQueue
import com.example.healthjournal.wear.sync.PhoneNodeInfo
import com.example.healthjournal.wear.sync.WatchConnectionState
import com.example.healthjournal.wear.sync.WearDataLayerClient
import com.example.healthjournal.wear.sync.WearSyncEngine
import com.example.healthjournal.core.sync.EncodedWearPayload
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class StubWearClient(
    var paired: Boolean = false,
    var reachable: PhoneNodeInfo? = null
) : WearDataLayerClient {
    override suspend fun hasAnyPairedPhoneNode(): Boolean = paired
    override suspend fun findReachablePhoneNode(): PhoneNodeInfo? = reachable
    override suspend fun sendBatchPayload(nodeId: String, payload: EncodedWearPayload.Ready): Boolean = true
    override suspend fun sendSyncRequest(nodeId: String): Boolean = true
}

@OptIn(ExperimentalCoroutinesApi::class)
class WatchHomeViewModelTest {

    @Test
    fun initialsFor_formatsSingleAndMultiWordNames() {
        assertEquals("M", WatchHomeViewModel.initialsFor("Me"))
        assertEquals("AK", WatchHomeViewModel.initialsFor("  Alex   Kid "))
        assertEquals("?", WatchHomeViewModel.initialsFor("   "))
    }

    @Test
    fun observeState_handlesUnpairedPhoneMissingAndReadyWithWarningBadge() = runTest {
        val store = InMemoryWearCaptureStore(
            WearBindingStateEntity(
                boundProfileId = "self",
                boundProfileName = "Alex Kid",
                watchBindingEpoch = 1L,
                unitSystem = CoreUnitSystem.METRIC.name,
                dailyWaterTargetMl = 2_000,
                weeklyWorkoutTarget = 4,
                lastPhoneSyncAtMs = null
            )
        )
        val queue = OutboundMutationQueue(FakeWearQueuePersistence())
        val client = StubWearClient(paired = false, reachable = null)
        val engine = WearSyncEngine(queue, client)
        val repo = WearCaptureRepository(store, queue)
        val vm = WatchHomeViewModel(repo, engine)

        val job = launch { vm.observeState() }
        vm.refreshOnce()
        advanceUntilIdle()
        assertEquals(WatchHomeAvailability.UNPAIRED_NO_SNAPSHOT, vm.uiState.value.availability)
        assertFalse(vm.uiState.value.actionsEnabled)

        client.paired = true
        vm.onRetrySync()
        advanceUntilIdle()
        assertEquals(WatchHomeAvailability.PHONE_APP_MISSING, vm.uiState.value.availability)
        assertFalse(vm.uiState.value.actionsEnabled)

        store.bindingFlow.value = store.bindingFlow.value!!.copy(lastPhoneSyncAtMs = 5_000L)
        store.queueCountFlow.value = 800
        store.completedWorkoutCountFlow.value = 2
        advanceUntilIdle()
        assertEquals(WatchHomeAvailability.READY, vm.uiState.value.availability)
        assertTrue(vm.uiState.value.actionsEnabled)
        assertEquals("AK", vm.uiState.value.profileInitials)
        assertEquals(QueueBadgeState.WARNING, vm.uiState.value.queueBadgeState)
        assertEquals(2, vm.uiState.value.weeklyWorkoutsCompleted)
        job.cancel()
    }
}
