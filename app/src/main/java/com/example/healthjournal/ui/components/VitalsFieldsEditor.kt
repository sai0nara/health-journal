package com.example.healthjournal.ui.components

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.example.healthjournal.R
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.UnitConverter
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.domain.EntryVitals
import com.example.healthjournal.domain.ValidateVitals
import com.example.healthjournal.domain.VitalCategory
import com.example.healthjournal.domain.VitalField
import com.example.healthjournal.domain.VitalsError
import com.example.healthjournal.domain.VitalsInput
import java.math.BigDecimal
import java.math.RoundingMode

internal val VitalsInputSaver = listSaver<VitalsInput, String>(
    save = { listOf(it.systolic, it.diastolic, it.heartRate, it.glucose, it.temperature, it.spo2) },
    restore = {
        VitalsInput(
            systolic = it.getOrElse(0) { "" },
            diastolic = it.getOrElse(1) { "" },
            heartRate = it.getOrElse(2) { "" },
            glucose = it.getOrElse(3) { "" },
            temperature = it.getOrElse(4) { "" },
            spo2 = it.getOrElse(5) { "" }
        )
    }
)

/** Allows Compose UI tests to override AccessibilityManager touch-exploration detection cleanly. */
internal val LocalTouchExplorationEnabledOverride = staticCompositionLocalOf<Boolean?> { null }

/**
 * Requests focus on [focusRequester] and opens the software keyboard once [sheetState] reaches
 * [SheetValue.Expanded] (+ 1 composition frame) or whenever [selectedCategory] changes.
 * Software keyboard auto-popup is suppressed when TalkBack touch exploration is active.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RequestFirstFieldFocusOnExpanded(
    sheetState: SheetState,
    selectedCategory: VitalCategory,
    focusRequester: FocusRequester
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val touchExplorationOverride = LocalTouchExplorationEnabledOverride.current
    val isTouchExploration = touchExplorationOverride ?: remember(context) {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        am?.isEnabled == true && am.isTouchExplorationEnabled
    }

    LaunchedEffect(sheetState.currentValue, selectedCategory) {
        if (sheetState.currentValue == SheetValue.Expanded) {
            withFrameNanos { }
            focusRequester.requestFocus()
            if (!isTouchExploration) {
                keyboardController?.show()
            }
        }
    }
}

@Composable
internal fun VitalsCategoryChipRow(
    selectedCategory: VitalCategory,
    onCategorySelected: (VitalCategory) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        VitalCategory.entries.forEach { category ->
            FilterChip(
                selected = category == selectedCategory,
                onClick = { onCategorySelected(category) },
                label = { Text(vitalCategoryChipLabel(category)) },
                modifier = Modifier.testTag("vital_category_chip_${category.name}")
            )
        }
    }
}

@Composable
internal fun vitalCategoryChipLabel(category: VitalCategory): String = when (category) {
    VitalCategory.BLOOD_PRESSURE -> stringResource(R.string.vitals_tab_bp)
    VitalCategory.HEART_RATE -> stringResource(R.string.vitals_field_hr)
    VitalCategory.BLOOD_GLUCOSE -> stringResource(R.string.vitals_field_glucose)
    VitalCategory.BODY_TEMPERATURE -> stringResource(R.string.vitals_field_temperature)
    VitalCategory.SPO2 -> stringResource(R.string.vitals_field_spo2)
}

@Composable
internal fun vitalLogSheetTitle(category: VitalCategory): String = when (category) {
    VitalCategory.BLOOD_PRESSURE -> stringResource(R.string.vital_log_title_bp)
    VitalCategory.HEART_RATE -> stringResource(R.string.vital_log_title_hr)
    VitalCategory.BLOOD_GLUCOSE -> stringResource(R.string.vital_log_title_glucose)
    VitalCategory.BODY_TEMPERATURE -> stringResource(R.string.vital_log_title_temperature)
    VitalCategory.SPO2 -> stringResource(R.string.vital_log_title_spo2)
}

@Composable
internal fun vitalEntrySheetTitle(category: VitalCategory, isEdit: Boolean): String = when (category) {
    VitalCategory.BLOOD_PRESSURE -> stringResource(
        if (isEdit) R.string.vital_edit_title_bp else R.string.vital_add_title_bp
    )
    VitalCategory.HEART_RATE -> stringResource(
        if (isEdit) R.string.vital_edit_title_hr else R.string.vital_add_title_hr
    )
    VitalCategory.BLOOD_GLUCOSE -> stringResource(
        if (isEdit) R.string.vital_edit_title_glucose else R.string.vital_add_title_glucose
    )
    VitalCategory.BODY_TEMPERATURE -> stringResource(
        if (isEdit) R.string.vital_edit_title_temperature else R.string.vital_add_title_temperature
    )
    VitalCategory.SPO2 -> stringResource(
        if (isEdit) R.string.vital_edit_title_spo2 else R.string.vital_add_title_spo2
    )
}

/**
 * Single-category vitals editor used by [VitalLogSheet] and [VitalsEntrySheet].
 * Renders strictly [ValidateVitals.fieldsFor] for [category], attaches [firstFieldFocusRequester]
 * with a [TextFieldValue] cursor at end-of-text, and chains `Next -> Next -> Done` in BP mode.
 */
