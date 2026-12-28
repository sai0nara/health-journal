package com.example.healthjournal.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchBindingSettingsTest {

    @Test
    fun freshState_defaultsToSelfProfileEpochOneAndNoSync() {
        val store = InMemoryWatchBindingStore()
        val s = store.read()
        assertEquals(SELF_PROFILE_ID, s.boundProfileId)
        assertEquals(1L, s.watchBindingEpoch)
        assertNull(s.lastSyncTimestampMs)
        assertNull(s.connectedNodeName)
    }

    @Test
    fun sanitize_healsCorruptEpochOrBlankProfileId() {
        val healed = WatchBindingSettings.sanitize(
            WatchBindingState(boundProfileId = "  ", watchBindingEpoch = 0L, lastSyncTimestampMs = 123L)
        )
        assertEquals(SELF_PROFILE_ID, healed.boundProfileId)
        assertEquals(1L, healed.watchBindingEpoch)
        assertEquals(123L, healed.lastSyncTimestampMs)

        val healedNegative = WatchBindingSettings.sanitize(
            WatchBindingState(boundProfileId = "child", watchBindingEpoch = -10L)
        )
        assertEquals("child", healedNegative.boundProfileId)
        assertEquals(1L, healedNegative.watchBindingEpoch)
    }

    @Test
    fun advanceBinding_incrementsEpochMonotonicallyAndGuardsOverflow() {
        val store = InMemoryWatchBindingStore()
        val second = store.advanceBinding("child")
        assertEquals("child", second.boundProfileId)
        assertEquals(2L, second.watchBindingEpoch)
        assertEquals(second, store.state.value)

        val third = store.advanceBinding(SELF_PROFILE_ID)
        assertEquals(SELF_PROFILE_ID, third.boundProfileId)
        assertEquals(3L, third.watchBindingEpoch)

        val maxStore = InMemoryWatchBindingStore(
            WatchBindingState(boundProfileId = SELF_PROFILE_ID, watchBindingEpoch = Long.MAX_VALUE)
        )
        assertTrue(runCatching { maxStore.advanceBinding("child") }.isFailure)
    }

    @Test
    fun recordSyncSuccessAndNodeUpdate_emitUpdatedStateFlow() {
        val store = InMemoryWatchBindingStore()
        store.updateNodeName("Pixel Watch")
        assertEquals("Pixel Watch", store.state.value.connectedNodeName)

        store.recordSyncSuccess(timestampMs = 5_000L, nodeName = "Galaxy Watch")
        assertEquals(5_000L, store.state.value.lastSyncTimestampMs)
        assertEquals("Galaxy Watch", store.state.value.connectedNodeName)
    }
}
