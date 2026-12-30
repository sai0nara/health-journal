package com.example.healthjournal.wear.navigation

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.example.healthjournal.wear.R
import com.example.healthjournal.wear.data.CaptureWriteResult
import com.example.healthjournal.wear.ui.screens.HydrationScreen
import com.example.healthjournal.wear.ui.screens.JournalNoteScreen
import com.example.healthjournal.wear.ui.screens.VitalEntryScreen
import com.example.healthjournal.wear.ui.screens.WatchHomeScreen
import com.example.healthjournal.wear.ui.screens.WearAboutScreen
import com.example.healthjournal.wear.ui.screens.WorkoutScreen
import com.example.healthjournal.wear.viewmodel.HydrationViewModel
import com.example.healthjournal.wear.viewmodel.JournalNoteViewModel
import com.example.healthjournal.wear.viewmodel.VitalEntryViewModel
import com.example.healthjournal.wear.viewmodel.WatchHomeViewModel
import com.example.healthjournal.wear.viewmodel.WorkoutViewModel
import com.example.healthjournal.wear.workout.ExerciseSensorStatus
import com.example.healthjournal.wear.workout.WorkoutRunnerIntent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object WearRoutes {
    const val EXTRA_START_DESTINATION = "wear_start_destination"
    const val HOME = "home"
    const val WATER = "water"
    const val VITALS = "vitals"
    const val NOTE = "note"
    const val WORKOUTS = "workouts"
    const val ABOUT = "about"
}

@Composable
fun WearAppNavHost(
    startDestination: String,
    homeViewModel: WatchHomeViewModel,
    hydrationViewModel: HydrationViewModel,
    vitalEntryViewModel: VitalEntryViewModel,
    journalNoteViewModel: JournalNoteViewModel,
    workoutViewModel: WorkoutViewModel,
    onRequestBodySensors: () -> Unit = {},
    onCloseApp: () -> Unit = {}
) {
    val navController = rememberSwipeDismissableNavController()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val vitalSavedMsg = stringResource(R.string.wear_vital_saved)
    val noteSavedMsg = stringResource(R.string.wear_note_saved)

    LaunchedEffect(Unit) {
        launch { homeViewModel.observeState() }
        launch { hydrationViewModel.observeState() }
        launch { workoutViewModel.observePresets() }
        launch { workoutViewModel.loadInitialState() }
        homeViewModel.refreshOnce()
    }

    val popOrNavigateHome: () -> Unit = {
        if (!navController.popBackStack()) {
            navController.navigate(WearRoutes.HOME) {
                popUpTo(startDestination) { inclusive = true }
            }
        }
    }

    SwipeDismissableNavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        composable(WearRoutes.HOME) {
            val state by homeViewModel.uiState.collectAsState()
            WatchHomeScreen(
                state = state,
                onOpenWorkouts = { navController.navigate(WearRoutes.WORKOUTS) },
                onOpenWater = { navController.navigate(WearRoutes.WATER) },
                onOpenVitals = { navController.navigate(WearRoutes.VITALS) },
                onOpenNote = { navController.navigate(WearRoutes.NOTE) },
                onRetrySync = { scope.launch { homeViewModel.onRetrySync() } },
                onOpenAbout = { navController.navigate(WearRoutes.ABOUT) }
            )
        }
        composable(WearRoutes.ABOUT) {
            WearAboutScreen(onClose = { popOrNavigateHome() })
        }
        composable(WearRoutes.WATER) {
            val state by hydrationViewModel.uiState.collectAsState()
            HydrationScreen(
                state = state,
                onAddPreset = { scope.launch { hydrationViewModel.addPreset() } },
                onOpenCustom = { hydrationViewModel.openCustomPicker() },
                onCloseCustom = { hydrationViewModel.closeCustomPicker() },
                onStepCustom = { delta -> hydrationViewModel.stepCustomAmount(delta) },
                onSaveCustom = { scope.launch { hydrationViewModel.saveCustomAmount() } },
                onUndoLast = { scope.launch { hydrationViewModel.undoLast() } }
            )
        }
        composable(WearRoutes.VITALS) {
            val state by vitalEntryViewModel.uiState.collectAsState()
            VitalEntryScreen(
                state = state,
                onSelectCategory = { cat -> scope.launch { vitalEntryViewModel.selectCategory(cat) } },
                onStepValue = { dir -> vitalEntryViewModel.stepActiveValue(dir) },
                onToggleStepSize = { vitalEntryViewModel.toggleStepSize() },
                onToggleLogHr = { enabled -> vitalEntryViewModel.toggleLogHeartRateWithBp(enabled) },
                onNextBpStep = { vitalEntryViewModel.nextBpStep() },
                onSave = {
                    scope.launch {
                        if (vitalEntryViewModel.save() is CaptureWriteResult.Success) {
                            Toast.makeText(context, vitalSavedMsg, Toast.LENGTH_SHORT).show()
                            vitalEntryViewModel.clearCategory()
                            popOrNavigateHome()
                        }
                    }
                },
                onCancel = {
                    if (state.selectedCategory != null) {
                        vitalEntryViewModel.clearCategory()
                    } else if (!navController.popBackStack()) {
                        onCloseApp()
                    }
                }
            )
        }
        composable(WearRoutes.NOTE) {
            val state by journalNoteViewModel.uiState.collectAsState()
            JournalNoteScreen(
                state = state,
                onTextCaptured = { text -> journalNoteViewModel.onTextCaptured(text) },
                onInputUnavailable = { journalNoteViewModel.onInputUnavailable() },
                onToggleTag = { tag -> journalNoteViewModel.toggleTag(tag) },
                onSave = {
                    scope.launch {
                        if (journalNoteViewModel.save() is CaptureWriteResult.Success) {
                            Toast.makeText(context, noteSavedMsg, Toast.LENGTH_SHORT).show()
                            journalNoteViewModel.backToInput()
                            popOrNavigateHome()
                        }
                    }
                },
                onOpenKeyboard = { journalNoteViewModel.openKeyboardEditor() },
                onKeyboardDraftChanged = { text -> journalNoteViewModel.onKeyboardDraftChanged(text) },
                onConfirmKeyboard = { journalNoteViewModel.confirmKeyboardDraft() },
                onCancelInput = { journalNoteViewModel.cancelNoteInput() }
            )
        }
        composable(WearRoutes.WORKOUTS) {
            val state by workoutViewModel.uiState.collectAsState()
            var autoPromptedSessionId by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(Unit) {
                if (state.availablePresets.isEmpty()) {
                    homeViewModel.refreshOnce()
                }
            }
            LaunchedEffect(state.sessionId, state.sensorStatus, state.isSessionUnfinished) {
                val activeId = state.sessionId
                if (state.isSessionUnfinished &&
                    activeId != null &&
                    state.sensorStatus == ExerciseSensorStatus.DISABLED_OR_DENIED &&
                    autoPromptedSessionId != activeId
                ) {
                    autoPromptedSessionId = activeId
                    onRequestBodySensors()
                }
            }
            LaunchedEffect(state.isSessionUnfinished, state.isPaused) {
                while (state.isSessionUnfinished && !state.isPaused) {
                    delay(1_000L)
                    workoutViewModel.dispatch(WorkoutRunnerIntent.TickSecond)
                }
            }
            WorkoutScreen(
                state = state,
                onIntent = { intent -> scope.launch { workoutViewModel.dispatch(intent) } },
                onRequestBodySensors = onRequestBodySensors
            )
        }
    }
}
