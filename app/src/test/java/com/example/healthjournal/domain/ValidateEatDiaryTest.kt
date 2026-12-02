package com.example.healthjournal.domain

import com.example.healthjournal.data.local.UnitSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * Pure JVM unit tests for [ValidateEatDiary] covering all P1-P17 and R1-R2
 * validation bounds, unit-aware portion scaling, decimal separators, past-date
 * slot default hours, and wall-clock meal-slot preselection.
 */
class ValidateEatDiaryTest {

    // --- Custom Food Validation (P1-P7, R1) ---

    @Test
    fun `validateCustomFood accepts exact upper bounds with null serving`() {
        val result = ValidateEatDiary.validateCustomFood(
            name = "LipidMix",
            brand = "B".repeat(100),
            kcalPer100g = "900.00",
            proteinPer100g = "100.00",
            carbsPer100g = "5.00",
            fatPer100g = "0.00",
            fiberPer100g = "100.00",
            sugarPer100g = "5.00",
            servingLabel = null,
            servingWeightG = null
        )

        assertTrue(result is EatDiaryValidationResult.Valid)
        val food = (result as EatDiaryValidationResult.Valid).value
        assertEquals("LipidMix", food.name)
        assertEquals(100, food.brand!!.length)
        assertEquals(900.00, food.kcalPer100g, 0.0001)
        assertEquals(100.00, food.proteinPer100g, 0.0001)
        assertEquals(5.00, food.carbsPer100g, 0.0001)
        assertEquals(0.00, food.fatPer100g, 0.0001)
        assertEquals(100.00, food.fiberPer100g!!, 0.0001)
        assertEquals(5.00, food.sugarPer100g!!, 0.0001)
        assertNull(food.defaultServingLabel)
        assertNull(food.defaultServingWeightG)
    }

    @Test
    fun `validateCustomFood accepts lower bounds and comma decimal separators`() {
        val result = ValidateEatDiary.validateCustomFood(
            name = "  Яй  ",
            brand = "Б",
            kcalPer100g = "0,01",
            proteinPer100g = "0,01",
            carbsPer100g = "0,00",
            fatPer100g = "0,00",
            fiberPer100g = "0,01",
            sugarPer100g = "0,00",
            servingLabel = "",
            servingWeightG = "0,01"
        )

        assertTrue(result is EatDiaryValidationResult.Valid)
        val food = (result as EatDiaryValidationResult.Valid).value
        assertEquals("Яй", food.name)
        assertNull(food.defaultServingLabel)
        assertEquals(0.01, food.defaultServingWeightG!!, 0.0001)
        assertEquals(0.01, food.kcalPer100g, 0.0001)
    }

    @Test
    fun `validateCustomFood accepts max 200 char name and rejects blank whitespace or 201`() {
        val maxOk = ValidateEatDiary.validateCustomFood(
            name = "A".repeat(200),
            kcalPer100g = "100",
            proteinPer100g = "10",
            carbsPer100g = "10",
            fatPer100g = "2"
        )
        assertTrue(maxOk is EatDiaryValidationResult.Valid)

        for (badName in listOf("", "   ", "A".repeat(201))) {
            val bad = ValidateEatDiary.validateCustomFood(
                name = badName,
                kcalPer100g = "100",
                proteinPer100g = "10",
                carbsPer100g = "10",
                fatPer100g = "2"
            )
            assertEquals(
                EatDiaryValidationResult.Invalid(EatDiaryError.NAME_REQUIRED_OR_TOO_LONG),
                bad
            )
        }
    }

