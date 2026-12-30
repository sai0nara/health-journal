package com.example.healthjournal.wear.viewmodel

import com.example.healthjournal.wear.sync.EnqueueResult
import com.example.healthjournal.wear.workout.WearWorkoutRepository
import com.example.healthjournal.wear.workout.WorkoutOngoingController
import com.example.healthjournal.wear.workout.WorkoutRunnerIntent
import com.example.healthjournal.wear.workout.WorkoutRunnerReducer
import com.example.healthjournal.wear.workout.WorkoutRunnerState
import com.example.healthjournal.wear.workout.WorkoutSensorController
import com.example.healthjournal.wear.workout.WorkoutSideEffect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

class WorkoutViewModel(
    private val repository: WearWorkoutRepository,
    private val sensorController: WorkoutSensorController,
    private val ongoingController: WorkoutOngoingController,
    private val onTimerZeroHaptic: () -> Unit = {},
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() }
) {
    private val _uiState = MutableStateFlow(WorkoutRunnerState())
    val uiState: StateFlow<WorkoutRunnerState> = _uiState.asStateFlow()

    suspend fun observePresets() {
        repository.observeAvailablePresetsAndUnits().collect { (unit, presets) ->
            _uiState.value = _uiState.value.copy(
                unitSystem = unit,
                availablePresets = presets
            )
        }
    }

    suspend fun loadInitialState() {
        val loaded = repository.loadInitialRunnerState()
        _uiState.value = loaded
        if (loaded.isSessionUnfinished) {
            ongoingController.show()
            sensorController.start(
                workoutType = loaded.workoutType,
                onStatus = { status ->
                    _uiState.value = WorkoutRunnerReducer.reduce(
                        _uiState.value,
                        WorkoutRunnerIntent.SensorStatusChanged(status),
                        nowMs(),
                        idGenerator
                    ).state
                },
                onReading = { reading ->
                    _uiState.value = WorkoutRunnerReducer.reduce(
                        _uiState.value,
                        WorkoutRunnerIntent.SensorReadingReceived(reading.heartRateBpm, reading.caloriesTotalKcal),
                        nowMs(),
                        idGenerator
                    ).state
                }
            )
        }
    }

    suspend fun startSensorsForActiveSession() {
        val state = _uiState.value
        if (!state.isSessionUnfinished) return
        sensorController.start(
            workoutType = state.workoutType,
            onStatus = { status ->
                _uiState.value = WorkoutRunnerReducer.reduce(
                    _uiState.value,
                    WorkoutRunnerIntent.SensorStatusChanged(status),
                    nowMs(),
                    idGenerator
                ).state
            },
            onReading = { reading ->
                _uiState.value = WorkoutRunnerReducer.reduce(
                    _uiState.value,
                    WorkoutRunnerIntent.SensorReadingReceived(reading.heartRateBpm, reading.caloriesTotalKcal),
                    nowMs(),
                    idGenerator
                ).state
            }
        )
    }

    suspend fun dispatch(intent: WorkoutRunnerIntent) {
        val previousState = _uiState.value
        val reduction = WorkoutRunnerReducer.reduce(
            current = previousState,
            intent = intent,
            nowMs = nowMs(),
            newSessionId = idGenerator
        )
        val completionEffect = reduction.effects
            .filterIsInstance<WorkoutSideEffect.CompleteAndSyncSession>()
            .firstOrNull()
        if (completionEffect != null) {
            val enqueueResult = repository.completeAndEnqueueSession(reduction.state, completionEffect.summary)
            if (enqueueResult !is EnqueueResult.Enqueued) {
                val keptState = previousState.copy(errorMessageKey = "queue_full")
                _uiState.value = keptState
                repository.checkpointLocalSession(keptState)
                return
            }
        }
        _uiState.value = reduction.state
        executeEffects(
            state = reduction.state,
            effects = reduction.effects.filterNot { it is WorkoutSideEffect.CompleteAndSyncSession }
        )
    }

    private suspend fun executeEffects(state: WorkoutRunnerState, effects: List<WorkoutSideEffect>) {
        for (effect in effects) {
            when (effect) {
                WorkoutSideEffect.CheckpointSession -> repository.checkpointLocalSession(state)
                is WorkoutSideEffect.CompleteAndSyncSession -> repository.completeAndEnqueueSession(state, effect.summary)
                is WorkoutSideEffect.DeleteLocalSession -> repository.deleteLocalSession(effect.sessionId)
                WorkoutSideEffect.TriggerTimerZeroHaptic -> onTimerZeroHaptic()
                is WorkoutSideEffect.StartSensors -> sensorController.start(
                    workoutType = effect.workoutType,
                    onStatus = { status ->
                        _uiState.value = WorkoutRunnerReducer.reduce(
                            _uiState.value,
                            WorkoutRunnerIntent.SensorStatusChanged(status),
                            nowMs(),
                            idGenerator
                        ).state
                    },
                    onReading = { reading ->
                        _uiState.value = WorkoutRunnerReducer.reduce(
                            _uiState.value,
                            WorkoutRunnerIntent.SensorReadingReceived(reading.heartRateBpm, reading.caloriesTotalKcal),
                            nowMs(),
                            idGenerator
                        ).state
                    }
                )
                WorkoutSideEffect.StopSensors -> sensorController.stop()
                WorkoutSideEffect.ShowOngoing -> ongoingController.show()
                WorkoutSideEffect.CancelOngoing -> ongoingController.cancel()
            }
        }
    }
}
