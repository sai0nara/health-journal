package com.example.healthjournal.sync.wear

import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.sync.WearBatchAckDto
import com.example.healthjournal.core.sync.WearCacheResetDto
import com.example.healthjournal.core.sync.WearProfileSnapshotDto
import com.example.healthjournal.data.local.InMemoryWatchBindingStore
import com.example.healthjournal.data.local.ProfileEntity
import com.example.healthjournal.data.local.ProfileRelationship
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.WatchBindingState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeWearGateway(
    var connected: ConnectedWatchNode? = ConnectedWatchNode("w-1", "Pixel Watch"),
    var paired: ConnectedWatchNode? = connected
) : WearDataLayerGateway {
    val sentResets = mutableListOf<WearCacheResetDto>()
    val sentSnapshots = mutableListOf<WearProfileSnapshotDto>()
    var flushRequests = 0

    override suspend fun findConnectedWatchNode(): ConnectedWatchNode? = connected
    override suspend fun findAnyPairedWatchNode(): ConnectedWatchNode? = paired
    override suspend fun sendAck(nodeId: String, ack: WearBatchAckDto): Boolean = true
    override suspend fun sendCacheReset(nodeId: String, reset: WearCacheResetDto): Boolean {
        sentResets += reset
        return true
    }
    override suspend fun sendSnapshot(nodeId: String, snapshot: WearProfileSnapshotDto): Boolean {
        sentSnapshots += snapshot
        return true
    }
    override suspend fun requestFlush(nodeId: String): Boolean {
        flushRequests++
        return true
    }
}

private class FakeSnapshotDataSource(
    var profiles: MutableList<ProfileEntity>
) : WatchSnapshotDataSource {
    var ensureSelfCalls = 0
    override suspend fun getActiveProfiles(): List<ProfileEntity> = profiles.filter { !it.isArchived }
    override suspend fun ensureSelfProfile(): ProfileEntity {
        ensureSelfCalls++
        val self = profiles.firstOrNull { it.id == SELF_PROFILE_ID }?.copy(isArchived = false)
            ?: ProfileEntity(id = SELF_PROFILE_ID, name = "Me", relationship = ProfileRelationship.SELF.name)
        profiles.removeAll { it.id == SELF_PROFILE_ID }
        profiles.add(0, self)
        return self
    }
    override suspend fun buildSnapshot(
        profile: ProfileEntity,
        watchBindingEpoch: Long,
        generatedAtMs: Long
    ) = WearProfileSnapshotDto(
        snapshotId = "snap-$watchBindingEpoch",
        profileId = profile.id,
        profileName = profile.name,
        watchBindingEpoch = watchBindingEpoch,
        unitSystem = CoreUnitSystem.METRIC,
        dailyWaterTargetMl = 2000,
        weeklyWorkoutTarget = 4,
        generatedAtMs = generatedAtMs
    )
}

class PhoneWearBindingCoordinatorTest {

    private val selfProfile = ProfileEntity(SELF_PROFILE_ID, "Me", ProfileRelationship.SELF.name)
    private val kidProfile = ProfileEntity("kid-1", "Alex", ProfileRelationship.CHILD.name)
    private val siblingProfile = ProfileEntity("sib-1", "Sam", ProfileRelationship.SIBLING.name)

    @Test
    fun switchBoundProfile_connectedFlushesIncrementsEpochAndSendsResetSnapshot() = runTest {
        val store = InMemoryWatchBindingStore(WatchBindingState(SELF_PROFILE_ID, 1L))
        val gateway = FakeWearGateway()
        val data = FakeSnapshotDataSource(mutableListOf(selfProfile, kidProfile))
        val coordinator = PhoneWearBindingCoordinator(store, gateway, data, nowMs = { 5_000L })

        val result = coordinator.switchBoundProfile("kid-1", forceWhenDisconnected = false)
        assertTrue(result is SwitchBoundProfileResult.Switched)
        assertEquals("kid-1", store.read().boundProfileId)
        assertEquals(2L, store.read().watchBindingEpoch)
        assertEquals(1, gateway.flushRequests)
        assertEquals(1, gateway.sentResets.size)
        assertEquals(1, gateway.sentSnapshots.size)
        assertEquals(5_000L, store.read().lastSyncTimestampMs)
    }

