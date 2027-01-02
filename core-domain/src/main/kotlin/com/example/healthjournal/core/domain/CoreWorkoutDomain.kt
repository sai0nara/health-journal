package com.example.healthjournal.core.domain

import com.google.gson.annotations.SerializedName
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
    @SerializedName("exerciseId") val exerciseId: String,
    @SerializedName("exerciseName") val exerciseName: String? = null,
    @SerializedName("targetSets") val targetSets: Int,
    @SerializedName("defaultReps") val defaultReps: Int,
    @SerializedName("defaultWeightKg") val defaultWeightKg: Double,
    @SerializedName("restSeconds") val restSeconds: Int
)

/**
 * Field-compatible with `:app` `StrengthSet` Gson JSON for lossless `setMatrix` sync.
 */
data class CoreStrengthSet(
    @SerializedName("id") val id: String,
    @SerializedName("kg") val kg: Double,
    @SerializedName("reps") val reps: Int,
    @SerializedName("rpe") val rpe: Int? = null,
    @SerializedName("completed") val completed: Boolean = false
)

/**
 * Field-compatible with `:app` `StrengthExercise` Gson JSON for lossless `setMatrix` sync.
 */
data class CoreStrengthExercise(
    @SerializedName("id") val id: String,
    @SerializedName("name") val name: String,
    @SerializedName("sets") val sets: List<CoreStrengthSet> = emptyList(),
    @SerializedName("targetSets") val targetSets: Int? = null,
    @SerializedName("targetReps") val targetReps: Int? = null,
    @SerializedName("targetWeightKg") val targetWeightKg: Double? = null,
    @SerializedName("restSeconds") val restSeconds: Int? = null,
    @SerializedName("exerciseId") val exerciseId: String? = null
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

    fun workoutTypeLabel(rawType: String): String = when (rawType) {
        CoreWorkoutType.RUN.name -> "Run"
        CoreWorkoutType.FITNESS.name -> "Fitness"
        CoreWorkoutType.YOGA.name -> "Yoga"
        CoreWorkoutType.HIIT.name -> "HIIT"
        CoreWorkoutType.WALKING_HIKING.name -> "Walking / Hiking"
        CoreWorkoutType.CYCLING.name -> "Cycling"
        CoreWorkoutType.STRETCHING_MOBILITY.name -> "Stretching / Mobility"
        CoreWorkoutType.PILATES.name -> "Pilates"
        CoreWorkoutType.SWIMMING.name -> "Swimming"
        CoreWorkoutType.CALISTHENICS.name -> "Calisthenics"
        else -> rawType
    }

    /**
     * Formats a completed workout's linked `#Exercises` journal entry HTML body (`<br>`-joined,
     * HTML-escaped) with full phone parity: decimal duration & calories, warm-up outcome, routine
     * name, every exercise (falling back to planned targets when 0 sets were completed), per-set
     * dual-unit weights & reps, tonnage, and notes.
     */
    fun formatWorkoutJournalDescription(
        type: String,
        elapsedSeconds: Long,
        caloriesKcal: Double,
        routineName: String? = null,
        warmupName: String? = null,
        warmupDurationSeconds: Int? = null,
        warmupOutcome: String? = null,
        exercises: List<CoreStrengthExercise> = emptyList(),
        notes: String = ""
    ): String {
        val minutes = elapsedSeconds / 60.0
        val minutesText = if (minutes == minutes.toLong().toDouble()) {
            "${minutes.toLong()} min"
        } else {
            "%.1f min".format(java.util.Locale.US, minutes)
        }
        val caloriesText = if (caloriesKcal == caloriesKcal.toLong().toDouble()) {
            "${caloriesKcal.toLong()} kcal"
        } else {
            "%.1f kcal".format(java.util.Locale.US, caloriesKcal)
        }
        val lines = buildList {
            add("Workout: ${CoreJournalNoteFormatter.escapeHtml(workoutTypeLabel(type))}, $minutesText, $caloriesText")
            val safeWarmup = warmupName?.trim().orEmpty()
            val safeWarmupSec = warmupDurationSeconds ?: 0
            if (safeWarmup.isNotEmpty() && safeWarmupSec > 0) {
                val warmupMinText = if (safeWarmupSec % 60 == 0) {
                    "${safeWarmupSec / 60} min"
                } else {
                    "${CoreUnitConverter.formatDouble(safeWarmupSec / 60.0)} min"
                }
                val outcome = if (warmupOutcome == CoreWarmupOutcome.COMPLETED.name) "Completed" else "Skipped"
                add("Warm-up: ${CoreJournalNoteFormatter.escapeHtml(safeWarmup)} · $warmupMinText · $outcome")
            }
            val safeRoutine = routineName?.trim().orEmpty()
            if (safeRoutine.isNotEmpty()) {
                add(CoreJournalNoteFormatter.escapeHtml(safeRoutine))
            }
            for (exercise in exercises) {
                val plannedSets = (exercise.targetSets ?: exercise.sets.size).coerceAtLeast(1)
                val completed = exercise.sets.mapIndexedNotNull { index, set ->
                    if (set.completed) (index + 1) to set else null
                }
                val detail = if (completed.isNotEmpty()) {
                    val setsLabel = if (completed.size == plannedSets) {
                        "$plannedSets sets"
                    } else {
                        "${completed.size}/$plannedSets sets"
                    }
                    val breakdown = completed.joinToString(", ") { (setNumber, set) ->
                        "Set $setNumber ${formatWeightAndReps(set.kg, set.reps)}"
                    }
                    "$setsLabel · $breakdown"
                } else {
                    val fallbackKg = exercise.targetWeightKg ?: exercise.sets.firstOrNull()?.kg ?: 0.0
                    val fallbackReps = exercise.targetReps ?: exercise.sets.firstOrNull()?.reps ?: 0
                    val fallbackDetail = if (fallbackReps > 0) {
                        formatWeightAndReps(fallbackKg, fallbackReps)
                    } else {
                        "${CoreUnitConverter.formatDouble(fallbackKg)} kg (${CoreUnitConverter.formatDouble(CoreUnitConverter.kgToLbs(fallbackKg))} lb)"
                    }
                    "0/$plannedSets sets · $fallbackDetail"
                }
                add("${CoreJournalNoteFormatter.escapeHtml(exercise.name.trim())}: $detail")
            }
            val tonnageKg = calculateTonnageKg(exercises)
            if (tonnageKg > 0.0) {
                val tonKgText = CoreUnitConverter.formatDouble(tonnageKg)
                val tonLbText = CoreUnitConverter.formatDouble(CoreUnitConverter.kgToLbs(tonnageKg))
                add("Tonnage: $tonKgText kg ($tonLbText lb)")
            }
            val safeNotes = notes.trim()
            if (safeNotes.isNotEmpty()) {
                add(CoreJournalNoteFormatter.escapeHtml(safeNotes))
            }
        }
        return lines.joinToString("<br>")
    }

    private fun formatWeightAndReps(kg: Double, reps: Int): String = if (kg > 0.0) {
        val kgText = CoreUnitConverter.formatDouble(kg)
        val lbText = CoreUnitConverter.formatDouble(CoreUnitConverter.kgToLbs(kg))
        "$kgText kg ($lbText lb) × $reps"
    } else {
        "$reps reps"
    }
}
