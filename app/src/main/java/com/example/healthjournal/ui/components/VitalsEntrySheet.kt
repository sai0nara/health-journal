package com.example.healthjournal.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.healthjournal.R
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.domain.EntryVitals
import com.example.healthjournal.domain.ValidateVitals
import com.example.healthjournal.domain.VitalCategory

/**
 * Single-category quick-add/edit sheet for manual vitals on one journal entry.
 * Only Blood Pressure permits optional Heart Rate alongside Systolic/Diastolic; all
 * other categories edit one metric at a time while preserving other stored vitals.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VitalsEntrySheet(
    entry: JournalEntry,
    unitSystem: UnitSystem,
    onDismiss: () -> Unit,
    onSave: (VitalCategory, EntryVitals) -> Unit
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val initialVitals = remember(entry) { entry.toVitals() }
    var selectedCategory by rememberSaveable(entry.entry_id) {
        mutableStateOf(ValidateVitals.firstPopulatedCategory(initialVitals))
    }
    var input by rememberSaveable(entry.entry_id, unitSystem, stateSaver = VitalsInputSaver) {
        mutableStateOf(ValidateVitals.formatVitals(initialVitals, unitSystem))
    }
    val errors = ValidateVitals.validateCategory(input, selectedCategory, unitSystem)
    val hasStoredCategoryValue = ValidateVitals.hasCategoryValue(initialVitals, selectedCategory)
    val canSave = errors.isEmpty() &&
        (hasStoredCategoryValue || !ValidateVitals.isCategoryBlank(input, selectedCategory))
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val firstFieldFocusRequester = remember { FocusRequester() }
    var submitted by remember { mutableStateOf(false) }

    val submitIfValid: () -> Unit = {
        if (canSave && !submitted) {
            ValidateVitals.toCategoryEntryVitals(input, selectedCategory, unitSystem)?.let {
                submitted = true
                onSave(selectedCategory, it)
            }
        } else if (!canSave) {
            keyboardController?.hide()
        }
    }

    RequestFirstFieldFocusOnExpanded(
        sheetState = sheetState,
        selectedCategory = selectedCategory,
        focusRequester = firstFieldFocusRequester
    )

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = vitalEntrySheetTitle(selectedCategory, isEdit = hasStoredCategoryValue),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("vitals_sheet_title")
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = stringResource(R.string.vitals_sheet_cd_close)
                    )
                }
            }

            VitalsCategoryChipRow(
                selectedCategory = selectedCategory,
                onCategorySelected = { selectedCategory = it }
            )

            CategoryVitalsFieldsEditor(
                category = selectedCategory,
                input = input,
                onInputChange = { input = it },
                errors = errors,
                unitSystem = unitSystem,
                firstFieldFocusRequester = firstFieldFocusRequester,
                onDone = submitIfValid
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vitals_cancel")
                ) {
                    Text(stringResource(R.string.vitals_cancel))
                }
                Button(
                    onClick = submitIfValid,
                    enabled = canSave,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vitals_save")
                ) {
                    Text(stringResource(R.string.vitals_save))
                }
            }
        }
    }
}
