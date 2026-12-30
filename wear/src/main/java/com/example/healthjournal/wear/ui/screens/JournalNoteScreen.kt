package com.example.healthjournal.wear.ui.screens

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.widget.doAfterTextChanged
import com.example.healthjournal.core.domain.CoreWatchNoteTag
import com.example.healthjournal.wear.R
import com.example.healthjournal.wear.ui.components.WearActionChip
import com.example.healthjournal.wear.ui.components.WearAdaptiveList
import com.example.healthjournal.wear.ui.components.WearPrimaryButton
import com.example.healthjournal.wear.ui.theme.WearColors
import com.example.healthjournal.wear.viewmodel.JournalNoteError
import com.example.healthjournal.wear.viewmodel.JournalNoteUiState

@Composable
fun JournalNoteScreen(
    state: JournalNoteUiState,
    onTextCaptured: (String?) -> Unit,
    onInputUnavailable: () -> Unit,
    onToggleTag: (CoreWatchNoteTag) -> Unit,
    onSave: () -> Unit,
    onOpenKeyboard: () -> Unit = {},
    onKeyboardDraftChanged: (String) -> Unit = {},
    onConfirmKeyboard: () -> Unit = {},
    onCancelInput: () -> Unit = {}
) {
    val context = LocalContext.current
    val inputPrompt = stringResource(R.string.wear_note_input_prompt)
    val latestOnDraftChanged by rememberUpdatedState(onKeyboardDraftChanged)
    val latestOnConfirmKeyboard by rememberUpdatedState(onConfirmKeyboard)

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            onTextCaptured(matches?.firstOrNull())
        }
    }

    val launchVoice = {
        val speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, inputPrompt)
        }
        val canHandle = speechIntent.resolveActivity(context.packageManager) != null
        if (canHandle) {
            runCatching { voiceLauncher.launch(speechIntent) }
                .onFailure { onInputUnavailable() }
        } else {
            onInputUnavailable()
        }
    }

    WearAdaptiveList {
        item {
            BasicText(
                text = stringResource(R.string.wear_note_title),
                style = TextStyle(color = WearColors.Notes, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            )
        }
        if (state.inKeyboardStep) {
            item {
                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("wear_note_keyboard_input"),
                    factory = { ctx ->
                        EditText(ctx).apply {
                            hint = inputPrompt
                            setTextColor(Color.WHITE)
                            setHintTextColor(Color.LTGRAY)
                            textSize = 14f
                            minHeight = (48 * ctx.resources.displayMetrics.density).toInt()
                            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                            imeOptions = EditorInfo.IME_ACTION_DONE
                            setText(state.draftText)
                            setSelection(text.length)
                            doAfterTextChanged { editable ->
                                latestOnDraftChanged(editable?.toString().orEmpty())
                            }
                            setOnEditorActionListener { view, actionId, _ ->
                                if (actionId == EditorInfo.IME_ACTION_DONE) {
                                    val imm = ctx.getSystemService(InputMethodManager::class.java)
                                    imm?.hideSoftInputFromWindow(view.windowToken, 0)
                                    latestOnConfirmKeyboard()
                                    true
                                } else {
                                    false
                                }
                            }
                            post {
                                requestFocus()
                                val imm = ctx.getSystemService(InputMethodManager::class.java)
                                imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
                            }
                        }
                    },
                    update = { editText ->
                        if (editText.text.toString() != state.draftText) {
                            editText.setText(state.draftText)
                            editText.setSelection(editText.text.length)
                        }
                    }
                )
            }
            if (state.showCounter) {
                item {
                    BasicText(
                        text = stringResource(R.string.wear_note_counter, state.trimmedLength),
                        style = TextStyle(
                            color = if (state.trimmedLength > 2_000) WearColors.Error else WearColors.Vitals,
                            fontSize = 11.sp
                        ),
                        modifier = Modifier.testTag("wear_note_counter")
                    )
                }
            }
            item {
                WearPrimaryButton(
                    label = stringResource(R.string.wear_note_keyboard_done),
                    containerColor = WearColors.Notes,
                    enabled = state.isSaveEnabled,
                    onClick = onConfirmKeyboard,
                    testTagValue = "wear_note_keyboard_done"
                )
            }
            item {
                WearActionChip(
                    label = stringResource(R.string.wear_note_cancel),
                    accentColor = WearColors.TextSecondary,
                    onClick = onCancelInput,
                    testTagValue = "wear_note_cancel"
                )
            }
        } else if (!state.inConfirmStep) {
            item {
                WearPrimaryButton(
                    label = stringResource(R.string.wear_note_dictate),
                    containerColor = WearColors.Notes,
                    onClick = { launchVoice() },
                    testTagValue = "wear_note_dictate"
                )
            }
            item {
                WearActionChip(
                    label = stringResource(R.string.wear_note_keyboard),
                    accentColor = WearColors.TextPrimary,
                    onClick = onOpenKeyboard,
                    testTagValue = "wear_note_keyboard"
                )
            }
        } else {
            item {
                BasicText(
                    text = state.draftText.trim().take(120),
                    style = TextStyle(color = WearColors.TextPrimary, fontSize = 12.sp, textAlign = TextAlign.Center),
                    modifier = Modifier.testTag("wear_note_preview")
                )
            }
            if (state.showCounter) {
                item {
                    BasicText(
                        text = stringResource(R.string.wear_note_counter, state.trimmedLength),
                        style = TextStyle(
                            color = if (state.trimmedLength > 2_000) WearColors.Error else WearColors.Vitals,
                            fontSize = 11.sp
                        ),
                        modifier = Modifier.testTag("wear_note_counter")
                    )
                }
            }
            CoreWatchNoteTag.entries.forEach { tag ->
                val labelRes = when (tag) {
                    CoreWatchNoteTag.ILLNESS -> R.string.wear_tag_illness
                    CoreWatchNoteTag.CHECKUP -> R.string.wear_tag_checkup
                    CoreWatchNoteTag.DOCTOR -> R.string.wear_tag_doctor
                    CoreWatchNoteTag.EXERCISES -> R.string.wear_tag_exercises
                }
                val selected = tag in state.selectedTags
                item {
                    WearActionChip(
                        label = (if (selected) "✓ " else "") + stringResource(labelRes),
                        accentColor = if (selected) WearColors.Workouts else WearColors.TextSecondary,
                        onClick = { onToggleTag(tag) },
                        testTagValue = "wear_note_tag_${tag.rawTag}"
                    )
                }
            }
            item {
                WearPrimaryButton(
                    label = stringResource(R.string.wear_note_save),
                    containerColor = WearColors.Notes,
                    enabled = state.isSaveEnabled,
                    onClick = onSave,
                    testTagValue = "wear_note_save"
                )
            }
            item {
                WearActionChip(
                    label = stringResource(R.string.wear_note_cancel),
                    accentColor = WearColors.TextSecondary,
                    onClick = onCancelInput,
                    testTagValue = "wear_note_cancel"
                )
            }
        }
        if (state.error != JournalNoteError.NONE) {
            item {
                val errText = when (state.error) {
                    JournalNoteError.TOO_LONG -> stringResource(R.string.wear_note_max_error)
                    JournalNoteError.INPUT_UNAVAILABLE -> stringResource(R.string.wear_note_unavailable)
                    JournalNoteError.QUEUE_FULL -> stringResource(R.string.wear_status_queue_full)
                    JournalNoteError.NONE -> ""
                }
                BasicText(
                    text = errText,
                    style = TextStyle(color = WearColors.Error, fontSize = 11.sp, textAlign = TextAlign.Center),
                    modifier = Modifier.testTag("wear_note_error")
                )
            }
        }
    }
}
