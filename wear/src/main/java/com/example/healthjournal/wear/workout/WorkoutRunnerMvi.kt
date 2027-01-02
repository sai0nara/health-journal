package com.example.healthjournal.wear.workout

import com.example.healthjournal.core.domain.CorePresetExercise
import com.example.healthjournal.core.domain.CoreStrengthExercise
import com.example.healthjournal.core.domain.CoreUnitConverter
import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.domain.CoreWarmupOutcome
import com.example.healthjournal.core.domain.CoreWorkoutDomain
import com.example.healthjournal.core.domain.CoreWorkoutType
import kotlin.math.roundToInt

enum class WorkoutRunnerStage {
    PICKER,
    EXISTING_UNFINISHED_PROMPT,
    WARMUP,
    WORK_SET,
    REST,
    SUMMARY
}

enum class ExerciseSensorStatus {
    DISABLED_OR_DENIED,
    UNSUPPORTED,
    ACTIVE
}

data class WorkoutPresetOption(
    val id: String,
    val name: String,
    val exercises: List<CorePresetExercise>,
    val warmupName: String? = null,
    val warmupDurationSeconds: Int? = null
)

sealed interface PendingWorkoutStart {
    data class FromPreset(val preset: WorkoutPresetOption) : PendingWorkoutStart
    data class Standalone(val type: CoreWorkoutType) : PendingWorkoutStart
}

data class WorkoutSummaryData(
    val sessionId: String,
    val label: String,
    val durationMinutes: Int,
    val completedSets: Int,
    val caloriesKcal: Double,
    val meanHeartRateBpm: Int?,
    val elapsedSeconds: Long = durationMinutes * 60L,
    val totalPlannedSets: Int = completedSets,
    val tonnageKg: Double = 0.0,
    val warmupName: String? = null,
    val warmupDurationSeconds: Int = 0,
    val warmupOutcome: CoreWarmupOutcome? = null,
    val exercises: List<CoreStrengthExercise> = emptyList()
)

data class WorkoutRunnerState(
    val stage: WorkoutRunnerStage = WorkoutRunnerStage.PICKER,
    val unitSystem: CoreUnitSystem = CoreUnitSystem.METRIC,
    val availablePresets: List<WorkoutPresetOption> = emptyList(),
    val pendingStart: PendingWorkoutStart? = null,
    val sessionId: String? = null,
    val workoutType: CoreWorkoutType = CoreWorkoutType.FITNESS,
    val routineName: String? = null,
    val startTimestampMs: Long = 0L,
    val elapsedSeconds: Long = 0L,
    val isPaused: Boolean = false,
    val isAmbientMode: Boolean = false,
    val warmupName: String? = null,
    val warmupDurationSeconds: Int = 0,
    val warmupRemainingSeconds: Int = 0,
    val warmupElapsedSeconds: Int = 0,
    val warmupOutcome: CoreWarmupOutcome? = null,
    val exercises: List<CoreStrengthExercise> = emptyList(),
    val currentExerciseIndex: Int = 0,
    val currentSetIndex: Int = 0,
    val editingWeightKg: Double = 0.0,
    val editingReps: Int = 10,
    val restRemainingSeconds: Int = 0,
    val sensorStatus: ExerciseSensorStatus = ExerciseSensorStatus.DISABLED_OR_DENIED,
    val liveHeartRateBpm: Int? = null,
    val measuredCaloriesKcal: Double? = null,
    val heartRateSamples: List<Int> = emptyList(),
    val summary: WorkoutSummaryData? = null,
    val errorMessageKey: String? = null
) {
    val currentExercise: CoreStrengthExercise?
        get() = exercises.getOrNull(currentExerciseIndex)

    val currentSetNumber: Int get() = currentSetIndex + 1

    val totalSetsForCurrentExercise: Int
        get() = currentExercise?.sets?.size ?: 0

    val completedSetsCount: Int
        get() = exercises.sumOf { ex -> ex.sets.count { it.completed } }

    val meanHeartRateBpm: Int?
        get() = if (heartRateSamples.isEmpty()) null else heartRateSamples.average().roundToInt()

    val isSessionUnfinished: Boolean
        get() = sessionId != null && stage in setOf(
            WorkoutRunnerStage.WARMUP,
            WorkoutRunnerStage.WORK_SET,
            WorkoutRunnerStage.REST
        )
}

