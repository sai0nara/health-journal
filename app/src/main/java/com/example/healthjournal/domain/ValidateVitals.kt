package com.example.healthjournal.domain

import com.example.healthjournal.data.local.UnitConverter
import com.example.healthjournal.data.local.UnitSystem
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.roundToInt

/** Raw display-unit text for the five editable manual vitals. */
data class VitalsInput(
    val systolic: String = "",
    val diastolic: String = "",
    val heartRate: String = "",
    val glucose: String = "",
    val temperature: String = "",
    val spo2: String = ""
)

/** Canonical-metric vitals attached to one journal entry. */
data class EntryVitals(
    val bpSystolic: Double? = null,
    val bpDiastolic: Double? = null,
    val heartRate: Int? = null,
    val bloodGlucoseMmol: Double? = null,
    val bodyTemperatureC: Double? = null,
    val spo2Percent: Int? = null
) {
    /** True when at least one editable vital field is populated. */
    fun hasAny(): Boolean =
        bpSystolic != null ||
            bpDiastolic != null ||
            heartRate != null ||
            bloodGlucoseMmol != null ||
            bodyTemperatureC != null ||
            spo2Percent != null
}

enum class VitalField {
    SYSTOLIC,
    DIASTOLIC,
    HEART_RATE,
    GLUCOSE,
    TEMPERATURE,
    SPO2
}

/** Canonical single-category vital groups in cardiovascular-first display order. */
enum class VitalCategory {
    BLOOD_PRESSURE,
    HEART_RATE,
    BLOOD_GLUCOSE,
    BODY_TEMPERATURE,
    SPO2
}

sealed interface VitalsError {
    data object InvalidFormat : VitalsError
    data object IntegerRequired : VitalsError
    data object BloodPressurePairRequired : VitalsError
    data object SystolicNotGreater : VitalsError
    data class OutOfRange(val min: Double, val max: Double) : VitalsError
}

object ValidateVitals {

    private val SYSTOLIC_RANGE = 50.0..300.0
    private val DIASTOLIC_RANGE = 30.0..200.0
    private val HEART_RATE_RANGE = 20.0..300.0
    private val GLUCOSE_RANGE = 1.0..50.0
    private val TEMPERATURE_RANGE = 30.0..45.0
    private val SPO2_RANGE = 0.0..100.0

    fun validate(input: VitalsInput, unitSystem: UnitSystem): Map<VitalField, VitalsError> {
        val errors = linkedMapOf<VitalField, VitalsError>()
        validateBloodPressure(input, errors)
        validateIntegerField(input.heartRate, VitalField.HEART_RATE, HEART_RATE_RANGE, errors)
        validateGlucose(input.glucose, unitSystem, errors)
        validateTemperature(input.temperature, unitSystem, errors)
        validateIntegerField(input.spo2, VitalField.SPO2, SPO2_RANGE, errors)
        return errors
    }

    /** Returns the ordered [VitalField]s editable under [category]. */
    fun fieldsFor(category: VitalCategory): List<VitalField> = when (category) {
        VitalCategory.BLOOD_PRESSURE -> listOf(
            VitalField.SYSTOLIC,
            VitalField.DIASTOLIC,
            VitalField.HEART_RATE
        )
        VitalCategory.HEART_RATE -> listOf(VitalField.HEART_RATE)
        VitalCategory.BLOOD_GLUCOSE -> listOf(VitalField.GLUCOSE)
        VitalCategory.BODY_TEMPERATURE -> listOf(VitalField.TEMPERATURE)
        VitalCategory.SPO2 -> listOf(VitalField.SPO2)
    }

