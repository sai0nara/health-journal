package com.example.healthjournal.wear.workout

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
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
import kotlin.math.roundToInt

data class SensorUpdatePayload(val heartRateBpm: Int?, val caloriesTotalKcal: Double?)

/**
 * Pure, JVM-testable permission and data-type selection policy for vendor-neutral Wear OS 3.0+
 * heart-rate sensing (handles both `BODY_SENSORS` on API 30–35 and `READ_HEART_RATE` on API 36+).
 */
object WorkoutSensorPolicy {
    const val PERMISSION_READ_HEART_RATE = "android.permission.health.READ_HEART_RATE"
    const val DATA_TYPE_HEART_RATE_BPM = "HEART_RATE_BPM"
    const val DATA_TYPE_CALORIES_TOTAL = "CALORIES_TOTAL"
    const val MIN_VALID_BPM = 30
    const val MAX_VALID_BPM = 240

    fun hasHeartRatePermission(
        sdkInt: Int,
        bodySensorsGranted: Boolean,
        readHeartRateGranted: Boolean
    ): Boolean = if (sdkInt >= 36) {
        readHeartRateGranted || bodySensorsGranted
    } else {
        bodySensorsGranted
    }

    fun permissionsToRequest(sdkInt: Int): Array<String> = if (sdkInt >= 36) {
        arrayOf(
            PERMISSION_READ_HEART_RATE,
            Manifest.permission.BODY_SENSORS,
            Manifest.permission.ACTIVITY_RECOGNITION
        )
    } else {
        arrayOf(
            Manifest.permission.BODY_SENSORS,
            Manifest.permission.ACTIVITY_RECOGNITION
        )
    }

    fun selectExerciseDataTypes(
        supportsHeartRate: Boolean,
        supportsCalories: Boolean,
        activityRecognitionGranted: Boolean
    ): Set<String> = buildSet {
        if (supportsHeartRate) add(DATA_TYPE_HEART_RATE_BPM)
        if (supportsCalories && activityRecognitionGranted) add(DATA_TYPE_CALORIES_TOTAL)
    }

    fun sanitizeBpm(raw: Float?): Int? {
        val bpm = raw?.takeIf { it.isFinite() }?.roundToInt() ?: return null
        return bpm.takeIf { it in MIN_VALID_BPM..MAX_VALID_BPM }
    }
}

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
 * Vendor-neutral two-tier Wear OS 3.0+ heart-rate & calorie controller:
 * 1. Tier 1: Wear Health Services `ExerciseClient` (`CALORIES_TOTAL` gated by `ACTIVITY_RECOGNITION`,
 *    retrying with `HEART_RATE_BPM` alone if the combined config fails).
 * 2. Tier 2: Standard AOSP `SensorManager` (`Sensor.TYPE_HEART_RATE`) optical PPG listener, acting
 *    both as immediate companion readings and as full fallback when `ExerciseClient` is unsupported
 *    for the selected workout type or unavailable.
 */
class HealthServicesWorkoutSensorController(context: Context) : WorkoutSensorController {
    private val appContext = context.applicationContext
    private val exerciseClient by lazy { HealthServices.getClient(appContext).exerciseClient }
    private val sensorManager by lazy { appContext.getSystemService(SensorManager::class.java) }
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeCallback: ExerciseUpdateCallback? = null
    private var activeSensorListener: SensorEventListener? = null

