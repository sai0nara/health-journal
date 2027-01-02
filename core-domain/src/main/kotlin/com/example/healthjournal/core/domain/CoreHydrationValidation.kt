package com.example.healthjournal.core.domain

import java.time.Instant
import java.time.ZoneId

/** Hydration bounds, presets, and localDate capture helper shared by `:app` and `:wear`. */
object CoreHydrationValidation {
    const val MIN_SINGLE_WATER_ML = 1
    const val MAX_SINGLE_WATER_ML = 5_000
    const val METRIC_PRESET_ML = 250
    const val IMPERIAL_PRESET_FL_OZ = 8

    fun presetAmountMl(unitSystem: CoreUnitSystem): Int =
        if (unitSystem == CoreUnitSystem.IMPERIAL) {
            CoreUnitConverter.flOzToMl(IMPERIAL_PRESET_FL_OZ.toDouble())
        } else {
            METRIC_PRESET_ML
        }

    fun validateAmountMl(amountMl: Int): Boolean =
        amountMl in MIN_SINGLE_WATER_ML..MAX_SINGLE_WATER_ML

    fun captureLocalDate(epochMillis: Long, zoneId: ZoneId): String =
        Instant.ofEpochMilli(epochMillis).atZone(zoneId).toLocalDate().toString()
}