    @Test
    fun `validateCustomFood rejects 101 char brand or servingLabel and label without weight`() {
        val tooLongBrand = ValidateEatDiary.validateCustomFood(
            name = "Yogurt",
            brand = "B".repeat(101),
            kcalPer100g = "60",
            proteinPer100g = "5",
            carbsPer100g = "4",
            fatPer100g = "2"
        )
        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.LABEL_TOO_LONG), tooLongBrand)

        val tooLongServing = ValidateEatDiary.validateCustomFood(
            name = "Yogurt",
            kcalPer100g = "60",
            proteinPer100g = "5",
            carbsPer100g = "4",
            fatPer100g = "2",
            servingLabel = "S".repeat(101),
            servingWeightG = "100"
        )
        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.LABEL_TOO_LONG), tooLongServing)

        val labelWithoutWeight = ValidateEatDiary.validateCustomFood(
            name = "Milk",
            kcalPer100g = "50",
            proteinPer100g = "3.4",
            carbsPer100g = "4.8",
            fatPer100g = "2",
            servingLabel = "cup",
            servingWeightG = ""
        )
        assertEquals(
            EatDiaryValidationResult.Invalid(EatDiaryError.SERVING_WEIGHT_REQUIRED_FOR_LABEL),
            labelWithoutWeight
        )
    }

    @Test
    fun `validateCustomFood rejects invalid kcalPer100g decimals and precision over 2 dp`() {
        assertEquals(
            EatDiaryValidationResult.Invalid(EatDiaryError.KCAL_PER_100G_OUT_OF_RANGE),
            ValidateEatDiary.validateCustomFood("Test", kcalPer100g = "-0.01", proteinPer100g = "0", carbsPer100g = "0", fatPer100g = "0")
        )
        assertEquals(
            EatDiaryValidationResult.Invalid(EatDiaryError.KCAL_PER_100G_OUT_OF_RANGE),
            ValidateEatDiary.validateCustomFood("Test", kcalPer100g = "900.01", proteinPer100g = "0", carbsPer100g = "0", fatPer100g = "100")
        )
        assertEquals(
            EatDiaryValidationResult.Invalid(EatDiaryError.INVALID_DECIMAL_FORMAT),
            ValidateEatDiary.validateCustomFood("Test", kcalPer100g = "12.3.4", proteinPer100g = "1", carbsPer100g = "1", fatPer100g = "1")
        )
        assertEquals(
            EatDiaryValidationResult.Invalid(EatDiaryError.INVALID_DECIMAL_FORMAT),
            ValidateEatDiary.validateCustomFood("Test", kcalPer100g = "100.123", proteinPer100g = "1", carbsPer100g = "1", fatPer100g = "1")
        )
    }

    @Test
    fun `validateCustomFood checks macro range, 105g sum, fiber, and sugar le carbs`() {
        assertEquals(
            EatDiaryValidationResult.Invalid(EatDiaryError.MACRO_PER_100G_OUT_OF_RANGE),
            ValidateEatDiary.validateCustomFood("Test", kcalPer100g = "100", proteinPer100g = "-0.01", carbsPer100g = "10", fatPer100g = "5")
        )
        assertEquals(
            EatDiaryValidationResult.Invalid(EatDiaryError.MACRO_PER_100G_OUT_OF_RANGE),
            ValidateEatDiary.validateCustomFood("Test", kcalPer100g = "400", proteinPer100g = "0", carbsPer100g = "100.01", fatPer100g = "0")
        )
        assertEquals(
            EatDiaryValidationResult.Invalid(EatDiaryError.MACRO_SUM_EXCEEDS_105G),
            ValidateEatDiary.validateCustomFood("Test", kcalPer100g = "545", proteinPer100g = "40.00", carbsPer100g = "40.00", fatPer100g = "25.01")
        )
        assertEquals(
            EatDiaryValidationResult.Invalid(EatDiaryError.SUB_MACRO_OUT_OF_RANGE),
            ValidateEatDiary.validateCustomFood("Test", kcalPer100g = "100", proteinPer100g = "5", carbsPer100g = "10", fatPer100g = "2", fiberPer100g = "-0.01")
        )
        assertEquals(
            EatDiaryValidationResult.Invalid(EatDiaryError.SUB_MACRO_OUT_OF_RANGE),
            ValidateEatDiary.validateCustomFood("Test", kcalPer100g = "100", proteinPer100g = "5", carbsPer100g = "10", fatPer100g = "2", fiberPer100g = "100.01")
        )
        assertEquals(
            EatDiaryValidationResult.Invalid(EatDiaryError.SUGAR_EXCEEDS_CARBS),
            ValidateEatDiary.validateCustomFood("Test", kcalPer100g = "100", proteinPer100g = "5", carbsPer100g = "5.00", fatPer100g = "2", sugarPer100g = "5.01")
        )
    }

    @Test
    fun `validateCustomFood validates defaultServingWeightG between 0 and 5000 inclusive`() {
        for (badWeight in listOf("0.00", "-0.01", "5000.01")) {
            assertEquals(
                EatDiaryValidationResult.Invalid(EatDiaryError.SERVING_WEIGHT_OUT_OF_RANGE),
                ValidateEatDiary.validateCustomFood("Test", kcalPer100g = "100", proteinPer100g = "5", carbsPer100g = "5", fatPer100g = "2", servingWeightG = badWeight)
            )
        }
        assertTrue(
            ValidateEatDiary.validateCustomFood("Test", kcalPer100g = "100", proteinPer100g = "5", carbsPer100g = "5", fatPer100g = "2", servingWeightG = "5000.00") is EatDiaryValidationResult.Valid
        )
    }

    // --- Portion Scaling & First-Time Defaults (P8, G2, G3, G8) ---

    @Test
    fun `validateAndScalePortion enforces up to 5000g across grams, oz, serving, and per100g`() {
        val ozValid = ValidateEatDiary.validateAndScalePortion(
            quantityRaw = "176.36",
            unit = PortionUnit.OUNCES,
            kcalPer100g = 100.0,
            proteinPer100g = 10.0,
            carbsPer100g = 10.0,
            fatPer100g = 2.0,
            fiberPer100g = 5.0,
            sugarPer100g = 1.0
        )
        assertTrue(ozValid is EatDiaryValidationResult.Valid)
        assertEquals(4999.72, (ozValid as EatDiaryValidationResult.Valid).value.portionGrams, 0.01)

        val ozTooLarge = ValidateEatDiary.validateAndScalePortion(
            quantityRaw = "176.37",
            unit = PortionUnit.OUNCES,
            kcalPer100g = 100.0,
            proteinPer100g = 10.0,
            carbsPer100g = 10.0,
            fatPer100g = 2.0
        )
        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.PORTION_OUT_OF_RANGE), ozTooLarge)

        val servingTooLarge = ValidateEatDiary.validateAndScalePortion(
            quantityRaw = "2.00",
            unit = PortionUnit.SERVING,
            defaultServingWeightG = 2500.01,
            kcalPer100g = 100.0,
            proteinPer100g = 10.0,
            carbsPer100g = 10.0,
            fatPer100g = 2.0
        )
        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.PORTION_OUT_OF_RANGE), servingTooLarge)

        val servingOk = ValidateEatDiary.validateAndScalePortion(
            quantityRaw = "1.00",
            unit = PortionUnit.SERVING,
            defaultServingWeightG = 5000.00,
            kcalPer100g = 899.99,
            proteinPer100g = 99.99,
            carbsPer100g = 5.00,
            fatPer100g = 0.00,
            fiberPer100g = 99.99,
            sugarPer100g = 4.99
        )
        assertTrue(servingOk is EatDiaryValidationResult.Valid)
        val scaled = (servingOk as EatDiaryValidationResult.Valid).value
        assertEquals(5000.00, scaled.portionGrams, 0.001)
        assertEquals(4999.50, scaled.fiberG!!, 0.01)
        assertEquals(249.50, scaled.sugarG!!, 0.01)

        for (badG in listOf("0.00", "-0.01", "5000.01")) {
            assertEquals(
                EatDiaryValidationResult.Invalid(EatDiaryError.PORTION_OUT_OF_RANGE),
                ValidateEatDiary.validateAndScalePortion(badG, PortionUnit.GRAMS, null, 100.0, 10.0, 10.0, 2.0)
            )
        }
    }

    @Test
    fun `defaultInitialPortion uses 1 Serving when available else 100g or oz equivalent`() {
        val withServing = ValidateEatDiary.defaultInitialPortion(defaultServingWeightG = 30.0, unitSystem = UnitSystem.IMPERIAL)
        assertEquals(PortionUnit.SERVING, withServing.first)
        assertEquals(1.0, withServing.second, 0.0001)

        val metricNoServing = ValidateEatDiary.defaultInitialPortion(defaultServingWeightG = null, unitSystem = UnitSystem.METRIC)
        assertEquals(PortionUnit.GRAMS, metricNoServing.first)
        assertEquals(100.0, metricNoServing.second, 0.0001)

        val imperialNoServing = ValidateEatDiary.defaultInitialPortion(defaultServingWeightG = null, unitSystem = UnitSystem.IMPERIAL)
        assertEquals(PortionUnit.OUNCES, imperialNoServing.first)
        assertEquals(3.53, imperialNoServing.second, 0.01)
    }

    // --- Quick-Add & Photos (P9, P10, P15) ---

    @Test
    fun `validateQuickAdd requires whole integer kcal 0 to 10000 and optional macros 0 to 2000`() {
        val valid = ValidateEatDiary.validateQuickAdd(title = "Бульон", kcalRaw = "1", proteinRaw = "0,01", carbsRaw = "", fatRaw = "", photoCount = 5)
        assertTrue(valid is EatDiaryValidationResult.Valid)
        val qa = (valid as EatDiaryValidationResult.Valid).value
        assertEquals(1, qa.kcal)
        assertEquals(0.01, qa.proteinG, 0.0001)
        assertEquals(0.0, qa.carbsG, 0.0001)

        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.QUICK_KCAL_OUT_OF_RANGE), ValidateEatDiary.validateQuickAdd("Snack", "-1", "", "", "", 0))
        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.QUICK_KCAL_OUT_OF_RANGE), ValidateEatDiary.validateQuickAdd("Snack", "10001", "", "", "", 0))
        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.INTEGER_REQUIRED), ValidateEatDiary.validateQuickAdd("Snack", "100.5", "", "", "", 0))
        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.QUICK_MACRO_OUT_OF_RANGE), ValidateEatDiary.validateQuickAdd("Snack", "200", "-0.01", "", "", 0))
        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.QUICK_MACRO_OUT_OF_RANGE), ValidateEatDiary.validateQuickAdd("Snack", "8000", "", "2000.01", "", 0))
        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.PHOTO_LIMIT_EXCEEDED), ValidateEatDiary.validateQuickAdd("Snack", "200", "", "", "", 6))
    }

    // --- Water & Daily Goals (P11-P14) ---

    @Test
    fun `validateWaterLog enforces positive up to 5000 ml in Metric and Imperial`() {
        assertEquals(EatDiaryValidationResult.Valid(1), ValidateEatDiary.validateWaterLog("1", UnitSystem.METRIC))
        assertEquals(EatDiaryValidationResult.Valid(5000), ValidateEatDiary.validateWaterLog("5000", UnitSystem.METRIC))
        assertEquals(EatDiaryValidationResult.Valid(5000), ValidateEatDiary.validateWaterLog("169,07", UnitSystem.IMPERIAL))

        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.WATER_OUT_OF_RANGE), ValidateEatDiary.validateWaterLog("0", UnitSystem.METRIC))
        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.WATER_OUT_OF_RANGE), ValidateEatDiary.validateWaterLog("-1", UnitSystem.METRIC))
        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.WATER_OUT_OF_RANGE), ValidateEatDiary.validateWaterLog("5001", UnitSystem.METRIC))
        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.WATER_OUT_OF_RANGE), ValidateEatDiary.validateWaterLog("169.09", UnitSystem.IMPERIAL))
        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.INTEGER_REQUIRED), ValidateEatDiary.validateWaterLog("250.5", UnitSystem.METRIC))
    }

    @Test
    fun `validateDailyGoals enforces calorie, macro, and water positive upper limits`() {
        val minOk = ValidateEatDiary.validateDailyGoals("1", "0.01", "0.01", "0.01", "1", UnitSystem.METRIC)
        assertTrue(minOk is EatDiaryValidationResult.Valid)

        val maxImperialOk = ValidateEatDiary.validateDailyGoals("15000", "1999.99", "2000.00", "70.00", "507.21", UnitSystem.IMPERIAL)
        assertTrue(maxImperialOk is EatDiaryValidationResult.Valid)
        assertEquals(15000, (maxImperialOk as EatDiaryValidationResult.Valid).value.waterMl)

        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.GOAL_OUT_OF_RANGE), ValidateEatDiary.validateDailyGoals("0", "120", "220", "70", "2000", UnitSystem.METRIC))
        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.GOAL_OUT_OF_RANGE), ValidateEatDiary.validateDailyGoals("15001", "120", "220", "70", "2000", UnitSystem.METRIC))
        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.GOAL_OUT_OF_RANGE), ValidateEatDiary.validateDailyGoals("2000", "0.00", "220", "70", "2000", UnitSystem.METRIC))
        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.GOAL_OUT_OF_RANGE), ValidateEatDiary.validateDailyGoals("2000", "120", "-0.01", "70", "2000", UnitSystem.METRIC))
        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.GOAL_OUT_OF_RANGE), ValidateEatDiary.validateDailyGoals("2000", "120", "220", "2000.01", "2000", UnitSystem.METRIC))
        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.GOAL_OUT_OF_RANGE), ValidateEatDiary.validateDailyGoals("2000", "120", "220", "70", "0", UnitSystem.METRIC))
        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.GOAL_OUT_OF_RANGE), ValidateEatDiary.validateDailyGoals("2000", "120", "220", "70", "15001", UnitSystem.METRIC))
        assertEquals(EatDiaryValidationResult.Invalid(EatDiaryError.GOAL_OUT_OF_RANGE), ValidateEatDiary.validateDailyGoals("2000", "120", "220", "70", "507.23", UnitSystem.IMPERIAL))
    }

    // --- Timestamps & Meal-Slot Defaults (P16, P17, G4, G5) ---

    @Test
    fun `validateTimestamp enforces epoch 0 up to nowMs`() {
        val now = 1_764_250_000_000L
        assertNull(ValidateEatDiary.validateTimestamp(0L, now))
        assertNull(ValidateEatDiary.validateTimestamp(now - 1L, now))
        assertNull(ValidateEatDiary.validateTimestamp(now, now))
        assertEquals(EatDiaryError.TIMESTAMP_BEFORE_EPOCH, ValidateEatDiary.validateTimestamp(-1L, now))
        assertEquals(EatDiaryError.ERROR_FUTURE_DATE, ValidateEatDiary.validateTimestamp(now + 1L, now))
    }

    @Test
    fun `defaultSlotForHourOfDay and pastDateSlotTimestamp follow G5 and G6`() {
        assertEquals(MealSlot.SNACK, ValidateEatDiary.defaultSlotForHourMinute(4, 59))
        assertEquals(MealSlot.BREAKFAST, ValidateEatDiary.defaultSlotForHourMinute(5, 0))
        assertEquals(MealSlot.BREAKFAST, ValidateEatDiary.defaultSlotForHourMinute(10, 59))
        assertEquals(MealSlot.LUNCH, ValidateEatDiary.defaultSlotForHourMinute(11, 0))
        assertEquals(MealSlot.LUNCH, ValidateEatDiary.defaultSlotForHourMinute(15, 59))
        assertEquals(MealSlot.DINNER, ValidateEatDiary.defaultSlotForHourMinute(16, 0))
        assertEquals(MealSlot.DINNER, ValidateEatDiary.defaultSlotForHourMinute(20, 59))
        assertEquals(MealSlot.SNACK, ValidateEatDiary.defaultSlotForHourMinute(21, 0))
        assertEquals(MealSlot.SNACK, ValidateEatDiary.defaultSlotForHourMinute(23, 59))
        assertEquals(MealSlot.SNACK, ValidateEatDiary.defaultSlotForHourMinute(0, 0))

        assertEquals(8, MealSlot.BREAKFAST.pastDateDefaultHour)
        assertEquals(13, MealSlot.LUNCH.pastDateDefaultHour)
        assertEquals(19, MealSlot.DINNER.pastDateDefaultHour)
        assertEquals(16, MealSlot.SNACK.pastDateDefaultHour)

        val zone = ZoneId.of("UTC")
        val yesterday = LocalDate.of(2026, 11, 26)
        val lunchMs = ValidateEatDiary.defaultTimestampForDate(yesterday, MealSlot.LUNCH, isToday = false, nowMs = 1_764_250_000_000L, zoneId = zone)
        val expectedLunchMs = yesterday.atTime(13, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expectedLunchMs, lunchMs)
        assertFalse(lunchMs == 0L)
    }
}