    /** Validates strictly the fields belonging to [category], ignoring inactive categories. */
    fun validateCategory(
        input: VitalsInput,
        category: VitalCategory,
        unitSystem: UnitSystem
    ): Map<VitalField, VitalsError> {
        val errors = linkedMapOf<VitalField, VitalsError>()
        when (category) {
            VitalCategory.BLOOD_PRESSURE -> {
                if (input.systolic.isBlank() && input.diastolic.isBlank() && input.heartRate.isNotBlank()) {
                    errors[VitalField.SYSTOLIC] = VitalsError.BloodPressurePairRequired
                    errors[VitalField.DIASTOLIC] = VitalsError.BloodPressurePairRequired
                } else {
                    validateBloodPressure(input, errors)
                }
                validateIntegerField(input.heartRate, VitalField.HEART_RATE, HEART_RATE_RANGE, errors)
            }
            VitalCategory.HEART_RATE -> validateIntegerField(
                input.heartRate,
                VitalField.HEART_RATE,
                HEART_RATE_RANGE,
                errors
            )
            VitalCategory.BLOOD_GLUCOSE -> validateGlucose(input.glucose, unitSystem, errors)
            VitalCategory.BODY_TEMPERATURE -> validateTemperature(input.temperature, unitSystem, errors)
            VitalCategory.SPO2 -> validateIntegerField(input.spo2, VitalField.SPO2, SPO2_RANGE, errors)
        }
        return errors
    }

    fun toEntryVitals(input: VitalsInput, unitSystem: UnitSystem): EntryVitals? {
        if (validate(input, unitSystem).isNotEmpty()) return null

        return EntryVitals(
            bpSystolic = parseDecimal(input.systolic),
            bpDiastolic = parseDecimal(input.diastolic),
            heartRate = input.heartRate.trim().toIntOrNull(),
            bloodGlucoseMmol = parseCanonicalGlucose(input.glucose, unitSystem),
            bodyTemperatureC = parseCanonicalTemperature(input.temperature, unitSystem),
            spo2Percent = input.spo2.trim().toIntOrNull()
        )
    }

    /**
     * Validates strictly [category] and converts its fields to canonical metric [EntryVitals],
     * leaving all inactive categories null. Returns null when validation fails.
     */
    fun toCategoryEntryVitals(
        input: VitalsInput,
        category: VitalCategory,
        unitSystem: UnitSystem
    ): EntryVitals? {
        if (validateCategory(input, category, unitSystem).isNotEmpty()) return null

        return when (category) {
            VitalCategory.BLOOD_PRESSURE -> EntryVitals(
                bpSystolic = parseDecimal(input.systolic),
                bpDiastolic = parseDecimal(input.diastolic),
                heartRate = input.heartRate.trim().toIntOrNull()
            )
            VitalCategory.HEART_RATE -> EntryVitals(
                heartRate = input.heartRate.trim().toIntOrNull()
            )
            VitalCategory.BLOOD_GLUCOSE -> EntryVitals(
                bloodGlucoseMmol = parseCanonicalGlucose(input.glucose, unitSystem)
            )
            VitalCategory.BODY_TEMPERATURE -> EntryVitals(
                bodyTemperatureC = parseCanonicalTemperature(input.temperature, unitSystem)
            )
            VitalCategory.SPO2 -> EntryVitals(
                spo2Percent = input.spo2.trim().toIntOrNull()
            )
        }
    }

    /** Replaces only [category]'s columns on [existing] with [patch], preserving all others. */
    fun applyCategoryPatch(
        existing: EntryVitals,
        patch: EntryVitals,
        category: VitalCategory
    ): EntryVitals = when (category) {
        VitalCategory.BLOOD_PRESSURE -> existing.copy(
            bpSystolic = patch.bpSystolic,
            bpDiastolic = patch.bpDiastolic,
            heartRate = patch.heartRate
        )
        VitalCategory.HEART_RATE -> existing.copy(heartRate = patch.heartRate)
        VitalCategory.BLOOD_GLUCOSE -> existing.copy(bloodGlucoseMmol = patch.bloodGlucoseMmol)
        VitalCategory.BODY_TEMPERATURE -> existing.copy(bodyTemperatureC = patch.bodyTemperatureC)
        VitalCategory.SPO2 -> existing.copy(spo2Percent = patch.spo2Percent)
    }

