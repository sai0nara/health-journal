package com.example.healthjournal.wear.ui.screens

import android.app.Activity
import android.app.RemoteInput
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.example.healthjournal.core.domain.CoreWatchNoteTag
import com.example.healthjournal.wear.R
import com.example.healthjournal.wear.ui.components.WearActionChip
import com.example.healthjournal.wear.ui.components.WearAdaptiveList
import com.example.healthjournal.wear.ui.components.WearPrimaryButton
import com.example.healthjournal.wear.ui.theme.WearColors
import com.example.healthjournal.wear.viewmodel.JournalNoteError
import com.example.healthjournal.wear.viewmodel.JournalNoteUiState

private const val REMOTE_INPUT_KEY = "note_text_key"

@Composable
fun JournalNoteScreen(
    state: JournalNoteUiState,
    onTextCaptured: (String?) -> Unit,
    onInputUnavailable: () -> Unit,
    onToggleTag: (CoreWatchNoteTag) -> Unit,
    onSave: () -> Unit
) {
    val context = LocalContext.current
    val inputPrompt = stringResource(R.string.wear_note_input_prompt)

    val remoteInputLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val bundle = RemoteInput.getResultsFromIntent(result.data)
            val typed = bundle?.getCharSequence(REMOTE_INPUT_KEY)?.toString()
            onTextCaptured(typed)
        }
    }

    val launchKeyboard = {
        val remoteInput = RemoteInput.Builder(REMOTE_INPUT_KEY)
            .setLabel(inputPrompt)
            .build()
        val intent = Intent("com.google.android.wearable.action.REMOTE_INPUT").apply {
            putExtra("android.support.wearable.input.extra.REMOTE_INPUTS", arrayOf(remoteInput))
        }
        runCatching { remoteInputLauncher.launch(intent) }
            .onFailure { onInputUnavailable() }
    }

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
                .onFailure { launchKeyboard() }
        } else {
            launchKeyboard()
        }
    }

    WearAdaptiveList {
        item {
            BasicText(
                text = stringResource(R.string.wear_note_title),
                style = TextStyle(color = WearColors.Notes, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            )
        }
        if (!state.inConfirmStep) {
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
                    onClick = { launchKeyboard() },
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
