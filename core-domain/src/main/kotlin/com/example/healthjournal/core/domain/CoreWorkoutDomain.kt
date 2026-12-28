package com.example.healthjournal.core.domain

import kotlin.math.roundToInt

enum class CoreWorkoutType(val met: Double) {
    RUN(9.8),
    FITNESS(6.0),
    YOGA(3.0),
    HIIT(8.0),
    WALKING_HIKING(5.0),
    CYCLING(7.5),
    STRETCHING_MOBILITY(2.5),
    PILATES(3.0),
    SWIMMING(8.0),
    CALISTHENICS(8.0)
}

enum class CoreWarmupOutcome {
    COMPLETED,
    SKIPPED
}

data class CorePresetExercise(
    val exerciseId: String,
    val exerciseName: String? = null,
    val targetSets: Int,
    val defaultReps: Int,
    val defaultWeightKg: Double,
    val restSeconds: Int
)

/**
 * Field-compatible with `:app` `StrengthSet` Gson JSON for lossless `setMatrix` sync.
 */
data class CoreStrengthSet(
    val id: String,
    val kg: Double,
    val reps: Int,
    val rpe: Int? = null,
    val completed: Boolean = false
)

/**
 * Field-compatible with `:app` `StrengthExercise` Gson JSON for lossless `setMatrix` sync.
 */
data class CoreStrengthExercise(
    val id: String,
    val name: String,
    val sets: List<CoreStrengthSet> = emptyList(),
    val targetSets: Int? = null,
    val targetReps: Int? = null,
    val targetWeightKg: Double? = null,
    val restSeconds: Int? = null,
    val exerciseId: String? = null
)

/** Shared workout calorie estimation, set matrix builder, tonnage, deterministic IDs, and formatting. */
object CoreWorkoutDomain {
    const val DEFAULT_WEIGHT_KG = 70.0

    fun estimateCalories(
        met: Double,
        durationMinutes: Double,
        weightKg: Double = DEFAULT_WEIGHT_KG
    ): Double = met * weightKg * (durationMinutes / 60.0)

    fun estimateCalories(
        type: CoreWorkoutType,
        durationMinutes: Double,
        weightKg: Double = DEFAULT_WEIGHT_KG
    ): Double = estimateCalories(type.met, durationMinutes, weightKg)

    fun resolveCalories(
        type: CoreWorkoutType,
        durationMinutes: Double,
        weightKg: Double = DEFAULT_WEIGHT_KG,
        measuredCalories: Double?
    ): Double = if (measuredCalories != null && measuredCalories > 0.0) {
        measuredCalories
    } else {
        estimateCalories(type, durationMinutes, weightKg)
    }

    fun calculateTonnageKg(exercises: List<CoreStrengthExercise>): Double =
        exercises.sumOf { ex ->
            ex.sets.filter { it.completed }.sumOf { it.kg * it.reps }
        }

    fun buildStrengthMatrixFromPreset(
        presetExercises: List<CorePresetExercise>,
        setIdProvider: (exerciseIndex: Int, setIndex: Int) -> String
    ): List<CoreStrengthExercise> = presetExercises.mapIndexed { exIdx, preset ->
        val count = preset.targetSets.coerceAtLeast(1)
        val sets = (0 until count).map { setIdx ->
            CoreStrengthSet(
                id = setIdProvider(exIdx, setIdx),
                kg = preset.defaultWeightKg,
                reps = preset.defaultReps.coerceAtLeast(1),
                completed = false
            )
        }
        CoreStrengthExercise(
            id = "ex_$exIdx",
            name = preset.exerciseName?.takeIf { it.isNotBlank() } ?: preset.exerciseId,
            sets = sets,
            targetSets = count,
            targetReps = preset.defaultReps.coerceAtLeast(1),
            targetWeightKg = preset.defaultWeightKg,
            restSeconds = preset.restSeconds.coerceAtLeast(0),
            exerciseId = preset.exerciseId
        )
    }

    fun linkedJournalEntryId(sessionId: String): String = "workout_entry_$sessionId"

    fun healthConnectClientRecordId(sessionId: String): String = "hj_workout_$sessionId"

    fun formatSummaryLine(durationMinutes: Int, calories: Double): String =
        "$durationMinutes min · ${calories.roundToInt()} kcal"
}