@Composable
fun CategoryVitalsFieldsEditor(
    category: VitalCategory,
    input: VitalsInput,
    onInputChange: (VitalsInput) -> Unit,
    errors: Map<VitalField, VitalsError>,
    unitSystem: UnitSystem,
    firstFieldFocusRequester: FocusRequester,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val diastolicFocusRequester = remember { FocusRequester() }
    val heartRateFocusRequester = remember { FocusRequester() }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (category) {
            VitalCategory.BLOOD_PRESSURE -> {
                PrimaryCursorVitalsField(
                    category = category,
                    field = VitalField.SYSTOLIC,
                    label = stringResource(R.string.vitals_field_systolic),
                    tag = "vitals_field_systolic",
                    value = input.systolic,
                    error = errors[VitalField.SYSTOLIC],
                    unitSystem = unitSystem,
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Next,
                    keyboardActions = KeyboardActions(
                        onNext = { diastolicFocusRequester.requestFocus() }
                    ),
                    focusRequester = firstFieldFocusRequester,
                    onValueChange = { onInputChange(input.copy(systolic = it)) }
                )
                VitalsField(
                    field = VitalField.DIASTOLIC,
                    label = stringResource(R.string.vitals_field_diastolic),
                    tag = "vitals_field_diastolic",
                    value = input.diastolic,
                    error = errors[VitalField.DIASTOLIC],
                    unitSystem = unitSystem,
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Next,
                    keyboardActions = KeyboardActions(
                        onNext = { heartRateFocusRequester.requestFocus() }
                    ),
                    focusRequester = diastolicFocusRequester,
                    onValueChange = { onInputChange(input.copy(diastolic = it)) }
                )
                VitalsField(
                    field = VitalField.HEART_RATE,
                    label = stringResource(R.string.vitals_field_hr),
                    tag = "vitals_field_hr",
                    value = input.heartRate,
                    error = errors[VitalField.HEART_RATE],
                    unitSystem = unitSystem,
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                    keyboardActions = KeyboardActions(onDone = { onDone() }),
                    focusRequester = heartRateFocusRequester,
                    onValueChange = { onInputChange(input.copy(heartRate = it)) }
                )
            }
            VitalCategory.HEART_RATE -> PrimaryCursorVitalsField(
                category = category,
                field = VitalField.HEART_RATE,
                label = stringResource(R.string.vitals_field_hr),
                tag = "vitals_field_hr",
                value = input.heartRate,
                error = errors[VitalField.HEART_RATE],
                unitSystem = unitSystem,
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
                keyboardActions = KeyboardActions(onDone = { onDone() }),
                focusRequester = firstFieldFocusRequester,
                onValueChange = { onInputChange(input.copy(heartRate = it)) }
            )
            VitalCategory.BLOOD_GLUCOSE -> PrimaryCursorVitalsField(
                category = category,
                field = VitalField.GLUCOSE,
                label = stringResource(R.string.vitals_field_glucose),
                tag = "vitals_field_glucose",
                value = input.glucose,
                error = errors[VitalField.GLUCOSE],
                unitSystem = unitSystem,
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Done,
                keyboardActions = KeyboardActions(onDone = { onDone() }),
                focusRequester = firstFieldFocusRequester,
                onValueChange = { onInputChange(input.copy(glucose = it)) }
            )
            VitalCategory.BODY_TEMPERATURE -> PrimaryCursorVitalsField(
                category = category,
                field = VitalField.TEMPERATURE,
                label = stringResource(R.string.vitals_field_temperature),
                tag = "vitals_field_temperature",
                value = input.temperature,
                error = errors[VitalField.TEMPERATURE],
                unitSystem = unitSystem,
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Done,
                keyboardActions = KeyboardActions(onDone = { onDone() }),
                focusRequester = firstFieldFocusRequester,
                onValueChange = { onInputChange(input.copy(temperature = it)) }
            )
            VitalCategory.SPO2 -> PrimaryCursorVitalsField(
                category = category,
                field = VitalField.SPO2,
                label = stringResource(R.string.vitals_field_spo2),
                tag = "vitals_field_spo2",
                value = input.spo2,
                error = errors[VitalField.SPO2],
                unitSystem = unitSystem,
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
                keyboardActions = KeyboardActions(onDone = { onDone() }),
                focusRequester = firstFieldFocusRequester,
                onValueChange = { onInputChange(input.copy(spo2 = it)) }
            )
        }
    }
}