    /**
     * Clears only [category]'s own columns on [existing]. Clearing [VitalCategory.BLOOD_PRESSURE]
     * removes systolic/diastolic while preserving [EntryVitals.heartRate].
     */
    fun clearCategory(existing: EntryVitals, category: VitalCategory): EntryVitals = when (category) {
        VitalCategory.BLOOD_PRESSURE -> existing.copy(bpSystolic = null, bpDiastolic = null)
        VitalCategory.HEART_RATE -> existing.copy(heartRate = null)
        VitalCategory.BLOOD_GLUCOSE -> existing.copy(bloodGlucoseMmol = null)
        VitalCategory.BODY_TEMPERATURE -> existing.copy(bodyTemperatureC = null)
        VitalCategory.SPO2 -> existing.copy(spo2Percent = null)
    }

    /** True when [vitals] has a complete value stored for [category]. */
    fun hasCategoryValue(vitals: EntryVitals, category: VitalCategory): Boolean = when (category) {
        VitalCategory.BLOOD_PRESSURE -> vitals.bpSystolic != null && vitals.bpDiastolic != null
        VitalCategory.HEART_RATE -> vitals.heartRate != null
        VitalCategory.BLOOD_GLUCOSE -> vitals.bloodGlucoseMmol != null
        VitalCategory.BODY_TEMPERATURE -> vitals.bodyTemperatureC != null
        VitalCategory.SPO2 -> vitals.spo2Percent != null
    }

    /** True when all editable fields for [category] in [input] are blank. */
    fun isCategoryBlank(input: VitalsInput, category: VitalCategory): Boolean = when (category) {
        VitalCategory.BLOOD_PRESSURE ->
            input.systolic.isBlank() && input.diastolic.isBlank() && input.heartRate.isBlank()
        VitalCategory.HEART_RATE -> input.heartRate.isBlank()
        VitalCategory.BLOOD_GLUCOSE -> input.glucose.isBlank()
        VitalCategory.BODY_TEMPERATURE -> input.temperature.isBlank()
        VitalCategory.SPO2 -> input.spo2.isBlank()
    }

    /** Returns the first populated [VitalCategory] in canonical order, or [VitalCategory.BLOOD_PRESSURE]. */
    fun firstPopulatedCategory(vitals: EntryVitals): VitalCategory =
        VitalCategory.entries.firstOrNull { hasCategoryValue(vitals, it) } ?: VitalCategory.BLOOD_PRESSURE

    private fun validateGlucose(
        raw: String,
        unitSystem: UnitSystem,
        errors: MutableMap<VitalField, VitalsError>
    ) = validateDecimalField(
        raw = raw,
        field = VitalField.GLUCOSE,
        range = GLUCOSE_RANGE,
        errors = errors
    ) { value ->
        if (unitSystem == UnitSystem.IMPERIAL) UnitConverter.mgdlToMmol(value) else value
    }

    private fun validateTemperature(
        raw: String,
        unitSystem: UnitSystem,
        errors: MutableMap<VitalField, VitalsError>
    ) = validateDecimalField(
        raw = raw,
        field = VitalField.TEMPERATURE,
        range = TEMPERATURE_RANGE,
        errors = errors
    ) { value ->
        if (unitSystem == UnitSystem.IMPERIAL) UnitConverter.fahrenheitToCelsius(value) else value
    }

    private fun parseCanonicalGlucose(raw: String, unitSystem: UnitSystem): Double? =
        parseDecimal(raw)?.let { value ->
            round(
                if (unitSystem == UnitSystem.IMPERIAL) UnitConverter.mgdlToMmol(value) else value,
                scale = 2
            )
        }

    private fun parseCanonicalTemperature(raw: String, unitSystem: UnitSystem): Double? =
        parseDecimal(raw)?.let { value ->
            round(
                if (unitSystem == UnitSystem.IMPERIAL) UnitConverter.fahrenheitToCelsius(value) else value,
                scale = 1
            )
        }

    fun formatVitals(vitals: EntryVitals, unitSystem: UnitSystem): VitalsInput {
        return VitalsInput(
            systolic = formatBp(vitals.bpSystolic),
            diastolic = formatBp(vitals.bpDiastolic),
            heartRate = vitals.heartRate?.toString().orEmpty(),
            glucose = formatGlucose(vitals.bloodGlucoseMmol, unitSystem),
            temperature = formatTemperature(vitals.bodyTemperatureC, unitSystem),
            spo2 = vitals.spo2Percent?.toString().orEmpty()
        )
    }

