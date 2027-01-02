package com.example.healthjournal.core.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class CoreSharedDomainTest {

    @Test
    fun unitConverter_metricAndImperialParity() {
        assertEquals(70.9, CoreUnitConverter.cmToInches(180.0), 0.01)
        assertEquals(180.1, CoreUnitConverter.inchesToCm(70.9), 0.1)
        assertEquals(154.3, CoreUnitConverter.kgToLbs(70.0), 0.1)
        assertEquals(70.0, CoreUnitConverter.lbsToKg(154.3), 0.05)
        assertEquals(99.1, CoreUnitConverter.mmolToMgdl(5.5), 0.1)
        assertEquals(5.49, CoreUnitConverter.mgdlToMmol(99.0), 0.01)
        assertEquals(97.9, CoreUnitConverter.celsiusToFahrenheit(36.6), 0.1)
        assertEquals(36.6, CoreUnitConverter.fahrenheitToCelsius(97.9), 0.1)
        assertEquals(3.53, CoreUnitConverter.gramsToOunces(100.0), 0.01)
        assertEquals(100.0, CoreUnitConverter.ouncesToGrams(3.5274), 0.01)
        assertEquals(250, CoreUnitConverter.flOzToMl(8.45))
        assertEquals(8.5, CoreUnitConverter.mlToFlOz(250), 0.1)
        assertEquals(8.45, CoreUnitConverter.mlToFlOzTwoDecimals(250), 0.01)
        assertEquals("123.45", CoreUnitConverter.sanitizeDecimalInput("12a3.4.56"))
        assertEquals(CoreFeetInches(5, 10.9), CoreUnitConverter.cmToFeetInches(180.0))
        assertEquals(180.1, CoreUnitConverter.feetInchesToCm(5, 10.9), 0.1)
    }

    @Test
    fun vitalValidation_clinicalDefaultsAndBloodPressureRules() {
        val bpDefault = CoreVitalValidation.clinicalDefault(CoreVitalCategory.BLOOD_PRESSURE, CoreUnitSystem.METRIC)
        assertEquals("120", bpDefault.systolic)
        assertEquals("80", bpDefault.diastolic)
        assertTrue(bpDefault.skipHeartRateDefault)
        assertNull(bpDefault.heartRate)

        val glucoseImperial = CoreVitalValidation.clinicalDefault(CoreVitalCategory.BLOOD_GLUCOSE, CoreUnitSystem.IMPERIAL)
        assertEquals("99", glucoseImperial.primaryDisplayValue)
        assertEquals("5.5", CoreVitalValidation.formatGlucoseDisplay(5.5, CoreUnitSystem.METRIC))
        assertEquals("99", CoreVitalValidation.formatGlucoseDisplay(5.5, CoreUnitSystem.IMPERIAL))
        assertEquals(5.49, CoreVitalValidation.toCanonicalGlucoseMmol(99.0, CoreUnitSystem.IMPERIAL), 0.01)
        assertEquals(37.0, CoreVitalValidation.toCanonicalTempC(98.6, CoreUnitSystem.IMPERIAL), 0.01)
        assertEquals("98.6", CoreVitalValidation.formatTempDisplay(37.0, CoreUnitSystem.IMPERIAL))
        assertEquals("37", CoreVitalValidation.formatTempDisplay(37.0, CoreUnitSystem.METRIC))

        val tempImperial = CoreVitalValidation.clinicalDefault(CoreVitalCategory.BODY_TEMPERATURE, CoreUnitSystem.IMPERIAL)
        assertEquals("97.9", tempImperial.primaryDisplayValue)

        assertTrue(CoreVitalValidation.validateBloodPressure(120, 80, null).isValid)
        assertFalse(CoreVitalValidation.validateBloodPressure(80, 80, null).isValid)
        assertFalse(CoreVitalValidation.validateBloodPressure(49, 40, null).isValid)
        assertFalse(CoreVitalValidation.validateBloodPressure(120, 80, 19).isValid)
        assertTrue(CoreVitalValidation.validateBloodPressure(120, 80, 72).isValid)

        assertTrue(CoreVitalValidation.validateHeartRate(70).isValid)
        assertFalse(CoreVitalValidation.validateHeartRate(301).isValid)

        assertTrue(CoreVitalValidation.validateGlucose(5.5, CoreUnitSystem.METRIC).isValid)
        assertTrue(CoreVitalValidation.validateGlucose(99.0, CoreUnitSystem.IMPERIAL).isValid)
        assertFalse(CoreVitalValidation.validateGlucose(0.5, CoreUnitSystem.METRIC).isValid)

        assertTrue(CoreVitalValidation.validateTemperature(36.6, CoreUnitSystem.METRIC).isValid)
        assertTrue(CoreVitalValidation.validateTemperature(97.9, CoreUnitSystem.IMPERIAL).isValid)
        assertFalse(CoreVitalValidation.validateTemperature(50.0, CoreUnitSystem.METRIC).isValid)

        assertTrue(CoreVitalValidation.validateSpo2(98).isValid)
        assertFalse(CoreVitalValidation.validateSpo2(101).isValid)
    }

    @Test
    fun hydrationValidation_presetsBoundsAndLocalDate() {
        assertEquals(250, CoreHydrationValidation.METRIC_PRESET_ML)
        assertEquals(8, CoreHydrationValidation.IMPERIAL_PRESET_FL_OZ)
        assertEquals(237, CoreHydrationValidation.presetAmountMl(CoreUnitSystem.IMPERIAL))
        assertEquals(250, CoreHydrationValidation.presetAmountMl(CoreUnitSystem.METRIC))

        assertTrue(CoreHydrationValidation.validateAmountMl(1))
        assertTrue(CoreHydrationValidation.validateAmountMl(5000))
        assertFalse(CoreHydrationValidation.validateAmountMl(0))
        assertFalse(CoreHydrationValidation.validateAmountMl(5001))

        val instant = Instant.parse("2026-12-24T00:30:00Z")
        assertEquals("2026-12-24", CoreHydrationValidation.captureLocalDate(instant.toEpochMilli(), ZoneId.of("UTC")))
        assertEquals("2026-12-23", CoreHydrationValidation.captureLocalDate(instant.toEpochMilli(), ZoneId.of("America/New_York")))
    }

    @Test
    fun workoutDomain_caloriesAndDeterministicIds() {
        assertEquals(10, CoreWorkoutType.entries.size)
        assertEquals(343.0, CoreWorkoutDomain.estimateCalories(CoreWorkoutType.RUN, 30.0, 70.0), 0.1)
        assertEquals(
            343.0,
            CoreWorkoutDomain.resolveCalories(CoreWorkoutType.RUN, 30.0, 70.0, measuredCalories = null),
            0.1
        )
        assertEquals(
            412.5,
            CoreWorkoutDomain.resolveCalories(CoreWorkoutType.RUN, 30.0, 70.0, measuredCalories = 412.5),
            0.01
        )
        assertEquals("workout_entry_abc-123", CoreWorkoutDomain.linkedJournalEntryId("abc-123"))
        assertEquals("hj_workout_abc-123", CoreWorkoutDomain.healthConnectClientRecordId("abc-123"))
        assertEquals("30 min · 343 kcal", CoreWorkoutDomain.formatSummaryLine(durationMinutes = 30, calories = 343.2))

        val matrix = CoreWorkoutDomain.buildStrengthMatrixFromPreset(
            listOf(CorePresetExercise("bench", "Bench Press", targetSets = 2, defaultReps = 8, defaultWeightKg = 60.0, restSeconds = 90))
        ) { e, s -> "s-$e-$s" }
        assertEquals(1, matrix.size)
        assertEquals("Bench Press", matrix[0].name)
        assertEquals(2, matrix[0].sets.size)
        assertEquals(0.0, CoreWorkoutDomain.calculateTonnageKg(matrix), 0.01)
        val completedOne = matrix.map { ex ->
            ex.copy(sets = ex.sets.mapIndexed { idx, st -> if (idx == 0) st.copy(completed = true) else st })
        }
        assertEquals(480.0, CoreWorkoutDomain.calculateTonnageKg(completedOne), 0.01)
    }

    @Test
    fun formatWorkoutJournalDescription_includesExercisesWeightsRepsWarmupAndEscapesHtml() {
        val exercises = listOf(
            CoreStrengthExercise(
                id = "ex-1",
                name = "Bench & Press",
                targetSets = 3,
                sets = listOf(
                    CoreStrengthSet("s1", kg = 60.0, reps = 8, completed = true),
                    CoreStrengthSet("s2", kg = 62.5, reps = 6, completed = true),
                    CoreStrengthSet("s3", kg = 62.5, reps = 6, completed = false)
                )
            ),
            CoreStrengthExercise(
                id = "ex-2",
                name = "Push-ups",
                targetSets = 2,
                sets = listOf(
                    CoreStrengthSet("b1", kg = 0.0, reps = 15, completed = true),
                    CoreStrengthSet("b2", kg = 0.0, reps = 12, completed = true)
                )
            ),
            CoreStrengthExercise(
                id = "ex-3",
                name = "Skipped Curl",
                targetSets = 2,
                sets = listOf(CoreStrengthSet("c1", kg = 15.0, reps = 10, completed = false))
            )
        )

        val formatted = CoreWorkoutDomain.formatWorkoutJournalDescription(
            type = CoreWorkoutType.FITNESS.name,
            elapsedSeconds = 1_800L,
            caloriesKcal = 290.0,
            routineName = "Push & Pull",
            warmupName = "Mobility <A>",
            warmupDurationSeconds = 180,
            warmupOutcome = CoreWarmupOutcome.COMPLETED.name,
            exercises = exercises,
            notes = "Felt strong!"
        )

        val expected = listOf(
            "Workout: Fitness, 30 min, 290 kcal",
            "Warm-up: Mobility &lt;A&gt; · 3 min · Completed",
            "Push &amp; Pull",
            "Bench &amp; Press: 2/3 sets · Set 1 60 kg (132.3 lb) × 8, Set 2 62.5 kg (137.8 lb) × 6",
            "Push-ups: 2 sets · Set 1 15 reps, Set 2 12 reps",
            "Skipped Curl: 0/2 sets · 15 kg (33.1 lb) × 10",
            "Tonnage: 855 kg (1885 lb)",
            "Felt strong!"
        ).joinToString("<br>")
        assertEquals(expected, formatted)

        val skippedWarmup = CoreWorkoutDomain.formatWorkoutJournalDescription(
            type = CoreWorkoutType.RUN.name,
            elapsedSeconds = 55L,
            caloriesKcal = 3.54,
            warmupName = "Jog",
            warmupDurationSeconds = 90,
            warmupOutcome = CoreWarmupOutcome.SKIPPED.name
        )
        assertEquals(
            "Workout: Run, 0.9 min, 3.5 kcal<br>Warm-up: Jog · 1.5 min · Skipped",
            skippedWarmup
        )

        val earlyFinishRoutine = CoreWorkoutDomain.formatWorkoutJournalDescription(
            type = CoreWorkoutType.FITNESS.name,
            elapsedSeconds = 55L,
            caloriesKcal = 4.0,
            routineName = "Chest & Triceps",
            warmupName = "Elipse",
            warmupDurationSeconds = 300,
            warmupOutcome = CoreWarmupOutcome.SKIPPED.name,
            exercises = listOf(
                CoreStrengthExercise(
                    id = "ex-early",
                    name = "Incline Press",
                    targetSets = 4,
                    targetReps = 10,
                    targetWeightKg = 27.5,
                    sets = listOf(CoreStrengthSet("s1", kg = 27.5, reps = 10, completed = false))
                )
            )
        )
        assertEquals(
            listOf(
                "Workout: Fitness, 0.9 min, 4 kcal",
                "Warm-up: Elipse · 5 min · Skipped",
                "Chest &amp; Triceps",
                "Incline Press: 0/4 sets · 27.5 kg (60.6 lb) × 10"
            ).joinToString("<br>"),
            earlyFinishRoutine
        )
    }

    @Test
    fun tagIdentityAndJournalNoteFormatter_boundsEscapingAndUtf8() {
        assertEquals("illness", CoreTagIdentity.canonical("  ILLNESS "))
        assertEquals(
            listOf("illness", "doctor"),
            CoreTagIdentity.canonicalDistinct(listOf("ILLNESS", " illness ", "", "Doctor"))
        )
        assertEquals(4, CoreWatchNoteTag.entries.size)

        val blank = CoreJournalNoteFormatter.validateAndFormat("   \n\t ", listOf(CoreWatchNoteTag.CHECKUP))
        assertTrue(blank is CoreNoteResult.Blank)

        val tooLong = CoreJournalNoteFormatter.validateAndFormat("a".repeat(2001), emptyList())
        assertTrue(tooLong is CoreNoteResult.TooLong)
        assertFalse(CoreJournalNoteFormatter.shouldShowCounter(1799))
        assertTrue(CoreJournalNoteFormatter.shouldShowCounter(1800))

        val ok = CoreJournalNoteFormatter.validateAndFormat(
            "  Привет <мир> & \"тест\" '1'\nвторая строка  ",
            listOf(CoreWatchNoteTag.DOCTOR, CoreWatchNoteTag.DOCTOR)
        )
        assertTrue(ok is CoreNoteResult.Valid)
        val valid = ok as CoreNoteResult.Valid
        assertEquals("Привет &lt;мир&gt; &amp; &quot;тест&quot; &#39;1&#39;<br>вторая строка", valid.htmlBody)
        assertEquals(listOf("doctor"), valid.canonicalTags)
    }
}
