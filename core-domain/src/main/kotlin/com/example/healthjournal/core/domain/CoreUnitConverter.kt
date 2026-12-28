package com.example.healthjournal.core.domain

import java.math.BigDecimal
import java.math.RoundingMode

/** Split imperial height entry: whole feet plus remaining inches. */
data class CoreFeetInches(val feet: Int, val inches: Double)

/** Pure unit conversion and decimal formatting contract shared by `:app` and `:wear`. */
object CoreUnitConverter {
    private const val CM_PER_INCH = 2.54
    private const val KG_PER_LB = 0.45359237
    private const val MGDL_PER_MMOL = 18.0182
    private const val FAHRENHEIT_OFFSET = 32.0
    private const val FAHRENHEIT_SCALE = 9.0 / 5.0
    const val GRAMS_PER_OZ = 28.349523125
    const val ML_PER_FL_OZ = 29.5735295625

    fun cmToInches(cm: Double): Double =
        BigDecimal(cm / CM_PER_INCH).setScale(1, RoundingMode.HALF_UP).toDouble()

    fun inchesToCm(inches: Double): Double =
        BigDecimal(inches * CM_PER_INCH).setScale(1, RoundingMode.HALF_UP).toDouble()

    fun kgToLbs(kg: Double): Double =
        BigDecimal(kg / KG_PER_LB).setScale(1, RoundingMode.HALF_UP).toDouble()

    fun lbsToKg(lbs: Double): Double =
        BigDecimal(lbs * KG_PER_LB).setScale(2, RoundingMode.HALF_UP).toDouble()

    fun mmolToMgdl(mmol: Double): Double =
        BigDecimal(mmol * MGDL_PER_MMOL).setScale(1, RoundingMode.HALF_UP).toDouble()

    fun mgdlToMmol(mgdl: Double): Double =
        BigDecimal(mgdl / MGDL_PER_MMOL).setScale(2, RoundingMode.HALF_UP).toDouble()

    fun celsiusToFahrenheit(celsius: Double): Double =
        BigDecimal(celsius * FAHRENHEIT_SCALE + FAHRENHEIT_OFFSET)
            .setScale(1, RoundingMode.HALF_UP)
            .toDouble()

    fun fahrenheitToCelsius(fahrenheit: Double): Double =
        BigDecimal((fahrenheit - FAHRENHEIT_OFFSET) / FAHRENHEIT_SCALE)
            .setScale(1, RoundingMode.HALF_UP)
            .toDouble()

    fun formatDouble(value: Double): String =
        BigDecimal(value)
            .setScale(2, RoundingMode.HALF_UP)
            .stripTrailingZeros()
            .toPlainString()

    fun formatForDisplay(value: Double?, unitSystem: CoreUnitSystem, isHeight: Boolean): String {
        if (value == null) return ""
        return if (unitSystem == CoreUnitSystem.IMPERIAL) {
            formatDouble(if (isHeight) cmToInches(value) else kgToLbs(value))
        } else {
            formatDouble(value)
        }
    }

    fun parseInput(input: String, unitSystem: CoreUnitSystem, isHeight: Boolean): Double? {
        if (input.isEmpty()) return null
        val value = input.toDoubleOrNull() ?: return null
        return if (unitSystem == CoreUnitSystem.IMPERIAL) {
            if (isHeight) inchesToCm(value) else lbsToKg(value)
        } else {
            BigDecimal(value).setScale(2, RoundingMode.HALF_UP).toDouble()
        }
    }

    fun cmToFeetInches(cm: Double): CoreFeetInches {
        val totalInches = BigDecimal(cm / CM_PER_INCH)
            .setScale(1, RoundingMode.HALF_UP)
            .toDouble()
        val feet = (totalInches / 12).toInt()
        val inches = BigDecimal(totalInches - feet * 12)
            .setScale(1, RoundingMode.HALF_UP)
            .toDouble()
        return CoreFeetInches(feet, inches)
    }

    fun feetInchesToCm(feet: Int, inches: Double): Double =
        BigDecimal((feet * 12 + inches) * CM_PER_INCH)
            .setScale(1, RoundingMode.HALF_UP)
            .toDouble()

    fun formatMeasurement(value: Double?, unitSystem: CoreUnitSystem, isWeight: Boolean): String {
        if (value == null) return ""
        return if (unitSystem == CoreUnitSystem.IMPERIAL) {
            formatDouble(if (isWeight) kgToLbs(value) else cmToInches(value))
        } else {
            formatDouble(value)
        }
    }

    fun parseMeasurement(input: String, unitSystem: CoreUnitSystem, isWeight: Boolean): Double? {
        if (input.isEmpty()) return null
        val value = input.toDoubleOrNull() ?: return null
        return if (unitSystem == CoreUnitSystem.IMPERIAL) {
            if (isWeight) lbsToKg(value) else inchesToCm(value)
        } else {
            BigDecimal(value).setScale(2, RoundingMode.HALF_UP).toDouble()
        }
    }

    fun sanitizeDecimalInput(input: String): String {
        val cleaned = buildString {
            var decimalPointSeen = false
            for (ch in input) {
                when {
                    ch.isDigit() -> append(ch)
                    ch == '.' && !decimalPointSeen -> {
                        append('.')
                        decimalPointSeen = true
                    }
                }
            }
        }
        val dotIndex = cleaned.indexOf('.')
        if (dotIndex < 0) return cleaned
        val fraction = cleaned.substring(dotIndex + 1).take(2)
        return if (fraction.isEmpty()) {
            cleaned.substring(0, dotIndex + 1)
        } else {
            cleaned.substring(0, dotIndex + 1) + fraction
        }
    }

    fun gramsToOunces(grams: Double): Double =
        BigDecimal.valueOf(grams)
            .divide(BigDecimal.valueOf(GRAMS_PER_OZ), 2, RoundingMode.HALF_UP)
            .toDouble()

    fun ouncesToGrams(ounces: Double): Double =
        BigDecimal.valueOf(ounces)
            .multiply(BigDecimal.valueOf(GRAMS_PER_OZ))
            .setScale(2, RoundingMode.HALF_UP)
            .toDouble()

    fun ouncesToGramsExact(ounces: Double): Double =
        BigDecimal.valueOf(ounces)
            .multiply(BigDecimal.valueOf(GRAMS_PER_OZ))
            .toDouble()

    fun mlToFlOz(ml: Int): Double =
        BigDecimal.valueOf(ml.toLong())
            .divide(BigDecimal.valueOf(ML_PER_FL_OZ), 1, RoundingMode.HALF_UP)
            .toDouble()

    fun mlToFlOzTwoDecimals(ml: Int): Double =
        BigDecimal.valueOf(ml.toLong())
            .divide(BigDecimal.valueOf(ML_PER_FL_OZ), 2, RoundingMode.HALF_UP)
            .toDouble()

    fun flOzToMl(flOz: Double): Int =
        BigDecimal.valueOf(flOz)
            .multiply(BigDecimal.valueOf(ML_PER_FL_OZ))
            .setScale(0, RoundingMode.HALF_UP)
            .toInt()
}
