package com.example.healthjournal.wear.viewmodel

import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.domain.CoreVitalCategory
import com.example.healthjournal.core.domain.CoreVitalCheck
import com.example.healthjournal.core.domain.CoreVitalValidation
import com.example.healthjournal.wear.data.CaptureWriteResult
import com.example.healthjournal.wear.data.WearCaptureRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.math.BigDecimal
import java.math.RoundingMode

enum class BpEntryStep {
    SYSTOLIC,
    DIASTOLIC,
    OPTIONAL_HR
}

enum class VitalEntryError {
    NONE,
    BP_RELATION,
    OUT_OF_RANGE,
    QUEUE_FULL
}

data class VitalEntryUiState(
    val selectedCategory: CoreVitalCategory? = null,
    val unitSystem: CoreUnitSystem = CoreUnitSystem.METRIC,
    val bpStep: BpEntryStep = BpEntryStep.SYSTOLIC,
    val systolic: Int = CoreVitalValidation.DEFAULT_SYSTOLIC,
    val diastolic: Int = CoreVitalValidation.DEFAULT_DIASTOLIC,
    val logHeartRateWithBp: Boolean = false, // Defaults to "Skip HR" per FR-10
    val heartRate: Int = CoreVitalValidation.DEFAULT_HEART_RATE,
    val glucoseDisplay: Double = CoreVitalValidation.DEFAULT_GLUCOSE_MMOL,
    val temperatureDisplay: Double = CoreVitalValidation.DEFAULT_TEMP_C,
    val spo2: Int = CoreVitalValidation.DEFAULT_SPO2,
    val coarseStep: Boolean = false,
    val error: VitalEntryError = VitalEntryError.NONE,
    val savedNotice: Boolean = false
) {
    val isSaveEnabled: Boolean
        get() = when (selectedCategory) {
            null -> false
            CoreVitalCategory.BLOOD_PRESSURE -> CoreVitalValidation.validateBloodPressure(
                systolic,
                diastolic,
                if (logHeartRateWithBp) heartRate else null
            ).isValid
            CoreVitalCategory.HEART_RATE -> CoreVitalValidation.validateHeartRate(heartRate).isValid
            CoreVitalCategory.BLOOD_GLUCOSE -> CoreVitalValidation.validateGlucose(glucoseDisplay, unitSystem).isValid
            CoreVitalCategory.BODY_TEMPERATURE -> CoreVitalValidation.validateTemperature(temperatureDisplay, unitSystem).isValid
            CoreVitalCategory.SPO2 -> CoreVitalValidation.validateSpo2(spo2).isValid
        }

    val activeStepLabel: String
        get() {
            val isDecimal = (selectedCategory == CoreVitalCategory.BLOOD_GLUCOSE && unitSystem == CoreUnitSystem.METRIC) ||
                selectedCategory == CoreVitalCategory.BODY_TEMPERATURE
            return if (isDecimal) {
                if (coarseStep) "1.0" else "0.1"
            } else {
                if (coarseStep) "10" else "1"
            }
        }
}

class VitalEntryViewModel(private val repository: WearCaptureRepository) {
    private val _uiState = MutableStateFlow(VitalEntryUiState())
    val uiState: StateFlow<VitalEntryUiState> = _uiState.asStateFlow()

    suspend fun selectCategory(category: CoreVitalCategory) {
        val unit = repository.currentUnitSystem()
        val seed = repository.latestSeedFor(category, unit)
        _uiState.value = VitalEntryUiState(
            selectedCategory = category,
            unitSystem = unit,
            bpStep = BpEntryStep.SYSTOLIC,
            systolic = seed.systolic,
            diastolic = seed.diastolic,
            logHeartRateWithBp = false,
            heartRate = seed.heartRate,
            glucoseDisplay = seed.glucoseDisplay,
            temperatureDisplay = seed.temperatureDisplay,
            spo2 = seed.spo2,
            coarseStep = false,
            error = VitalEntryError.NONE,
            savedNotice = false
        )
    }

    fun clearCategory() {
        _uiState.update { it.copy(selectedCategory = null, error = VitalEntryError.NONE) }
    }

    fun toggleStepSize() {
        _uiState.update { it.copy(coarseStep = !it.coarseStep) }
    }

    fun toggleLogHeartRateWithBp(enabled: Boolean) {
        _uiState.update {
            val updated = it.copy(logHeartRateWithBp = enabled)
            updated.copy(error = evaluateError(updated))
        }
    }

