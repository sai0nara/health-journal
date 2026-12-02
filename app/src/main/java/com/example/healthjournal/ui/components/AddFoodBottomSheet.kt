package com.example.healthjournal.ui.components

import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.healthjournal.R
import com.example.healthjournal.data.local.FoodCatalogItem
import com.example.healthjournal.data.local.MealLogEntry
import com.example.healthjournal.data.local.UnitConverter
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.domain.EatDiaryError
import com.example.healthjournal.domain.MealSlot
import com.example.healthjournal.domain.PortionUnit
import com.example.healthjournal.domain.ValidateEatDiary
import com.example.healthjournal.media.AndroidMediaCompressionService
import com.example.healthjournal.viewmodel.BarcodeLookupUiState
import com.example.healthjournal.viewmodel.EatDiaryUiState
import com.example.healthjournal.viewmodel.EatDiaryViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private enum class FoodSheetTab {
    RECENT,
    MY_FOODS,
    ONLINE
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddFoodBottomSheet(
    initialSlot: MealSlot,
    editingEntry: MealLogEntry? = null,
    uiState: EatDiaryUiState,
    viewModel: EatDiaryViewModel,
    useRuLocale: Boolean,
    displayZoneId: ZoneId = ZoneId.systemDefault(),
    showEpochTimestampField: Boolean = false,
    onPickPhoto: (suspend () -> String?)? = null,
    initialCameraPermissionGranted: Boolean? = null,
    onRequestPermissionOverride: ((onResult: (Boolean) -> Unit) -> Unit)? = null,
    cameraPreviewContent: (@Composable (onBarcodeDetected: (String) -> Unit) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val compressionService = remember(context) { AndroidMediaCompressionService(context) }

    var selectedSlot by remember(editingEntry, initialSlot) {
        mutableStateOf(
            editingEntry?.let { MealSlot.fromStored(it.mealSlot) } ?: initialSlot
        )
    }
    var timestampMs by remember(editingEntry, initialSlot) {
        mutableStateOf(
            editingEntry?.timestamp ?: viewModel.defaultTimestampForSelectedDate(initialSlot)
        )
    }
    var epochInputText by remember(editingEntry, initialSlot) {
        mutableStateOf(timestampMs.toString())
    }
    var timestampManuallyEdited by remember { mutableStateOf(editingEntry != null) }

    var activeTab by remember { mutableStateOf(FoodSheetTab.RECENT) }
    var showCustomFoodForm by remember { mutableStateOf(false) }
    var customFoodPrefillBarcode by remember { mutableStateOf<String?>(null) }
    var showBarcodeScanner by remember { mutableStateOf(false) }
    var isQuickAddMode by remember(editingEntry) {
        mutableStateOf(editingEntry != null && editingEntry.foodId == null)
    }
    var selectedFood by remember(editingEntry) {
        mutableStateOf(editingEntry?.foodId?.let { id -> uiState.myFoods.firstOrNull { it.id == id } })
    }

    var portionUnit by remember(editingEntry) {
        val unit = if (editingEntry != null && editingEntry.servingQuantitySnapshot != null) {
            PortionUnit.SERVING
        } else if (uiState.unitSystem == UnitSystem.IMPERIAL) {
            PortionUnit.OUNCES
        } else {
            PortionUnit.GRAMS
        }
        mutableStateOf(unit)
    }
    var portionQuantityInput by remember(editingEntry) {
        val initial = if (editingEntry != null) {
            if (editingEntry.servingQuantitySnapshot != null) {
                formatCleanNumber(editingEntry.servingQuantitySnapshot)
            } else if (uiState.unitSystem == UnitSystem.IMPERIAL && editingEntry.portionGrams > 0.0) {
                formatCleanNumber(UnitConverter.gramsToOunces(editingEntry.portionGrams))
            } else {
                formatCleanNumber(editingEntry.portionGrams)
            }
        } else {
            "100"
        }
        mutableStateOf(initial)
    }

    var quickTitle by remember(editingEntry) {
        mutableStateOf(editingEntry?.foodNameSnapshot.orEmpty())
    }
    var quickKcal by remember(editingEntry) {
        mutableStateOf(editingEntry?.kcal?.roundToInt()?.toString().orEmpty())
    }
    var quickProtein by remember(editingEntry) {
        mutableStateOf(editingEntry?.proteinG?.takeIf { it > 0.0 }?.let(::formatCleanNumber).orEmpty())
    }
    var quickCarbs by remember(editingEntry) {
        mutableStateOf(editingEntry?.carbsG?.takeIf { it > 0.0 }?.let(::formatCleanNumber).orEmpty())
    }
    var quickFat by remember(editingEntry) {
        mutableStateOf(editingEntry?.fatG?.takeIf { it > 0.0 }?.let(::formatCleanNumber).orEmpty())
    }

    var stagedPhotos by remember(editingEntry) {
        mutableStateOf(editingEntry?.photoUrls.orEmpty())
    }
    var newlyCreatedPhotos by remember { mutableStateOf<List<String>>(emptyList()) }
    var hasSubmitted by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<EatDiaryError?>(null) }

    LaunchedEffect(editingEntry?.id) {
        viewModel.clearValidationError()
        val foodId = editingEntry?.foodId
        if (foodId != null && selectedFood == null) {
            selectedFood = viewModel.getFoodById(foodId)
        }
    }

    val pickPhotoAction: () -> Unit = rememberPickMediaAction(
        onPickPhoto = onPickPhoto,
        onPickedUri = { uri ->
            if (stagedPhotos.size < ValidateEatDiary.MAX_PHOTOS_PER_MEAL) {
                stagedPhotos = stagedPhotos + uri
                newlyCreatedPhotos = newlyCreatedPhotos + uri
            }
        },
        compressStream = { uri ->
            context.contentResolver.openInputStream(uri)?.use { stream ->
                compressionService.compressAndSaveImage(stream, "meal.jpg")
            }
        }
    )

    val timeFormatter = remember(displayZoneId) {
        DateTimeFormatter.ofPattern("HH:mm").withZone(displayZoneId)
    }
    val formattedTime = runCatching {
        if (timestampMs >= 0L) timeFormatter.format(Instant.ofEpochMilli(timestampMs)) else "--:--"
    }.getOrDefault("--:--")

    fun cancelAndCleanupDraft() {
        viewModel.discardDraftPhotos(newlyCreatedPhotos)
        viewModel.clearValidationError()
        viewModel.clearBarcodeLookupState()
        viewModel.updateSearchQuery("")
        viewModel.updateOnlineSearchQuery("")
        onDismiss()
    }

    fun selectFoodForPortion(food: FoodCatalogItem) {
        val memory = uiState.recentFoods.firstOrNull { it.first.id == food.id }?.second
        if (memory != null) {
            portionUnit = PortionUnit.fromStored(memory.lastUnit)
            portionQuantityInput = formatCleanNumber(memory.lastQuantity)
        } else {
            val (unit, qty) = ValidateEatDiary.defaultInitialPortion(
                food.defaultServingWeightG,
                uiState.unitSystem
            )
            portionUnit = unit
            portionQuantityInput = formatCleanNumber(qty)
        }
        selectedFood = food
        localError = null
        viewModel.clearValidationError()
    }

    LaunchedEffect(uiState.barcodeLookupState) {
        val lookup = uiState.barcodeLookupState
        if (lookup is BarcodeLookupUiState.Found) {
            selectFoodForPortion(lookup.item)
            viewModel.clearBarcodeLookupState()
        }
    }

    val parentHaptic = LocalHapticFeedback.current

    ModalBottomSheet(
        onDismissRequest = { cancelAndCleanupDraft() },
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Sheet Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(
                        if (editingEntry != null) R.string.eat_diary_edit_meal_title else R.string.eat_diary_add_food_title
                    ),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            localError = null
                            viewModel.clearValidationError()
                            viewModel.clearBarcodeLookupState()
                            showBarcodeScanner = true
                        },
                        modifier = Modifier.testTag("add_food_scan_barcode_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.QrCodeScanner,
                            contentDescription = stringResource(R.string.eat_diary_barcode_scanner_title)
                        )
                    }
                    IconButton(onClick = { cancelAndCleanupDraft() }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.eat_diary_cancel_btn)
                        )
                    }
                }
            }

            if (showBarcodeScanner) {
                BarcodeScannerContent(
                    onBarcodeDetected = { code ->
                        showBarcodeScanner = false
                        viewModel.onBarcodeDetected(code)
                    },
                    onClose = { showBarcodeScanner = false },
                    initialCameraPermissionGranted = initialCameraPermissionGranted,
                    onRequestPermissionOverride = onRequestPermissionOverride,
                    cameraPreviewContent = cameraPreviewContent,
                    hapticFeedback = parentHaptic
                )
                Spacer(Modifier.height(20.dp))
                return@ModalBottomSheet
            }

            if (showCustomFoodForm) {
                CustomFoodFormContent(
                    viewModel = viewModel,
                    validationError = uiState.validationError,
                    initialBarcode = customFoodPrefillBarcode,
                    onSaved = {
                        showCustomFoodForm = false
                        customFoodPrefillBarcode = null
                        activeTab = FoodSheetTab.MY_FOODS
                    },
                    onCancel = {
                        showCustomFoodForm = false
                        customFoodPrefillBarcode = null
                        viewModel.clearValidationError()
                    }
                )
                Spacer(Modifier.height(20.dp))
                return@ModalBottomSheet
            }

            when (val lookup = uiState.barcodeLookupState) {
                is BarcodeLookupUiState.Loading -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("barcode_lookup_loading")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(
                                text = stringResource(R.string.eat_diary_barcode_loading, lookup.barcode),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
                is BarcodeLookupUiState.NotFoundOrOffline -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("barcode_not_found_banner")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    if (lookup.isOffline) R.string.eat_diary_barcode_offline
                                    else R.string.eat_diary_barcode_not_found,
                                    lookup.barcode
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        customFoodPrefillBarcode = lookup.barcode
                                        viewModel.clearBarcodeLookupState()
                                        viewModel.clearValidationError()
                                        showCustomFoodForm = true
                                    },
                                    modifier = Modifier.testTag("barcode_create_custom_btn")
                                ) {
                                    Text(stringResource(R.string.eat_diary_create_custom_food))
                                }
                                TextButton(onClick = { viewModel.clearBarcodeLookupState() }) {
                                    Text(stringResource(R.string.eat_diary_cancel_btn))
                                }
                            }
                        }
                    }
                }
                else -> Unit
            }

            // Meal Slot Chips + Timestamp Display
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MealSlot.entries.forEach { slot ->
                    FilterChip(
                        selected = selectedSlot == slot,
                        onClick = {
                            selectedSlot = slot
                            if (editingEntry == null && !timestampManuallyEdited) {
                                val nextDefault = viewModel.defaultTimestampForSelectedDate(slot)
                                timestampMs = nextDefault
                                epochInputText = nextDefault.toString()
                            }
                        },
                        label = { Text(stringResource(slot.toStringRes())) },
                        modifier = Modifier.testTag("add_food_slot_chip_${slot.name}")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${stringResource(R.string.eat_diary_timestamp_label)}: $formattedTime",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("add_food_timestamp")
                )
                if (showEpochTimestampField) {
                    OutlinedTextField(
                        value = epochInputText,
                        onValueChange = { raw ->
                            epochInputText = raw
                            timestampManuallyEdited = true
                            raw.trim().toLongOrNull()?.let { parsed -> timestampMs = parsed }
                        },
                        label = { Text(stringResource(R.string.eat_diary_epoch_ms_label)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth(0.58f)
                            .testTag("add_food_timestamp_epoch_input")
                    )
                }
            }

            // Catalog Browse Mode vs Portion Adjuster vs Quick Add
            val activeEditCatalogMode = editingEntry != null && !isQuickAddMode
            if (!isQuickAddMode && selectedFood == null && !activeEditCatalogMode) {
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = { query ->
                        viewModel.updateSearchQuery(query)
                        if (activeTab == FoodSheetTab.ONLINE) {
                            viewModel.updateOnlineSearchQuery(query)
                        }
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null
                        )
                    },
                    placeholder = { Text(stringResource(R.string.eat_diary_search_placeholder)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_food_search_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            isQuickAddMode = true
                            localError = null
                            viewModel.clearValidationError()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("add_food_quick_add_btn")
                    ) {
                        Text(stringResource(R.string.eat_diary_quick_add_btn))
                    }
                    OutlinedButton(
                        onClick = {
                            customFoodPrefillBarcode = null
                            viewModel.clearValidationError()
                            showCustomFoodForm = true
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("add_food_create_custom")
                    ) {
                        Text(stringResource(R.string.eat_diary_create_custom_food))
                    }
                }

                TabRow(selectedTabIndex = activeTab.ordinal) {
                    Tab(
                        selected = activeTab == FoodSheetTab.RECENT,
                        onClick = { activeTab = FoodSheetTab.RECENT },
                        modifier = Modifier.testTag("add_food_tab_RECENT"),
                        text = {
                            Text(
                                text = stringResource(R.string.eat_diary_tab_recent),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                    Tab(
                        selected = activeTab == FoodSheetTab.MY_FOODS,
                        onClick = { activeTab = FoodSheetTab.MY_FOODS },
                        modifier = Modifier.testTag("add_food_tab_MY_FOODS"),
                        text = {
                            Text(
                                text = stringResource(R.string.eat_diary_tab_my_foods),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                    Tab(
                        selected = activeTab == FoodSheetTab.ONLINE,
                        onClick = {
                            activeTab = FoodSheetTab.ONLINE
                            viewModel.updateOnlineSearchQuery(uiState.searchQuery)
                        },
                        modifier = Modifier.testTag("add_food_tab_ONLINE"),
                        text = {
                            Text(
                                text = stringResource(R.string.eat_diary_tab_online),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }

                if (activeTab == FoodSheetTab.ONLINE) {
                    val trimmedOnlineQuery = uiState.searchQuery.trim()
                    when {
                        uiState.isSearchingOnline -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp)
                                    .testTag("online_search_loading"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = stringResource(R.string.eat_diary_online_searching),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                        uiState.onlineSearchError -> {
                            Text(
                                text = stringResource(R.string.eat_diary_online_error),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier
                                    .padding(vertical = 12.dp)
                                    .testTag("online_search_error")
                            )
                        }
                        trimmedOnlineQuery.length < EatDiaryViewModel.MIN_ONLINE_QUERY_LENGTH -> {
                            Text(
                                text = stringResource(
                                    R.string.eat_diary_online_min_chars,
                                    EatDiaryViewModel.MIN_ONLINE_QUERY_LENGTH
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                        uiState.onlineSearchResults.isEmpty() -> {
                            Text(
                                text = stringResource(R.string.eat_diary_online_no_results),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                        else -> {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                uiState.onlineSearchResults.forEach { food ->
                                    val localizedName = if (useRuLocale && !food.nameRu.isNullOrBlank()) {
                                        food.nameRu
                                    } else {
                                        food.name
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                scope.launch {
                                                    val cached = viewModel.selectOnlineFood(food)
                                                    selectFoodForPortion(cached)
                                                }
                                            }
                                            .padding(vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = localizedName,
                                                style = MaterialTheme.typography.bodyLarge,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.testTag("online_food_name")
                                            )
                                            Text(
                                                text = stringResource(
                                                    R.string.eat_diary_per_100g_summary,
                                                    food.kcalPer100g.roundToInt()
                                                ),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    HorizontalDivider()
                                }
                            }
                        }
                    }
                } else {
                val listItems: List<FoodCatalogItem> = if (uiState.searchQuery.isNotBlank()) {
                    uiState.searchResults
                } else if (activeTab == FoodSheetTab.RECENT) {
                    uiState.recentFoods.map { it.first }
                } else {
                    uiState.myFoods
                }

                if (listItems.isEmpty()) {
                    Text(
                        text = stringResource(
                            if (uiState.searchQuery.isNotBlank()) R.string.eat_diary_no_search_results
                            else R.string.eat_diary_no_recent_foods
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        listItems.forEach { food ->
                            val localizedName = if (useRuLocale && !food.nameRu.isNullOrBlank()) {
                                food.nameRu
                            } else {
                                food.name
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectFoodForPortion(food) }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = localizedName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.testTag("catalog_food_name")
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.eat_diary_per_100g_summary,
                                            food.kcalPer100g.roundToInt()
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (food.isUserAdded) {
                                    IconButton(
                                        onClick = { scope.launch { viewModel.deleteCatalogFood(food.id) } }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = stringResource(R.string.eat_diary_delete_food_cd)
                                        )
                                    }
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
                }
            } else if (!isQuickAddMode) {
                // Portion Adjuster Mode (for selected FoodCatalogItem OR editing catalog MealLogEntry)
                val food = selectedFood
                if (editingEntry == null) {
                    TextButton(
                        onClick = {
                            selectedFood = null
                            localError = null
                            viewModel.clearValidationError()
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                        Text(stringResource(R.string.eat_diary_back_to_list))
                    }
                }

                val foodHeading = food?.let {
                    if (useRuLocale && !it.nameRu.isNullOrBlank()) it.nameRu else it.name
                } ?: editingEntry?.foodNameSnapshot.orEmpty()

                Text(
                    text = foodHeading,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                val servingAvailable = (food?.defaultServingWeightG ?: 0.0) > 0.0
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = portionUnit == PortionUnit.PER_100G,
                        onClick = {
                            portionUnit = PortionUnit.PER_100G
                            viewModel.clearValidationError()
                        },
                        label = { Text(stringResource(R.string.eat_diary_unit_100g)) },
                        modifier = Modifier.testTag("portion_unit_chip_PER_100G")
                    )
                    if (servingAvailable) {
                        FilterChip(
                            selected = portionUnit == PortionUnit.SERVING,
                            onClick = {
                                portionUnit = PortionUnit.SERVING
                                viewModel.clearValidationError()
                            },
                            label = {
                                val lbl = if (useRuLocale && !food?.defaultServingLabelRu.isNullOrBlank()) {
                                    food?.defaultServingLabelRu
                                } else {
                                    food?.defaultServingLabel
                                }
                                Text(lbl ?: stringResource(R.string.eat_diary_unit_serving))
                            },
                            modifier = Modifier.testTag("portion_unit_chip_SERVING")
                        )
                    }
                    FilterChip(
                        selected = portionUnit == PortionUnit.GRAMS,
                        onClick = {
                            portionUnit = PortionUnit.GRAMS
                            viewModel.clearValidationError()
                        },
                        label = { Text(stringResource(R.string.eat_diary_unit_grams)) },
                        modifier = Modifier.testTag("portion_unit_chip_GRAMS")
                    )
                    FilterChip(
                        selected = portionUnit == PortionUnit.OUNCES,
                        onClick = {
                            portionUnit = PortionUnit.OUNCES
                            viewModel.clearValidationError()
                        },
                        label = { Text(stringResource(R.string.eat_diary_unit_ounces)) },
                        modifier = Modifier.testTag("portion_unit_chip_OUNCES")
                    )
                }

                OutlinedTextField(
                    value = portionQuantityInput,
                    onValueChange = { portionQuantityInput = it },
                    label = { Text(stringResource(R.string.eat_diary_quantity_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("portion_quantity_input")
                )

                PhotoAttachmentSection(
                    stagedPhotos = stagedPhotos,
                    onAttach = pickPhotoAction,
                    onRemove = { idx ->
                        val removedUri = stagedPhotos[idx]
                        stagedPhotos = stagedPhotos.toMutableList().apply { removeAt(idx) }
                        if (removedUri in newlyCreatedPhotos) {
                            viewModel.discardDraftPhotos(listOf(removedUri))
                            newlyCreatedPhotos = newlyCreatedPhotos - removedUri
                        }
                    }
                )
            } else {
                // Quick Add Mode
                OutlinedTextField(
                    value = quickTitle,
                    onValueChange = { quickTitle = it },
                    label = { Text(stringResource(R.string.eat_diary_quick_title_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quick_add_title")
                )

                OutlinedTextField(
                    value = quickKcal,
                    onValueChange = { quickKcal = it },
                    label = { Text(stringResource(R.string.eat_diary_quick_kcal_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quick_add_kcal")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = quickProtein,
                        onValueChange = { quickProtein = it },
                        label = { Text(stringResource(R.string.eat_diary_quick_protein_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_add_protein_g")
                    )
                    OutlinedTextField(
                        value = quickCarbs,
                        onValueChange = { quickCarbs = it },
                        label = { Text(stringResource(R.string.eat_diary_quick_carbs_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_add_carbs_g")
                    )
                    OutlinedTextField(
                        value = quickFat,
                        onValueChange = { quickFat = it },
                        label = { Text(stringResource(R.string.eat_diary_quick_fat_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_add_fat_g")
                    )
                }

                PhotoAttachmentSection(
                    stagedPhotos = stagedPhotos,
                    onAttach = pickPhotoAction,
                    onRemove = { idx ->
                        val removedUri = stagedPhotos[idx]
                        stagedPhotos = stagedPhotos.toMutableList().apply { removeAt(idx) }
                        if (removedUri in newlyCreatedPhotos) {
                            viewModel.discardDraftPhotos(listOf(removedUri))
                            newlyCreatedPhotos = newlyCreatedPhotos - removedUri
                        }
                    }
                )
            }

            val shownError = localError ?: uiState.validationError
            if (shownError != null) {
                Text(
                    text = stringResource(shownError.toStringRes()),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag("validation_error_${shownError.name}")
                )
            }

            if (isQuickAddMode || selectedFood != null || activeEditCatalogMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { cancelAndCleanupDraft() },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("meal_cancel_btn")
                    ) {
                        Text(stringResource(R.string.eat_diary_cancel_btn))
                    }
                    Button(
                        onClick = {
                            if (hasSubmitted) return@Button
                            hasSubmitted = true
                            val parsedTs = if (showEpochTimestampField) {
                                epochInputText.trim().toLongOrNull() ?: timestampMs
                            } else {
                                timestampMs
                            }
                            scope.launch {
                                val res = if (editingEntry != null) {
                                    if (editingEntry.foodId != null) {
                                        viewModel.updateMeal(
                                            entryId = editingEntry.id,
                                            slot = selectedSlot,
                                            quantity = portionQuantityInput,
                                            unit = portionUnit,
                                            timestampEpochMs = parsedTs,
                                            photoUris = stagedPhotos
                                        )
                                    } else {
                                        viewModel.updateMeal(
                                            entryId = editingEntry.id,
                                            slot = selectedSlot,
                                            title = quickTitle,
                                            kcal = quickKcal,
                                            proteinG = quickProtein,
                                            carbsG = quickCarbs,
                                            fatG = quickFat,
                                            timestampEpochMs = parsedTs,
                                            photoUris = stagedPhotos
                                        )
                                    }
                                } else if (isQuickAddMode) {
                                    viewModel.logQuickAddMeal(
                                        slot = selectedSlot,
                                        title = quickTitle,
                                        kcal = quickKcal,
                                        proteinG = quickProtein,
                                        carbsG = quickCarbs,
                                        fatG = quickFat,
                                        timestampEpochMs = parsedTs,
                                        photoUris = stagedPhotos
                                    )
                                } else {
                                    viewModel.logCatalogMeal(
                                        foodId = selectedFood!!.id,
                                        slot = selectedSlot,
                                        quantity = portionQuantityInput,
                                        unit = portionUnit,
                                        timestampEpochMs = parsedTs,
                                        photoUris = stagedPhotos,
                                        useRuLocale = useRuLocale
                                    )
                                }
                                if (res.isSuccess) {
                                    viewModel.updateSearchQuery("")
                                    onDismiss()
                                } else {
                                    hasSubmitted = false
                                    localError = res.error
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("meal_save_btn")
                    ) {
                        Text(stringResource(R.string.eat_diary_save_btn))
                    }
                }
            } else {
                OutlinedButton(
                    onClick = { cancelAndCleanupDraft() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("meal_cancel_btn")
                ) {
                    Text(stringResource(R.string.eat_diary_cancel_btn))
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun rememberPickMediaAction(
    onPickPhoto: (suspend () -> String?)?,
    onPickedUri: (String) -> Unit,
    compressStream: suspend (Uri) -> String?
): () -> Unit {
    val scope = rememberCoroutineScope()
    if (onPickPhoto != null) {
        return {
            scope.launch {
                onPickPhoto.invoke()?.let(onPickedUri)
            }
        }
    }
    if (LocalActivityResultRegistryOwner.current == null) {
        return {}
    }
    val mediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val compressed = withContext(Dispatchers.IO) {
                    compressStream(uri)
                }
                if (compressed != null) {
                    onPickedUri(compressed)
                }
            }
        }
    }
    return {
        mediaLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }
}

@Composable
private fun PhotoAttachmentSection(
    stagedPhotos: List<String>,
    onAttach: () -> Unit,
    onRemove: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.eat_diary_photos_header, stagedPhotos.size),
                style = MaterialTheme.typography.labelLarge
            )
            OutlinedButton(
                onClick = onAttach,
                enabled = stagedPhotos.size < ValidateEatDiary.MAX_PHOTOS_PER_MEAL,
                modifier = Modifier.testTag("meal_attach_photo_btn")
            ) {
                Icon(Icons.Default.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    text = stringResource(R.string.eat_diary_attach_photo),
                    modifier = Modifier.padding(start = 6.dp)
                )
            }
        }
        if (stagedPhotos.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                stagedPhotos.forEachIndexed { index, uri ->
                    Box(modifier = Modifier.size(56.dp)) {
                        AsyncImage(
                            model = uri,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Surface(
                            onClick = { onRemove(index) },
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(20.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.eat_diary_remove_photo_cd),
                                modifier = Modifier.padding(2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
