package com.example.healthjournal.data.local

import com.example.healthjournal.core.domain.CoreUnitConverter
import com.example.healthjournal.core.domain.CoreUnitSystem

/** Split imperial height entry: whole feet plus the remaining inches. */
data class FeetInches(val feet: Int, val inches: Double)

/** Delegating facade preserving tracked `:app` API while sharing math via `:core-domain`. */
object UnitConverter {
    const val GRAMS_PER_OZ = CoreUnitConverter.GRAMS_PER_OZ
    const val ML_PER_FL_OZ = CoreUnitConverter.ML_PER_FL_OZ

    private fun UnitSystem.toCore(): CoreUnitSystem =
        if (this == UnitSystem.IMPERIAL) CoreUnitSystem.IMPERIAL else CoreUnitSystem.METRIC

    fun cmToInches(cm: Double): Double = CoreUnitConverter.cmToInches(cm)

    fun inchesToCm(inches: Double): Double = CoreUnitConverter.inchesToCm(inches)

    fun kgToLbs(kg: Double): Double = CoreUnitConverter.kgToLbs(kg)

    fun lbsToKg(lbs: Double): Double = CoreUnitConverter.lbsToKg(lbs)

    fun mmolToMgdl(mmol: Double): Double = CoreUnitConverter.mmolToMgdl(mmol)

    fun mgdlToMmol(mgdl: Double): Double = CoreUnitConverter.mgdlToMmol(mgdl)

    fun celsiusToFahrenheit(celsius: Double): Double = CoreUnitConverter.celsiusToFahrenheit(celsius)

    fun fahrenheitToCelsius(fahrenheit: Double): Double = CoreUnitConverter.fahrenheitToCelsius(fahrenheit)

    fun formatForDisplay(value: Double?, unitSystem: UnitSystem, isHeight: Boolean): String =
        CoreUnitConverter.formatForDisplay(value, unitSystem.toCore(), isHeight)

    fun parseInput(input: String, unitSystem: UnitSystem, isHeight: Boolean): Double? =
        CoreUnitConverter.parseInput(input, unitSystem.toCore(), isHeight)

    fun formatDouble(value: Double): String = CoreUnitConverter.formatDouble(value)

    fun cmToFeetInches(cm: Double): FeetInches {
        val core = CoreUnitConverter.cmToFeetInches(cm)
        return FeetInches(core.feet, core.inches)
    }

    fun feetInchesToCm(feet: Int, inches: Double): Double =
        CoreUnitConverter.feetInchesToCm(feet, inches)

    fun formatMeasurement(value: Double?, unitSystem: UnitSystem, isWeight: Boolean): String =
        CoreUnitConverter.formatMeasurement(value, unitSystem.toCore(), isWeight)

    fun parseMeasurement(input: String, unitSystem: UnitSystem, isWeight: Boolean): Double? =
        CoreUnitConverter.parseMeasurement(input, unitSystem.toCore(), isWeight)

    fun sanitizeDecimalInput(input: String): String = CoreUnitConverter.sanitizeDecimalInput(input)

    fun gramsToOunces(grams: Double): Double = CoreUnitConverter.gramsToOunces(grams)

    fun ouncesToGrams(ounces: Double): Double = CoreUnitConverter.ouncesToGrams(ounces)

    fun ouncesToGramsExact(ounces: Double): Double = CoreUnitConverter.ouncesToGramsExact(ounces)

    fun mlToFlOz(ml: Int): Double = CoreUnitConverter.mlToFlOz(ml)

    fun mlToFlOzTwoDecimals(ml: Int): Double = CoreUnitConverter.mlToFlOzTwoDecimals(ml)

    fun flOzToMl(flOz: Double): Int = CoreUnitConverter.flOzToMl(flOz)
}