@Composable
private fun PrimaryCursorVitalsField(
    category: VitalCategory,
    field: VitalField,
    label: String,
    tag: String,
    value: String,
    error: VitalsError?,
    unitSystem: UnitSystem,
    keyboardType: KeyboardType,
    imeAction: ImeAction,
    keyboardActions: KeyboardActions,
    focusRequester: FocusRequester,
    onValueChange: (String) -> Unit
) {
    var tfv by remember(category, unitSystem) {
        mutableStateOf(TextFieldValue(text = value, selection = TextRange(value.length)))
    }
    if (tfv.text != value) {
        tfv = TextFieldValue(text = value, selection = TextRange(value.length))
    }
    val errorMessage = error?.let { errorMessage(it, field, unitSystem) }
    OutlinedTextField(
        value = tfv,
        onValueChange = { updated ->
            tfv = updated
            if (updated.text != value) {
                onValueChange(updated.text)
            }
        },
        label = {
            Text(
                stringResource(
                    R.string.vitals_field_label_format,
                    label,
                    unitFor(field, unitSystem)
                )
            )
        },
        isError = error != null,
        supportingText = if (errorMessage != null) {
            { Text(errorMessage) }
        } else {
            null
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            imeAction = imeAction
        ),
        keyboardActions = keyboardActions,
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .testTag(tag)
    )
}

/**
 * Shared editor for the five manual vitals. Field text stays in display units;
 * callers validate the draft with [ValidateVitals.validate] and convert it with
 * [ValidateVitals.toEntryVitals] on save.
 */
@Composable
fun VitalsFieldsEditor(
    input: VitalsInput,
    onInputChange: (VitalsInput) -> Unit,
    errors: Map<VitalField, VitalsError>,
    unitSystem: UnitSystem,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        VitalsField(
            field = VitalField.SYSTOLIC,
            label = stringResource(R.string.vitals_field_systolic),
            tag = "vitals_field_systolic",
            value = input.systolic,
            error = errors[VitalField.SYSTOLIC],
            unitSystem = unitSystem,
            keyboardType = KeyboardType.Decimal,
            onValueChange = { onInputChange(input.copy(systolic = it)) }
        )
        VitalsField(
            field = VitalField.DIASTOLIC,
            label = stringResource(R.string.vitals_field_diastolic),
            tag = "vitals_field_diastolic",
            value = input.diastolic,
            error = errors[VitalField.DIASTOLIC],
            unitSystem = unitSystem,
            keyboardType = KeyboardType.Decimal,
            onValueChange = { onInputChange(input.copy(diastolic = it)) }
        )
        VitalsField(
            field = VitalField.HEART_RATE,
            label = stringResource(R.string.vitals_field_hr),
            tag = "vitals_field_hr",
            value = input.heartRate,
            error = errors[VitalField.HEART_RATE],
            unitSystem = unitSystem,
            keyboardType = KeyboardType.Number,
            onValueChange = { onInputChange(input.copy(heartRate = it)) }
        )
        VitalsField(
            field = VitalField.GLUCOSE,
            label = stringResource(R.string.vitals_field_glucose),
            tag = "vitals_field_glucose",
            value = input.glucose,
            error = errors[VitalField.GLUCOSE],
            unitSystem = unitSystem,
            keyboardType = KeyboardType.Decimal,
            onValueChange = { onInputChange(input.copy(glucose = it)) }
        )
        VitalsField(
            field = VitalField.TEMPERATURE,
            label = stringResource(R.string.vitals_field_temperature),
            tag = "vitals_field_temperature",
            value = input.temperature,
            error = errors[VitalField.TEMPERATURE],
            unitSystem = unitSystem,
            keyboardType = KeyboardType.Decimal,
            onValueChange = { onInputChange(input.copy(temperature = it)) }
        )
        VitalsField(
            field = VitalField.SPO2,
            label = stringResource(R.string.vitals_field_spo2),
            tag = "vitals_field_spo2",
            value = input.spo2,
            error = errors[VitalField.SPO2],
            unitSystem = unitSystem,
            keyboardType = KeyboardType.Number,
            onValueChange = { onInputChange(input.copy(spo2 = it)) }
        )
    }
}

