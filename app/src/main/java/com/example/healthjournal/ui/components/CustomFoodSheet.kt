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
import com.example.healthjournal.domain.EatDiaryError
import com.example.healthjournal.viewmodel.EatDiaryViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomFoodSheet(
    viewModel: EatDiaryViewModel,
    validationError: EatDiaryError?,
    initialBarcode: String? = null,
    onSaved: (foodId: String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            CustomFoodFormContent(
                viewModel = viewModel,
                validationError = validationError,
                initialBarcode = initialBarcode,
                onSaved = onSaved,
                onCancel = onDismiss
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun CustomFoodFormContent(
    viewModel: EatDiaryViewModel,
    validationError: EatDiaryError?,
    initialBarcode: String? = null,
    onSaved: (foodId: String) -> Unit,
    onCancel: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var brand by remember { mutableStateOf("") }
    var barcode by remember(initialBarcode) { mutableStateOf(initialBarcode.orEmpty()) }
    var kcal by remember { mutableStateOf("") }
    var protein by remember { mutableStateOf("") }
    var carbs by remember { mutableStateOf("") }
    var fat by remember { mutableStateOf("") }
    var fiber by remember { mutableStateOf("") }
    var sugar by remember { mutableStateOf("") }
    var servingLabel by remember { mutableStateOf("") }
    var servingWeightG by remember { mutableStateOf("") }
    var isSaving by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.eat_diary_create_custom_food),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.eat_diary_custom_food_name)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("custom_food_name")
        )

        OutlinedTextField(
            value = brand,
            onValueChange = { brand = it },
            label = { Text(stringResource(R.string.eat_diary_custom_food_brand)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("custom_food_brand")
        )

        OutlinedTextField(
            value = barcode,
            onValueChange = { barcode = it },
            label = { Text(stringResource(R.string.eat_diary_custom_food_barcode)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("custom_food_barcode")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = kcal,
                onValueChange = { kcal = it },
                label = { Text(stringResource(R.string.eat_diary_custom_food_kcal_100g)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("custom_food_kcal_100g")
            )
            OutlinedTextField(
                value = protein,
                onValueChange = { protein = it },
                label = { Text(stringResource(R.string.eat_diary_custom_food_protein_100g)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("custom_food_protein_100g")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = carbs,
                onValueChange = { carbs = it },
                label = { Text(stringResource(R.string.eat_diary_custom_food_carbs_100g)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("custom_food_carbs_100g")
            )
            OutlinedTextField(
                value = fat,
                onValueChange = { fat = it },
                label = { Text(stringResource(R.string.eat_diary_custom_food_fat_100g)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("custom_food_fat_100g")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = fiber,
                onValueChange = { fiber = it },
                label = { Text(stringResource(R.string.eat_diary_custom_food_fiber_100g)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("custom_food_fiber_100g")
            )
            OutlinedTextField(
                value = sugar,
                onValueChange = { sugar = it },
                label = { Text(stringResource(R.string.eat_diary_custom_food_sugar_100g)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("custom_food_sugar_100g")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = servingLabel,
                onValueChange = { servingLabel = it },
                label = { Text(stringResource(R.string.eat_diary_custom_food_serving_label)) },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("custom_food_serving_label")
            )
            OutlinedTextField(
                value = servingWeightG,
                onValueChange = { servingWeightG = it },
                label = { Text(stringResource(R.string.eat_diary_custom_food_serving_weight_g)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("custom_food_serving_weight_g")
            )
        }

        if (validationError != null) {
            Text(
                text = stringResource(validationError.toStringRes()),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("validation_error_${validationError.name}")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.eat_diary_cancel_btn))
            }
            Button(
                onClick = {
                    if (isSaving) return@Button
                    isSaving = true
                    scope.launch {
                        val res = viewModel.saveCustomFood(
                            name = name,
                            brand = brand,
                            kcalPer100g = kcal,
                            proteinPer100g = protein,
                            carbsPer100g = carbs,
                            fatPer100g = fat,
                            fiberPer100g = fiber.ifBlank { null },
                            sugarPer100g = sugar.ifBlank { null },
                            servingLabel = servingLabel.ifBlank { null },
                            servingWeightG = servingWeightG.ifBlank { null },
                            barcode = barcode.ifBlank { null }
                        )
                        isSaving = false
                        if (res.isSuccess && res.foodId != null) {
                            onSaved(res.foodId)
                        }
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("custom_food_save_btn")
            ) {
                Text(stringResource(R.string.eat_diary_custom_food_save))
            }
        }
    }
}
