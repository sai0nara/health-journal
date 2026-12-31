package com.example.healthjournal.wear.viewmodel

import com.example.healthjournal.core.domain.CoreHydrationValidation
import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.domain.CoreWearSyncContract
import com.example.healthjournal.core.domain.QueueBadgeState
import com.example.healthjournal.wear.data.CaptureWriteResult
import com.example.healthjournal.wear.data.WearCaptureRepository
import com.example.healthjournal.wear.surfaces.WearSurfaceDataFormatter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update

enum class HydrationError {
    NONE,
    OUT_OF_RANGE,
    QUEUE_FULL
}

data class HydrationUiState(
    val unitSystem: CoreUnitSystem = CoreUnitSystem.METRIC,
    val consumedMl: Int = 0,
    val targetMl: Int = 2_000,
    val canUndo: Boolean = false,
    val queuedCount: Int = 0,
    val queueBadgeState: QueueBadgeState = QueueBadgeState.NORMAL,
    val customPickerOpen: Boolean = false,
    val customAmountMl: Int = CoreHydrationValidation.METRIC_PRESET_ML,
    val error: HydrationError = HydrationError.NONE
) {
    val progressFraction: Float
        get() = if (targetMl <= 0) 0f else (consumedMl.toFloat() / targetMl.toFloat()).coerceIn(0f, 1f)
}

@OptIn(ExperimentalCoroutinesApi::class)
class HydrationViewModel(private val repository: WearCaptureRepository) {
    private val _uiState = MutableStateFlow(HydrationUiState())
    val uiState: StateFlow<HydrationUiState> = _uiState.asStateFlow()

    suspend fun observeState() {
        val summaryFlow = repository.observeBindingState().flatMapLatest { binding ->
            if (binding == null) flowOf(null to emptyList())
            else repository.observeTodayWaterLogs(binding.boundProfileId)
                .combine(MutableStateFlow(binding)) { logs, b -> b to logs }
        }
        combine(summaryFlow, repository.observeQueueCount()) { (binding, logs), queued ->
            val unit = binding?.unitSystem?.let {
                runCatching { CoreUnitSystem.valueOf(it) }.getOrNull()
            } ?: CoreUnitSystem.METRIC
            _uiState.value.copy(
                unitSystem = unit,
                consumedMl = logs.sumOf { it.amountMl },
                targetMl = WearSurfaceDataFormatter.sanitizeWaterTargetMl(binding?.dailyWaterTargetMl),
                canUndo = logs.isNotEmpty(),
                queuedCount = queued,
                queueBadgeState = CoreWearSyncContract.queueBadgeState(queued)
            )
        }.collect { next -> _uiState.value = next }
    }

    suspend fun addPreset(): CaptureWriteResult {
        val result = repository.addPresetWater()
        applyWriteFeedback(result, closePicker = false)
        return result
    }

    fun openCustomPicker() {
        _uiState.update {
            it.copy(
                customPickerOpen = true,
                customAmountMl = CoreHydrationValidation.presetAmountMl(it.unitSystem),
                error = HydrationError.NONE
            )
        }
    }

    fun closeCustomPicker() {
        _uiState.update { it.copy(customPickerOpen = false, error = HydrationError.NONE) }
    }

    fun stepCustomAmount(deltaMl: Int) {
        _uiState.update {
            it.copy(
                customAmountMl = (it.customAmountMl + deltaMl).coerceIn(0, CoreHydrationValidation.MAX_SINGLE_WATER_ML + 100),
                error = HydrationError.NONE
            )
        }
    }

    suspend fun saveCustomAmount(): CaptureWriteResult {
        val result = repository.addWater(_uiState.value.customAmountMl)
        applyWriteFeedback(result, closePicker = result is CaptureWriteResult.Success)
        return result
    }

    suspend fun undoLast(): CaptureWriteResult {
        val result = repository.undoLastWater()
        if (result is CaptureWriteResult.QueueFull) {
            _uiState.update { it.copy(error = HydrationError.QUEUE_FULL) }
        } else if (result is CaptureWriteResult.Success) {
            _uiState.update { it.copy(error = HydrationError.NONE) }
        }
        return result
    }

    private fun applyWriteFeedback(result: CaptureWriteResult, closePicker: Boolean) {
        _uiState.update { current ->
            when (result) {
                is CaptureWriteResult.Success -> current.copy(
                    error = HydrationError.NONE,
                    customPickerOpen = if (closePicker) false else current.customPickerOpen
                )
                CaptureWriteResult.QueueFull -> current.copy(error = HydrationError.QUEUE_FULL)
                is CaptureWriteResult.InvalidInput -> current.copy(error = HydrationError.OUT_OF_RANGE)
                CaptureWriteResult.NothingToUndo -> current
            }
        }
    }
}