sealed interface WorkoutRunnerIntent {
    data class SelectPreset(val preset: WorkoutPresetOption) : WorkoutRunnerIntent
    data class SelectStandalone(val type: CoreWorkoutType) : WorkoutRunnerIntent
    data object ResumeExisting : WorkoutRunnerIntent
    data object DiscardExistingAndStart : WorkoutRunnerIntent
    data object SkipWarmup : WorkoutRunnerIntent
    data class StepWeight(val directionSteps: Int) : WorkoutRunnerIntent
    data class StepReps(val deltaReps: Int) : WorkoutRunnerIntent
    data object CompleteCurrentSet : WorkoutRunnerIntent
    data object AddRest15Seconds : WorkoutRunnerIntent
    data object SkipRest : WorkoutRunnerIntent
    data object TogglePause : WorkoutRunnerIntent
    data object TickSecond : WorkoutRunnerIntent
    data class SensorReadingReceived(val heartRateBpm: Int?, val caloriesTotalKcal: Double?) : WorkoutRunnerIntent
    data class SensorStatusChanged(val status: ExerciseSensorStatus) : WorkoutRunnerIntent
    data class AmbientModeChanged(val isAmbient: Boolean) : WorkoutRunnerIntent
    data object FinishWorkout : WorkoutRunnerIntent
    data object DiscardActive : WorkoutRunnerIntent
    data object CloseSummary : WorkoutRunnerIntent
}

sealed interface WorkoutSideEffect {
    data object CheckpointSession : WorkoutSideEffect
    data class CompleteAndSyncSession(val summary: WorkoutSummaryData) : WorkoutSideEffect
    data class DeleteLocalSession(val sessionId: String) : WorkoutSideEffect
    data object TriggerTimerZeroHaptic : WorkoutSideEffect
    data class StartSensors(val workoutType: CoreWorkoutType) : WorkoutSideEffect
    data object StopSensors : WorkoutSideEffect
    data object ShowOngoing : WorkoutSideEffect
    data object CancelOngoing : WorkoutSideEffect
}

data class WorkoutReduction(
    val state: WorkoutRunnerState,
    val effects: List<WorkoutSideEffect> = emptyList()
)

/**
 * Pure MVI reducer for the Wear OS workout runner. Guarantees atomic state transitions across
 * concurrent timers, ordered preset sets, optional live sensors, ambient mode, and crash recovery.
 */
object WorkoutRunnerReducer {
    const val WEIGHT_STEP_KG = 2.5
    const val WEIGHT_STEP_LB = 5.0
    const val MAX_WEIGHT_KG = 1_000.0
    const val MAX_REPS = 999
    const val DEFAULT_REST_SECONDS = 60

