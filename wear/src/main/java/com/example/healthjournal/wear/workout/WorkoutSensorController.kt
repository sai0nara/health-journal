package com.example.healthjournal.wear.workout

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.ExerciseConfig
import androidx.health.services.client.data.ExerciseLapSummary
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.ExerciseUpdate
import com.example.healthjournal.core.domain.CoreWorkoutType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class SensorUpdatePayload(val heartRateBpm: Int?, val caloriesTotalKcal: Double?)

interface WorkoutSensorController {
    suspend fun start(
        workoutType: CoreWorkoutType,
        onStatus: (ExerciseSensorStatus) -> Unit,
        onReading: (SensorUpdatePayload) -> Unit
    )

    suspend fun stop()
}

class NoOpWorkoutSensorController : WorkoutSensorController {
    override suspend fun start(
        workoutType: CoreWorkoutType,
        onStatus: (ExerciseSensorStatus) -> Unit,
        onReading: (SensorUpdatePayload) -> Unit
    ) {
        onStatus(ExerciseSensorStatus.UNSUPPORTED)
    }

    override suspend fun stop() = Unit
}

/**
 * Optional Wear Health Services `ExerciseClient` adapter. Probes runtime `BODY_SENSORS` grant
 * and device `ExerciseCapabilities`; any denial or missing sensor degrades cleanly without
 * blocking workout execution (`FR-7`).
 */
class HealthServicesWorkoutSensorController(context: Context) : WorkoutSensorController {
    private val appContext = context.applicationContext
    private val exerciseClient by lazy { HealthServices.getClient(appContext).exerciseClient }
    private var activeCallback: ExerciseUpdateCallback? = null

    override suspend fun start(
        workoutType: CoreWorkoutType,
        onStatus: (ExerciseSensorStatus) -> Unit,
        onReading: (SensorUpdatePayload) -> Unit
    ) {
        val granted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.BODY_SENSORS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            onStatus(ExerciseSensorStatus.DISABLED_OR_DENIED)
            return
        }
        val mapped = workoutType.toExerciseType()
        val capabilities = withContext(Dispatchers.IO) {
            runCatching { exerciseClient.getCapabilitiesAsync().get() }.getOrNull()
        }
        if (capabilities == null || mapped !in capabilities.supportedExerciseTypes) {
            onStatus(ExerciseSensorStatus.UNSUPPORTED)
            return
        }
        val supportedTypes = capabilities.getExerciseTypeCapabilities(mapped).supportedDataTypes
        val requested = buildSet {
            if (DataType.HEART_RATE_BPM in supportedTypes) add(DataType.HEART_RATE_BPM)
            if (DataType.CALORIES_TOTAL in supportedTypes) add(DataType.CALORIES_TOTAL)
        }
        if (requested.isEmpty()) {
            onStatus(ExerciseSensorStatus.UNSUPPORTED)
            return
        }

        val callback = object : ExerciseUpdateCallback {
            override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
                val hr = update.latestMetrics.getData(DataType.HEART_RATE_BPM).lastOrNull()?.value?.toInt()
                val cal = update.latestMetrics.getData(DataType.CALORIES_TOTAL)?.total
                if (hr != null || cal != null) {
                    onReading(SensorUpdatePayload(hr, cal))
                }
            }

            override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit
            override fun onRegistered() = Unit
            override fun onRegistrationFailed(throwable: Throwable) {
                onStatus(ExerciseSensorStatus.UNSUPPORTED)
            }

            override fun onAvailabilityChanged(dataType: DataType<*, *>, availability: Availability) = Unit
        }
        activeCallback = callback
        val started = withContext(Dispatchers.IO) {
            runCatching {
                exerciseClient.setUpdateCallback(callback)
                val config = ExerciseConfig.builder(mapped)
                    .setDataTypes(requested)
                    .build()
                exerciseClient.startExerciseAsync(config).get()
                true
            }.getOrDefault(false)
        }
        onStatus(if (started) ExerciseSensorStatus.ACTIVE else ExerciseSensorStatus.UNSUPPORTED)
    }

    override suspend fun stop() {
        val cb = activeCallback
        activeCallback = null
        withContext(Dispatchers.IO) {
            if (cb != null) runCatching { exerciseClient.clearUpdateCallbackAsync(cb).get() }
            runCatching { exerciseClient.endExerciseAsync().get() }
        }
    }

    private fun CoreWorkoutType.toExerciseType(): ExerciseType = when (this) {
        CoreWorkoutType.RUN -> ExerciseType.RUNNING
        CoreWorkoutType.FITNESS -> ExerciseType.STRENGTH_TRAINING
        CoreWorkoutType.YOGA -> ExerciseType.YOGA
        CoreWorkoutType.HIIT -> ExerciseType.HIGH_INTENSITY_INTERVAL_TRAINING
        CoreWorkoutType.WALKING_HIKING -> ExerciseType.HIKING
        CoreWorkoutType.CYCLING -> ExerciseType.BIKING
        CoreWorkoutType.STRETCHING_MOBILITY -> ExerciseType.STRETCHING
        CoreWorkoutType.PILATES -> ExerciseType.PILATES
        CoreWorkoutType.SWIMMING -> ExerciseType.SWIMMING_POOL
        CoreWorkoutType.CALISTHENICS -> ExerciseType.CALISTHENICS
    }
}