    @Test
    fun switchBoundProfile_disconnectedRequiresConfirmationUnlessForced() = runTest {
        val store = InMemoryWatchBindingStore(WatchBindingState(SELF_PROFILE_ID, 1L))
        val gateway = FakeWearGateway(connected = null, paired = ConnectedWatchNode("w-1", "Watch"))
        val data = FakeSnapshotDataSource(mutableListOf(selfProfile, kidProfile))
        val coordinator = PhoneWearBindingCoordinator(store, gateway, data)

        val blocked = coordinator.switchBoundProfile("kid-1", forceWhenDisconnected = false)
        assertTrue(blocked is SwitchBoundProfileResult.DisconnectedConfirmationRequired)
        assertEquals(SELF_PROFILE_ID, store.read().boundProfileId)
        assertEquals(1L, store.read().watchBindingEpoch)

        val forced = coordinator.switchBoundProfile("kid-1", forceWhenDisconnected = true)
        assertTrue(forced is SwitchBoundProfileResult.Switched)
        assertFalse((forced as SwitchBoundProfileResult.Switched).delivered)
        assertEquals("kid-1", store.read().boundProfileId)
        assertEquals(2L, store.read().watchBindingEpoch)
    }

    @Test
    fun onProfileArchivedOrDeleted_fallsBackOnlyWhenBoundProfileAffected() = runTest {
        val store = InMemoryWatchBindingStore(WatchBindingState("kid-1", 4L))
        val gateway = FakeWearGateway()
        val data = FakeSnapshotDataSource(mutableListOf(selfProfile, kidProfile, siblingProfile))
        val coordinator = PhoneWearBindingCoordinator(store, gateway, data)

        assertFalse(coordinator.onProfileArchivedOrDeleted("sib-1"))
        assertEquals(4L, store.read().watchBindingEpoch)

        assertTrue(coordinator.onProfileArchivedOrDeleted("kid-1"))
        assertEquals(SELF_PROFILE_ID, store.read().boundProfileId)
        assertEquals(5L, store.read().watchBindingEpoch)
        assertEquals(SELF_PROFILE_ID, gateway.sentResets.last().profileId)
    }

    @Test
    fun onBackupRestored_ensuresSelfAndAdvancesEpoch() = runTest {
        val store = InMemoryWatchBindingStore(WatchBindingState("deleted-id", 7L))
        val gateway = FakeWearGateway()
        val data = FakeSnapshotDataSource(mutableListOf())
        val coordinator = PhoneWearBindingCoordinator(store, gateway, data)

        coordinator.onBackupRestored()
        assertEquals(1, data.ensureSelfCalls)
        assertEquals(SELF_PROFILE_ID, store.read().boundProfileId)
        assertEquals(8L, store.read().watchBindingEpoch)
        assertEquals(8L, gateway.sentSnapshots.last().watchBindingEpoch)
    }

    @Test
    fun readCompanionUiStateAndSyncWatchNow_coverAllConnectionStates() = runTest {
        val store = InMemoryWatchBindingStore(WatchBindingState(SELF_PROFILE_ID, 2L))
        val gateway = FakeWearGateway(connected = ConnectedWatchNode("w-1", "Pixel Watch"))
        val data = FakeSnapshotDataSource(mutableListOf(selfProfile))
        val coordinator = PhoneWearBindingCoordinator(store, gateway, data, nowMs = { 9_000L })

        val connectedUi = coordinator.readCompanionUiState()
        assertEquals(WatchCompanionConnectionStatus.CONNECTED, connectedUi.connectionStatus)
        assertEquals("Pixel Watch", connectedUi.nodeName)

        val syncOk = coordinator.syncWatchNow()
        assertTrue(syncOk.connected)
        assertEquals("Pixel Watch", syncOk.nodeName)
        assertEquals(9_000L, store.read().lastSyncTimestampMs)
        assertEquals(1, gateway.sentSnapshots.size)

        assertTrue(coordinator.pushCacheResetAndSnapshot("w-1"))
        assertEquals(1, gateway.sentResets.size)

        gateway.connected = null
        gateway.paired = ConnectedWatchNode("w-1", "Pixel Watch")
        assertEquals(WatchCompanionConnectionStatus.DISCONNECTED, coordinator.readCompanionUiState(syncError = true).connectionStatus)
        assertFalse(coordinator.syncWatchNow().connected)

        gateway.paired = null
        assertEquals(WatchCompanionConnectionStatus.UNPAIRED, coordinator.readCompanionUiState().connectionStatus)
    }
}
