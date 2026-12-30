package com.example.healthjournal.wear

import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import com.example.healthjournal.wear.data.RoomWearCaptureStore
import com.example.healthjournal.wear.data.WearCaptureRepository
import com.example.healthjournal.wear.data.local.WearDatabase
import com.example.healthjournal.wear.navigation.WearAppNavHost
import com.example.healthjournal.wear.navigation.WearRoutes
import com.example.healthjournal.wear.surfaces.AndroidWearSurfaceRefreshDispatcher
import com.example.healthjournal.wear.sync.OutboundMutationQueue
import com.example.healthjournal.wear.sync.PlayServicesWearDataLayerClient
import com.example.healthjournal.wear.sync.RoomWearQueuePersistence
import com.example.healthjournal.wear.sync.WearSyncEngine
import com.example.healthjournal.wear.sync.WearSyncRetryWorker
import com.example.healthjournal.wear.ui.theme.WearHealthJournalTheme
import com.example.healthjournal.wear.viewmodel.HydrationViewModel
import com.example.healthjournal.wear.viewmodel.JournalNoteViewModel
import com.example.healthjournal.wear.viewmodel.VitalEntryViewModel
import com.example.healthjournal.wear.viewmodel.WatchHomeViewModel
import com.example.healthjournal.wear.viewmodel.WorkoutViewModel
import com.example.healthjournal.wear.workout.AndroidWorkoutOngoingController
import com.example.healthjournal.wear.workout.HealthServicesWorkoutSensorController
import com.example.healthjournal.wear.workout.WearWorkoutRepository
import com.example.healthjournal.wear.workout.WorkoutRunnerIntent
import com.example.healthjournal.wear.workout.WorkoutSensorPolicy
import com.example.healthjournal.wear.workout.RoomWearWorkoutStore
import kotlinx.coroutines.launch

class WearMainActivity : ComponentActivity() {
    private lateinit var homeViewModel: WatchHomeViewModel
    private lateinit var workoutViewModel: WorkoutViewModel

    override fun onResume() {
        super.onResume()
        if (::homeViewModel.isInitialized) {
            lifecycleScope.launch {
                homeViewModel.refreshOnce()
                AndroidWearSurfaceRefreshDispatcher(applicationContext).requestRefresh()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        @Suppress("DEPRECATION")
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_BODY_SENSORS &&
            grantResults.any { it == PackageManager.PERMISSION_GRANTED }
        ) {
            lifecycleScope.launch { workoutViewModel.startSensorsForActiveSession() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = WearDatabase.getDatabase(applicationContext)
        val queue = OutboundMutationQueue(RoomWearQueuePersistence(db))
        val client = PlayServicesWearDataLayerClient(applicationContext)
        val syncEngine = WearSyncEngine(
            queue = queue,
            client = client,
            _connectionState = WearSyncEngine.processConnectionState
        )
        val surfaceRefresher = AndroidWearSurfaceRefreshDispatcher(applicationContext)
        val commitTrigger: suspend () -> Unit = {
            surfaceRefresher.requestRefresh()
            WearSyncRetryWorker.enqueue(applicationContext)
        }

        val repository = WearCaptureRepository(
            store = RoomWearCaptureStore(db),
            queue = queue,
            onLocalMutationCommitted = commitTrigger
        )
        val workoutRepository = WearWorkoutRepository(
            store = RoomWearWorkoutStore(db),
            queue = queue,
            onLocalMutationCommitted = commitTrigger
        )

        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
        }

        homeViewModel = WatchHomeViewModel(repository, syncEngine)
        val hydrationViewModel = HydrationViewModel(repository)
        val vitalEntryViewModel = VitalEntryViewModel(repository)
        val journalNoteViewModel = JournalNoteViewModel(repository)
        workoutViewModel = WorkoutViewModel(
            repository = workoutRepository,
            sensorController = HealthServicesWorkoutSensorController(applicationContext),
            ongoingController = AndroidWorkoutOngoingController(applicationContext),
            onTimerZeroHaptic = {
                vibrator?.vibrate(VibrationEffect.createOneShot(180L, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        )

        val startRoute = intent?.getStringExtra(WearRoutes.EXTRA_START_DESTINATION)
            ?.takeIf { it in setOf(WearRoutes.HOME, WearRoutes.WATER, WearRoutes.VITALS, WearRoutes.NOTE, WearRoutes.WORKOUTS) }
            ?: WearRoutes.HOME

        setContent {
            WearHealthJournalTheme {
                WearAppNavHost(
                    startDestination = startRoute,
                    homeViewModel = homeViewModel,
                    hydrationViewModel = hydrationViewModel,
                    vitalEntryViewModel = vitalEntryViewModel,
                    journalNoteViewModel = journalNoteViewModel,
                    workoutViewModel = workoutViewModel,
                    onRequestBodySensors = {
                        requestPermissions(
                            WorkoutSensorPolicy.permissionsToRequest(Build.VERSION.SDK_INT),
                            REQ_BODY_SENSORS
                        )
                    },
                    onCloseApp = { finish() }
                )
            }
        }
    }

    companion object {
        private const val REQ_BODY_SENSORS = 4102
    }
}
