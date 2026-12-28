package com.example.healthjournal.wear.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthjournal.core.domain.CoreUnitConverter
import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.wear.R
import com.example.healthjournal.wear.ui.components.WearActionChip
import com.example.healthjournal.wear.ui.components.WearAdaptiveList
import com.example.healthjournal.wear.ui.components.WearPrimaryButton
import com.example.healthjournal.wear.ui.components.WearStepperButton
import com.example.healthjournal.wear.ui.theme.WearColors
import com.example.healthjournal.wear.viewmodel.HydrationError
import com.example.healthjournal.wear.viewmodel.HydrationUiState

@Composable
fun HydrationScreen(
    state: HydrationUiState,
    onAddPreset: () -> Unit,
    onOpenCustom: () -> Unit,
    onCloseCustom: () -> Unit,
    onStepCustom: (Int) -> Unit,
    onSaveCustom: () -> Unit,
    onUndoLast: () -> Unit
) {
    WearAdaptiveList(
        onRotaryStep = if (state.customPickerOpen) {
            { steps -> onStepCustom(steps * 50) }
        } else {
            null
        }
    ) {
        item {
            BasicText(
                text = stringResource(R.string.wear_water_title),
                style = TextStyle(color = WearColors.Water, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            )
        }
        item {
            val progressText = if (state.unitSystem == CoreUnitSystem.IMPERIAL) {
                stringResource(
                    R.string.wear_water_progress_imperial,
                    CoreUnitConverter.formatDouble(CoreUnitConverter.mlToFlOz(state.consumedMl)),
                    CoreUnitConverter.formatDouble(CoreUnitConverter.mlToFlOz(state.targetMl))
                )
            } else {
                stringResource(R.string.wear_water_progress_metric, state.consumedMl, state.targetMl)
            }
            BasicText(
                text = progressText,
                style = TextStyle(
                    color = WearColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                ),
                modifier = Modifier.testTag("wear_water_progress")
            )
        }
        if (state.error != HydrationError.NONE) {
            item {
                val errText = when (state.error) {
                    HydrationError.QUEUE_FULL -> stringResource(R.string.wear_status_queue_full)
                    HydrationError.OUT_OF_RANGE -> stringResource(
                        if (state.unitSystem == CoreUnitSystem.IMPERIAL) R.string.wear_water_range_error_imperial
                        else R.string.wear_water_range_error
                    )
                    HydrationError.NONE -> ""
                }
                BasicText(
                    text = errText,
                    style = TextStyle(color = WearColors.Error, fontSize = 11.sp, textAlign = TextAlign.Center),
                    modifier = Modifier.testTag("wear_water_error")
                )
            }
        }
        if (state.customPickerOpen) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WearStepperButton(
                        symbol = "−",
                        contentDescriptionText = stringResource(R.string.wear_water_dec_cd),
                        onClick = { onStepCustom(-50) },
                        testTagValue = "wear_water_custom_dec"
                    )
                    val customText = if (state.unitSystem == CoreUnitSystem.IMPERIAL) {
                        stringResource(
                            R.string.wear_water_custom_imperial,
                            CoreUnitConverter.formatDouble(CoreUnitConverter.mlToFlOz(state.customAmountMl))
                        )
                    } else {
                        stringResource(R.string.wear_water_custom_metric, state.customAmountMl)
                    }
                    BasicText(
                        text = customText,
                        style = TextStyle(color = WearColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                        modifier = Modifier.testTag("wear_water_custom_value")
                    )
                    WearStepperButton(
                        symbol = "+",
                        contentDescriptionText = stringResource(R.string.wear_water_inc_cd),
                        onClick = { onStepCustom(50) },
                        testTagValue = "wear_water_custom_inc"
                    )
                }
            }
            item {
                WearPrimaryButton(
                    label = stringResource(R.string.wear_water_save),
                    containerColor = WearColors.Water,
                    onClick = onSaveCustom,
                    testTagValue = "wear_water_custom_save"
                )
            }
            item {
                WearActionChip(
                    label = stringResource(R.string.wear_water_cancel),
                    accentColor = WearColors.TextSecondary,
                    onClick = onCloseCustom,
                    testTagValue = "wear_water_custom_cancel"
                )
            }
        } else {
            item {
                WearPrimaryButton(
                    label = stringResource(
                        if (state.unitSystem == CoreUnitSystem.IMPERIAL) R.string.wear_water_add_imperial
                        else R.string.wear_water_add_metric
                    ),
                    containerColor = WearColors.Water,
                    onClick = onAddPreset,
                    testTagValue = "wear_water_add_preset"
                )
            }
            item {
                WearActionChip(
                    label = stringResource(R.string.wear_water_custom),
                    accentColor = WearColors.TextPrimary,
                    onClick = onOpenCustom,
                    testTagValue = "wear_water_custom_btn"
                )
            }
            item {
                WearActionChip(
                    label = stringResource(R.string.wear_water_undo),
                    accentColor = WearColors.TextSecondary,
                    enabled = state.canUndo,
                    onClick = onUndoLast,
                    testTagValue = "wear_water_undo"
                )
            }
        }
    }
}
