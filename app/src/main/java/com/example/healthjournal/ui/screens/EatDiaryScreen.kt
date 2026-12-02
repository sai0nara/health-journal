package com.example.healthjournal.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.healthjournal.R
import com.example.healthjournal.data.local.MealLogEntry
import com.example.healthjournal.data.local.UnitConverter
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.domain.EatDiaryError
import com.example.healthjournal.domain.MealSlot
import com.example.healthjournal.ui.components.AddFoodBottomSheet
import com.example.healthjournal.ui.components.NutritionGoalsSheet
import com.example.healthjournal.ui.components.formatCleanNumber
import com.example.healthjournal.ui.components.toStringRes
import com.example.healthjournal.ui.theme.ColorTransparent
import com.example.healthjournal.ui.theme.EatDiaryCarbsColor
import com.example.healthjournal.ui.theme.EatDiaryFatColor
import com.example.healthjournal.ui.theme.EatDiaryProteinColor
import com.example.healthjournal.ui.theme.EatDiaryWaterAccent
import com.example.healthjournal.ui.theme.TodayNutritionAccent
import com.example.healthjournal.viewmodel.EatDiaryUiState
import com.example.healthjournal.viewmodel.EatDiaryViewModel
import com.example.healthjournal.viewmodel.PendingDeletionKind
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EatDiaryScreen(
    viewModel: EatDiaryViewModel,
    onBack: () -> Unit,
    initialAddSlot: MealSlot? = null,
    useRuLocale: Boolean = Locale.getDefault().language.equals("ru", ignoreCase = true),
    displayZoneId: ZoneId = ZoneOffset.UTC,
    showEpochTimestampField: Boolean = false,
    onPickPhoto: (suspend () -> String?)? = null,
    initialCameraPermissionGranted: Boolean? = null,
    onRequestPermissionOverride: ((onResult: (Boolean) -> Unit) -> Unit)? = null,
    cameraPreviewContent: (@Composable (onBarcodeDetected: (String) -> Unit) -> Unit)? = null,
    profileSwitcher: @Composable (enabled: Boolean, onSwitch: (String) -> Unit) -> Unit = { _, _ -> },
    onSwitchProfile: (String) -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    var addSheetSlot by remember { mutableStateOf<MealSlot?>(initialAddSlot) }
    var editingMeal by remember { mutableStateOf<MealLogEntry?>(null) }
    var showGoalsSheet by remember { mutableStateOf(false) }
    var showCalendarDialog by remember { mutableStateOf(false) }
    var showCustomWaterDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.eat_diary_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = { profileSwitcher(true, onSwitchProfile) }
            )
        },
        snackbarHost = {
            val banner = uiState.activeUndoBanner
            if (banner != null) {
                val formattedLabel = if (banner.kind == PendingDeletionKind.WATER && banner.amountMl != null) {
                    if (uiState.unitSystem == UnitSystem.IMPERIAL) {
                        stringResource(
                            R.string.eat_diary_water_amount_fl_oz,
                            formatCleanNumber(UnitConverter.mlToFlOz(banner.amountMl))
                        )
                    } else {
                        stringResource(R.string.eat_diary_water_amount_ml, banner.amountMl)
                    }
                } else {
                    banner.label
                }
                Snackbar(
                    modifier = Modifier
                        .padding(16.dp)
                        .testTag("eat_diary_undo_snackbar"),
                    action = {
                        TextButton(
                            onClick = { viewModel.onUndoPendingDeletion(banner.token) },
                            modifier = Modifier.testTag("eat_diary_undo_action")
                        ) {
                            Text(stringResource(R.string.eat_diary_undo_action))
                        }
                    }
                ) {
                    Text(
                        text = stringResource(R.string.eat_diary_removed_snackbar, formattedLabel),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DateNavigatorBar(
                uiState = uiState,
                onPrevDay = { viewModel.previousDay() },
                onNextDay = { viewModel.nextDay() },
                onOpenCalendar = { showCalendarDialog = true }
            )

            CalorieAndMacrosCard(
                uiState = uiState,
                onEditGoals = { showGoalsSheet = true }
            )

            HydrationCard(
                uiState = uiState,
                onQuickWater = { ml -> viewModel.onQuickWater(ml) },
                onCustomWater = {
                    viewModel.clearValidationError()
                    showCustomWaterDialog = true
                },
                onUndoLast = { viewModel.onUndoLastWater() }
            )

            MealSlot.entries.forEach { slot ->
                MealSlotCard(
                    slot = slot,
                    entries = uiState.mealsBySlot[slot].orEmpty(),
                    subtotalKcal = uiState.slotKcalTotals[slot] ?: 0,
                    unitSystem = uiState.unitSystem,
                    onAddClick = {
                        editingMeal = null
                        addSheetSlot = slot
                    },
                    onEditMeal = { entry ->
                        addSheetSlot = MealSlot.fromStored(entry.mealSlot)
                        editingMeal = entry
                    },
                    onDeleteMeal = { entryId -> viewModel.onDeleteMeal(entryId) }
                )
            }

            Spacer(Modifier.height(12.dp))
        }
    }

    val openSlot = addSheetSlot
    if (openSlot != null) {
        AddFoodBottomSheet(
            initialSlot = openSlot,
            editingEntry = editingMeal,
            uiState = uiState,
            viewModel = viewModel,
            useRuLocale = useRuLocale,
            displayZoneId = displayZoneId,
            showEpochTimestampField = showEpochTimestampField,
            onPickPhoto = onPickPhoto,
            initialCameraPermissionGranted = initialCameraPermissionGranted,
            onRequestPermissionOverride = onRequestPermissionOverride,
            cameraPreviewContent = cameraPreviewContent,
            onDismiss = {
                addSheetSlot = null
                editingMeal = null
            }
        )
    }

    if (showGoalsSheet) {
        NutritionGoalsSheet(
            uiState = uiState,
            viewModel = viewModel,
            onDismiss = { showGoalsSheet = false }
        )
    }

    if (showCalendarDialog) {
        EatDiaryCalendarDialog(
            selectedDate = uiState.selectedDate,
            today = uiState.today,
            onSelectDate = { date ->
                viewModel.selectDate(date)
                showCalendarDialog = false
            },
            onDismiss = { showCalendarDialog = false }
        )
    }

    if (showCustomWaterDialog) {
        CustomWaterDialog(
            unitSystem = uiState.unitSystem,
            viewModel = viewModel,
            onDismiss = {
                viewModel.clearValidationError()
                showCustomWaterDialog = false
            }
        )
    }
}

@Composable
private fun currentLocale(): Locale {
    val locales = LocalConfiguration.current.locales
    return if (locales.isEmpty) Locale.getDefault() else locales[0]
}

@Composable
private fun DateNavigatorBar(
    uiState: EatDiaryUiState,
    onPrevDay: () -> Unit,
    onNextDay: () -> Unit,
    onOpenCalendar: () -> Unit
) {
    val locale = currentLocale()
    val formatter = remember(locale) { DateTimeFormatter.ofPattern("EEE, d MMM", locale) }
    val dateLabel = when (uiState.selectedDate) {
        uiState.today -> stringResource(R.string.eat_diary_today_label)
        uiState.today.minusDays(1) -> stringResource(R.string.history_preset_yesterday)
        else -> uiState.selectedDate.format(formatter)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(
            onClick = onPrevDay,
            modifier = Modifier
                .size(48.dp)
                .testTag("eat_diary_prev_day")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = stringResource(R.string.eat_diary_prev_day_cd)
            )
        }

        TextButton(
            onClick = onOpenCalendar,
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .testTag("eat_diary_date_label")
        ) {
            Text(
                text = dateLabel,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium
            )
        }

        IconButton(
            onClick = onNextDay,
            enabled = uiState.canGoNextDay,
            modifier = Modifier
                .size(48.dp)
                .testTag("eat_diary_next_day")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = stringResource(R.string.eat_diary_next_day_cd)
            )
        }
    }
}

