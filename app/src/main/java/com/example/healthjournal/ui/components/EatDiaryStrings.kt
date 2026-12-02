package com.example.healthjournal.ui.components

import com.example.healthjournal.R
import com.example.healthjournal.domain.EatDiaryError
import com.example.healthjournal.domain.MealSlot
import java.math.BigDecimal
import java.math.RoundingMode

/** Maps typed domain validation errors to localized string resources. */
fun EatDiaryError.toStringRes(): Int = when (this) {
    EatDiaryError.NAME_REQUIRED_OR_TOO_LONG -> R.string.eat_diary_error_name_required
    EatDiaryError.LABEL_TOO_LONG -> R.string.eat_diary_error_label_too_long
    EatDiaryError.SERVING_WEIGHT_REQUIRED_FOR_LABEL -> R.string.eat_diary_error_serving_weight_required
    EatDiaryError.SERVING_WEIGHT_OUT_OF_RANGE -> R.string.eat_diary_error_serving_weight_range
    EatDiaryError.KCAL_PER_100G_OUT_OF_RANGE -> R.string.eat_diary_error_kcal_100g_range
    EatDiaryError.MACRO_PER_100G_OUT_OF_RANGE -> R.string.eat_diary_error_macro_100g_range
    EatDiaryError.MACRO_SUM_EXCEEDS_105G -> R.string.eat_diary_error_macro_sum_105
    EatDiaryError.SUB_MACRO_OUT_OF_RANGE -> R.string.eat_diary_error_sub_macro_range
    EatDiaryError.SUGAR_EXCEEDS_CARBS -> R.string.eat_diary_error_sugar_exceeds_carbs
    EatDiaryError.PORTION_OUT_OF_RANGE -> R.string.eat_diary_error_portion_range
    EatDiaryError.QUICK_KCAL_OUT_OF_RANGE -> R.string.eat_diary_error_quick_kcal_range
    EatDiaryError.QUICK_MACRO_OUT_OF_RANGE -> R.string.eat_diary_error_quick_macro_range
    EatDiaryError.PHOTO_LIMIT_EXCEEDED -> R.string.eat_diary_error_photo_limit
    EatDiaryError.WATER_OUT_OF_RANGE -> R.string.eat_diary_error_water_range
    EatDiaryError.GOAL_OUT_OF_RANGE -> R.string.eat_diary_error_goal_range
    EatDiaryError.INTEGER_REQUIRED -> R.string.eat_diary_error_integer_required
    EatDiaryError.INVALID_DECIMAL_FORMAT -> R.string.eat_diary_error_invalid_decimal
    EatDiaryError.TIMESTAMP_BEFORE_EPOCH -> R.string.eat_diary_error_timestamp_before_epoch
    EatDiaryError.ERROR_FUTURE_DATE -> R.string.eat_diary_error_future_date
}

fun MealSlot.toStringRes(): Int = when (this) {
    MealSlot.BREAKFAST -> R.string.eat_diary_slot_breakfast
    MealSlot.LUNCH -> R.string.eat_diary_slot_lunch
    MealSlot.DINNER -> R.string.eat_diary_slot_dinner
    MealSlot.SNACK -> R.string.eat_diary_slot_snack
}

/** Formats numbers cleanly with period decimal and no thousands separators (up to 2 decimals). */
fun formatCleanNumber(value: Double): String {
    val bd = BigDecimal.valueOf(value)
        .setScale(2, RoundingMode.HALF_UP)
        .stripTrailingZeros()
    return if (bd.compareTo(BigDecimal.ZERO) == 0) "0" else bd.toPlainString()
}
