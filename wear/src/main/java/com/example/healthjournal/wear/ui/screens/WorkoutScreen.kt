package com.example.healthjournal.wear.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.healthjournal.core.domain.CoreUnitConverter
import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.domain.CoreWarmupOutcome
import com.example.healthjournal.core.domain.CoreWorkoutType
import com.example.healthjournal.wear.R
import com.example.healthjournal.wear.ui.components.WearActionChip
import com.example.healthjournal.wear.ui.components.WearAdaptiveList
import com.example.healthjournal.wear.ui.components.WearPrimaryButton
import com.example.healthjournal.wear.ui.components.WearStepperButton
import com.example.healthjournal.wear.ui.theme.WearColors
import com.example.healthjournal.wear.workout.ExerciseSensorStatus
import com.example.healthjournal.wear.workout.WorkoutRunnerIntent
import com.example.healthjournal.wear.workout.WorkoutRunnerStage
import com.example.healthjournal.wear.workout.WorkoutRunnerState
import kotlin.math.roundToInt

@Composable
fun WorkoutScreen(
    state: WorkoutRunnerState,
    onIntent: (WorkoutRunnerIntent) -> Unit,
    onRequestBodySensors: () -> Unit = {}
) {
    // Low-bit monochrome OLED ambient layout: pure black background, white text only, zero animations/buttons.
    if (state.isAmbientMode && state.isSessionUnfinished) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .testTag("wear_workout_ambient_root"),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BasicText(
                    text = formatClock(state.elapsedSeconds),
                    style = TextStyle(color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                )
                val hrLabel = state.liveHeartRateBpm?.toString() ?: "—"
                val hrText = stringResource(R.string.wear_workout_hr_label, hrLabel)
                val detail = if (state.currentExercise != null) {
                    "${state.currentSetNumber}/${state.totalSetsForCurrentExercise} · $hrText"
                } else {
                    hrText
                }
                BasicText(
                    text = detail,
                    style = TextStyle(color = Color.White, fontSize = 14.sp)
                )
            }
        }
        return
    }

    WearAdaptiveList(
        onRotaryStep = if (state.stage == WorkoutRunnerStage.WORK_SET && state.currentExercise != null) {
            { steps -> onIntent(WorkoutRunnerIntent.StepWeight(steps)) }
        } else {
            null
        }
    ) {
        when (state.stage) {
            WorkoutRunnerStage.PICKER -> {
                item {
                    BasicText(
                        text = stringResource(R.string.wear_workouts_title),
                        style = TextStyle(color = WearColors.Workouts, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    )
                }
                if (state.availablePresets.isEmpty()) {
                    item {
                        BasicText(
                            text = stringResource(R.string.wear_workouts_no_routines),
                            style = TextStyle(color = WearColors.TextSecondary, fontSize = 11.sp, textAlign = TextAlign.Center),
                            modifier = Modifier.testTag("wear_workouts_empty_presets")
                        )
                    }
                } else {
                    state.availablePresets.forEach { preset ->
                        item {
                            WearActionChip(
                                label = preset.name,
                                accentColor = WearColors.Workouts,
                                onClick = { onIntent(WorkoutRunnerIntent.SelectPreset(preset)) },
                                testTagValue = "wear_workout_preset_${preset.id}"
                            )
                        }
                    }
                }
                CoreWorkoutType.entries.forEach { type ->
                    item {
                        WearActionChip(
                            label = stringResource(type.labelResId()),
                            accentColor = WearColors.TextPrimary,
                            onClick = { onIntent(WorkoutRunnerIntent.SelectStandalone(type)) },
                            testTagValue = "wear_workout_type_${type.name.lowercase()}"
                        )
                    }
                }
            }

            WorkoutRunnerStage.EXISTING_UNFINISHED_PROMPT -> {
                item {
                    BasicText(
                        text = stringResource(R.string.wear_workout_existing_title),
                        style = TextStyle(color = WearColors.Vitals, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    )
                }
                item {
                    WearPrimaryButton(
                        label = stringResource(R.string.wear_workout_resume_existing),
                        containerColor = WearColors.Workouts,
                        onClick = { onIntent(WorkoutRunnerIntent.ResumeExisting) },
                        testTagValue = "wear_workout_resume_existing"
                    )
                }
                item {
                    WearActionChip(
                        label = stringResource(R.string.wear_workout_discard_existing),
                        accentColor = WearColors.Error,
                        onClick = { onIntent(WorkoutRunnerIntent.DiscardExistingAndStart) },
                        testTagValue = "wear_workout_discard_existing"
                    )
                }
            }

            WorkoutRunnerStage.WARMUP -> {
                val hrValue = state.liveHeartRateBpm?.toString() ?: "—"
                item {
                    BasicText(
                        text = state.warmupName ?: stringResource(R.string.wear_workouts_title),
                        style = TextStyle(color = WearColors.Workouts, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    )
                }
                item {
                    BasicText(
                        text = stringResource(R.string.wear_workout_hr_label, hrValue),
                        style = TextStyle(color = WearColors.Vitals, fontSize = 11.sp),
                        modifier = Modifier.testTag("wear_workout_live_hr")
                    )
                }
                if (state.sensorStatus == ExerciseSensorStatus.DISABLED_OR_DENIED) {
                    item {
                        WearActionChip(
                            label = stringResource(R.string.wear_workout_enable_sensors),
                            accentColor = WearColors.TextSecondary,
                            onClick = onRequestBodySensors,
                            testTagValue = "wear_workout_enable_sensors"
                        )
                    }
                }
                item {
                    BasicText(
                        text = formatClock(state.warmupRemainingSeconds.toLong()),
                        style = TextStyle(color = WearColors.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold),
                        modifier = Modifier.testTag("wear_workout_warmup_timer")
                    )
                }
                item {
                    WearPrimaryButton(
                        label = stringResource(R.string.wear_workout_skip_warmup),
                        containerColor = WearColors.Workouts,
                        onClick = { onIntent(WorkoutRunnerIntent.SkipWarmup) },
                        testTagValue = "wear_workout_skip_warmup"
                    )
                }
                item {
                    WearActionChip(
                        label = stringResource(if (state.isPaused) R.string.wear_workout_resume else R.string.wear_workout_pause),
                        accentColor = WearColors.TextSecondary,
                        onClick = { onIntent(WorkoutRunnerIntent.TogglePause) }
                    )
                }
            }

            WorkoutRunnerStage.WORK_SET -> {
                val hrValue = state.liveHeartRateBpm?.toString() ?: "—"
                item {
                    BasicText(
                        text = stringResource(R.string.wear_workout_hr_label, hrValue),
                        style = TextStyle(color = WearColors.Vitals, fontSize = 11.sp),
                        modifier = Modifier.testTag("wear_workout_live_hr")
                    )
                }
                if (state.sensorStatus == ExerciseSensorStatus.DISABLED_OR_DENIED) {
                    item {
                        WearActionChip(
                            label = stringResource(R.string.wear_workout_enable_sensors),
                            accentColor = WearColors.TextSecondary,
                            onClick = onRequestBodySensors,
                            testTagValue = "wear_workout_enable_sensors"
                        )
                    }
                }
                val ex = state.currentExercise
                if (ex != null) {
                    item {
                        BasicText(
                            text = "${ex.name} · ${stringResource(R.string.wear_workout_set_header, state.currentSetNumber, state.totalSetsForCurrentExercise)}",
                            style = TextStyle(color = WearColors.Workouts, fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
                            modifier = Modifier.testTag("wear_workout_set_header")
                        )
                    }
                    val weightText = if (state.unitSystem == CoreUnitSystem.IMPERIAL) {
                        "${CoreUnitConverter.formatDouble(CoreUnitConverter.kgToLbs(state.editingWeightKg))} lb"
                    } else {
                        "${CoreUnitConverter.formatDouble(state.editingWeightKg)} kg"
                    }
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            WearStepperButton("−", stringResource(R.string.wear_workout_weight_dec_cd), { onIntent(WorkoutRunnerIntent.StepWeight(-1)) })
                            BasicText(weightText, style = TextStyle(color = WearColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold))
                            WearStepperButton("+", stringResource(R.string.wear_workout_weight_inc_cd), { onIntent(WorkoutRunnerIntent.StepWeight(1)) })
                        }
                    }
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            WearStepperButton("−", stringResource(R.string.wear_workout_reps_dec_cd), { onIntent(WorkoutRunnerIntent.StepReps(-1)) })
                            BasicText(
                                stringResource(R.string.wear_workout_reps_value, state.editingReps),
                                style = TextStyle(color = WearColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            )
                            WearStepperButton("+", stringResource(R.string.wear_workout_reps_inc_cd), { onIntent(WorkoutRunnerIntent.StepReps(1)) })
                        }
                    }
                    item {
                        WearPrimaryButton(
                            label = stringResource(R.string.wear_workout_complete_set),
                            containerColor = WearColors.Workouts,
                            onClick = { onIntent(WorkoutRunnerIntent.CompleteCurrentSet) },
                            testTagValue = "wear_workout_complete_set"
                        )
                    }
                } else {
                    item {
                        BasicText(
                            text = formatClock(state.elapsedSeconds),
                            style = TextStyle(color = WearColors.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold),
                            modifier = Modifier.testTag("wear_workout_elapsed")
                        )
                    }
                }
                item {
                    WearActionChip(
                        label = stringResource(if (state.isPaused) R.string.wear_workout_resume else R.string.wear_workout_pause),
                        accentColor = WearColors.TextSecondary,
                        onClick = { onIntent(WorkoutRunnerIntent.TogglePause) }
                    )
                }
                if (state.errorMessageKey != null) {
                    item {
                        val errRes = when (state.errorMessageKey) {
                            "queue_full" -> R.string.wear_status_queue_full
                            else -> R.string.wear_vital_err_range
                        }
                        BasicText(
                            text = stringResource(errRes),
                            style = TextStyle(color = WearColors.Error, fontSize = 11.sp, textAlign = TextAlign.Center),
                            modifier = Modifier.testTag("wear_workout_error")
                        )
                    }
                }
                item {
                    WearActionChip(
                        label = stringResource(R.string.wear_workout_finish),
                        accentColor = WearColors.Workouts,
                        onClick = { onIntent(WorkoutRunnerIntent.FinishWorkout) },
                        testTagValue = "wear_workout_finish"
                    )
                }
                item {
                    WearActionChip(
                        label = stringResource(R.string.wear_workout_discard),
                        accentColor = WearColors.Error,
                        onClick = { onIntent(WorkoutRunnerIntent.DiscardActive) },
                        testTagValue = "wear_workout_discard"
                    )
                }
            }

            WorkoutRunnerStage.REST -> {
                val hrValue = state.liveHeartRateBpm?.toString() ?: "—"
                item {
                    BasicText(
                        text = stringResource(R.string.wear_workout_rest_title),
                        style = TextStyle(color = WearColors.Water, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    )
                }
                item {
                    BasicText(
                        text = stringResource(R.string.wear_workout_hr_label, hrValue),
                        style = TextStyle(color = WearColors.Vitals, fontSize = 11.sp),
                        modifier = Modifier.testTag("wear_workout_live_hr")
                    )
                }
                if (state.sensorStatus == ExerciseSensorStatus.DISABLED_OR_DENIED) {
                    item {
                        WearActionChip(
                            label = stringResource(R.string.wear_workout_enable_sensors),
                            accentColor = WearColors.TextSecondary,
                            onClick = onRequestBodySensors,
                            testTagValue = "wear_workout_enable_sensors"
                        )
                    }
                }
                item {
                    BasicText(
                        text = formatClock(state.restRemainingSeconds.toLong()),
                        style = TextStyle(color = WearColors.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold),
                        modifier = Modifier.testTag("wear_workout_rest_timer")
                    )
                }
                item {
                    WearActionChip(
                        label = stringResource(R.string.wear_workout_rest_plus15),
                        accentColor = WearColors.Water,
                        onClick = { onIntent(WorkoutRunnerIntent.AddRest15Seconds) },
                        testTagValue = "wear_workout_rest_plus15"
                    )
                }
                item {
                    WearPrimaryButton(
                        label = stringResource(R.string.wear_workout_skip_rest),
                        containerColor = WearColors.Workouts,
                        onClick = { onIntent(WorkoutRunnerIntent.SkipRest) },
                        testTagValue = "wear_workout_skip_rest"
                    )
                }
            }

            WorkoutRunnerStage.SUMMARY -> {
                val sum = state.summary
                item {
                    BasicText(
                        text = stringResource(R.string.wear_workout_summary_title),
                        style = TextStyle(color = WearColors.Workouts, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    )
                }
                if (sum != null) {
                    item {
                        BasicText(
                            text = sum.label,
                            style = TextStyle(color = WearColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
                            modifier = Modifier.testTag("wear_workout_summary_label")
                        )
                    }
                    item {
                        val clock = formatClock(sum.elapsedSeconds)
                        val statsText = if (sum.totalPlannedSets > 0) {
                            "$clock · ${sum.completedSets}/${sum.totalPlannedSets} · ${sum.caloriesKcal.roundToInt()} kcal"
                        } else {
                            "$clock · ${sum.caloriesKcal.roundToInt()} kcal"
                        }
                        BasicText(
                            text = statsText,
                            style = TextStyle(color = WearColors.TextPrimary, fontSize = 12.sp, textAlign = TextAlign.Center),
                            modifier = Modifier.testTag("wear_workout_summary_stats")
                        )
                    }
                    if (sum.meanHeartRateBpm != null) {
                        item {
                            BasicText(
                                text = stringResource(R.string.wear_workout_summary_avg_hr, sum.meanHeartRateBpm),
                                style = TextStyle(color = WearColors.Vitals, fontSize = 12.sp)
                            )
                        }
                    }
                    if (sum.tonnageKg > 0.0) {
                        item {
                            val tonnageText = if (state.unitSystem == CoreUnitSystem.IMPERIAL) {
                                stringResource(
                                    R.string.wear_workout_summary_tonnage_imperial,
                                    CoreUnitConverter.formatDouble(CoreUnitConverter.kgToLbs(sum.tonnageKg))
                                )
                            } else {
                                stringResource(
                                    R.string.wear_workout_summary_tonnage_metric,
                                    CoreUnitConverter.formatDouble(sum.tonnageKg)
                                )
                            }
                            BasicText(
                                text = tonnageText,
                                style = TextStyle(color = WearColors.TextSecondary, fontSize = 11.sp, textAlign = TextAlign.Center),
                                modifier = Modifier.testTag("wear_workout_summary_tonnage")
                            )
                        }
                    }
                    if (!sum.warmupName.isNullOrBlank() && sum.warmupDurationSeconds > 0) {
                        item {
                            val warmupRes = if (sum.warmupOutcome == CoreWarmupOutcome.COMPLETED) {
                                R.string.wear_workout_summary_warmup_completed
                            } else {
                                R.string.wear_workout_summary_warmup_skipped
                            }
                            BasicText(
                                text = stringResource(warmupRes, sum.warmupName),
                                style = TextStyle(color = WearColors.TextSecondary, fontSize = 11.sp, textAlign = TextAlign.Center),
                                modifier = Modifier.testTag("wear_workout_summary_warmup")
                            )
                        }
                    }
                    sum.exercises.forEachIndexed { index, exercise ->
                        item {
                            val planned = (exercise.targetSets ?: exercise.sets.size).coerceAtLeast(1)
                            val completed = exercise.sets.mapIndexedNotNull { sIdx, set ->
                                if (set.completed) (sIdx + 1) to set else null
                            }
                            val formatWeight = { kg: Double, reps: Int ->
                                if (kg > 0.0) {
                                    val w = if (state.unitSystem == CoreUnitSystem.IMPERIAL) {
                                        "${CoreUnitConverter.formatDouble(CoreUnitConverter.kgToLbs(kg))} lb"
                                    } else {
                                        "${CoreUnitConverter.formatDouble(kg)} kg"
                                    }
                                    "$w × $reps"
                                } else {
                                    "$reps reps"
                                }
                            }
                            val detail = if (completed.isNotEmpty()) {
                                completed.joinToString(", ") { (num, set) -> "S$num ${formatWeight(set.kg, set.reps)}" }
                            } else {
                                val fallbackKg = exercise.targetWeightKg ?: exercise.sets.firstOrNull()?.kg ?: 0.0
                                val fallbackReps = exercise.targetReps ?: exercise.sets.firstOrNull()?.reps ?: 0
                                if (fallbackReps > 0) formatWeight(fallbackKg, fallbackReps) else ""
                            }
                            val line = buildString {
                                append("${exercise.name}: ${completed.size}/$planned")
                                if (detail.isNotEmpty()) append(" · $detail")
                            }
                            BasicText(
                                text = line,
                                style = TextStyle(color = WearColors.TextPrimary, fontSize = 11.sp, textAlign = TextAlign.Center),
                                modifier = Modifier.testTag("wear_workout_summary_exercise_$index")
                            )
                        }
                    }
                }
                item {
                    WearPrimaryButton(
                        label = stringResource(R.string.wear_workout_done),
                        containerColor = WearColors.Workouts,
                        onClick = { onIntent(WorkoutRunnerIntent.CloseSummary) },
                        testTagValue = "wear_workout_done"
                    )
                }
            }
        }
    }
}

private fun formatClock(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val mins = safe / 60L
    val secs = safe % 60L
    return "%02d:%02d".format(mins, secs)
}

@StringRes
private fun CoreWorkoutType.labelResId(): Int = when (this) {
    CoreWorkoutType.RUN -> R.string.wear_workout_type_run
    CoreWorkoutType.FITNESS -> R.string.wear_workout_type_fitness
    CoreWorkoutType.YOGA -> R.string.wear_workout_type_yoga
    CoreWorkoutType.HIIT -> R.string.wear_workout_type_hiit
    CoreWorkoutType.WALKING_HIKING -> R.string.wear_workout_type_walking_hiking
    CoreWorkoutType.CYCLING -> R.string.wear_workout_type_cycling
    CoreWorkoutType.STRETCHING_MOBILITY -> R.string.wear_workout_type_stretching_mobility
    CoreWorkoutType.PILATES -> R.string.wear_workout_type_pilates
    CoreWorkoutType.SWIMMING -> R.string.wear_workout_type_swimming
    CoreWorkoutType.CALISTHENICS -> R.string.wear_workout_type_calisthenics
}