@Composable
private fun CalorieAndMacrosCard(
    uiState: EatDiaryUiState,
    onEditGoals: () -> Unit
) {
    val ringColor = if (uiState.overTargetKcal > 0) {
        MaterialTheme.colorScheme.error
    } else {
        TodayNutritionAccent
    }
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        val calorieRingCd = stringResource(
            R.string.eat_diary_kcal_target_fmt,
            uiState.consumedKcal,
            uiState.targetKcal
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier.size(72.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(
                    modifier = Modifier
                        .size(72.dp)
                        .semantics { contentDescription = calorieRingCd }
                ) {
                    val stroke = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)
                    drawArc(
                        color = trackColor,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = stroke
                    )
                    drawArc(
                        color = ringColor,
                        startAngle = -90f,
                        sweepAngle = 360f * uiState.calorieRingFill,
                        useCenter = false,
                        style = stroke
                    )
                }
                Text(
                    text = stringResource(R.string.eat_diary_kcal_value, uiState.consumedKcal),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("eat_diary_consumed_kcal")
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (uiState.overTargetKcal > 0) {
                            stringResource(R.string.eat_diary_kcal_over, uiState.overTargetKcal)
                        } else {
                            stringResource(R.string.eat_diary_kcal_remaining, uiState.remainingKcal)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (uiState.overTargetKcal > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("eat_diary_budget_status")
                    )
                    TextButton(
                        onClick = onEditGoals,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .testTag("eat_diary_edit_goals")
                    ) {
                        Text(stringResource(R.string.eat_diary_edit_goals))
                    }
                }

                MacroProgressLine(
                    label = stringResource(R.string.eat_diary_macro_protein),
                    consumed = uiState.consumedProteinG,
                    target = uiState.targetProteinG,
                    color = EatDiaryProteinColor
                )
                MacroProgressLine(
                    label = stringResource(R.string.eat_diary_macro_carbs),
                    consumed = uiState.consumedCarbsG,
                    target = uiState.targetCarbsG,
                    color = EatDiaryCarbsColor
                )
                MacroProgressLine(
                    label = stringResource(R.string.eat_diary_macro_fat),
                    consumed = uiState.consumedFatG,
                    target = uiState.targetFatG,
                    color = EatDiaryFatColor
                )
            }
        }
    }
}

