package com.example.healthjournal.wear.workout

import android.Manifest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutSensorPolicyTest {

    @Test
    fun hasHeartRatePermission_handlesLegacyAndApi36Permissions() {
        assertTrue(WorkoutSensorPolicy.hasHeartRatePermission(sdkInt = 35, bodySensorsGranted = true, readHeartRateGranted = false))
        assertFalse(WorkoutSensorPolicy.hasHeartRatePermission(sdkInt = 35, bodySensorsGranted = false, readHeartRateGranted = true))
        assertTrue(WorkoutSensorPolicy.hasHeartRatePermission(sdkInt = 36, bodySensorsGranted = false, readHeartRateGranted = true))
        assertTrue(WorkoutSensorPolicy.hasHeartRatePermission(sdkInt = 36, bodySensorsGranted = true, readHeartRateGranted = false))
        assertFalse(WorkoutSensorPolicy.hasHeartRatePermission(sdkInt = 36, bodySensorsGranted = false, readHeartRateGranted = false))
    }

    @Test
    fun permissionsToRequest_includesActivityRecognitionAndApi36ReadHeartRate() {
        assertArrayEquals(
            arrayOf(Manifest.permission.BODY_SENSORS, Manifest.permission.ACTIVITY_RECOGNITION),
            WorkoutSensorPolicy.permissionsToRequest(sdkInt = 34)
        )
        assertArrayEquals(
            arrayOf(
                WorkoutSensorPolicy.PERMISSION_READ_HEART_RATE,
                Manifest.permission.BODY_SENSORS,
                Manifest.permission.ACTIVITY_RECOGNITION
            ),
            WorkoutSensorPolicy.permissionsToRequest(sdkInt = 36)
        )
    }

    @Test
    fun selectExerciseDataTypes_gatesCaloriesBehindActivityRecognition() {
        assertEquals(
            setOf(WorkoutSensorPolicy.DATA_TYPE_HEART_RATE_BPM),
            WorkoutSensorPolicy.selectExerciseDataTypes(
                supportsHeartRate = true,
                supportsCalories = true,
                activityRecognitionGranted = false
            )
        )
        assertEquals(
            setOf(
                WorkoutSensorPolicy.DATA_TYPE_HEART_RATE_BPM,
                WorkoutSensorPolicy.DATA_TYPE_CALORIES_TOTAL
            ),
            WorkoutSensorPolicy.selectExerciseDataTypes(
                supportsHeartRate = true,
                supportsCalories = true,
                activityRecognitionGranted = true
            )
        )
        assertTrue(
            WorkoutSensorPolicy.selectExerciseDataTypes(
                supportsHeartRate = false,
                supportsCalories = true,
                activityRecognitionGranted = false
            ).isEmpty()
        )
    }

    @Test
    fun sanitizeBpm_filtersNonFiniteAndOutOfRangeValues() {
        assertNull(WorkoutSensorPolicy.sanitizeBpm(null))
        assertNull(WorkoutSensorPolicy.sanitizeBpm(Float.NaN))
        assertNull(WorkoutSensorPolicy.sanitizeBpm(0f))
        assertNull(WorkoutSensorPolicy.sanitizeBpm(250f))
        assertEquals(138, WorkoutSensorPolicy.sanitizeBpm(137.6f))
    }
}
