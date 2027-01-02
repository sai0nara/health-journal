package com.example.healthjournal.wear.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.healthjournal.core.domain.CorePresetExercise
import com.example.healthjournal.core.domain.CoreWarmupOutcome
import com.example.healthjournal.core.domain.CoreWorkoutDomain
import com.example.healthjournal.wear.ui.components.LocalWearViewportOverride
import com.example.healthjournal.wear.ui.components.WearViewportSpec
import com.example.healthjournal.wear.ui.screens.WorkoutScreen
import com.example.healthjournal.wear.ui.theme.WearHealthJournalTheme
import com.example.healthjournal.wear.workout.ExerciseSensorStatus
import com.example.healthjournal.wear.workout.WorkoutRunnerIntent
import com.example.healthjournal.wear.workout.WorkoutRunnerStage
import com.example.healthjournal.wear.workout.WorkoutRunnerState
import com.example.healthjournal.wear.workout.WorkoutSummaryData
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WearWorkoutScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun picker_zeroPresets_showsEmptyMessageAndStandaloneTypes() {
        composeRule.setContent {
            CompositionLocalProvider(LocalWearViewportOverride provides WearViewportSpec(192f, 192f, isRound = true)) {
                WearHealthJournalTheme {
                    WorkoutScreen(state = WorkoutRunnerState(stage = WorkoutRunnerStage.PICKER), onIntent = {})
                }
            }
        }
        composeRule.onNodeWithTag("wear_workouts_empty_presets").assertIsDisplayed()
        composeRule.onNodeWithTag("wear_workout_type_run").assertIsDisplayed()
    }

    @Test
    fun workSet_sensorDenied_showsFallbackAndCompletesSet() {
        var completed = false
        val matrix = CoreWorkoutDomain.buildStrengthMatrixFromPreset(
            listOf(CorePresetExercise("sq", "Squat", targetSets = 2, defaultReps = 5, defaultWeightKg = 80.0, restSeconds = 60))
        ) { e, s -> "$e-$s" }
        composeRule.setContent {
            CompositionLocalProvider(LocalWearViewportOverride provides WearViewportSpec(200f, 240f, isRound = false)) {
                WearHealthJournalTheme {
                    WorkoutScreen(
                        state = WorkoutRunnerState(
                            stage = WorkoutRunnerStage.WORK_SET,
                            sessionId = "s1",
                            exercises = matrix,
                            editingWeightKg = 80.0,
                            editingReps = 5,
                            sensorStatus = ExerciseSensorStatus.DISABLED_OR_DENIED
                        ),
                        onIntent = { if (it is WorkoutRunnerIntent.CompleteCurrentSet) completed = true }
                    )
                }
            }
        }
        composeRule.onNodeWithTag("wear_workout_live_hr").assertIsDisplayed()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("wear_workout_complete_set"))
        composeRule.onNodeWithTag("wear_workout_complete_set").performClick()
        assertTrue(completed)
    }

    @Test
    fun ambientMode_rendersMonochromeTimerLayout() {
        composeRule.setContent {
            CompositionLocalProvider(LocalWearViewportOverride provides WearViewportSpec(227f, 227f, isRound = true)) {
                WearHealthJournalTheme {
                    WorkoutScreen(
                        state = WorkoutRunnerState(
                            stage = WorkoutRunnerStage.WORK_SET,
                            sessionId = "s1",
                            elapsedSeconds = 125L,
                            isAmbientMode = true
                        ),
                        onIntent = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("wear_workout_ambient_root").assertIsDisplayed()
    }

    @Test
    fun warmupAndRest_displayLiveHeartRate() {
        composeRule.setContent {
            CompositionLocalProvider(LocalWearViewportOverride provides WearViewportSpec(227f, 227f, isRound = true)) {
                WearHealthJournalTheme {
                    WorkoutScreen(
                        state = WorkoutRunnerState(
                            stage = WorkoutRunnerStage.WARMUP,
                            sessionId = "s-wu",
                            warmupName = "Mobility",
                            warmupRemainingSeconds = 60,
                            liveHeartRateBpm = 112
                        ),
                        onIntent = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("wear_workout_live_hr").assertIsDisplayed()
    }

    @Test
    fun restStage_displaysLiveHeartRate() {
        composeRule.setContent {
            CompositionLocalProvider(LocalWearViewportOverride provides WearViewportSpec(227f, 227f, isRound = true)) {
                WearHealthJournalTheme {
                    WorkoutScreen(
                        state = WorkoutRunnerState(
                            stage = WorkoutRunnerStage.REST,
                            sessionId = "s-rest",
                            restRemainingSeconds = 45,
                            liveHeartRateBpm = 138
                        ),
                        onIntent = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("wear_workout_live_hr").assertIsDisplayed()
    }

    @Test
    fun summaryStage_rendersRoutineLabelTonnageWarmupAndExercises() {
        val exercises = CoreWorkoutDomain.buildStrengthMatrixFromPreset(
            listOf(CorePresetExercise("sq", "Squat", targetSets = 2, defaultReps = 5, defaultWeightKg = 80.0, restSeconds = 60))
        ) { e, s -> "$e-$s" }.map { ex ->
            ex.copy(sets = ex.sets.mapIndexed { idx, st -> if (idx == 0) st.copy(completed = true) else st })
        }
        composeRule.setContent {
            CompositionLocalProvider(LocalWearViewportOverride provides WearViewportSpec(227f, 227f, isRound = true)) {
                WearHealthJournalTheme {
                    WorkoutScreen(
                        state = WorkoutRunnerState(
                            stage = WorkoutRunnerStage.SUMMARY,
                            summary = WorkoutSummaryData(
                                sessionId = "s-sum",
                                label = "Leg Day",
                                durationMinutes = 12,
                                completedSets = 1,
                                caloriesKcal = 120.0,
                                meanHeartRateBpm = 140,
                                elapsedSeconds = 725L,
                                totalPlannedSets = 2,
                                tonnageKg = 400.0,
                                warmupName = "Bicycle",
                                warmupDurationSeconds = 300,
                                warmupOutcome = CoreWarmupOutcome.COMPLETED,
                                exercises = exercises
                            )
                        ),
                        onIntent = {}
                    )
                }
            }
        }
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("wear_workout_summary_label"))
        composeRule.onNodeWithTag("wear_workout_summary_label").assertIsDisplayed()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("wear_workout_summary_stats"))
        composeRule.onNodeWithTag("wear_workout_summary_stats").assertIsDisplayed()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("wear_workout_summary_tonnage"))
        composeRule.onNodeWithTag("wear_workout_summary_tonnage").assertIsDisplayed()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("wear_workout_summary_warmup"))
        composeRule.onNodeWithTag("wear_workout_summary_warmup").assertIsDisplayed()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("wear_workout_summary_exercise_0"))
        composeRule.onNodeWithTag("wear_workout_summary_exercise_0").assertIsDisplayed()
    }
}
