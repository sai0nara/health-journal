package com.example.healthjournal.ui.components

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.healthjournal.R
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.domain.EntryVitals
import com.example.healthjournal.domain.ValidateVitals
import com.example.healthjournal.domain.VitalsInput
import com.example.healthjournal.viewmodel.VitalMetricTab
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Date
import java.util.Locale

internal val LocalVitalClock = staticCompositionLocalOf<() -> Long> { { System.currentTimeMillis() } }
internal val LocalVitalInitialTimestampOverride = staticCompositionLocalOf<Long?> { null }
internal val LocalIs24HourFormatOverride = staticCompositionLocalOf<Boolean?> { null }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VitalLogSheet(
    initialMetric: VitalMetricTab = VitalMetricTab.BLOOD_PRESSURE,
    unitSystem: UnitSystem = UnitSystem.METRIC,
    onDismiss: () -> Unit,
    onSave: (EntryVitals, Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val clock = LocalVitalClock.current
    val initialTimestampOverride = LocalVitalInitialTimestampOverride.current
    val is24HourOverride = LocalIs24HourFormatOverride.current
    var selectedCategory by rememberSaveable(initialMetric) {
        mutableStateOf(initialMetric.toCategory())
    }
    var input by rememberSaveable(unitSystem, stateSaver = VitalsInputSaver) {
        mutableStateOf(VitalsInput())
    }
    var timestamp by rememberSaveable { mutableLongStateOf(initialTimestampOverride ?: clock()) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    val zone = remember { ZoneId.systemDefault() }
    val locale = configuration.locales.takeIf { !it.isEmpty }?.get(0) ?: Locale.getDefault()
    val dateFormat = remember(locale) { SimpleDateFormat("EEE, d MMM yyyy", locale) }
    val is24Hour = is24HourOverride ?: DateFormat.is24HourFormat(context)
    val timeFormat = remember(context, locale, is24HourOverride) {
        if (is24HourOverride != null) {
            SimpleDateFormat(if (is24Hour) "HH:mm" else "h:mm a", locale)
        } else {
            DateFormat.getTimeFormat(context)
        }
    }
    val errors = remember(input, selectedCategory, unitSystem) {
        ValidateVitals.validateCategory(input, selectedCategory, unitSystem)
    }

    val isFutureDate = isTimestampInFuture(timestamp, clock())
    val canSave = errors.isEmpty() && !ValidateVitals.isCategoryBlank(input, selectedCategory) && !isFutureDate

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val firstFieldFocusRequester = remember { FocusRequester() }
    var submitted by remember { mutableStateOf(false) }

    val submitIfValid: () -> Unit = {
        if (canSave && !submitted && !isTimestampInFuture(timestamp, clock())) {
            val entryVitals = ValidateVitals.toCategoryEntryVitals(input, selectedCategory, unitSystem)
            if (entryVitals != null) {
                submitted = true
                onSave(entryVitals, timestamp)
                onDismiss()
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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = modifier
    ) {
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
                    text = vitalLogSheetTitle(selectedCategory),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("vital_log_sheet_title")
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

            // Timestamp picker row (Date + locale-aware Time)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${dateFormat.format(Date(timestamp))} • ${timeFormat.format(Date(timestamp))}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("vital_log_timestamp_text")
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { showDatePicker = true },
                        modifier = Modifier.testTag("vital_log_pick_date")
                    ) {
                        Icon(
                            Icons.Default.CalendarMonth,
                            contentDescription = stringResource(R.string.measurements_cd_pick_date)
                        )
                    }
                    IconButton(
                        onClick = { showTimePicker = true },
                        modifier = Modifier.testTag("vital_log_pick_time")
                    ) {
                        Icon(
                            Icons.Default.Schedule,
                            contentDescription = stringResource(R.string.vitals_cd_pick_time)
                        )
                    }
                }
            }

            if (isFutureDate) {
                Text(
                    text = stringResource(R.string.error_date_in_future),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag("vital_log_error_future_date")
                )
            }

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
                        .testTag("vital_log_cancel")
                ) {
                    Text(stringResource(R.string.vitals_cancel))
                }
                Button(
                    onClick = submitIfValid,
                    enabled = canSave,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vital_log_save")
                ) {
                    Text(stringResource(R.string.vitals_save))
                }
            }
        }
    }

    if (showDatePicker) {
        val initialDateUtcMillis = remember(timestamp, zone) {
            localDateUtcMidnightMillis(timestamp, zone)
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialDateUtcMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { utcMillis ->
                            timestamp = combinePickedUtcDateWithLocalTime(utcMillis, timestamp, zone)
                        }
                        showDatePicker = false
                    },
                    modifier = Modifier.testTag("vital_log_date_confirm")
                ) {
                    Text(stringResource(R.string.action_ok))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDatePicker = false },
                    modifier = Modifier.testTag("vital_log_date_cancel")
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTimePicker) {
        val currentZoned = remember(timestamp) { Instant.ofEpochMilli(timestamp).atZone(zone) }
        val timePickerState = rememberTimePickerState(
            initialHour = currentZoned.hour,
            initialMinute = currentZoned.minute,
            is24Hour = is24Hour
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        timestamp = combineLocalDateWithPickedTime(
                            currentTimestampMillis = timestamp,
                            hour = timePickerState.hour,
                            minute = timePickerState.minute,
                            zone = zone
                        )
                        showTimePicker = false
                    },
                    modifier = Modifier.testTag("vital_log_time_confirm")
                ) {
                    Text(stringResource(R.string.action_ok))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showTimePicker = false },
                    modifier = Modifier.testTag("vital_log_time_cancel")
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            text = {
                TimePicker(
                    state = timePickerState,
                    modifier = Modifier.testTag("vital_log_time_picker")
                )
            }
        )
    }
}

internal fun isTimestampInFuture(
    timestampMillis: Long,
    nowMillis: Long,
    graceMillis: Long = 60_000L
): Boolean = timestampMillis > nowMillis + graceMillis

internal fun combinePickedUtcDateWithLocalTime(
    utcDateMillis: Long,
    currentTimestampMillis: Long,
    zone: ZoneId
): Long {
    val pickedDate = Instant.ofEpochMilli(utcDateMillis)
        .atZone(ZoneOffset.UTC)
        .toLocalDate()
    val currentTime = Instant.ofEpochMilli(currentTimestampMillis)
        .atZone(zone)
        .toLocalTime()
    return pickedDate.atTime(currentTime).atZone(zone).toInstant().toEpochMilli()
}

internal fun combineLocalDateWithPickedTime(
    currentTimestampMillis: Long,
    hour: Int,
    minute: Int,
    zone: ZoneId
): Long {
    val currentDate = Instant.ofEpochMilli(currentTimestampMillis)
        .atZone(zone)
        .toLocalDate()
    return currentDate
        .atTime(LocalTime.of(hour, minute))
        .atZone(zone)
        .toInstant()
        .toEpochMilli()
}

internal fun localDateUtcMidnightMillis(timestampMillis: Long, zone: ZoneId): Long =
    Instant.ofEpochMilli(timestampMillis)
        .atZone(zone)
        .toLocalDate()
        .atStartOfDay(ZoneOffset.UTC)
        .toInstant()
        .toEpochMilli()
