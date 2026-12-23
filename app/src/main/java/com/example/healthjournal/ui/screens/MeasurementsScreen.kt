package com.example.healthjournal.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.healthjournal.R
import com.example.healthjournal.data.local.BodyMeasurementEntry
import com.example.healthjournal.data.local.UnitConverter
import com.example.healthjournal.data.local.UnitSettings
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.domain.BackToTopPolicy
import com.example.healthjournal.domain.GoalValidator
import com.example.healthjournal.domain.MeasurementField
import com.example.healthjournal.domain.toParamTrend
import com.example.healthjournal.domain.valueFor
import com.example.healthjournal.ui.components.BACK_TO_TOP_FAB_VISUAL_GAP
import com.example.healthjournal.ui.components.BackToTopFab
import com.example.healthjournal.ui.components.GoalSheet
import com.example.healthjournal.ui.components.MeasurementEntrySheet
import com.example.healthjournal.ui.components.ParamTrendChart
import com.example.healthjournal.ui.components.rememberBackToTopState
import com.example.healthjournal.viewmodel.BodyAnalyticsViewModel
import com.example.healthjournal.viewmodel.BodyMeasurementViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * Chronological list of saved body measurements with a weight trend chart
 * and undo-protected deletion (Product Guidelines: Safety Nets & Undo).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeasurementsScreen(
    viewModel: BodyMeasurementViewModel,
    analyticsViewModel: BodyAnalyticsViewModel,
    onBack: () -> Unit,
    profileSwitcher: @Composable (enabled: Boolean, onSwitch: (String) -> Unit) -> Unit =
        { _, _ -> },
    onSwitchProfile: (String) -> Unit = {}
) {
    val entries by viewModel.entries.collectAsState()
    val activeProfile by viewModel.activeProfile.collectAsState()
    val analyticsState by analyticsViewModel.uiState.collectAsState()
    val measurementState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val dateFormat = remember { SimpleDateFormat("d MMM yyyy", Locale.getDefault()) }
    val pagerState = rememberPagerState(initialPage = 0) { MeasurementField.entries.size }
    val listState = rememberLazyListState()
    val activeProfileId = activeProfile?.id
    val measurementsContextKey = remember(activeProfileId) {
        BackToTopPolicy.measurementsContextKey(activeProfileId)
    }
    val backToTopState = rememberBackToTopState(
        listState = listState,
        listIsNotEmpty = entries.isNotEmpty(),
        contextKey = measurementsContextKey
    )

    // Two-way sync: swiping updates the ViewModel tab, tapping a tab animates the pager.
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            analyticsViewModel.onTabSelected(MeasurementField.entries[page])
        }
    }

    // History cards render in the global display units.
    val prefUnits = UnitSettings.read(LocalContext.current)
    LaunchedEffect(prefUnits) {
        viewModel.onUnitSystemChanged(prefUnits)
    }

    var sheetField by remember { mutableStateOf<MeasurementField?>(null) }
    var showMeasurementSheet by remember { mutableStateOf(false) }
    sheetField?.let { field ->
        GoalSheet(
            field = field,
            initialTarget = analyticsState.goalTargets[field.name],
            unitSystem = measurementState.unitSystem,
            onSave = { target ->
                analyticsViewModel.saveGoal(field, target)
                sheetField = null
            },
            onClear = {
                analyticsViewModel.clearGoal(field)
                sheetField = null
            },
            onDismiss = { sheetField = null }
        )
    }

    if (showMeasurementSheet) {
        MeasurementEntrySheet(
            viewModel = viewModel,
            onDismiss = { showMeasurementSheet = false }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.measurements_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = { profileSwitcher(true, onSwitchProfile) }
            )
        },
        floatingActionButton = {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(BACK_TO_TOP_FAB_VISUAL_GAP)
            ) {
                BackToTopFab(
                    visible = backToTopState.isVisible,
                    onClick = backToTopState.onScrollToTopClick,
                    rawAnimatorDurationScale = backToTopState.rawAnimatorScale
                )
                FloatingActionButton(
                    onClick = {
                        viewModel.startCapture()
                        showMeasurementSheet = true
                    },
                    modifier = Modifier.testTag("measurements_add_fab")
                ) {
                    Icon(
                        Icons.Default.Straighten,
                        contentDescription = stringResource(R.string.history_cd_add_measurements)
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { padding ->
        Column(modifier = Modifier.padding(padding)) {
            ScrollableTabRow(
                modifier = Modifier.testTag("bm_tabs"),
                selectedTabIndex = MeasurementField.entries.indexOf(analyticsState.selectedTab)
            ) {
                MeasurementField.entries.forEachIndexed { index, field ->
                    Tab(
                        selected = analyticsState.selectedTab == field,
                        onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                        text = { Text(stringResource(field.labelRes)) }
                    )
                }
            }

            HorizontalPager(state = pagerState) { page ->
                val field = MeasurementField.entries[page]
                val pageSeries = remember(entries, field) { entries.toParamTrend(field) }
                val goalTarget = analyticsState.goalTargets[field.name]
                val unitSystem = measurementState.unitSystem
                val isWeight = field == MeasurementField.WEIGHT
                // Charts plot display units; storage stays canonical metric.
                val displaySeries = remember(pageSeries, unitSystem, field) {
                    if (unitSystem == UnitSystem.IMPERIAL) {
                        pageSeries.map { (time, value) ->
                            time to if (isWeight) UnitConverter.kgToLbs(value)
                            else UnitConverter.cmToInches(value)
                        }
                    } else pageSeries
                }
                val displayGoal = remember(goalTarget, unitSystem, field) {
                    goalTarget?.let {
                        if (unitSystem == UnitSystem.IMPERIAL) {
                            if (isWeight) UnitConverter.kgToLbs(it) else UnitConverter.cmToInches(it)
                        } else it
                    }
                }

                // Column wrapper: header and chart must stack, not overlap
                // in the pager page's Box scope.
                Column(modifier = Modifier.fillMaxWidth()) {
                    ChartHeader(field, goalTarget, unitSystem) { sheetField = field }

                    if (pageSeries.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.measurements_param_empty_format, stringResource(field.labelRes)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("bm_param_empty_${field.name}")
                            )
                        }
                    } else {
                        ParamTrendChart(
                            series = displaySeries,
                            goalTarget = displayGoal,
                            unitLabel = GoalValidator.unitLabel(field, unitSystem),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .testTag("bm_chart_${field.name}")
                        )
                    }
                }
            }

            if (entries.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = activeProfile?.let {
                                stringResource(R.string.measurements_empty_title_profile, it.name)
                            } ?: stringResource(R.string.measurements_empty_title),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.testTag("bm_empty_state")
                        )
                        Text(
                            text = stringResource(R.string.measurements_empty_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.testTag("measurements_list"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(entries, key = { it.entry_id }) { entry ->
                        MeasurementCard(
                            entry = entry,
                            dateLabel = dateFormat.format(Date(entry.timestamp)),
                            unitSystem = measurementState.unitSystem,
                            onDelete = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                viewModel.deleteEntry(entry.entry_id)
                                scope.launch {
                                    val result = snackbarHostState.showSnackbar(
                                        message = context.getString(R.string.measurements_snackbar_deleted),
                                        actionLabel = context.getString(R.string.history_undo),
                                        duration = SnackbarDuration.Short
                                    )
                                    if (result == SnackbarResult.ActionPerformed) {
                                        viewModel.undoDelete()
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

/** Chart section header: parameter name plus the Set Goal affordance (FR5). */
@Composable
private fun ChartHeader(
    field: MeasurementField,
    goalTarget: Double?,
    unitSystem: UnitSystem,
    onSetGoal: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (goalTarget != null) {
                val isWeight = field == MeasurementField.WEIGHT
                stringResource(
                    R.string.measurements_goal_header_format,
                    stringResource(field.labelRes),
                    UnitConverter.formatMeasurement(goalTarget, unitSystem, isWeight),
                    GoalValidator.unitLabel(field, unitSystem)
                )
            } else {
                stringResource(field.labelRes)
            },
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        IconButton(onClick = onSetGoal, modifier = Modifier.testTag("bm_set_goal")) {
            Icon(
                Icons.Outlined.Flag,
                contentDescription = stringResource(R.string.measurements_cd_set_goal_format, stringResource(field.labelRes)),
                tint = if (goalTarget != null) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MeasurementCard(
    entry: BodyMeasurementEntry,
    dateLabel: String,
    unitSystem: UnitSystem,
    onDelete: () -> Unit
) {
    val circumferenceParams = MeasurementField.entries
        .filter { it != MeasurementField.WEIGHT }
        .mapNotNull { field ->
            entry.valueFor(field)?.let { stringResource(field.labelRes) to it }
        }
    val weightUnit = if (unitSystem == UnitSystem.IMPERIAL) "lb" else "kg"
    val lengthUnit = if (unitSystem == UnitSystem.IMPERIAL) "in" else "cm"

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                if (entry.weight_kg != null) {
                    Text(
                        text = stringResource(
                            R.string.measurements_weight_value_format,
                            UnitConverter.formatMeasurement(entry.weight_kg, unitSystem, isWeight = true),
                            weightUnit
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (circumferenceParams.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        circumferenceParams.forEach { (label, value) ->
                            Text(
                                text = stringResource(
                                    R.string.measurements_param_value_format,
                                    label,
                                    UnitConverter.formatMeasurement(value, unitSystem, isWeight = false),
                                    lengthUnit
                                ),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }

                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (entry.isSynced == true) {
                    Icon(
                        Icons.Default.CloudDone,
                        contentDescription = stringResource(R.string.common_cd_synced),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Icon(
                        Icons.Default.CloudSync,
                        contentDescription = stringResource(R.string.common_cd_local),
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = stringResource(R.string.measurements_cd_delete),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

