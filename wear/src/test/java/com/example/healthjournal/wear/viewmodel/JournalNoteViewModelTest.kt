package com.example.healthjournal.wear.viewmodel

import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.domain.CoreWatchNoteTag
import com.example.healthjournal.wear.data.CaptureWriteResult
import com.example.healthjournal.wear.data.InMemoryWearCaptureStore
import com.example.healthjournal.wear.data.WearCaptureRepository
import com.example.healthjournal.wear.data.local.WearBindingStateEntity
import com.example.healthjournal.wear.sync.FakeWearQueuePersistence
import com.example.healthjournal.wear.sync.OutboundMutationQueue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JournalNoteViewModelTest {

    private fun fixture(): Pair<JournalNoteViewModel, InMemoryWearCaptureStore> {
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
        val repo = WearCaptureRepository(cStore, OutboundMutationQueue(qStore), nowMs = { 1_766_570_000_000L })
        return JournalNoteViewModel(repo) to cStore
    }

    @Test
    fun noteBoundsEscapingTagsAndFallback() = runTest {
        val (vm, cStore) = fixture()

        // Blank cancels cleanly with zero writes
        vm.onTextCaptured("   \n\t ")
        assertFalse(vm.uiState.value.inConfirmStep)
        assertEquals(0, cStore.journalEntries.size)

        // Counter boundary at 1799 vs 1800
        vm.onTextCaptured("a".repeat(1_799))
        assertFalse(vm.uiState.value.showCounter)
        vm.onTextCaptured("a".repeat(1_800))
        assertTrue(vm.uiState.value.showCounter)
        assertTrue(vm.uiState.value.isSaveEnabled)

        // Over 2000 disables Save and blocks write
        vm.onTextCaptured("a".repeat(2_001))
        assertFalse(vm.uiState.value.isSaveEnabled)
        assertEquals(JournalNoteError.TOO_LONG, vm.uiState.value.error)
        assertTrue(vm.save() is CaptureWriteResult.InvalidInput)

        // Valid Cyrillic + HTML chars + newline + tags
        vm.onTextCaptured("Привет <мир> & \"тест\" '1'\nвторая")
        vm.toggleTag(CoreWatchNoteTag.DOCTOR)
        vm.toggleTag(CoreWatchNoteTag.ILLNESS)
        vm.toggleTag(CoreWatchNoteTag.ILLNESS) // toggle off
        assertTrue(vm.save() is CaptureWriteResult.Success)
        assertTrue(vm.uiState.value.savedNotice)
        val entry = cStore.journalEntries.single()
        assertEquals("Привет &lt;мир&gt; &amp; &quot;тест&quot; &#39;1&#39;<br>вторая", entry.first.description)
        assertEquals(listOf("doctor"), entry.second)

        vm.onInputUnavailable()
        assertEquals(JournalNoteError.INPUT_UNAVAILABLE, vm.uiState.value.error)
    }

    @Test
    fun keyboardEditor_updatesLiveCounterValidatesBoundsCancelsAndSaves() = runTest {
        val (vm, cStore) = fixture()

        vm.openKeyboardEditor()
        assertTrue(vm.uiState.value.inKeyboardStep)
        assertFalse(vm.uiState.value.inConfirmStep)
        assertFalse(vm.uiState.value.isSaveEnabled)

        vm.onKeyboardDraftChanged("a".repeat(1_800))
        assertTrue(vm.uiState.value.showCounter)
        assertEquals(JournalNoteError.NONE, vm.uiState.value.error)
        assertTrue(vm.uiState.value.isSaveEnabled)

        vm.onKeyboardDraftChanged("a".repeat(2_001))
        assertEquals(JournalNoteError.TOO_LONG, vm.uiState.value.error)
        assertFalse(vm.uiState.value.isSaveEnabled)

        vm.onKeyboardDraftChanged("  Keyboard note  ")
        vm.confirmKeyboardDraft()
        assertFalse(vm.uiState.value.inKeyboardStep)
        assertTrue(vm.uiState.value.inConfirmStep)
        vm.toggleTag(CoreWatchNoteTag.CHECKUP)
        assertTrue(vm.save() is CaptureWriteResult.Success)
        assertEquals("Keyboard note", cStore.journalEntries.single().first.description)
        assertEquals(listOf("checkup"), cStore.journalEntries.single().second)

        vm.openKeyboardEditor()
        vm.onKeyboardDraftChanged("Discard me")
        vm.cancelNoteInput()
        assertFalse(vm.uiState.value.inKeyboardStep)
        assertFalse(vm.uiState.value.inConfirmStep)
        assertEquals("", vm.uiState.value.draftText)
        assertEquals(1, cStore.journalEntries.size)
    }
}