    fun reduce(
        current: WorkoutRunnerState,
        intent: WorkoutRunnerIntent,
        nowMs: Long,
        newSessionId: () -> String,
        bodyWeightKg: Double = CoreWorkoutDomain.DEFAULT_WEIGHT_KG
    ): WorkoutReduction = when (intent) {
        is WorkoutRunnerIntent.SelectPreset -> handleStartRequest(
            current = current,
            pending = PendingWorkoutStart.FromPreset(intent.preset),
            nowMs = nowMs,
            newSessionId = newSessionId
        )
        is WorkoutRunnerIntent.SelectStandalone -> handleStartRequest(
            current = current,
            pending = PendingWorkoutStart.Standalone(intent.type),
            nowMs = nowMs,
            newSessionId = newSessionId
        )
        WorkoutRunnerIntent.ResumeExisting -> {
            val nextStage = when {
                current.warmupDurationSeconds > 0 && current.warmupOutcome == null -> WorkoutRunnerStage.WARMUP
                current.restRemainingSeconds > 0 -> WorkoutRunnerStage.REST
                else -> WorkoutRunnerStage.WORK_SET
            }
            WorkoutReduction(
                state = current.copy(stage = nextStage, pendingStart = null, errorMessageKey = null),
                effects = listOf(WorkoutSideEffect.ShowOngoing)
            )
        }
        WorkoutRunnerIntent.DiscardExistingAndStart -> {
            val oldId = current.sessionId
            val pending = current.pendingStart
            val effects = buildList {
                if (oldId != null) add(WorkoutSideEffect.DeleteLocalSession(oldId))
                add(WorkoutSideEffect.StopSensors)
                add(WorkoutSideEffect.CancelOngoing)
            }
            if (pending == null) {
                WorkoutReduction(current.copy(stage = WorkoutRunnerStage.PICKER, sessionId = null), effects)
            } else {
                val started = buildStartedState(current.copy(sessionId = null, pendingStart = null), pending, nowMs, newSessionId)
                WorkoutReduction(
                    state = started.state,
                    effects = effects + started.effects
                )
            }
        }
        WorkoutRunnerIntent.SkipWarmup -> {
            if (current.stage != WorkoutRunnerStage.WARMUP) {
                WorkoutReduction(current)
            } else {
                WorkoutReduction(
                    state = current.copy(
                        stage = WorkoutRunnerStage.WORK_SET,
                        warmupRemainingSeconds = 0,
                        warmupOutcome = CoreWarmupOutcome.SKIPPED
                    ),
                    effects = listOf(WorkoutSideEffect.CheckpointSession)
                )
            }
        }
        is WorkoutRunnerIntent.StepWeight -> {
            if (current.stage != WorkoutRunnerStage.WORK_SET) {
                WorkoutReduction(current)
            } else {
                val deltaKg = if (current.unitSystem == CoreUnitSystem.IMPERIAL) {
                    val currentLb = CoreUnitConverter.kgToLbs(current.editingWeightKg)
                    val nextLb = (currentLb + intent.directionSteps * WEIGHT_STEP_LB).coerceAtLeast(0.0)
                    CoreUnitConverter.lbsToKg(nextLb) - current.editingWeightKg
                } else {
                    intent.directionSteps * WEIGHT_STEP_KG
                }
                val nextKg = (current.editingWeightKg + deltaKg).coerceIn(0.0, MAX_WEIGHT_KG)
                WorkoutReduction(current.copy(editingWeightKg = nextKg, errorMessageKey = null))
            }
        }
        is WorkoutRunnerIntent.StepReps -> {
            if (current.stage != WorkoutRunnerStage.WORK_SET) {
                WorkoutReduction(current)
            } else {
                val nextReps = (current.editingReps + intent.deltaReps).coerceIn(1, MAX_REPS)
                WorkoutReduction(current.copy(editingReps = nextReps, errorMessageKey = null))
            }
        }
        WorkoutRunnerIntent.CompleteCurrentSet -> handleCompleteSet(current, nowMs, bodyWeightKg)
        WorkoutRunnerIntent.AddRest15Seconds -> {
            if (current.stage != WorkoutRunnerStage.REST) WorkoutReduction(current)
            else WorkoutReduction(
                state = current.copy(restRemainingSeconds = (current.restRemainingSeconds + 15).coerceAtMost(600)),
                effects = listOf(WorkoutSideEffect.CheckpointSession)
            )
        }
        WorkoutRunnerIntent.SkipRest -> {
            if (current.stage != WorkoutRunnerStage.REST) WorkoutReduction(current)
            else WorkoutReduction(
                state = current.copy(stage = WorkoutRunnerStage.WORK_SET, restRemainingSeconds = 0),
                effects = listOf(WorkoutSideEffect.CheckpointSession)
            )
        }
        WorkoutRunnerIntent.TogglePause -> {
            if (!current.isSessionUnfinished) WorkoutReduction(current)
            else WorkoutReduction(
                state = current.copy(isPaused = !current.isPaused),
                effects = listOf(WorkoutSideEffect.CheckpointSession)
            )
        }
        WorkoutRunnerIntent.TickSecond -> handleTickSecond(current)
        is WorkoutRunnerIntent.SensorReadingReceived -> {
            val validHr = intent.heartRateBpm?.takeIf { it in 20..260 }
            val updatedSamples = if (validHr != null && !current.isPaused) {
                current.heartRateSamples + validHr
            } else {
                current.heartRateSamples
            }
            val validCal = intent.caloriesTotalKcal?.takeIf { it > 0.0 } ?: current.measuredCaloriesKcal
            WorkoutReduction(
                current.copy(
                    liveHeartRateBpm = validHr ?: current.liveHeartRateBpm,
                    measuredCaloriesKcal = validCal,
                    heartRateSamples = updatedSamples
                )
            )
        }
        is WorkoutRunnerIntent.SensorStatusChanged -> {
            val clearedHr = if (intent.status == ExerciseSensorStatus.ACTIVE) current.liveHeartRateBpm else null
            WorkoutReduction(current.copy(sensorStatus = intent.status, liveHeartRateBpm = clearedHr))
        }
        is WorkoutRunnerIntent.AmbientModeChanged -> WorkoutReduction(current.copy(isAmbientMode = intent.isAmbient))
        WorkoutRunnerIntent.FinishWorkout -> completeWorkout(current, bodyWeightKg)
        WorkoutRunnerIntent.DiscardActive -> {
            val oldId = current.sessionId
            val effects = buildList {
                if (oldId != null) add(WorkoutSideEffect.DeleteLocalSession(oldId))
                add(WorkoutSideEffect.StopSensors)
                add(WorkoutSideEffect.CancelOngoing)
            }
            WorkoutReduction(
                state = WorkoutRunnerState(
                    stage = WorkoutRunnerStage.PICKER,
                    unitSystem = current.unitSystem,
                    availablePresets = current.availablePresets
                ),
                effects = effects
            )
        }
        WorkoutRunnerIntent.CloseSummary -> WorkoutReduction(
            WorkoutRunnerState(
                stage = WorkoutRunnerStage.PICKER,
                unitSystem = current.unitSystem,
                availablePresets = current.availablePresets
            )
        )
    }

