package com.example.healthjournal.domain

/** Daily meal categories in display order with past-date default wall-clock hours (`G5`). */
enum class MealSlot(val pastDateDefaultHour: Int) {
    BREAKFAST(8),
    LUNCH(13),
    DINNER(19),
    SNACK(16);

    companion object {
        fun fromStored(raw: String): MealSlot =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SNACK
    }
}

/** Supported portion-entry units in the food portion adjuster (`FR-10`). */
enum class PortionUnit {
    PER_100G,
    SERVING,
    GRAMS,
    OUNCES;

    companion object {
        fun fromStored(raw: String): PortionUnit =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: GRAMS
    }
}

/** Typed validation errors for Eat Diary inputs, mapped to localized UI resources. */
enum class EatDiaryError {
    NAME_REQUIRED_OR_TOO_LONG,
    LABEL_TOO_LONG,
    SERVING_WEIGHT_REQUIRED_FOR_LABEL,
    SERVING_WEIGHT_OUT_OF_RANGE,
    KCAL_PER_100G_OUT_OF_RANGE,
    MACRO_PER_100G_OUT_OF_RANGE,
    MACRO_SUM_EXCEEDS_105G,
    SUB_MACRO_OUT_OF_RANGE,
    SUGAR_EXCEEDS_CARBS,
    PORTION_OUT_OF_RANGE,
    QUICK_KCAL_OUT_OF_RANGE,
    QUICK_MACRO_OUT_OF_RANGE,
    PHOTO_LIMIT_EXCEEDED,
    WATER_OUT_OF_RANGE,
    GOAL_OUT_OF_RANGE,
    INTEGER_REQUIRED,
    INVALID_DECIMAL_FORMAT,
    TIMESTAMP_BEFORE_EPOCH,
    ERROR_FUTURE_DATE
}

/** Computed macro snapshot scaled from a canonical per-100g food definition. */
data class ScaledMacros(
    val portionGrams: Double,
    val kcal: Double,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val fiberG: Double?,
    val sugarG: Double?
)

/** Validated custom food catalog definition ready for canonical metric persistence. */
data class ValidatedCustomFood(
    val name: String,
    val brand: String?,
    val kcalPer100g: Double,
    val proteinPer100g: Double,
    val carbsPer100g: Double,
    val fatPer100g: Double,
    val fiberPer100g: Double?,
    val sugarPer100g: Double?,
    val defaultServingLabel: String?,
    val defaultServingWeightG: Double?
)

/** Validated one-off Quick Add meal payload. */
data class ValidatedQuickAdd(
    val title: String,
    val kcal: Int,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val photoCount: Int
)

/** Validated per-profile daily nutrition and hydration targets. */
data class ValidatedDailyGoals(
    val calorieKcal: Int,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val waterMl: Int
)

sealed interface EatDiaryValidationResult<out T> {
    data class Valid<T>(val value: T) : EatDiaryValidationResult<T>
    data class Invalid(val error: EatDiaryError) : EatDiaryValidationResult<Nothing>
}