    private fun validateBloodPressure(
        input: VitalsInput,
        errors: MutableMap<VitalField, VitalsError>
    ) {
        val systolicBlank = input.systolic.isBlank()
        val diastolicBlank = input.diastolic.isBlank()

        if (systolicBlank && diastolicBlank) return
        if (systolicBlank) {
            errors[VitalField.SYSTOLIC] = VitalsError.BloodPressurePairRequired
            return
        }
        if (diastolicBlank) {
            errors[VitalField.DIASTOLIC] = VitalsError.BloodPressurePairRequired
            return
        }

        val systolic = parseDecimal(input.systolic)
        val diastolic = parseDecimal(input.diastolic)
        var validPair = true

        when {
            systolic == null -> {
                errors[VitalField.SYSTOLIC] = VitalsError.InvalidFormat
                validPair = false
            }
            systolic !in SYSTOLIC_RANGE -> {
                errors[VitalField.SYSTOLIC] = VitalsError.OutOfRange(SYSTOLIC_RANGE.start, SYSTOLIC_RANGE.endInclusive)
                validPair = false
            }
        }
        when {
            diastolic == null -> {
                errors[VitalField.DIASTOLIC] = VitalsError.InvalidFormat
                validPair = false
            }
            diastolic !in DIASTOLIC_RANGE -> {
                errors[VitalField.DIASTOLIC] = VitalsError.OutOfRange(DIASTOLIC_RANGE.start, DIASTOLIC_RANGE.endInclusive)
                validPair = false
            }
        }

        if (validPair && systolic!! <= diastolic!!) {
            errors[VitalField.SYSTOLIC] = VitalsError.SystolicNotGreater
        }
    }

    private fun validateIntegerField(
        raw: String,
        field: VitalField,
        range: ClosedFloatingPointRange<Double>,
        errors: MutableMap<VitalField, VitalsError>
    ) {
        val text = raw.trim()
        if (text.isEmpty()) return

        val value = text.toIntOrNull()
        if (value == null) {
            errors[field] = if (parseDecimal(text) != null) {
                VitalsError.IntegerRequired
            } else {
                VitalsError.InvalidFormat
            }
            return
        }
        if (value.toDouble() !in range) {
            errors[field] = VitalsError.OutOfRange(range.start, range.endInclusive)
        }
    }

    private fun validateDecimalField(
        raw: String,
        field: VitalField,
        range: ClosedFloatingPointRange<Double>,
        errors: MutableMap<VitalField, VitalsError>,
        toCanonical: (Double) -> Double
    ) {
        val text = raw.trim()
        if (text.isEmpty()) return

        val displayValue = parseDecimal(text)
        if (displayValue == null) {
            errors[field] = VitalsError.InvalidFormat
            return
        }
        val canonicalValue = toCanonical(displayValue)
        if (canonicalValue !in range) {
            errors[field] = VitalsError.OutOfRange(range.start, range.endInclusive)
        }
    }

    private fun parseDecimal(raw: String): Double? =
        raw.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

    private fun round(value: Double, scale: Int): Double =
        BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP).toDouble()

    private fun formatBp(value: Double?): String =
        value?.let { UnitConverter.formatDouble(it) }.orEmpty()

    private fun formatGlucose(mmol: Double?, unitSystem: UnitSystem): String {
        if (mmol == null) return ""
        return if (unitSystem == UnitSystem.IMPERIAL) {
            UnitConverter.mmolToMgdl(mmol).roundToInt().toString()
        } else {
            formatOneDecimal(mmol)
        }
    }

    private fun formatTemperature(celsius: Double?, unitSystem: UnitSystem): String {
        if (celsius == null) return ""
        return if (unitSystem == UnitSystem.IMPERIAL) {
            formatOneDecimal(UnitConverter.celsiusToFahrenheit(celsius))
        } else {
            formatOneDecimal(celsius)
        }
    }

    private fun formatOneDecimal(value: Double): String =
        BigDecimal.valueOf(value)
            .setScale(1, RoundingMode.HALF_UP)
            .stripTrailingZeros()
            .toPlainString()
}