    override suspend fun start(
        workoutType: CoreWorkoutType,
        onStatus: (ExerciseSensorStatus) -> Unit,
        onReading: (SensorUpdatePayload) -> Unit
    ) {
        stop()

        val bodySensorsGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.BODY_SENSORS
        ) == PackageManager.PERMISSION_GRANTED
        val readHrGranted = ContextCompat.checkSelfPermission(
            appContext,
            WorkoutSensorPolicy.PERMISSION_READ_HEART_RATE
        ) == PackageManager.PERMISSION_GRANTED
        val activityRecognitionGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACTIVITY_RECOGNITION
        ) == PackageManager.PERMISSION_GRANTED

        if (!WorkoutSensorPolicy.hasHeartRatePermission(Build.VERSION.SDK_INT, bodySensorsGranted, readHrGranted)) {
            onStatus(ExerciseSensorStatus.DISABLED_OR_DENIED)
            return
        }

        val directPpgStarted = startDirectHeartRateSensor(onReading)
        val exerciseStarted = startHealthServicesExercise(
            workoutType = workoutType,
            activityRecognitionGranted = activityRecognitionGranted,
            onReading = onReading
        )

        onStatus(
            if (exerciseStarted || directPpgStarted) ExerciseSensorStatus.ACTIVE
            else ExerciseSensorStatus.UNSUPPORTED
        )
    }

    private fun startDirectHeartRateSensor(onReading: (SensorUpdatePayload) -> Unit): Boolean {
        val manager = sensorManager ?: return false
        val hrSensor = manager.getDefaultSensor(Sensor.TYPE_HEART_RATE) ?: return false
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                val bpm = WorkoutSensorPolicy.sanitizeBpm(event?.values?.firstOrNull()) ?: return
                onReading(SensorUpdatePayload(heartRateBpm = bpm, caloriesTotalKcal = null))
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        val registered = runCatching {
            manager.registerListener(listener, hrSensor, SensorManager.SENSOR_DELAY_NORMAL, mainHandler)
        }.getOrDefault(false)
        if (registered) {
            activeSensorListener = listener
        }
        return registered
    }

    private suspend fun startHealthServicesExercise(
        workoutType: CoreWorkoutType,
        activityRecognitionGranted: Boolean,
        onReading: (SensorUpdatePayload) -> Unit
    ): Boolean {
        val mapped = workoutType.toExerciseType()
        val capabilities = withContext(Dispatchers.IO) {
            runCatching { exerciseClient.getCapabilitiesAsync().get() }.getOrNull()
        } ?: return false
        if (mapped !in capabilities.supportedExerciseTypes) return false

        val supportedTypes = capabilities.getExerciseTypeCapabilities(mapped).supportedDataTypes
        val selectedNames = WorkoutSensorPolicy.selectExerciseDataTypes(
            supportsHeartRate = DataType.HEART_RATE_BPM in supportedTypes,
            supportsCalories = DataType.CALORIES_TOTAL in supportedTypes,
            activityRecognitionGranted = activityRecognitionGranted
        )
        val requested = buildSet {
            if (WorkoutSensorPolicy.DATA_TYPE_HEART_RATE_BPM in selectedNames) add(DataType.HEART_RATE_BPM)
            if (WorkoutSensorPolicy.DATA_TYPE_CALORIES_TOTAL in selectedNames) add(DataType.CALORIES_TOTAL)
        }
        if (requested.isEmpty()) return false

        val callback = object : ExerciseUpdateCallback {
            override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
                val hr = update.latestMetrics.getData(DataType.HEART_RATE_BPM).lastOrNull()?.value?.toInt()
                    ?.takeIf { it in WorkoutSensorPolicy.MIN_VALID_BPM..WorkoutSensorPolicy.MAX_VALID_BPM }
                val cal = update.latestMetrics.getData(DataType.CALORIES_TOTAL)?.total
                if (hr != null || cal != null) {
                    onReading(SensorUpdatePayload(hr, cal))
                }
            }

            override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit
            override fun onRegistered() = Unit
            override fun onRegistrationFailed(throwable: Throwable) = Unit
            override fun onAvailabilityChanged(dataType: DataType<*, *>, availability: Availability) = Unit
        }

        val started = withContext(Dispatchers.IO) {
            val attempts = buildList {
                add(requested)
                if (requested.size > 1 && DataType.HEART_RATE_BPM in requested) {
                    add(setOf(DataType.HEART_RATE_BPM))
                }
            }
            attempts.any { dataTypes ->
                runCatching {
                    exerciseClient.setUpdateCallback(callback)
                    val config = ExerciseConfig.builder(mapped)
                        .setDataTypes(dataTypes)
                        .build()
                    exerciseClient.startExerciseAsync(config).get()
                    true
                }.getOrDefault(false)
            }
        }
        if (started) {
            activeCallback = callback
        }
        return started
    }

    override suspend fun stop() {
        val listener = activeSensorListener
        activeSensorListener = null
        if (listener != null) {
            runCatching { sensorManager?.unregisterListener(listener) }
        }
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
