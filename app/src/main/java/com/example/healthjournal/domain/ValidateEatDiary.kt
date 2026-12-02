package com.example.healthjournal.domain

import com.example.healthjournal.data.local.UnitConverter
import com.example.healthjournal.data.local.UnitSystem
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.ZoneId

/**
 * Pure domain validator, unit-aware portion scaler, and clock/slot mapper for Eat Diary.
 * Contains zero Android framework dependencies so all boundary tests execute on the JVM.
 */
object ValidateEatDiary {

    const val MAX_NAME_LENGTH = 200
    const val MAX_LABEL_LENGTH = 100
    const val MAX_KCAL_PER_100G = 900.0
    const val MAX_MACRO_PER_100G = 100.0
    const val MAX_MACRO_SUM_PER_100G = 105.0
    const val MAX_PORTION_GRAMS = 5000.0
    const val MAX_QUICK_ADD_KCAL = 10000
    const val MAX_QUICK_ADD_MACRO_G = 2000.0
    const val MAX_DAILY_CALORIE_GOAL_KCAL = 15000
    const val MAX_DAILY_MACRO_GOAL_G = 2000.0
    const val MAX_SINGLE_WATER_ML = 5000
    const val MAX_DAILY_WATER_GOAL_ML = 15000
    const val MAX_PHOTOS_PER_MEAL = 5

    private val TWO_DECIMAL_PATTERN = Regex("^[+-]?\\d+(?:\\.\\d{1,2})?$")
    private val INTEGER_PATTERN = Regex("^[+-]?\\d+$")
    private val GENERIC_NUMBER_PATTERN = Regex("^[+-]?\\d+(?:\\.\\d+)?$")

    private sealed interface DecimalParse {
        data object Blank : DecimalParse
        data object InvalidFormat : DecimalParse
        data class Ok(val value: Double) : DecimalParse
    }

    private sealed interface IntParse {
        data object Blank : IntParse
        data object IntegerRequired : IntParse
        data object InvalidFormat : IntParse
        data class Ok(val value: Int) : IntParse
    }

    fun validateCustomFood(
        name: String,
        brand: String? = null,
        kcalPer100g: String,
        proteinPer100g: String,
        carbsPer100g: String,
        fatPer100g: String,
        fiberPer100g: String? = null,
        sugarPer100g: String? = null,
        servingLabel: String? = null,
        servingWeightG: String? = null
    ): EatDiaryValidationResult<ValidatedCustomFood> {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty() || trimmedName.length > MAX_NAME_LENGTH) {
            return EatDiaryValidationResult.Invalid(EatDiaryError.NAME_REQUIRED_OR_TOO_LONG)
        }

