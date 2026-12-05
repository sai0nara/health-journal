package com.example.healthjournal.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.healthjournal.data.ActiveProfileProvider
import com.example.healthjournal.data.JournalRepository
import com.example.healthjournal.data.logStandaloneVital
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.UnitConverter
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.domain.EntryKindTag
import com.example.healthjournal.domain.EntryVitals
import com.example.healthjournal.domain.ValidateVitals
import com.example.healthjournal.domain.VitalCategory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

enum class VitalMetricTab(val label: String, val metricUnit: String, val imperialUnit: String = metricUnit) {
    BLOOD_PRESSURE("Blood Pressure", "mmHg", "mmHg"),
    HEART_RATE("Heart Rate", "bpm", "bpm"),
    BLOOD_GLUCOSE("Blood Glucose", "mmol/L", "mg/dL"),
    BODY_TEMPERATURE("Temperature", "°C", "°F"),
    SPO2("Oxygen Saturation", "%", "%");

    fun unit(unitSystem: UnitSystem): String =
        if (unitSystem == UnitSystem.IMPERIAL) imperialUnit else metricUnit

    fun toCategory(): VitalCategory = when (this) {
        BLOOD_PRESSURE -> VitalCategory.BLOOD_PRESSURE
        HEART_RATE -> VitalCategory.HEART_RATE
        BLOOD_GLUCOSE -> VitalCategory.BLOOD_GLUCOSE
        BODY_TEMPERATURE -> VitalCategory.BODY_TEMPERATURE
        SPO2 -> VitalCategory.SPO2
    }
}

fun VitalCategory.toMetricTab(): VitalMetricTab = when (this) {
    VitalCategory.BLOOD_PRESSURE -> VitalMetricTab.BLOOD_PRESSURE
    VitalCategory.HEART_RATE -> VitalMetricTab.HEART_RATE
    VitalCategory.BLOOD_GLUCOSE -> VitalMetricTab.BLOOD_GLUCOSE
    VitalCategory.BODY_TEMPERATURE -> VitalMetricTab.BODY_TEMPERATURE
    VitalCategory.SPO2 -> VitalMetricTab.SPO2
}

enum class VitalsTimeWindow(val label: String, val durationMs: Long?) {
    DAYS_7("7D", 7L * 86_400_000L),
    DAYS_30("30D", 30L * 86_400_000L),
    DAYS_90("90D", 90L * 86_400_000L),
    YEAR_1("1Y", 365L * 86_400_000L),
    ALL("All", null);

    val isLongRange: Boolean get() = this == DAYS_90 || this == YEAR_1 || this == ALL
}

data class VitalPoint(
    val timestamp: Long,
    val value: Double,
    val secondaryValue: Double? = null,
    val count: Int = 1,
    val min: Double? = null,
    val max: Double? = null,
    val entryId: String? = null,
    val rawEntry: JournalEntry? = null
)

data class VitalSummaryStats(
    val latestValue: String = "--",
    val latestTimestamp: Long? = null,
    val meanValue: String = "--",
    val minValue: String = "--",
    val maxValue: String = "--",
    val statusBadge: String? = null
)

data class VitalsUiState(
    val selectedMetric: VitalMetricTab = VitalMetricTab.BLOOD_PRESSURE,
    val selectedWindow: VitalsTimeWindow = VitalsTimeWindow.DAYS_30,
    val points: List<VitalPoint> = emptyList(),
    val historyEntries: List<JournalEntry> = emptyList(),
    val stats: VitalSummaryStats = VitalSummaryStats(),
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val isLoading: Boolean = false,
    val isEmpty: Boolean = true,
    val isUndoActive: Boolean = false,
    val lastDeletedEntry: JournalEntry? = null,
    val activeProfileId: String = SELF_PROFILE_ID
)

