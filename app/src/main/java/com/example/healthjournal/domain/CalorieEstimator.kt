package com.example.healthjournal.domain

import com.example.healthjournal.core.domain.CoreWorkoutDomain

/**
 * MET-based calorie pre-fill for workout summaries, delegating to `:core-domain`:
 * calories = MET x body weight (kg) x duration (hours).
 */
object CalorieEstimator {

    /** Fallback body weight when the user has none recorded. */
    const val DEFAULT_WEIGHT_KG = CoreWorkoutDomain.DEFAULT_WEIGHT_KG

    fun estimate(
        type: WorkoutType,
        durationMinutes: Double,
        weightKg: Double = DEFAULT_WEIGHT_KG
    ): Double = CoreWorkoutDomain.estimateCalories(type.met, durationMinutes, weightKg)
}