    private fun handleStartRequest(
        current: WorkoutRunnerState,
        pending: PendingWorkoutStart,
        nowMs: Long,
        newSessionId: () -> String
    ): WorkoutReduction {
        if (current.isSessionUnfinished) {
            return WorkoutReduction(
                current.copy(
                    stage = WorkoutRunnerStage.EXISTING_UNFINISHED_PROMPT,
                    pendingStart = pending
                )
            )
        }
        return buildStartedState(current, pending, nowMs, newSessionId)
    }

    private fun buildStartedState(
        base: WorkoutRunnerState,
        pending: PendingWorkoutStart,
        nowMs: Long,
        newSessionId: () -> String
    ): WorkoutReduction {
        val id = newSessionId()
        return when (pending) {
            is PendingWorkoutStart.FromPreset -> {
                val preset = pending.preset
                val matrix = CoreWorkoutDomain.buildStrengthMatrixFromPreset(preset.exercises) { e, s ->
                    "${id}_${e}_$s"
                }
                val warmupSec = (preset.warmupDurationSeconds ?: 0).takeIf { it in 1..3_600 } ?: 0
                val firstSet = matrix.firstOrNull()?.sets?.firstOrNull()
                val initialStage = if (warmupSec > 0) WorkoutRunnerStage.WARMUP else WorkoutRunnerStage.WORK_SET
                WorkoutReduction(
                    state = WorkoutRunnerState(
                        stage = initialStage,
                        unitSystem = base.unitSystem,
                        availablePresets = base.availablePresets,
                        sessionId = id,
                        workoutType = CoreWorkoutType.FITNESS,
                        routineName = preset.name,
                        startTimestampMs = nowMs,
                        warmupName = if (warmupSec > 0) preset.warmupName ?: "Warm-up" else null,
                        warmupDurationSeconds = warmupSec,
                        warmupRemainingSeconds = warmupSec,
                        exercises = matrix,
                        editingWeightKg = firstSet?.kg ?: 0.0,
                        editingReps = firstSet?.reps ?: 10
                    ),
                    effects = listOf(
                        WorkoutSideEffect.CheckpointSession,
                        WorkoutSideEffect.StartSensors(CoreWorkoutType.FITNESS),
                        WorkoutSideEffect.ShowOngoing
                    )
                )
            }
            is PendingWorkoutStart.Standalone -> {
                WorkoutReduction(
                    state = WorkoutRunnerState(
                        stage = WorkoutRunnerStage.WORK_SET,
                        unitSystem = base.unitSystem,
                        availablePresets = base.availablePresets,
                        sessionId = id,
                        workoutType = pending.type,
                        routineName = null,
                        startTimestampMs = nowMs
                    ),
                    effects = listOf(
                        WorkoutSideEffect.CheckpointSession,
                        WorkoutSideEffect.StartSensors(pending.type),
                        WorkoutSideEffect.ShowOngoing
                    )
                )
            }
        }
    }

