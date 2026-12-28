package com.example.healthjournal.core.domain

import kotlin.math.roundToInt

enum class CoreVitalCategory {
    BLOOD_PRESSURE,
    HEART_RATE,
    BLOOD_GLUCOSE,
    BODY_TEMPERATURE,
    SPO2
}

data class CoreVitalSeed(
    val category: CoreVitalCategory,
    val primaryDisplayValue: String,
    val systolic: String? = null,
    val diastolic: String? = null,
    val heartRate: Int? = null,
    val skipHeartRateDefault: Boolean = true
)

sealed interface CoreVitalCheck {
    val isValid: Boolean

    data object Valid : CoreVitalCheck {
        override val isValid: Boolean = true
    }

    data class Invalid(val reason: String) : CoreVitalCheck {
        override val isValid: Boolean = false
    }
}

/** Canonical vital bounds and Wear clinical defaults shared by `:app` and `:wear`. */
object CoreVitalValidation {
    val SYSTOLIC_RANGE = 50..300
    val DIASTOLIC_RANGE = 30..200
    val HEART_RATE_RANGE = 20..300
    val GLUCOSE_MMOL_RANGE = 1.0..50.0
    val TEMP_C_RANGE = 30.0..45.0
    val SPO2_RANGE = 0..100

    const val DEFAULT_SYSTOLIC = 120
    const val DEFAULT_DIASTOLIC = 80
    const val DEFAULT_HEART_RATE = 70
    const val DEFAULT_GLUCOSE_MMOL = 5.5
    const val DEFAULT_TEMP_C = 36.6
    const val DEFAULT_SPO2 = 98

    fun clinicalDefault(category: CoreVitalCategory, unitSystem: CoreUnitSystem): CoreVitalSeed =
        when (category) {
            CoreVitalCategory.BLOOD_PRESSURE -> CoreVitalSeed(
                category = category,
                primaryDisplayValue = "$DEFAULT_SYSTOLIC/$DEFAULT_DIASTOLIC",
                systolic = DEFAULT_SYSTOLIC.toString(),
                diastolic = DEFAULT_DIASTOLIC.toString(),
                heartRate = null,
                skipHeartRateDefault = true
            )
            CoreVitalCategory.HEART_RATE -> CoreVitalSeed(
                category = category,
                primaryDisplayValue = DEFAULT_HEART_RATE.toString()
            )
            CoreVitalCategory.BLOOD_GLUCOSE -> {
                val display = if (unitSystem == CoreUnitSystem.IMPERIAL) {
                    CoreUnitConverter.mmolToMgdl(DEFAULT_GLUCOSE_MMOL).roundToInt().toString()
                } else {
                    CoreUnitConverter.formatDouble(DEFAULT_GLUCOSE_MMOL)
                }
                CoreVitalSeed(category = category, primaryDisplayValue = display)
            }
            CoreVitalCategory.BODY_TEMPERATURE -> {
                val display = if (unitSystem == CoreUnitSystem.IMPERIAL) {
                    CoreUnitConverter.formatDouble(CoreUnitConverter.celsiusToFahrenheit(DEFAULT_TEMP_C))
                } else {
                    CoreUnitConverter.formatDouble(DEFAULT_TEMP_C)
                }
                CoreVitalSeed(category = category, primaryDisplayValue = display)
            }
            CoreVitalCategory.SPO2 -> CoreVitalSeed(
                category = category,
                primaryDisplayValue = DEFAULT_SPO2.toString()
            )
        }

    fun validateBloodPressure(systolic: Int, diastolic: Int, heartRate: Int?): CoreVitalCheck {
        if (systolic !in SYSTOLIC_RANGE) return CoreVitalCheck.Invalid("systolic_out_of_range")
        if (diastolic !in DIASTOLIC_RANGE) return CoreVitalCheck.Invalid("diastolic_out_of_range")
        if (systolic <= diastolic) return CoreVitalCheck.Invalid("systolic_not_greater")
        if (heartRate != null && heartRate !in HEART_RATE_RANGE) {
            return CoreVitalCheck.Invalid("heart_rate_out_of_range")
        }
        return CoreVitalCheck.Valid
    }

    fun validateHeartRate(bpm: Int): CoreVitalCheck =
        if (bpm in HEART_RATE_RANGE) CoreVitalCheck.Valid else CoreVitalCheck.Invalid("heart_rate_out_of_range")

    fun validateGlucose(displayValue: Double, unitSystem: CoreUnitSystem): CoreVitalCheck {
        val canonicalMmol = if (unitSystem == CoreUnitSystem.IMPERIAL) {
            CoreUnitConverter.mgdlToMmol(displayValue)
        } else {
            displayValue
        }
        return if (canonicalMmol in GLUCOSE_MMOL_RANGE) {
            CoreVitalCheck.Valid
        } else {
            CoreVitalCheck.Invalid("glucose_out_of_range")
        }
    }

    fun validateTemperature(displayValue: Double, unitSystem: CoreUnitSystem): CoreVitalCheck {
        val canonicalC = if (unitSystem == CoreUnitSystem.IMPERIAL) {
            CoreUnitConverter.fahrenheitToCelsius(displayValue)
        } else {
            displayValue
        }
        return if (canonicalC in TEMP_C_RANGE) {
            CoreVitalCheck.Valid
        } else {
            CoreVitalCheck.Invalid("temperature_out_of_range")
        }
    }

    fun validateSpo2(percent: Int): CoreVitalCheck =
        if (percent in SPO2_RANGE) CoreVitalCheck.Valid else CoreVitalCheck.Invalid("spo2_out_of_range")

    fun toCanonicalGlucoseMmol(displayValue: Double, unitSystem: CoreUnitSystem): Double =
        if (unitSystem == CoreUnitSystem.IMPERIAL) {
            CoreUnitConverter.mgdlToMmol(displayValue)
        } else {
            displayValue
        }

    fun toCanonicalTempC(displayValue: Double, unitSystem: CoreUnitSystem): Double =
        if (unitSystem == CoreUnitSystem.IMPERIAL) {
            CoreUnitConverter.fahrenheitToCelsius(displayValue)
        } else {
            displayValue
        }

    fun formatGlucoseDisplay(canonicalMmol: Double, unitSystem: CoreUnitSystem): String =
        if (unitSystem == CoreUnitSystem.IMPERIAL) {
            CoreUnitConverter.mmolToMgdl(canonicalMmol).roundToInt().toString()
        } else {
            CoreUnitConverter.formatDouble(canonicalMmol)
        }

    fun formatTempDisplay(canonicalC: Double, unitSystem: CoreUnitSystem): String =
        if (unitSystem == CoreUnitSystem.IMPERIAL) {
            CoreUnitConverter.formatDouble(CoreUnitConverter.celsiusToFahrenheit(canonicalC))
        } else {
            CoreUnitConverter.formatDouble(canonicalC)
        }
}