class VitalsViewModel(
    private val journalRepository: JournalRepository,
    private val activeProfileProvider: ActiveProfileProvider,
    private val unitSystemFlow: StateFlow<UnitSystem>,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clock: () -> Long = { System.currentTimeMillis() }
) : ViewModel() {

    private val _selectedMetric = MutableStateFlow(VitalMetricTab.BLOOD_PRESSURE)
    private val _selectedWindow = MutableStateFlow(VitalsTimeWindow.DAYS_30)
    private val _pendingDeletedIds = MutableStateFlow<Set<String>>(emptySet())
    private val _pendingClearedMetrics = MutableStateFlow<Map<String, Map<VitalMetricTab, Long>>>(emptyMap())
    private val _lastDeletedEntry = MutableStateFlow<JournalEntry?>(null)
    private val _lastDeletedMetric = MutableStateFlow<VitalMetricTab?>(null)
    private val _isUndoActive = MutableStateFlow(false)

    val uiState: StateFlow<VitalsUiState> = combine(
        journalRepository.vitalsEntries,
        activeProfileProvider.activeProfileId,
        unitSystemFlow,
        _selectedMetric,
        _selectedWindow,
        _pendingDeletedIds,
        _pendingClearedMetrics,
        _isUndoActive,
        _lastDeletedEntry
    ) { args ->
        @Suppress("UNCHECKED_CAST")
        val allEntries = args[0] as List<JournalEntry>
        val activeProfile = args[1] as String
        val unitSystem = args[2] as UnitSystem
        val metric = args[3] as VitalMetricTab
        val window = args[4] as VitalsTimeWindow
        @Suppress("UNCHECKED_CAST")
        val pendingDeleted = args[5] as Set<String>
        @Suppress("UNCHECKED_CAST")
        val pendingCleared = args[6] as Map<String, Map<VitalMetricTab, Long>>
        val isUndoActive = args[7] as Boolean
        val lastDeleted = args[8] as JournalEntry?

        buildUiState(
            allEntries = allEntries,
            activeProfile = activeProfile,
            unitSystem = unitSystem,
            metric = metric,
            window = window,
            pendingDeleted = pendingDeleted,
            pendingCleared = pendingCleared,
            isUndoActive = isUndoActive,
            lastDeleted = lastDeleted
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = VitalsUiState()
    )

    fun selectMetricTab(tab: VitalMetricTab) {
        _selectedMetric.value = tab
    }

    fun selectTimeWindow(window: VitalsTimeWindow) {
        _selectedWindow.value = window
    }

    fun logVital(vitals: EntryVitals, timestamp: Long = clock()) {
        viewModelScope.launch(dispatcher) {
            val profileId = activeProfileProvider.currentProfileId()
            journalRepository.logStandaloneVital(profileId, vitals, timestamp)
        }
    }

    /**
     * Deletes only [metric]'s column(s) from [entry] when user prose, attachments, or other vitals
     * remain; soft-deletes the underlying row only when it is an empty standalone vitals entry.
     */
    fun deleteVital(entry: JournalEntry, metric: VitalMetricTab = _selectedMetric.value) {
        val entryId = entry.entry_id
        val existingVitals = EntryVitals(
            bpSystolic = entry.bp_systolic,
            bpDiastolic = entry.bp_diastolic,
            heartRate = entry.heart_rate_avg,
            bloodGlucoseMmol = entry.blood_glucose_mmol,
            bodyTemperatureC = entry.body_temperature_c,
            spo2Percent = entry.spo2_percent
        )
        val clearedVitals = ValidateVitals.clearCategory(existingVitals, metric.toCategory())
        val hasRemainingContent = clearedVitals.hasAny() ||
            entry.sleep_hours != null ||
            !entry.photo_urls.isNullOrEmpty() ||
            !entry.attachments.isNullOrEmpty() ||
            (entry.description.isNotBlank() && entry.description != EntryKindTag.VITALS_DESCRIPTION)

        _lastDeletedEntry.value = entry
        _lastDeletedMetric.value = metric
        _isUndoActive.value = true

        if (hasRemainingContent) {
            val nextLastModified = maxOf(clock(), entry.lastModified + 1L)
            _pendingClearedMetrics.update { map ->
                map + (entryId to (map[entryId].orEmpty() + (metric to entry.lastModified)))
            }
            val updatedEntry = entry.copy(
                bp_systolic = clearedVitals.bpSystolic,
                bp_diastolic = clearedVitals.bpDiastolic,
                heart_rate_avg = clearedVitals.heartRate,
                blood_glucose_mmol = clearedVitals.bloodGlucoseMmol,
                body_temperature_c = clearedVitals.bodyTemperatureC,
                spo2_percent = clearedVitals.spo2Percent,
                isSynced = false,
                syncStatus = "PENDING_SYNC",
                lastModified = nextLastModified
            )
            viewModelScope.launch(dispatcher) {
                val profileId = entry.profileId.ifBlank { activeProfileProvider.currentProfileId() }
                journalRepository.insert(profileId, updatedEntry)
            }
        } else {
            _pendingDeletedIds.update { it + entryId }
            viewModelScope.launch(dispatcher) {
                val profileId = entry.profileId.ifBlank { activeProfileProvider.currentProfileId() }
                journalRepository.delete(profileId, entryId)
            }
        }
    }

    fun undoDelete() {
        val entryToRestore = _lastDeletedEntry.value ?: return
        val metricToRestore = _lastDeletedMetric.value
        _pendingDeletedIds.update { it - entryToRestore.entry_id }
        if (metricToRestore != null) {
            _pendingClearedMetrics.update { map ->
                val remaining = map[entryToRestore.entry_id].orEmpty() - metricToRestore
                if (remaining.isEmpty()) map - entryToRestore.entry_id else map + (entryToRestore.entry_id to remaining)
            }
        }
        _lastDeletedEntry.value = null
        _lastDeletedMetric.value = null
        _isUndoActive.value = false

        viewModelScope.launch(dispatcher) {
            val profileId = entryToRestore.profileId.ifBlank { activeProfileProvider.currentProfileId() }
            journalRepository.insert(profileId, entryToRestore)
        }
    }

    fun dismissUndo() {
        _lastDeletedEntry.value = null
        _lastDeletedMetric.value = null
        _isUndoActive.value = false
    }

    private fun buildUiState(
        allEntries: List<JournalEntry>,
        activeProfile: String,
        unitSystem: UnitSystem,
        metric: VitalMetricTab,
        window: VitalsTimeWindow,
        pendingDeleted: Set<String>,
        pendingCleared: Map<String, Map<VitalMetricTab, Long>>,
        isUndoActive: Boolean,
        lastDeleted: JournalEntry?
    ): VitalsUiState {
        val now = clock()
        val windowCutoff = window.durationMs?.let { now - it } ?: Long.MIN_VALUE

        val eligibleEntries = allEntries
            .filter { it.profileId == activeProfile || activeProfile.isEmpty() }
            .filter { it.entry_id !in pendingDeleted }
            .filter { it.timestamp >= windowCutoff }
            .map { entry -> applyPendingClears(entry, pendingCleared[entry.entry_id]) }
            .sortedBy { it.timestamp }

        // Filter and map to VitalPoint per metric
        val rawPoints = eligibleEntries.mapNotNull { entry ->
            when (metric) {
                VitalMetricTab.BLOOD_PRESSURE -> {
                    val sys = entry.bp_systolic
                    val dia = entry.bp_diastolic
                    if (sys != null && dia != null) {
                        VitalPoint(
                            timestamp = entry.timestamp,
                            value = sys,
                            secondaryValue = dia,
                            count = 1,
                            min = sys,
                            max = sys,
                            entryId = entry.entry_id,
                            rawEntry = entry
                        )
                    } else null
                }
                VitalMetricTab.BLOOD_GLUCOSE -> {
                    val mmol = entry.blood_glucose_mmol
                    if (mmol != null) {
                        val displayVal = if (unitSystem == UnitSystem.IMPERIAL) {
                            UnitConverter.mmolToMgdl(mmol)
                        } else mmol
                        VitalPoint(
                            timestamp = entry.timestamp,
                            value = displayVal,
                            count = 1,
                            min = displayVal,
                            max = displayVal,
                            entryId = entry.entry_id,
                            rawEntry = entry
                        )
                    } else null
                }
                VitalMetricTab.HEART_RATE -> {
                    val hr = entry.heart_rate_avg
                    if (hr != null) {
                        VitalPoint(
                            timestamp = entry.timestamp,
                            value = hr.toDouble(),
                            count = 1,
                            min = hr.toDouble(),
                            max = hr.toDouble(),
                            entryId = entry.entry_id,
                            rawEntry = entry
                        )
                    } else null
                }
                VitalMetricTab.BODY_TEMPERATURE -> {
                    val c = entry.body_temperature_c
                    if (c != null) {
                        val displayVal = if (unitSystem == UnitSystem.IMPERIAL) {
                            UnitConverter.celsiusToFahrenheit(c)
                        } else c
                        VitalPoint(
                            timestamp = entry.timestamp,
                            value = displayVal,
                            count = 1,
                            min = displayVal,
                            max = displayVal,
                            entryId = entry.entry_id,
                            rawEntry = entry
                        )
                    } else null
                }
                VitalMetricTab.SPO2 -> {
                    val spo2 = entry.spo2_percent
                    if (spo2 != null) {
                        VitalPoint(
                            timestamp = entry.timestamp,
                            value = spo2.toDouble(),
                            count = 1,
                            min = spo2.toDouble(),
                            max = spo2.toDouble(),
                            entryId = entry.entry_id,
                            rawEntry = entry
                        )
                    } else null
                }
            }
        }

        // Apply same-day decimation if in a long-range window
        val points = if (window.isLongRange && rawPoints.isNotEmpty()) {
            aggregateSameDayPoints(rawPoints)
        } else {
            rawPoints
        }

        val history = eligibleEntries
            .filter { entryHasMetric(it, metric) }
            .sortedByDescending { it.timestamp }

        val stats = computeStats(points, rawPoints, metric, unitSystem)

        return VitalsUiState(
            selectedMetric = metric,
            selectedWindow = window,
            points = points,
            historyEntries = history,
            stats = stats,
            unitSystem = unitSystem,
            isLoading = false,
            isEmpty = points.isEmpty(),
            isUndoActive = isUndoActive,
            lastDeletedEntry = lastDeleted,
            activeProfileId = activeProfile
        )
    }

    private fun applyPendingClears(
        entry: JournalEntry,
        clearedTabs: Map<VitalMetricTab, Long>?
    ): JournalEntry {
        if (clearedTabs.isNullOrEmpty()) return entry
        val activeTabs = clearedTabs.filterValues { it == entry.lastModified }.keys
        if (activeTabs.isEmpty()) return entry
        var vitals = EntryVitals(
            bpSystolic = entry.bp_systolic,
            bpDiastolic = entry.bp_diastolic,
            heartRate = entry.heart_rate_avg,
            bloodGlucoseMmol = entry.blood_glucose_mmol,
            bodyTemperatureC = entry.body_temperature_c,
            spo2Percent = entry.spo2_percent
        )
        activeTabs.forEach { tab ->
            vitals = ValidateVitals.clearCategory(vitals, tab.toCategory())
        }
        return entry.copy(
            bp_systolic = vitals.bpSystolic,
            bp_diastolic = vitals.bpDiastolic,
            heart_rate_avg = vitals.heartRate,
            blood_glucose_mmol = vitals.bloodGlucoseMmol,
            body_temperature_c = vitals.bodyTemperatureC,
            spo2_percent = vitals.spo2Percent
        )
    }

    private fun entryHasMetric(entry: JournalEntry, metric: VitalMetricTab): Boolean =
        when (metric) {
            VitalMetricTab.BLOOD_PRESSURE -> entry.bp_systolic != null && entry.bp_diastolic != null
            VitalMetricTab.BLOOD_GLUCOSE -> entry.blood_glucose_mmol != null
            VitalMetricTab.HEART_RATE -> entry.heart_rate_avg != null
            VitalMetricTab.BODY_TEMPERATURE -> entry.body_temperature_c != null
            VitalMetricTab.SPO2 -> entry.spo2_percent != null
        }

    private fun aggregateSameDayPoints(points: List<VitalPoint>): List<VitalPoint> {
        val zone = ZoneId.systemDefault()
        return points
            .groupBy { Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() }
            .map { (_, dayPoints) ->
                if (dayPoints.size == 1) {
                    dayPoints.first()
                } else {
                    val meanVal = dayPoints.map { it.value }.average()
                    val meanSecVal = if (dayPoints.any { it.secondaryValue != null }) {
                        dayPoints.mapNotNull { it.secondaryValue }.average()
                    } else null
                    val minVal = dayPoints.minOf { it.min ?: it.value }
                    val maxVal = dayPoints.maxOf { it.max ?: it.value }
                    VitalPoint(
                        timestamp = dayPoints.first().timestamp,
                        value = meanVal,
                        secondaryValue = meanSecVal,
                        count = dayPoints.size,
                        min = minVal,
                        max = maxVal,
                        entryId = null,
                        rawEntry = null
                    )
                }
            }
            .sortedBy { it.timestamp }
    }

    private fun computeStats(
        points: List<VitalPoint>,
        rawPoints: List<VitalPoint>,
        metric: VitalMetricTab,
        unitSystem: UnitSystem
    ): VitalSummaryStats {
        if (points.isEmpty()) return VitalSummaryStats()

        val latestPoint = rawPoints.maxByOrNull { it.timestamp } ?: points.last()

        return when (metric) {
            VitalMetricTab.BLOOD_PRESSURE -> {
                val latestSys = latestPoint.value.roundToInt()
                val latestDia = (latestPoint.secondaryValue ?: 0.0).roundToInt()
                val meanSys = rawPoints.map { it.value }.average().roundToInt()
                val meanDia = rawPoints.mapNotNull { it.secondaryValue }.average().roundToInt()
                val minSys = rawPoints.minOf { it.value }.roundToInt()
                val minDia = rawPoints.mapNotNull { it.secondaryValue }.minOrNull()?.roundToInt() ?: 0
                val maxSys = rawPoints.maxOf { it.value }.roundToInt()
                val maxDia = rawPoints.mapNotNull { it.secondaryValue }.maxOrNull()?.roundToInt() ?: 0

                val badge = when {
                    latestSys < 120 && latestDia < 80 -> "Normal"
                    latestSys in 120..129 && latestDia < 80 -> "Elevated"
                    latestSys in 130..139 || latestDia in 80..89 -> "Stage 1"
                    latestSys >= 180 || latestDia >= 120 -> "Crisis"
                    else -> "Stage 2"
                }

                VitalSummaryStats(
                    latestValue = "$latestSys/$latestDia",
                    latestTimestamp = latestPoint.timestamp,
                    meanValue = "$meanSys/$meanDia",
                    minValue = "$minSys/$minDia",
                    maxValue = "$maxSys/$maxDia",
                    statusBadge = badge
                )
            }
            VitalMetricTab.BLOOD_GLUCOSE -> {
                val latestFormatted = formatDecimal(latestPoint.value, scale = 1)
                val meanFormatted = formatDecimal(rawPoints.map { it.value }.average(), scale = 1)
                val minFormatted = formatDecimal(rawPoints.minOf { it.value }, scale = 1)
                val maxFormatted = formatDecimal(rawPoints.maxOf { it.value }, scale = 1)

                val latestMmol = if (unitSystem == UnitSystem.IMPERIAL) {
                    UnitConverter.mgdlToMmol(latestPoint.value)
                } else latestPoint.value

                val badge = when {
                    latestMmol < 3.9 -> "Low"
                    latestMmol in 3.9..5.6 -> "Normal"
                    latestMmol in 5.6..6.9 -> "Elevated"
                    else -> "High"
                }

                VitalSummaryStats(
                    latestValue = latestFormatted,
                    latestTimestamp = latestPoint.timestamp,
                    meanValue = meanFormatted,
                    minValue = minFormatted,
                    maxValue = maxFormatted,
                    statusBadge = badge
                )
            }
            VitalMetricTab.HEART_RATE -> {
                val latest = latestPoint.value.roundToInt()
                val mean = rawPoints.map { it.value }.average().roundToInt()
                val min = rawPoints.minOf { it.value }.roundToInt()
                val max = rawPoints.maxOf { it.value }.roundToInt()

                val badge = when {
                    latest < 60 -> "Low"
                    latest in 60..100 -> "Normal"
                    else -> "High"
                }

                VitalSummaryStats(
                    latestValue = latest.toString(),
                    latestTimestamp = latestPoint.timestamp,
                    meanValue = mean.toString(),
                    minValue = min.toString(),
                    maxValue = max.toString(),
                    statusBadge = badge
                )
            }
            VitalMetricTab.BODY_TEMPERATURE -> {
                val latestFormatted = formatDecimal(latestPoint.value, scale = 1)
                val meanFormatted = formatDecimal(rawPoints.map { it.value }.average(), scale = 1)
                val minFormatted = formatDecimal(rawPoints.minOf { it.value }, scale = 1)
                val maxFormatted = formatDecimal(rawPoints.maxOf { it.value }, scale = 1)

                val latestC = if (unitSystem == UnitSystem.IMPERIAL) {
                    UnitConverter.fahrenheitToCelsius(latestPoint.value)
                } else latestPoint.value

                val badge = when {
                    latestC < 36.1 -> "Low"
                    latestC in 36.1..37.2 -> "Normal"
                    latestC in 37.2..38.0 -> "Elevated"
                    else -> "High"
                }

                VitalSummaryStats(
                    latestValue = latestFormatted,
                    latestTimestamp = latestPoint.timestamp,
                    meanValue = meanFormatted,
                    minValue = minFormatted,
                    maxValue = maxFormatted,
                    statusBadge = badge
                )
            }
            VitalMetricTab.SPO2 -> {
                val latest = latestPoint.value.roundToInt()
                val mean = rawPoints.map { it.value }.average().roundToInt()
                val min = rawPoints.minOf { it.value }.roundToInt()
                val max = rawPoints.maxOf { it.value }.roundToInt()

                val badge = when {
                    latest >= 95 -> "Normal"
                    latest in 90..94 -> "Low"
                    else -> "Critical"
                }

                VitalSummaryStats(
                    latestValue = latest.toString(),
                    latestTimestamp = latestPoint.timestamp,
                    meanValue = mean.toString(),
                    minValue = min.toString(),
                    maxValue = max.toString(),
                    statusBadge = badge
                )
            }
        }
    }

    private fun formatDecimal(value: Double, scale: Int): String =
        BigDecimal(value)
            .setScale(scale, RoundingMode.HALF_UP)
            .stripTrailingZeros()
            .toPlainString()
}

class VitalsViewModelFactory(
    private val journalRepository: JournalRepository,
    private val activeProfileProvider: ActiveProfileProvider,
    private val unitSystemFlow: StateFlow<UnitSystem>,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(VitalsViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return VitalsViewModel(
                journalRepository = journalRepository,
                activeProfileProvider = activeProfileProvider,
                unitSystemFlow = unitSystemFlow,
                dispatcher = dispatcher
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class ${modelClass.name}")
    }
}
