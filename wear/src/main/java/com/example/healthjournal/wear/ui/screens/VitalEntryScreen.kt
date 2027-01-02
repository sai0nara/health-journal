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
import com.example.healthjournal.core.domain.CoreVitalCategory
import com.example.healthjournal.wear.R
import com.example.healthjournal.wear.ui.components.WearActionChip
import com.example.healthjournal.wear.ui.components.WearAdaptiveList
import com.example.healthjournal.wear.ui.components.WearPrimaryButton
import com.example.healthjournal.wear.ui.components.WearStepperButton
import com.example.healthjournal.wear.ui.theme.WearColors
import com.example.healthjournal.wear.viewmodel.BpEntryStep
import com.example.healthjournal.wear.viewmodel.VitalEntryError
import com.example.healthjournal.wear.viewmodel.VitalEntryUiState

@Composable
fun VitalEntryScreen(
    state: VitalEntryUiState,
    onSelectCategory: (CoreVitalCategory) -> Unit,
    onStepValue: (Int) -> Unit,
    onToggleStepSize: () -> Unit,
    onToggleLogHr: (Boolean) -> Unit,
    onNextBpStep: () -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit = {}
) {
    WearAdaptiveList(
        onRotaryStep = if (state.selectedCategory != null) onStepValue else null
    ) {
        if (state.selectedCategory == null) {
            item {
                BasicText(
                    text = stringResource(R.string.wear_vitals_title),
                    style = TextStyle(color = WearColors.Vitals, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                )
            }
            CoreVitalCategory.entries.forEach { category ->
                item {
                    val labelRes = when (category) {
                        CoreVitalCategory.BLOOD_PRESSURE -> R.string.wear_vital_bp
                        CoreVitalCategory.HEART_RATE -> R.string.wear_vital_hr
                        CoreVitalCategory.BLOOD_GLUCOSE -> R.string.wear_vital_glucose
                        CoreVitalCategory.BODY_TEMPERATURE -> R.string.wear_vital_temp
                        CoreVitalCategory.SPO2 -> R.string.wear_vital_spo2
                    }
                    WearActionChip(
                        label = stringResource(labelRes),
                        accentColor = WearColors.Vitals,
                        onClick = { onSelectCategory(category) },
                        testTagValue = "wear_vital_cat_${category.name.lowercase()}"
                    )
                }
            }
            item {
                WearActionChip(
                    label = stringResource(R.string.wear_vital_cancel),
                    accentColor = WearColors.TextSecondary,
                    onClick = onCancel,
                    testTagValue = "wear_vital_cancel"
                )
            }
        } else {
            val isBp = state.selectedCategory == CoreVitalCategory.BLOOD_PRESSURE
            item {
                val heading = when (state.selectedCategory) {
                    CoreVitalCategory.BLOOD_PRESSURE -> when (state.bpStep) {
                        BpEntryStep.SYSTOLIC -> stringResource(R.string.wear_vital_step_systolic)
                        BpEntryStep.DIASTOLIC -> stringResource(R.string.wear_vital_step_diastolic)
                        BpEntryStep.OPTIONAL_HR -> stringResource(R.string.wear_vital_step_hr)
                    }
                    CoreVitalCategory.HEART_RATE -> stringResource(R.string.wear_vital_hr)
                    CoreVitalCategory.BLOOD_GLUCOSE -> stringResource(R.string.wear_vital_glucose)
                    CoreVitalCategory.BODY_TEMPERATURE -> stringResource(R.string.wear_vital_temp)
                    CoreVitalCategory.SPO2 -> stringResource(R.string.wear_vital_spo2)
                }
                BasicText(
                    text = heading,
                    style = TextStyle(color = WearColors.Vitals, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                )
            }
            if (isBp && state.bpStep == BpEntryStep.OPTIONAL_HR) {
                item {
                    WearActionChip(
                        label = stringResource(
                            if (state.logHeartRateWithBp) R.string.wear_vital_skip_hr
                            else R.string.wear_vital_log_hr
                        ),
                        accentColor = WearColors.TextPrimary,
                        onClick = { onToggleLogHr(!state.logHeartRateWithBp) },
                        testTagValue = "wear_vital_bp_hr_toggle"
                    )
                }
            }
            val showStepper = !(isBp && state.bpStep == BpEntryStep.OPTIONAL_HR && !state.logHeartRateWithBp)
            if (showStepper) {
                val displayValue = when (state.selectedCategory) {
                    CoreVitalCategory.BLOOD_PRESSURE -> when (state.bpStep) {
                        BpEntryStep.SYSTOLIC -> "${state.systolic}"
                        BpEntryStep.DIASTOLIC -> "${state.diastolic}"
                        BpEntryStep.OPTIONAL_HR -> "${state.heartRate}"
                    }
                    CoreVitalCategory.HEART_RATE -> "${state.heartRate} bpm"
                    CoreVitalCategory.BLOOD_GLUCOSE -> {
                        val unit = if (state.unitSystem == CoreUnitSystem.IMPERIAL) "mg/dL" else "mmol/L"
                        "${CoreUnitConverter.formatDouble(state.glucoseDisplay)} $unit"
                    }
                    CoreVitalCategory.BODY_TEMPERATURE -> {
                        val unit = if (state.unitSystem == CoreUnitSystem.IMPERIAL) "°F" else "°C"
                        "${CoreUnitConverter.formatDouble(state.temperatureDisplay)} $unit"
                    }
                    CoreVitalCategory.SPO2 -> "${state.spo2}%"
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WearStepperButton(
                            symbol = "−",
                            contentDescriptionText = stringResource(R.string.wear_vital_dec_cd),
                            onClick = { onStepValue(-1) },
                            testTagValue = "wear_vital_dec"
                        )
                        BasicText(
                            text = displayValue,
                            style = TextStyle(color = WearColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                            modifier = Modifier.testTag("wear_vital_value")
                        )
                        WearStepperButton(
                            symbol = "+",
                            contentDescriptionText = stringResource(R.string.wear_vital_inc_cd),
                            onClick = { onStepValue(1) },
                            testTagValue = "wear_vital_inc"
                        )
                    }
                }
                item {
                    WearActionChip(
                        label = stringResource(R.string.wear_vital_step_toggle, state.activeStepLabel),
                        accentColor = WearColors.TextSecondary,
                        onClick = onToggleStepSize,
                        testTagValue = "wear_vital_step_toggle"
                    )
                }
            }
            if (state.error != VitalEntryError.NONE) {
                item {
                    val errText = when (state.error) {
                        VitalEntryError.BP_RELATION -> stringResource(R.string.wear_vital_err_bp_relation)
                        VitalEntryError.OUT_OF_RANGE -> stringResource(R.string.wear_vital_err_range)
                        VitalEntryError.QUEUE_FULL -> stringResource(R.string.wear_status_queue_full)
                        VitalEntryError.NONE -> ""
                    }
                    BasicText(
                        text = errText,
                        style = TextStyle(color = WearColors.Error, fontSize = 11.sp, textAlign = TextAlign.Center),
                        modifier = Modifier.testTag("wear_vital_error")
                    )
                }
            }
            if (isBp && state.bpStep != BpEntryStep.OPTIONAL_HR) {
                item {
                    WearPrimaryButton(
                        label = stringResource(R.string.wear_vital_next),
                        containerColor = WearColors.Vitals,
                        onClick = onNextBpStep,
                        testTagValue = "wear_vital_next"
                    )
                }
            }
            item {
                WearPrimaryButton(
                    label = stringResource(R.string.wear_vital_save),
                    containerColor = WearColors.Vitals,
                    enabled = state.isSaveEnabled,
                    onClick = onSave,
                    testTagValue = "wear_vital_save"
                )
            }
            item {
                WearActionChip(
                    label = stringResource(R.string.wear_vital_cancel),
                    accentColor = WearColors.TextSecondary,
                    onClick = onCancel,
                    testTagValue = "wear_vital_cancel"
                )
            }
        }
    }
}