        val cleanBrand = brand?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanBrand != null && cleanBrand.length > MAX_LABEL_LENGTH) {
            return EatDiaryValidationResult.Invalid(EatDiaryError.LABEL_TOO_LONG)
        }

        val cleanServingLabel = servingLabel?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanServingLabel != null && cleanServingLabel.length > MAX_LABEL_LENGTH) {
            return EatDiaryValidationResult.Invalid(EatDiaryError.LABEL_TOO_LONG)
        }

        val parsedServingWeight = when (val p = parseTwoDecimals(servingWeightG)) {
            DecimalParse.Blank -> {
                if (cleanServingLabel != null) {
                    return EatDiaryValidationResult.Invalid(EatDiaryError.SERVING_WEIGHT_REQUIRED_FOR_LABEL)
                }
                null
            }
            DecimalParse.InvalidFormat -> return EatDiaryValidationResult.Invalid(EatDiaryError.INVALID_DECIMAL_FORMAT)
            is DecimalParse.Ok -> {
                if (p.value <= 0.0 || p.value > MAX_PORTION_GRAMS) {
                    return EatDiaryValidationResult.Invalid(EatDiaryError.SERVING_WEIGHT_OUT_OF_RANGE)
                }
                p.value
            }
        }

        val kcal = when (val p = parseTwoDecimals(kcalPer100g)) {
            DecimalParse.Blank, DecimalParse.InvalidFormat ->
                return EatDiaryValidationResult.Invalid(EatDiaryError.INVALID_DECIMAL_FORMAT)
            is DecimalParse.Ok -> {
                if (p.value < 0.0 || p.value > MAX_KCAL_PER_100G) {
                    return EatDiaryValidationResult.Invalid(EatDiaryError.KCAL_PER_100G_OUT_OF_RANGE)
                }
                p.value
            }
        }

        val protein = parseRequiredMacroPer100g(proteinPer100g)
            .let { if (it is EatDiaryValidationResult.Invalid) return it else (it as EatDiaryValidationResult.Valid).value }
        val carbs = parseRequiredMacroPer100g(carbsPer100g)
            .let { if (it is EatDiaryValidationResult.Invalid) return it else (it as EatDiaryValidationResult.Valid).value }
        val fat = parseRequiredMacroPer100g(fatPer100g)
            .let { if (it is EatDiaryValidationResult.Invalid) return it else (it as EatDiaryValidationResult.Valid).value }

        val fiber = parseOptionalSubMacro(fiberPer100g)
            .let { if (it is EatDiaryValidationResult.Invalid) return it else (it as EatDiaryValidationResult.Valid).value }
        val sugar = parseOptionalSubMacro(sugarPer100g)
            .let { if (it is EatDiaryValidationResult.Invalid) return it else (it as EatDiaryValidationResult.Valid).value }

        if (BigDecimal.valueOf(protein).add(BigDecimal.valueOf(carbs)).add(BigDecimal.valueOf(fat)) > BigDecimal.valueOf(MAX_MACRO_SUM_PER_100G)) {
            return EatDiaryValidationResult.Invalid(EatDiaryError.MACRO_SUM_EXCEEDS_105G)
        }
        if (sugar != null && sugar > carbs) {
            return EatDiaryValidationResult.Invalid(EatDiaryError.SUGAR_EXCEEDS_CARBS)
        }

        return EatDiaryValidationResult.Valid(
            ValidatedCustomFood(
                name = trimmedName,
                brand = cleanBrand,
                kcalPer100g = kcal,
                proteinPer100g = protein,
                carbsPer100g = carbs,
                fatPer100g = fat,
                fiberPer100g = fiber,
                sugarPer100g = sugar,
                defaultServingLabel = cleanServingLabel,
                defaultServingWeightG = parsedServingWeight
            )
        )
    }

    fun validateAndScalePortion(
        quantityRaw: String,
        unit: PortionUnit,
        defaultServingWeightG: Double? = null,
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        fiberPer100g: Double? = null,
        sugarPer100g: Double? = null
    ): EatDiaryValidationResult<ScaledMacros> {
        val qty = when (val p = parseTwoDecimals(quantityRaw)) {
            DecimalParse.Blank, DecimalParse.InvalidFormat ->
                return EatDiaryValidationResult.Invalid(EatDiaryError.INVALID_DECIMAL_FORMAT)
            is DecimalParse.Ok -> p.value
        }
        if (qty <= 0.0) {
            return EatDiaryValidationResult.Invalid(EatDiaryError.PORTION_OUT_OF_RANGE)
        }

        val exactGrams = when (unit) {
            PortionUnit.GRAMS -> qty
            PortionUnit.PER_100G -> BigDecimal.valueOf(qty).multiply(BigDecimal.valueOf(100)).toDouble()
            PortionUnit.OUNCES -> UnitConverter.ouncesToGramsExact(qty)
            PortionUnit.SERVING -> {
                val servingG = defaultServingWeightG
                    ?: return EatDiaryValidationResult.Invalid(EatDiaryError.PORTION_OUT_OF_RANGE)
                if (servingG <= 0.0) {
                    return EatDiaryValidationResult.Invalid(EatDiaryError.PORTION_OUT_OF_RANGE)
                }
                BigDecimal.valueOf(qty).multiply(BigDecimal.valueOf(servingG)).toDouble()
            }
        }

        if (exactGrams <= 0.0 || exactGrams > MAX_PORTION_GRAMS) {
            return EatDiaryValidationResult.Invalid(EatDiaryError.PORTION_OUT_OF_RANGE)
        }

        val canonicalGrams = round2(exactGrams)
        return EatDiaryValidationResult.Valid(
            scaleFromGrams(
                portionGrams = canonicalGrams,
                kcalPer100g = kcalPer100g,
                proteinPer100g = proteinPer100g,
                carbsPer100g = carbsPer100g,
                fatPer100g = fatPer100g,
                fiberPer100g = fiberPer100g,
                sugarPer100g = sugarPer100g
            )
        )
    }

    fun scaleFromGrams(
        portionGrams: Double,
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        fiberPer100g: Double? = null,
        sugarPer100g: Double? = null
    ): ScaledMacros {
        val ratio = BigDecimal.valueOf(portionGrams).divide(BigDecimal.valueOf(100))
        fun scale(per100: Double): Double =
            BigDecimal.valueOf(per100).multiply(ratio).setScale(2, RoundingMode.HALF_UP).toDouble()

        return ScaledMacros(
            portionGrams = round2(portionGrams),
            kcal = scale(kcalPer100g),
            proteinG = scale(proteinPer100g),
            carbsG = scale(carbsPer100g),
            fatG = scale(fatPer100g),
            fiberG = fiberPer100g?.let(::scale),
            sugarG = sugarPer100g?.let(::scale)
        )
    }

    /** First-ever selection default (`G3`): `1.00 Serving` if present, else `100.00 g` (or `oz` equivalent). */
    fun defaultInitialPortion(
        defaultServingWeightG: Double?,
        unitSystem: UnitSystem
    ): Pair<PortionUnit, Double> {
        if (defaultServingWeightG != null && defaultServingWeightG > 0.0) {
            return PortionUnit.SERVING to 1.0
        }
        return if (unitSystem == UnitSystem.IMPERIAL) {
            PortionUnit.OUNCES to UnitConverter.gramsToOunces(100.0)
        } else {
            PortionUnit.GRAMS to 100.0
        }
    }

    fun validateQuickAdd(
        title: String,
        kcalRaw: String,
        proteinRaw: String = "",
        carbsRaw: String = "",
        fatRaw: String = "",
        photoCount: Int = 0
    ): EatDiaryValidationResult<ValidatedQuickAdd> {
        val trimmedTitle = title.trim()
        if (trimmedTitle.isEmpty() || trimmedTitle.length > MAX_NAME_LENGTH) {
            return EatDiaryValidationResult.Invalid(EatDiaryError.NAME_REQUIRED_OR_TOO_LONG)
        }

        val kcal = when (val p = parseWholeInt(kcalRaw)) {
            IntParse.Blank, IntParse.InvalidFormat ->
                return EatDiaryValidationResult.Invalid(EatDiaryError.INVALID_DECIMAL_FORMAT)
            IntParse.IntegerRequired ->
                return EatDiaryValidationResult.Invalid(EatDiaryError.INTEGER_REQUIRED)
            is IntParse.Ok -> {
                if (p.value < 0 || p.value > MAX_QUICK_ADD_KCAL) {
                    return EatDiaryValidationResult.Invalid(EatDiaryError.QUICK_KCAL_OUT_OF_RANGE)
                }
                p.value
            }
        }

        val protein = parseOptionalQuickAddMacro(proteinRaw)
            .let { if (it is EatDiaryValidationResult.Invalid) return it else (it as EatDiaryValidationResult.Valid).value }
        val carbs = parseOptionalQuickAddMacro(carbsRaw)
            .let { if (it is EatDiaryValidationResult.Invalid) return it else (it as EatDiaryValidationResult.Valid).value }
        val fat = parseOptionalQuickAddMacro(fatRaw)
            .let { if (it is EatDiaryValidationResult.Invalid) return it else (it as EatDiaryValidationResult.Valid).value }

        if (photoCount !in 0..MAX_PHOTOS_PER_MEAL) {
            return EatDiaryValidationResult.Invalid(EatDiaryError.PHOTO_LIMIT_EXCEEDED)
        }

        return EatDiaryValidationResult.Valid(
            ValidatedQuickAdd(
                title = trimmedTitle,
                kcal = kcal,
                proteinG = protein,
                carbsG = carbs,
                fatG = fat,
                photoCount = photoCount
            )
        )
    }

    fun validateWaterLog(
        rawAmount: String,
        unitSystem: UnitSystem
    ): EatDiaryValidationResult<Int> {
        val amountMl = when (unitSystem) {
            UnitSystem.METRIC -> when (val p = parseWholeInt(rawAmount)) {
                IntParse.Blank, IntParse.InvalidFormat ->
                    return EatDiaryValidationResult.Invalid(EatDiaryError.INVALID_DECIMAL_FORMAT)
                IntParse.IntegerRequired ->
                    return EatDiaryValidationResult.Invalid(EatDiaryError.INTEGER_REQUIRED)
                is IntParse.Ok -> p.value
            }
            UnitSystem.IMPERIAL -> when (val p = parseTwoDecimals(rawAmount)) {
                DecimalParse.Blank, DecimalParse.InvalidFormat ->
                    return EatDiaryValidationResult.Invalid(EatDiaryError.INVALID_DECIMAL_FORMAT)
                is DecimalParse.Ok -> {
                    if (p.value <= 0.0) {
                        return EatDiaryValidationResult.Invalid(EatDiaryError.WATER_OUT_OF_RANGE)
                    }
                    UnitConverter.flOzToMl(p.value)
                }
            }
        }
        if (amountMl <= 0 || amountMl > MAX_SINGLE_WATER_ML) {
            return EatDiaryValidationResult.Invalid(EatDiaryError.WATER_OUT_OF_RANGE)
        }
        return EatDiaryValidationResult.Valid(amountMl)
    }

    fun validateDailyGoals(
        calorieRaw: String,
        proteinRaw: String,
        carbsRaw: String,
        fatRaw: String,
        waterRaw: String,
        unitSystem: UnitSystem
    ): EatDiaryValidationResult<ValidatedDailyGoals> {
        val calories = when (val p = parseWholeInt(calorieRaw)) {
            IntParse.Blank, IntParse.InvalidFormat ->
                return EatDiaryValidationResult.Invalid(EatDiaryError.INVALID_DECIMAL_FORMAT)
            IntParse.IntegerRequired ->
                return EatDiaryValidationResult.Invalid(EatDiaryError.INTEGER_REQUIRED)
            is IntParse.Ok -> {
                if (p.value <= 0 || p.value > MAX_DAILY_CALORIE_GOAL_KCAL) {
                    return EatDiaryValidationResult.Invalid(EatDiaryError.GOAL_OUT_OF_RANGE)
                }
                p.value
            }
        }

        val protein = parseDailyMacroGoal(proteinRaw)
            .let { if (it is EatDiaryValidationResult.Invalid) return it else (it as EatDiaryValidationResult.Valid).value }
        val carbs = parseDailyMacroGoal(carbsRaw)
            .let { if (it is EatDiaryValidationResult.Invalid) return it else (it as EatDiaryValidationResult.Valid).value }
        val fat = parseDailyMacroGoal(fatRaw)
            .let { if (it is EatDiaryValidationResult.Invalid) return it else (it as EatDiaryValidationResult.Valid).value }

        val waterMl = when (unitSystem) {
            UnitSystem.METRIC -> when (val p = parseWholeInt(waterRaw)) {
                IntParse.Blank, IntParse.InvalidFormat ->
                    return EatDiaryValidationResult.Invalid(EatDiaryError.INVALID_DECIMAL_FORMAT)
                IntParse.IntegerRequired ->
                    return EatDiaryValidationResult.Invalid(EatDiaryError.INTEGER_REQUIRED)
                is IntParse.Ok -> p.value
            }
            UnitSystem.IMPERIAL -> when (val p = parseTwoDecimals(waterRaw)) {
                DecimalParse.Blank, DecimalParse.InvalidFormat ->
                    return EatDiaryValidationResult.Invalid(EatDiaryError.INVALID_DECIMAL_FORMAT)
                is DecimalParse.Ok -> {
                    if (p.value <= 0.0) {
                        return EatDiaryValidationResult.Invalid(EatDiaryError.GOAL_OUT_OF_RANGE)
                    }
                    UnitConverter.flOzToMl(p.value)
                }
            }
        }
        if (waterMl <= 0 || waterMl > MAX_DAILY_WATER_GOAL_ML) {
            return EatDiaryValidationResult.Invalid(EatDiaryError.GOAL_OUT_OF_RANGE)
        }

        return EatDiaryValidationResult.Valid(
            ValidatedDailyGoals(
                calorieKcal = calories,
                proteinG = protein,
                carbsG = carbs,
                fatG = fat,
                waterMl = waterMl
            )
        )
    }

    fun validateTimestamp(timestampMs: Long, nowMs: Long): EatDiaryError? = when {
        timestampMs < 0L -> EatDiaryError.TIMESTAMP_BEFORE_EPOCH
        timestampMs > nowMs -> EatDiaryError.ERROR_FUTURE_DATE
        else -> null
    }

    /** Wall-clock default slot preselection (`G6`): `05:00-10:59` Breakfast, `11:00-15:59` Lunch, `16:00-20:59` Dinner, `21:00-04:59` Snack. */
    fun defaultSlotForHourMinute(hour: Int, @Suppress("UNUSED_PARAMETER") minute: Int): MealSlot = when (hour) {
        in 5..10 -> MealSlot.BREAKFAST
        in 11..15 -> MealSlot.LUNCH
        in 16..20 -> MealSlot.DINNER
        else -> MealSlot.SNACK
    }

    /** Computes default timestamp (`nowMs` on Today, or slot default hour on past dates per `G5`). */
    fun defaultTimestampForDate(
        date: LocalDate,
        slot: MealSlot,
        isToday: Boolean,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long {
        if (isToday) return nowMs
        return date.atTime(slot.pastDateDefaultHour, 0)
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()
            .coerceAtLeast(0L)
    }

    private fun parseRequiredMacroPer100g(raw: String): EatDiaryValidationResult<Double> {
        return when (val p = parseTwoDecimals(raw)) {
            DecimalParse.Blank, DecimalParse.InvalidFormat ->
                EatDiaryValidationResult.Invalid(EatDiaryError.INVALID_DECIMAL_FORMAT)
            is DecimalParse.Ok -> {
                if (p.value < 0.0 || p.value > MAX_MACRO_PER_100G) {
                    EatDiaryValidationResult.Invalid(EatDiaryError.MACRO_PER_100G_OUT_OF_RANGE)
                } else {
                    EatDiaryValidationResult.Valid(p.value)
                }
            }
        }
    }

    private fun parseOptionalSubMacro(raw: String?): EatDiaryValidationResult<Double?> {
        return when (val p = parseTwoDecimals(raw)) {
            DecimalParse.Blank -> EatDiaryValidationResult.Valid(null)
            DecimalParse.InvalidFormat ->
                EatDiaryValidationResult.Invalid(EatDiaryError.INVALID_DECIMAL_FORMAT)
            is DecimalParse.Ok -> {
                if (p.value < 0.0 || p.value > MAX_MACRO_PER_100G) {
                    EatDiaryValidationResult.Invalid(EatDiaryError.SUB_MACRO_OUT_OF_RANGE)
                } else {
                    EatDiaryValidationResult.Valid(p.value)
                }
            }
        }
    }

    private fun parseOptionalQuickAddMacro(raw: String?): EatDiaryValidationResult<Double> {
        return when (val p = parseTwoDecimals(raw)) {
            DecimalParse.Blank -> EatDiaryValidationResult.Valid(0.0)
            DecimalParse.InvalidFormat ->
                EatDiaryValidationResult.Invalid(EatDiaryError.INVALID_DECIMAL_FORMAT)
            is DecimalParse.Ok -> {
                if (p.value < 0.0 || p.value > MAX_QUICK_ADD_MACRO_G) {
                    EatDiaryValidationResult.Invalid(EatDiaryError.QUICK_MACRO_OUT_OF_RANGE)
                } else {
                    EatDiaryValidationResult.Valid(p.value)
                }
            }
        }
    }

    private fun parseDailyMacroGoal(raw: String): EatDiaryValidationResult<Double> {
        return when (val p = parseTwoDecimals(raw)) {
            DecimalParse.Blank, DecimalParse.InvalidFormat ->
                EatDiaryValidationResult.Invalid(EatDiaryError.INVALID_DECIMAL_FORMAT)
            is DecimalParse.Ok -> {
                if (p.value <= 0.0 || p.value > MAX_DAILY_MACRO_GOAL_G) {
                    EatDiaryValidationResult.Invalid(EatDiaryError.GOAL_OUT_OF_RANGE)
                } else {
                    EatDiaryValidationResult.Valid(p.value)
                }
            }
        }
    }

    private fun parseTwoDecimals(raw: String?): DecimalParse {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return DecimalParse.Blank
        val normalized = text.replace(',', '.')
        if (!TWO_DECIMAL_PATTERN.matches(normalized)) return DecimalParse.InvalidFormat
        val parsed = normalized.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return DecimalParse.InvalidFormat
        return DecimalParse.Ok(parsed)
    }

    private fun parseWholeInt(raw: String?): IntParse {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return IntParse.Blank
        val normalized = text.replace(',', '.')
        if (!INTEGER_PATTERN.matches(normalized)) {
            return if (GENERIC_NUMBER_PATTERN.matches(normalized)) {
                IntParse.IntegerRequired
            } else {
                IntParse.InvalidFormat
            }
        }
        val parsed = normalized.toIntOrNull() ?: return IntParse.InvalidFormat
        return IntParse.Ok(parsed)
    }

    private fun round2(value: Double): Double =
        BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toDouble()
}
