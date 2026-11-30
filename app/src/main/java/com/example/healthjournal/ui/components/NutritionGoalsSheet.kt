package com.example.healthjournal.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.healthjournal.R
import com.example.healthjournal.data.local.UnitConverter
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.domain.EatDiaryError
import com.example.healthjournal.viewmodel.EatDiaryUiState
import com.example.healthjournal.viewmodel.EatDiaryViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NutritionGoalsSheet(
    uiState: EatDiaryUiState,
    viewModel: EatDiaryViewModel,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var kcalInput by remember(uiState.targetKcal) { mutableStateOf(uiState.targetKcal.toString()) }
    var proteinInput by remember(uiState.targetProteinG) { mutableStateOf(formatCleanNumber(uiState.targetProteinG)) }
    var carbsInput by remember(uiState.targetCarbsG) { mutableStateOf(formatCleanNumber(uiState.targetCarbsG)) }
    var fatInput by remember(uiState.targetFatG) { mutableStateOf(formatCleanNumber(uiState.targetFatG)) }
    var waterInput by remember(uiState.targetWaterMl, uiState.unitSystem) {
        val formatted = if (uiState.unitSystem == UnitSystem.IMPERIAL) {
            formatCleanNumber(UnitConverter.mlToFlOzTwoDecimals(uiState.targetWaterMl))
        } else {
            uiState.targetWaterMl.toString()
        }
        mutableStateOf(formatted)
    }
    var localError by remember { mutableStateOf<EatDiaryError?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.eat_diary_goals_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )

            OutlinedTextField(
                value = kcalInput,
                onValueChange = { kcalInput = it },
                label = { Text(stringResource(R.string.eat_diary_goals_calories)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("goals_kcal_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = proteinInput,
                    onValueChange = { proteinInput = it },
                    label = { Text(stringResource(R.string.eat_diary_goals_protein)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("goals_protein_input")
                )
                OutlinedTextField(
                    value = carbsInput,
                    onValueChange = { carbsInput = it },
                    label = { Text(stringResource(R.string.eat_diary_goals_carbs)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("goals_carbs_input")
                )
                OutlinedTextField(
                    value = fatInput,
                    onValueChange = { fatInput = it },
                    label = { Text(stringResource(R.string.eat_diary_goals_fat)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("goals_fat_input")
                )
            }

            OutlinedTextField(
                value = waterInput,
                onValueChange = { waterInput = it },
                label = {
                    val labelRes = if (uiState.unitSystem == UnitSystem.IMPERIAL) {
                        R.string.eat_diary_goals_water_fl_oz
                    } else {
                        R.string.eat_diary_goals_water_ml
                    }
                    Text(stringResource(labelRes))
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("goals_water_input")
            )

            val shownError = localError ?: uiState.validationError
            if (shownError != null) {
                Text(
                    text = stringResource(shownError.toStringRes()),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag("validation_error_${shownError.name}")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.eat_diary_cancel_btn))
                }
                Button(
                    onClick = {
                        scope.launch {
                            val res = viewModel.saveDailyGoals(
                                kcal = kcalInput,
                                proteinG = proteinInput,
                                carbsG = carbsInput,
                                fatG = fatInput,
                                waterAmount = waterInput
                            )
                            if (res.isSuccess) {
                                localError = null
                                onDismiss()
                            } else {
                                localError = res.error
                            }
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("goals_save_btn")
                ) {
                    Text(stringResource(R.string.eat_diary_goals_save))
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