    fun nextBpStep() {
        _uiState.update { current ->
            val next = when (current.bpStep) {
                BpEntryStep.SYSTOLIC -> BpEntryStep.DIASTOLIC
                BpEntryStep.DIASTOLIC -> BpEntryStep.OPTIONAL_HR
                BpEntryStep.OPTIONAL_HR -> BpEntryStep.OPTIONAL_HR
            }
            val updated = current.copy(bpStep = next)
            updated.copy(error = evaluateError(updated))
        }
    }

    fun stepActiveValue(directionSteps: Int) {
        if (directionSteps == 0) return
        _uiState.update { current ->
            val intStep = (if (current.coarseStep) 10 else 1) * directionSteps
            val decStep = (if (current.coarseStep) 1.0 else 0.1) * directionSteps
            val updated = when (current.selectedCategory) {
                null -> current
                CoreVitalCategory.BLOOD_PRESSURE -> when (current.bpStep) {
                    BpEntryStep.SYSTOLIC -> current.copy(systolic = current.systolic + intStep)
                    BpEntryStep.DIASTOLIC -> current.copy(diastolic = current.diastolic + intStep)
                    BpEntryStep.OPTIONAL_HR -> current.copy(heartRate = current.heartRate + intStep)
                }
                CoreVitalCategory.HEART_RATE -> current.copy(heartRate = current.heartRate + intStep)
                CoreVitalCategory.BLOOD_GLUCOSE -> {
                    val delta = if (current.unitSystem == CoreUnitSystem.IMPERIAL) intStep.toDouble() else decStep
                    current.copy(glucoseDisplay = round1(current.glucoseDisplay + delta))
                }
                CoreVitalCategory.BODY_TEMPERATURE ->
                    current.copy(temperatureDisplay = round1(current.temperatureDisplay + decStep))
                CoreVitalCategory.SPO2 -> current.copy(spo2 = current.spo2 + intStep)
            }
            updated.copy(error = evaluateError(updated))
        }
    }

    suspend fun save(): CaptureWriteResult {
        val current = _uiState.value
        val category = current.selectedCategory ?: return CaptureWriteResult.InvalidInput("no_category")
        val err = evaluateError(current)
        if (err != VitalEntryError.NONE) {
            _uiState.update { it.copy(error = err) }
            return CaptureWriteResult.InvalidInput(err.name.lowercase())
        }
        val result = when (category) {
            CoreVitalCategory.BLOOD_PRESSURE -> repository.saveBloodPressure(
                systolic = current.systolic,
                diastolic = current.diastolic,
                optionalHr = if (current.logHeartRateWithBp) current.heartRate else null
            )
            CoreVitalCategory.HEART_RATE -> repository.saveHeartRate(current.heartRate)
            CoreVitalCategory.BLOOD_GLUCOSE -> repository.saveGlucose(current.glucoseDisplay, current.unitSystem)
            CoreVitalCategory.BODY_TEMPERATURE -> repository.saveTemperature(current.temperatureDisplay, current.unitSystem)
            CoreVitalCategory.SPO2 -> repository.saveSpo2(current.spo2)
        }
        _uiState.update {
            when (result) {
                is CaptureWriteResult.Success -> it.copy(error = VitalEntryError.NONE, savedNotice = true)
                CaptureWriteResult.QueueFull -> it.copy(error = VitalEntryError.QUEUE_FULL)
                is CaptureWriteResult.InvalidInput -> it.copy(error = evaluateError(it))
                CaptureWriteResult.NothingToUndo -> it
            }
        }
        return result
    }

    private fun evaluateError(state: VitalEntryUiState): VitalEntryError {
        val check: CoreVitalCheck = when (state.selectedCategory) {
            null -> return VitalEntryError.NONE
            CoreVitalCategory.BLOOD_PRESSURE -> CoreVitalValidation.validateBloodPressure(
                state.systolic,
                state.diastolic,
                if (state.logHeartRateWithBp) state.heartRate else null
            )
            CoreVitalCategory.HEART_RATE -> CoreVitalValidation.validateHeartRate(state.heartRate)
            CoreVitalCategory.BLOOD_GLUCOSE -> CoreVitalValidation.validateGlucose(state.glucoseDisplay, state.unitSystem)
            CoreVitalCategory.BODY_TEMPERATURE -> CoreVitalValidation.validateTemperature(state.temperatureDisplay, state.unitSystem)
            CoreVitalCategory.SPO2 -> CoreVitalValidation.validateSpo2(state.spo2)
        }
        return when (check) {
            CoreVitalCheck.Valid -> VitalEntryError.NONE
            is CoreVitalCheck.Invalid ->
                if (check.reason == "systolic_not_greater") VitalEntryError.BP_RELATION else VitalEntryError.OUT_OF_RANGE
        }
    }

    private fun round1(value: Double): Double =
        BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).toDouble()
}
