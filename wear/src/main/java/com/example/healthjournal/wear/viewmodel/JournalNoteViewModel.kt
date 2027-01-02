package com.example.healthjournal.wear.viewmodel

import com.example.healthjournal.core.domain.CoreJournalNoteFormatter
import com.example.healthjournal.core.domain.CoreWatchNoteTag
import com.example.healthjournal.wear.data.CaptureWriteResult
import com.example.healthjournal.wear.data.WearCaptureRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class JournalNoteError {
    NONE,
    TOO_LONG,
    INPUT_UNAVAILABLE,
    QUEUE_FULL
}

data class JournalNoteUiState(
    val draftText: String = "",
    val inKeyboardStep: Boolean = false,
    val inConfirmStep: Boolean = false,
    val selectedTags: Set<CoreWatchNoteTag> = emptySet(),
    val error: JournalNoteError = JournalNoteError.NONE,
    val savedNotice: Boolean = false
) {
    val trimmedLength: Int get() = draftText.trim().length
    val showCounter: Boolean get() = CoreJournalNoteFormatter.shouldShowCounter(trimmedLength)
    val isSaveEnabled: Boolean get() = trimmedLength in 1..CoreJournalNoteFormatter.MAX_NOTE_LENGTH
}

class JournalNoteViewModel(private val repository: WearCaptureRepository) {
    private val _uiState = MutableStateFlow(JournalNoteUiState())
    val uiState: StateFlow<JournalNoteUiState> = _uiState.asStateFlow()

    /** Accepts returned text from `RecognizerIntent`; blanks cancel cleanly. */
    fun onTextCaptured(rawText: String?) {
        val cleaned = rawText?.trim().orEmpty()
        if (cleaned.isEmpty()) {
            _uiState.value = JournalNoteUiState()
            return
        }
        val err = if (cleaned.length > CoreJournalNoteFormatter.MAX_NOTE_LENGTH) {
            JournalNoteError.TOO_LONG
        } else {
            JournalNoteError.NONE
        }
        _uiState.value = JournalNoteUiState(
            draftText = rawText.orEmpty(),
            inKeyboardStep = false,
            inConfirmStep = true,
            selectedTags = emptySet(),
            error = err,
            savedNotice = false
        )
    }

    /** Opens the native Wear OS keyboard editor, preserving any current draft text. */
    fun openKeyboardEditor() {
        _uiState.update { current ->
            current.copy(
                inKeyboardStep = true,
                inConfirmStep = false,
                error = if (current.trimmedLength > CoreJournalNoteFormatter.MAX_NOTE_LENGTH) {
                    JournalNoteError.TOO_LONG
                } else {
                    JournalNoteError.NONE
                }
            )
        }
    }

    /** Updates draft text live while typing in the native Wear OS keyboard editor. */
    fun onKeyboardDraftChanged(text: String) {
        val err = if (text.trim().length > CoreJournalNoteFormatter.MAX_NOTE_LENGTH) {
            JournalNoteError.TOO_LONG
        } else {
            JournalNoteError.NONE
        }
        _uiState.update { it.copy(draftText = text, error = err) }
    }

    /** Advances from keyboard editor to tag/save confirmation; blanks reset cleanly. */
    fun confirmKeyboardDraft() {
        val current = _uiState.value
        val cleaned = current.draftText.trim()
        if (cleaned.isEmpty()) {
            _uiState.value = JournalNoteUiState()
            return
        }
        val err = if (cleaned.length > CoreJournalNoteFormatter.MAX_NOTE_LENGTH) {
            JournalNoteError.TOO_LONG
        } else {
            JournalNoteError.NONE
        }
        _uiState.value = current.copy(
            inKeyboardStep = false,
            inConfirmStep = true,
            error = err,
            savedNotice = false
        )
    }

    /** Discards the current note draft and returns to the voice/keyboard chooser. */
    fun cancelNoteInput() {
        _uiState.value = JournalNoteUiState()
    }

    fun onInputUnavailable() {
        _uiState.update { it.copy(error = JournalNoteError.INPUT_UNAVAILABLE) }
    }

    fun toggleTag(tag: CoreWatchNoteTag) {
        _uiState.update { current ->
            val next = if (tag in current.selectedTags) current.selectedTags - tag else current.selectedTags + tag
            current.copy(selectedTags = next)
        }
    }

    fun backToInput() {
        _uiState.update { it.copy(inKeyboardStep = false, inConfirmStep = false, error = JournalNoteError.NONE) }
    }

    suspend fun save(): CaptureWriteResult {
        val current = _uiState.value
        if (current.trimmedLength == 0) return CaptureWriteResult.InvalidInput("blank_note")
        if (current.trimmedLength > CoreJournalNoteFormatter.MAX_NOTE_LENGTH) {
            _uiState.update { it.copy(error = JournalNoteError.TOO_LONG) }
            return CaptureWriteResult.InvalidInput("note_too_long")
        }
        val result = repository.saveNote(current.draftText, current.selectedTags)
        _uiState.update {
            when (result) {
                is CaptureWriteResult.Success -> it.copy(error = JournalNoteError.NONE, savedNotice = true)
                CaptureWriteResult.QueueFull -> it.copy(error = JournalNoteError.QUEUE_FULL)
                is CaptureWriteResult.InvalidInput -> it.copy(error = JournalNoteError.TOO_LONG)
                CaptureWriteResult.NothingToUndo -> it
            }
        }
        return result
    }
}