    private fun handleCompleteSet(
        current: WorkoutRunnerState,
        nowMs: Long,
        bodyWeightKg: Double
    ): WorkoutReduction {
        val exercise = current.currentExercise ?: return completeWorkout(current, bodyWeightKg)
        if (current.editingWeightKg < 0.0 || current.editingReps < 1) {
            return WorkoutReduction(current.copy(errorMessageKey = "invalid_set"))
        }
        val updatedExercises = current.exercises.mapIndexed { exIdx, ex ->
            if (exIdx != current.currentExerciseIndex) ex
            else ex.copy(
                sets = ex.sets.mapIndexed { sIdx, st ->
                    if (sIdx != current.currentSetIndex) st
                    else st.copy(kg = current.editingWeightKg, reps = current.editingReps, completed = true)
                }
            )
        }
        val (nextExIdx, nextSetIdx) = findNextUncompletedSet(updatedExercises)
            ?: return completeWorkout(current.copy(exercises = updatedExercises), bodyWeightKg)

        val nextSet = updatedExercises[nextExIdx].sets[nextSetIdx]
        val restSec = (exercise.restSeconds ?: DEFAULT_REST_SECONDS).coerceIn(0, 600)
        val updated = current.copy(
            stage = if (restSec > 0) WorkoutRunnerStage.REST else WorkoutRunnerStage.WORK_SET,
            exercises = updatedExercises,
            currentExerciseIndex = nextExIdx,
            currentSetIndex = nextSetIdx,
            editingWeightKg = nextSet.kg,
            editingReps = nextSet.reps,
            restRemainingSeconds = restSec,
            errorMessageKey = null
        )
        return WorkoutReduction(updated, listOf(WorkoutSideEffect.CheckpointSession))
    }