@Composable
private fun VitalsField(
    field: VitalField,
    label: String,
    tag: String,
    value: String,
    error: VitalsError?,
    unitSystem: UnitSystem,
    keyboardType: KeyboardType,
    imeAction: ImeAction = ImeAction.Next,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    focusRequester: FocusRequester? = null,
    onValueChange: (String) -> Unit
) {
    val errorMessage = error?.let { errorMessage(it, field, unitSystem) }
    val fieldModifier = Modifier
        .fillMaxWidth()
        .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
        .testTag(tag)
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = {
            Text(
                stringResource(
                    R.string.vitals_field_label_format,
                    label,
                    unitFor(field, unitSystem)
                )
            )
        },
        isError = error != null,
        supportingText = if (errorMessage != null) {
            { Text(errorMessage) }
        } else {
            null
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            imeAction = imeAction
        ),
        keyboardActions = keyboardActions,
        modifier = fieldModifier
    )
}

@Composable
private fun errorMessage(
    error: VitalsError,
    field: VitalField,
    unitSystem: UnitSystem
): String = when (error) {
    VitalsError.InvalidFormat -> stringResource(R.string.vitals_error_invalid_format)
    VitalsError.IntegerRequired -> stringResource(R.string.vitals_error_integer_required)
    VitalsError.BloodPressurePairRequired -> stringResource(R.string.vitals_error_bp_pair)
    VitalsError.SystolicNotGreater -> stringResource(R.string.vitals_error_systolic_not_greater)
    is VitalsError.OutOfRange -> stringResource(
        R.string.vitals_error_out_of_range,
        formatBound(error.min, field, unitSystem),
        formatBound(error.max, field, unitSystem),
        unitFor(field, unitSystem)
    )
}

@Composable
internal fun unitFor(field: VitalField, unitSystem: UnitSystem): String = when (field) {
    VitalField.SYSTOLIC, VitalField.DIASTOLIC -> stringResource(R.string.entry_vitals_unit_bp)
    VitalField.HEART_RATE -> stringResource(R.string.entry_vitals_unit_bpm)
    VitalField.GLUCOSE -> if (unitSystem == UnitSystem.IMPERIAL) {
        stringResource(R.string.entry_vitals_unit_mgdl)
    } else {
        stringResource(R.string.entry_vitals_unit_mmol_l)
    }
    VitalField.TEMPERATURE -> if (unitSystem == UnitSystem.IMPERIAL) {
        stringResource(R.string.entry_vitals_unit_fahrenheit)
    } else {
        stringResource(R.string.entry_vitals_unit_celsius)
    }
    VitalField.SPO2 -> stringResource(R.string.entry_vitals_unit_percent)
}

private fun formatBound(value: Double, field: VitalField, unitSystem: UnitSystem): String {
    val displayValue = when (field) {
        VitalField.GLUCOSE -> if (unitSystem == UnitSystem.IMPERIAL) {
            UnitConverter.mmolToMgdl(value)
        } else {
            value
        }
        VitalField.TEMPERATURE -> if (unitSystem == UnitSystem.IMPERIAL) {
            UnitConverter.celsiusToFahrenheit(value)
        } else {
            value
        }
        else -> value
    }
    return if (displayValue == displayValue.toLong().toDouble()) {
        displayValue.toLong().toString()
    } else {
        BigDecimal(displayValue)
            .setScale(1, RoundingMode.HALF_UP)
            .stripTrailingZeros()
            .toPlainString()
    }
}

internal fun JournalEntry.toVitals(): EntryVitals = EntryVitals(
    bpSystolic = bp_systolic,
    bpDiastolic = bp_diastolic,
    heartRate = heart_rate_avg,
    bloodGlucoseMmol = blood_glucose_mmol,
    bodyTemperatureC = body_temperature_c,
    spo2Percent = spo2_percent
)

internal fun JournalEntry.hasEditableVitals(): Boolean = toVitals().hasAny()

internal fun JournalEntry.hasAnyVitals(): Boolean =
    hasEditableVitals() || sleep_hours != null

internal fun VitalsInput.isBlank(): Boolean =
    systolic.isBlank() &&
        diastolic.isBlank() &&
        heartRate.isBlank() &&
        glucose.isBlank() &&
        temperature.isBlank() &&
        spo2.isBlank()

/** One-decimal sleep display shared by the entry card and the entry screen. */
internal fun formatSleepHours(hours: Float): String =
    BigDecimal(hours.toDouble())
        .setScale(1, RoundingMode.HALF_UP)
        .stripTrailingZeros()
        .toPlainString()
