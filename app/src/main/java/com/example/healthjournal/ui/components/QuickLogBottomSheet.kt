package com.example.healthjournal.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.DeviceThermostat
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.healthjournal.R
import com.example.healthjournal.data.local.WorkoutPreset
import com.example.healthjournal.viewmodel.VitalMetricTab

private enum class QuickLogStep {
    ROOT,
    VITALS_PICKER
}

/**
 * Quick-entry bottom sheet opened from the Today Dashboard `+ Log` FAB.
 * Surfaces up to 3 recent workout presets (or a Manage Presets link when empty)
 * plus single-tap logging shortcuts and an in-sheet 5-vital category picker.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickLogBottomSheet(
    presets: List<WorkoutPreset>,
    onDismiss: () -> Unit,
    onPresetSelected: (WorkoutPreset) -> Unit,
    onManagePresets: () -> Unit,
    onLogVitals: () -> Unit = {},
    onLogVitalCategory: (VitalMetricTab) -> Unit = { onLogVitals() },
    onStartWorkout: () -> Unit,
    onLogMeasurement: () -> Unit,
    onNewJournalEntry: () -> Unit,
    onLogMeal: () -> Unit = {}
) {
    var step by remember { mutableStateOf(QuickLogStep.ROOT) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("quick_log_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            if (step == QuickLogStep.VITALS_PICKER) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { step = QuickLogStep.ROOT },
                        modifier = Modifier.testTag("quick_log_vitals_back")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.quick_log_vitals_back_cd)
                        )
                    }
                    Text(
                        text = stringResource(R.string.quick_log_vitals_picker_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.testTag("quick_log_vitals_picker_title")
                    )
                }

                VitalMetricTab.entries.forEach { tab ->
                    ListItem(
                        headlineContent = { Text(vitalCategoryChipLabel(tab.toCategory())) },
                        leadingContent = {
                            Icon(vitalPickerIcon(tab), contentDescription = null)
                        },
                        modifier = Modifier
                            .testTag("quick_log_vital_${tab.name}")
                            .clickable {
                                onDismiss()
                                onLogVitalCategory(tab)
                            }
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.today_quick_log_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.today_quick_log_presets),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (presets.isEmpty()) {
                        TextButton(
                            onClick = {
                                onDismiss()
                                onManagePresets()
                            },
                            modifier = Modifier.testTag("quick_log_manage_presets")
                        ) {
                            Text(stringResource(R.string.today_quick_log_manage_presets))
                        }
                    }
                }

                if (presets.isNotEmpty()) {
                    presets.forEach { preset ->
                        ListItem(
                            headlineContent = { Text(preset.name) },
                            leadingContent = {
                                Icon(Icons.Default.PlayArrow, contentDescription = null)
                            },
                            modifier = Modifier
                                .testTag("quick_log_preset_${preset.id}")
                                .clickable {
                                    onDismiss()
                                    onPresetSelected(preset)
                                }
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))

                ListItem(
                    headlineContent = { Text(stringResource(R.string.today_quick_log_vitals)) },
                    leadingContent = { Icon(Icons.Default.MonitorHeart, contentDescription = null) },
                    modifier = Modifier
                        .testTag("quick_log_vitals")
                        .clickable {
                            step = QuickLogStep.VITALS_PICKER
                        }
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.today_quick_log_workout)) },
                    leadingContent = { Icon(Icons.Default.FitnessCenter, contentDescription = null) },
                    modifier = Modifier
                        .testTag("quick_log_workout")
                        .clickable {
                            onDismiss()
                            onStartWorkout()
                        }
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.today_quick_log_measurement)) },
                    leadingContent = { Icon(Icons.Default.Straighten, contentDescription = null) },
                    modifier = Modifier
                        .testTag("quick_log_measurement")
                        .clickable {
                            onDismiss()
                            onLogMeasurement()
                        }
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.today_quick_log_meal)) },
                    leadingContent = { Icon(Icons.Default.Restaurant, contentDescription = null) },
                    modifier = Modifier
                        .testTag("quick_log_meal")
                        .clickable {
                            onDismiss()
                            onLogMeal()
                        }
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.today_quick_log_journal)) },
                    leadingContent = { Icon(Icons.Default.EditNote, contentDescription = null) },
                    modifier = Modifier
                        .testTag("quick_log_journal")
                        .clickable {
                            onDismiss()
                            onNewJournalEntry()
                        }
                )
            }
        }
    }
}

private fun vitalPickerIcon(tab: VitalMetricTab): ImageVector = when (tab) {
    VitalMetricTab.BLOOD_PRESSURE -> Icons.Default.MonitorHeart
    VitalMetricTab.HEART_RATE -> Icons.Default.Favorite
    VitalMetricTab.BLOOD_GLUCOSE -> Icons.Default.WaterDrop
    VitalMetricTab.BODY_TEMPERATURE -> Icons.Default.DeviceThermostat
    VitalMetricTab.SPO2 -> Icons.Default.Air
}