    private fun handleTickSecond(current: WorkoutRunnerState): WorkoutReduction {
        if (current.isPaused || !current.isSessionUnfinished) return WorkoutReduction(current)
        val nextElapsed = current.elapsedSeconds + 1L
        return when (current.stage) {
            WorkoutRunnerStage.WARMUP -> {
                val rem = (current.warmupRemainingSeconds - 1).coerceAtLeast(0)
                val warmElapsed = current.warmupElapsedSeconds + 1
                if (rem == 0) {
                    WorkoutReduction(
                        state = current.copy(
                            stage = WorkoutRunnerStage.WORK_SET,
                            elapsedSeconds = nextElapsed,
                            warmupRemainingSeconds = 0,
                            warmupElapsedSeconds = warmElapsed,
                            warmupOutcome = CoreWarmupOutcome.COMPLETED
                        ),
                        effects = listOf(WorkoutSideEffect.TriggerTimerZeroHaptic, WorkoutSideEffect.CheckpointSession)
                    )
                } else {
                    WorkoutReduction(
                        current.copy(
                            elapsedSeconds = nextElapsed,
                            warmupRemainingSeconds = rem,
                            warmupElapsedSeconds = warmElapsed
                        )
                    )
                }
            }
            WorkoutRunnerStage.REST -> {
                val rem = (current.restRemainingSeconds - 1).coerceAtLeast(0)
                if (rem == 0) {
                    WorkoutReduction(
                        state = current.copy(
                            stage = WorkoutRunnerStage.WORK_SET,
                            elapsedSeconds = nextElapsed,
                            restRemainingSeconds = 0
                        ),
                        effects = listOf(WorkoutSideEffect.TriggerTimerZeroHaptic, WorkoutSideEffect.CheckpointSession)
                    )
                } else {
                    WorkoutReduction(current.copy(elapsedSeconds = nextElapsed, restRemainingSeconds = rem))
                }
            }
            WorkoutRunnerStage.WORK_SET -> WorkoutReduction(current.copy(elapsedSeconds = nextElapsed))
            else -> WorkoutReduction(current)
        }
    }

    private fun completeWorkout(current: WorkoutRunnerState, bodyWeightKg: Double): WorkoutReduction {
        val id = current.sessionId ?: return WorkoutReduction(current)
        val durationMinDouble = (current.elapsedSeconds / 60.0).coerceAtLeast(1.0)
        val durationMinInt = durationMinDouble.roundToInt().coerceAtLeast(1)
        val resolvedCalories = CoreWorkoutDomain.resolveCalories(
            type = current.workoutType,
            durationMinutes = durationMinDouble,
            weightKg = bodyWeightKg,
            measuredCalories = current.measuredCaloriesKcal
        )
        val label = current.routineName?.takeIf { it.isNotBlank() } ?: current.workoutType.name
        val finalWarmupOutcome = if (current.warmupDurationSeconds > 0 && current.warmupOutcome == null) {
            CoreWarmupOutcome.SKIPPED
        } else {
            current.warmupOutcome
        }
        val summary = WorkoutSummaryData(
            sessionId = id,
            label = label,
            durationMinutes = durationMinInt,
            completedSets = current.completedSetsCount,
            caloriesKcal = resolvedCalories,
            meanHeartRateBpm = current.meanHeartRateBpm,
            elapsedSeconds = current.elapsedSeconds,
            totalPlannedSets = current.exercises.sumOf { it.targetSets ?: it.sets.size },
            tonnageKg = CoreWorkoutDomain.calculateTonnageKg(current.exercises),
            warmupName = current.warmupName,
            warmupDurationSeconds = current.warmupDurationSeconds,
            warmupOutcome = finalWarmupOutcome,
            exercises = current.exercises
        )
        return WorkoutReduction(
            state = current.copy(
                stage = WorkoutRunnerStage.SUMMARY,
                isPaused = false,
                isAmbientMode = false,
                warmupOutcome = finalWarmupOutcome,
                measuredCaloriesKcal = resolvedCalories,
                summary = summary
            ),
            effects = listOf(
                WorkoutSideEffect.StopSensors,
                WorkoutSideEffect.CancelOngoing,
                WorkoutSideEffect.CompleteAndSyncSession(summary)
            )
        )
    }

    fun findNextUncompletedSet(exercises: List<CoreStrengthExercise>): Pair<Int, Int>? {
        exercises.forEachIndexed { exIdx, ex ->
            ex.sets.forEachIndexed { setIdx, st ->
                if (!st.completed) return exIdx to setIdx
            }
        }
        return null
    }
}