@Composable
private fun MacroProgressLine(
    label: String,
    consumed: Double,
    target: Double,
    color: androidx.compose.ui.graphics.Color
) {
    val progress = if (target <= 0.0) 0f else (consumed / target).toFloat().coerceIn(0f, 1f)
    Column(
        modifier = Modifier.semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, style = MaterialTheme.typography.labelSmall)
            Text(
                text = stringResource(
                    R.string.eat_diary_macro_progress_fmt,
                    formatCleanNumber(consumed),
                    formatCleanNumber(target)
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LinearProgressIndicator(
            progress = { progress },
            color = color,
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
        )
    }
}

@Composable
private fun HydrationCard(
    uiState: EatDiaryUiState,
    onQuickWater: (Int) -> Unit,
    onCustomWater: () -> Unit,
    onUndoLast: () -> Unit
) {
    val isImperial = uiState.unitSystem == UnitSystem.IMPERIAL
    val waterSummary = if (isImperial) {
        stringResource(
            R.string.eat_diary_water_fl_oz_progress,
            formatCleanNumber(UnitConverter.mlToFlOz(uiState.consumedWaterMl)),
            formatCleanNumber(UnitConverter.mlToFlOz(uiState.targetWaterMl))
        )
    } else {
        stringResource(
            R.string.eat_diary_water_ml_progress,
            uiState.consumedWaterMl,
            uiState.targetWaterMl
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.WaterDrop,
                        contentDescription = null,
                        tint = EatDiaryWaterAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.eat_diary_water_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = waterSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isImperial) {
                    listOf(8, 12, 16).forEach { oz ->
                        AssistChip(
                            onClick = { onQuickWater(UnitConverter.flOzToMl(oz.toDouble())) },
                            label = { Text(stringResource(R.string.eat_diary_water_chip_fl_oz, oz)) },
                            modifier = Modifier.testTag("water_quick_add_$oz")
                        )
                    }
                } else {
                    listOf(200, 250, 500).forEach { ml ->
                        AssistChip(
                            onClick = { onQuickWater(ml) },
                            label = { Text(stringResource(R.string.eat_diary_water_chip_ml, ml)) },
                            modifier = Modifier.testTag("water_quick_add_$ml")
                        )
                    }
                }
                AssistChip(
                    onClick = onCustomWater,
                    label = { Text(stringResource(R.string.eat_diary_water_custom_btn)) },
                    modifier = Modifier.testTag("water_custom_btn")
                )
                if (uiState.hasWaterEntries) {
                    TextButton(
                        onClick = onUndoLast,
                        modifier = Modifier.testTag("water_undo_last")
                    ) {
                        Text(stringResource(R.string.eat_diary_water_undo_last))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MealSlotCard(
    slot: MealSlot,
    entries: List<MealLogEntry>,
    subtotalKcal: Int,
    unitSystem: UnitSystem,
    onAddClick: () -> Unit,
    onEditMeal: (MealLogEntry) -> Unit,
    onDeleteMeal: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(slot.toStringRes()),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(R.string.eat_diary_kcal_value, subtotalKcal),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("meal_slot_subtotal_${slot.name}")
                    )
                }
                TextButton(
                    onClick = onAddClick,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("meal_slot_add_${slot.name}")
                ) {
                    Text(stringResource(R.string.eat_diary_slot_add))
                }
            }

            if (entries.isEmpty()) {
                Text(
                    text = stringResource(R.string.eat_diary_slot_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            } else {
                entries.forEach { entry ->
                    key(entry.id) {
                        val dismissState = rememberSwipeToDismissBoxState(
                            confirmValueChange = { value ->
                                if (value == SwipeToDismissBoxValue.EndToStart) {
                                    onDeleteMeal(entry.id)
                                    true
                                } else {
                                    false
                                }
                            }
                        )
                        SwipeToDismissBox(
                            state = dismissState,
                            enableDismissFromStartToEnd = false,
                            enableDismissFromEndToStart = true,
                            backgroundContent = {
                                Surface(
                                    color = ColorTransparent,
                                    modifier = Modifier.fillMaxSize()
                                ) {}
                            }
                        ) {
                            MealRowContent(
                                entry = entry,
                                unitSystem = unitSystem,
                                onClick = { onEditMeal(entry) },
                                onDelete = { onDeleteMeal(entry.id) }
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun MealRowContent(
    entry: MealLogEntry,
    unitSystem: UnitSystem,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val weightLabel: String? = if (entry.portionGrams > 0.0) {
        val rawWeight = if (unitSystem == UnitSystem.IMPERIAL) {
            stringResource(
                R.string.eat_diary_portion_oz_fmt,
                formatCleanNumber(UnitConverter.gramsToOunces(entry.portionGrams))
            )
        } else {
            stringResource(
                R.string.eat_diary_portion_grams_fmt,
                formatCleanNumber(entry.portionGrams)
            )
        }
        val servingQty = entry.servingQuantitySnapshot
        val servingLbl = entry.servingLabelSnapshot
        if (servingQty != null && !servingLbl.isNullOrBlank()) {
            stringResource(
                R.string.eat_diary_portion_serving_fmt,
                formatCleanNumber(servingQty),
                servingLbl,
                rawWeight
            )
        } else {
            rawWeight
        }
    } else {
        null
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp)
            .testTag("meal_row_${entry.mealSlot}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.foodNameSnapshot,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("meal_row_text")
            )
            if (weightLabel != null) {
                Text(
                    text = weightLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("meal_row_text")
                )
            }
            Text(
                text = "${stringResource(R.string.eat_diary_kcal_value, entry.kcal.roundToInt())} · ${
                    stringResource(
                        R.string.eat_diary_macro_short_fmt,
                        formatCleanNumber(entry.proteinG),
                        formatCleanNumber(entry.carbsG),
                        formatCleanNumber(entry.fatG)
                    )
                }",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (entry.photoUrls.isNotEmpty()) {
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    entry.photoUrls.forEach { uri ->
                        AsyncImage(
                            model = uri,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .testTag("meal_photo_thumb_${entry.id}")
                        )
                    }
                }
            }
        }
        IconButton(
            onClick = onDelete,
            modifier = Modifier
                .size(48.dp)
                .testTag("meal_row_delete_${entry.id}")
        ) {
            Icon(
                imageVector = Icons.Default.Delete,
                contentDescription = stringResource(R.string.eat_diary_delete_meal_cd)
            )
        }
    }
}

@Composable
private fun EatDiaryCalendarDialog(
    selectedDate: LocalDate,
    today: LocalDate,
    onSelectDate: (LocalDate) -> Unit,
    onDismiss: () -> Unit
) {
    val month = YearMonth.from(selectedDate)
    val firstOfMonth = month.atDay(1)
    val gridStart = firstOfMonth.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val days = remember(selectedDate) {
        (0 until 42).map { gridStart.plusDays(it.toLong()) }
    }
    val locale = currentLocale()
    val monthFormatter = remember(locale) { DateTimeFormatter.ofPattern("MMMM yyyy", locale) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(month.atDay(1).format(monthFormatter)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                days.chunked(7).forEach { week ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        week.forEach { day ->
                            val enabled = !day.isAfter(today)
                            TextButton(
                                onClick = { onSelectDate(day) },
                                enabled = enabled,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("eat_diary_calendar_day_$day")
                            ) {
                                Text(
                                    text = day.dayOfMonth.toString(),
                                    fontWeight = if (day == selectedDate) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("eat_diary_calendar_dismiss")
            ) {
                Text(stringResource(R.string.eat_diary_calendar_close))
            }
        }
    )
}

@Composable
private fun CustomWaterDialog(
    unitSystem: UnitSystem,
    viewModel: EatDiaryViewModel,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var rawAmount by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<EatDiaryError?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.eat_diary_water_custom_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = rawAmount,
                    onValueChange = { rawAmount = it },
                    label = {
                        Text(
                            stringResource(
                                if (unitSystem == UnitSystem.IMPERIAL) {
                                    R.string.eat_diary_water_custom_label_fl_oz
                                } else {
                                    R.string.eat_diary_water_custom_label_ml
                                }
                            )
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("water_custom_input")
                )
                if (localError != null) {
                    Text(
                        text = stringResource(localError!!.toStringRes()),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("validation_error_${localError!!.name}")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    scope.launch {
                        val res = viewModel.logCustomWater(rawAmount)
                        if (res.isSuccess) {
                            onDismiss()
                        } else {
                            localError = res.error
                        }
                    }
                },
                modifier = Modifier.testTag("water_custom_save")
            ) {
                Text(stringResource(R.string.eat_diary_water_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.eat_diary_cancel_btn))
            }
        }
    )
}
