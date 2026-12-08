package com.example.healthjournal.domain

import com.example.healthjournal.data.local.UnitSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the manual-vitals validation contract: every field is
 * optional, display-unit input parses back to canonical metric storage, and
 * errors are returned as typed codes so the UI can localize them.
 */
class ValidateVitalsTest {

    private fun input(
        systolic: String = "",
        diastolic: String = "",
        heartRate: String = "",
        glucose: String = "",
        temperature: String = "",
        spo2: String = ""
    ) = VitalsInput(
        systolic = systolic,
        diastolic = diastolic,
        heartRate = heartRate,
        glucose = glucose,
        temperature = temperature,
        spo2 = spo2
    )

    @Test
    fun blankInput_isValid_andParsesToEmptyVitals() {
        val errors = ValidateVitals.validate(input(), UnitSystem.METRIC)

        assertTrue(errors.isEmpty())
        assertEquals(EntryVitals(), ValidateVitals.toEntryVitals(input(), UnitSystem.METRIC))
    }

    @Test
    fun validMetricInput_producesNoErrors_andParsesCanonicalValues() {
        val raw = input(
            systolic = "120",
            diastolic = "80",
            heartRate = "72",
            glucose = "5.4",
            temperature = "36.6",
            spo2 = "98"
        )

        val errors = ValidateVitals.validate(raw, UnitSystem.METRIC)
        val vitals = ValidateVitals.toEntryVitals(raw, UnitSystem.METRIC)

        assertTrue(errors.isEmpty())
        assertEquals(
            EntryVitals(
                bpSystolic = 120.0,
                bpDiastolic = 80.0,
                heartRate = 72,
                bloodGlucoseMmol = 5.4,
                bodyTemperatureC = 36.6,
                spo2Percent = 98
            ),
            vitals
        )
    }

    @Test
    fun validImperialInput_convertsGlucoseAndTemperatureToCanonical() {
        val raw = input(
            systolic = "120",
            diastolic = "80",
            heartRate = "72",
            glucose = "97",
            temperature = "98.6",
            spo2 = "98"
        )

        val errors = ValidateVitals.validate(raw, UnitSystem.IMPERIAL)
        val vitals = ValidateVitals.toEntryVitals(raw, UnitSystem.IMPERIAL)

        assertTrue(errors.isEmpty())
        assertEquals(5.38, vitals!!.bloodGlucoseMmol!!, 0.001)
        assertEquals(37.0, vitals.bodyTemperatureC!!, 0.001)
    }

    @Test
    fun loneSystolic_reportsPairRequiredOnDiastolic() {
        val errors = ValidateVitals.validate(input(systolic = "120"), UnitSystem.METRIC)

        assertEquals(
            VitalsError.BloodPressurePairRequired,
            errors[VitalField.DIASTOLIC]
        )
        assertNull(errors[VitalField.SYSTOLIC])
    }

    @Test
    fun loneDiastolic_reportsPairRequiredOnSystolic() {
        val errors = ValidateVitals.validate(input(diastolic = "80"), UnitSystem.METRIC)

        assertEquals(
            VitalsError.BloodPressurePairRequired,
            errors[VitalField.SYSTOLIC]
        )
        assertNull(errors[VitalField.DIASTOLIC])
    }

    @Test
    fun systolicNotGreaterThanDiastolic_reportsRelationError() {
        val errors = ValidateVitals.validate(
            input(systolic = "80", diastolic = "80"),
            UnitSystem.METRIC
        )

        assertEquals(VitalsError.SystolicNotGreater, errors[VitalField.SYSTOLIC])
    }

    @Test
    fun bloodPressureOutOfRange_reportsBounds() {
        val errors = ValidateVitals.validate(
            input(systolic = "49", diastolic = "201"),
            UnitSystem.METRIC
        )

        assertEquals(
            VitalsError.OutOfRange(50.0, 300.0),
            errors[VitalField.SYSTOLIC]
        )
        assertEquals(
            VitalsError.OutOfRange(30.0, 200.0),
            errors[VitalField.DIASTOLIC]
        )
    }

    @Test
    fun boundaryValues_areAccepted() {
        val errors = ValidateVitals.validate(
            input(
                systolic = "300",
                diastolic = "30",
                heartRate = "300",
                glucose = "50",
                temperature = "45",
                spo2 = "100"
            ),
            UnitSystem.METRIC
        )

        assertTrue(errors.isEmpty())
    }

    @Test
    fun heartRateOutOfRange_reportsBounds() {
        val errors = ValidateVitals.validate(input(heartRate = "19"), UnitSystem.METRIC)

        assertEquals(
            VitalsError.OutOfRange(20.0, 300.0),
            errors[VitalField.HEART_RATE]
        )
    }

    @Test
    fun heartRateDecimal_reportsIntegerRequired() {
        val errors = ValidateVitals.validate(input(heartRate = "72.5"), UnitSystem.METRIC)

        assertEquals(VitalsError.IntegerRequired, errors[VitalField.HEART_RATE])
    }

    @Test
    fun glucoseOutOfRange_metricAndImperial() {
        val metric = ValidateVitals.validate(input(glucose = "0.9"), UnitSystem.METRIC)
        val imperial = ValidateVitals.validate(input(glucose = "17"), UnitSystem.IMPERIAL)

        assertEquals(
            VitalsError.OutOfRange(1.0, 50.0),
            metric[VitalField.GLUCOSE]
        )
        assertEquals(
            VitalsError.OutOfRange(1.0, 50.0),
            imperial[VitalField.GLUCOSE]
        )
    }

    @Test
    fun temperatureOutOfRange_metricAndImperial() {
        val metric = ValidateVitals.validate(input(temperature = "29.9"), UnitSystem.METRIC)
        val imperial = ValidateVitals.validate(input(temperature = "85"), UnitSystem.IMPERIAL)

        assertEquals(
            VitalsError.OutOfRange(30.0, 45.0),
            metric[VitalField.TEMPERATURE]
        )
        assertEquals(
            VitalsError.OutOfRange(30.0, 45.0),
            imperial[VitalField.TEMPERATURE]
        )
    }

    @Test
    fun spo2OutOfRange_reportsBounds() {
        val errors = ValidateVitals.validate(input(spo2 = "101"), UnitSystem.METRIC)

        assertEquals(
            VitalsError.OutOfRange(0.0, 100.0),
            errors[VitalField.SPO2]
        )
    }

    @Test
    fun spo2Decimal_reportsIntegerRequired() {
        val errors = ValidateVitals.validate(input(spo2 = "98.5"), UnitSystem.METRIC)

        assertEquals(VitalsError.IntegerRequired, errors[VitalField.SPO2])
    }

    @Test
    fun commaDecimal_isAccepted() {
        val raw = input(glucose = "5,4", temperature = "36,6")

        assertTrue(ValidateVitals.validate(raw, UnitSystem.METRIC).isEmpty())
        assertEquals(5.4, ValidateVitals.toEntryVitals(raw, UnitSystem.METRIC)!!.bloodGlucoseMmol!!, 0.001)
        assertEquals(36.6, ValidateVitals.toEntryVitals(raw, UnitSystem.METRIC)!!.bodyTemperatureC!!, 0.001)
    }

    @Test
    fun malformedNumber_reportsInvalidFormat() {
        val errors = ValidateVitals.validate(input(glucose = "abc"), UnitSystem.METRIC)

        assertEquals(VitalsError.InvalidFormat, errors[VitalField.GLUCOSE])
    }

    @Test
    fun toEntryVitals_returnsNullWhenAnyFieldIsInvalid() {
        assertNull(
            ValidateVitals.toEntryVitals(
                input(systolic = "120", diastolic = "80", glucose = "not-a-number"),
                UnitSystem.METRIC
            )
        )
    }

    @Test
    fun formatVitals_rendersDisplayUnits() {
        val vitals = EntryVitals(
            bpSystolic = 120.0,
            bpDiastolic = 80.0,
            heartRate = 72,
            bloodGlucoseMmol = 5.4,
            bodyTemperatureC = 36.6,
            spo2Percent = 98
        )

        assertEquals(
            VitalsInput(
                systolic = "120",
                diastolic = "80",
                heartRate = "72",
                glucose = "5.4",
                temperature = "36.6",
                spo2 = "98"
            ),
            ValidateVitals.formatVitals(vitals, UnitSystem.METRIC)
        )
        assertEquals(
            VitalsInput(
                systolic = "120",
                diastolic = "80",
                heartRate = "72",
                glucose = "97",
                temperature = "97.9",
                spo2 = "98"
            ),
            ValidateVitals.formatVitals(vitals, UnitSystem.IMPERIAL)
        )
    }

    @Test
    fun entryVitalsHasAny_reflectsPopulatedFields() {
        assertFalse(EntryVitals().hasAny())
        assertTrue(EntryVitals(bpSystolic = 120.0).hasAny())
        assertTrue(EntryVitals(bpDiastolic = 80.0).hasAny())
        assertTrue(EntryVitals(heartRate = 70).hasAny())
        assertTrue(EntryVitals(bloodGlucoseMmol = 5.2).hasAny())
        assertTrue(EntryVitals(bodyTemperatureC = 36.7).hasAny())
        assertTrue(EntryVitals(spo2Percent = 98).hasAny())
    }

    @Test
    fun vitalCategory_followsCanonicalCardiovascularFirstOrder() {
        assertEquals(
            listOf(
                VitalCategory.BLOOD_PRESSURE,
                VitalCategory.HEART_RATE,
                VitalCategory.BLOOD_GLUCOSE,
                VitalCategory.BODY_TEMPERATURE,
                VitalCategory.SPO2
            ),
            VitalCategory.entries
        )
    }

    @Test
    fun fieldsFor_returnsBpPlusOptionalHr_andSingleFieldForAllOtherCategories() {
        assertEquals(
            listOf(VitalField.SYSTOLIC, VitalField.DIASTOLIC, VitalField.HEART_RATE),
            ValidateVitals.fieldsFor(VitalCategory.BLOOD_PRESSURE)
        )
        assertEquals(listOf(VitalField.HEART_RATE), ValidateVitals.fieldsFor(VitalCategory.HEART_RATE))
        assertEquals(listOf(VitalField.GLUCOSE), ValidateVitals.fieldsFor(VitalCategory.BLOOD_GLUCOSE))
        assertEquals(listOf(VitalField.TEMPERATURE), ValidateVitals.fieldsFor(VitalCategory.BODY_TEMPERATURE))
        assertEquals(listOf(VitalField.SPO2), ValidateVitals.fieldsFor(VitalCategory.SPO2))
    }

    @Test
    fun validateCategory_ignoresInvalidInactiveFields_andEnforcesBpPairWhenHrTypedInBpMode() {
        // Invalid text in glucose is ignored when validating BLOOD_PRESSURE
        val bpErrors = ValidateVitals.validateCategory(
            input(systolic = "120", diastolic = "80", heartRate = "68", glucose = "bad"),
            VitalCategory.BLOOD_PRESSURE,
            UnitSystem.METRIC
        )
        assertTrue(bpErrors.isEmpty())

        // Typing HR alone in BLOOD_PRESSURE requires systolic and diastolic (standalone HR uses HEART_RATE)
        val hrOnlyInBpMode = ValidateVitals.validateCategory(
            input(heartRate = "68"),
            VitalCategory.BLOOD_PRESSURE,
            UnitSystem.METRIC
        )
        assertEquals(VitalsError.BloodPressurePairRequired, hrOnlyInBpMode[VitalField.SYSTOLIC])
        assertEquals(VitalsError.BloodPressurePairRequired, hrOnlyInBpMode[VitalField.DIASTOLIC])

        // Standalone HEART_RATE validates HR only and ignores invalid BP
        val hrErrors = ValidateVitals.validateCategory(
            input(systolic = "bad", heartRate = "68"),
            VitalCategory.HEART_RATE,
            UnitSystem.METRIC
        )
        assertTrue(hrErrors.isEmpty())
    }

    @Test
    fun toCategoryEntryVitals_nullsAllInactiveCategories() {
        val raw = input(
            systolic = "122",
            diastolic = "81",
            heartRate = "70",
            glucose = "97",
            temperature = "98.6",
            spo2 = "99"
        )

        assertEquals(
            EntryVitals(bpSystolic = 122.0, bpDiastolic = 81.0, heartRate = 70),
            ValidateVitals.toCategoryEntryVitals(raw, VitalCategory.BLOOD_PRESSURE, UnitSystem.METRIC)
        )
        assertEquals(
            EntryVitals(bpSystolic = 122.0, bpDiastolic = 81.0, heartRate = null),
            ValidateVitals.toCategoryEntryVitals(
                raw.copy(heartRate = ""),
                VitalCategory.BLOOD_PRESSURE,
                UnitSystem.METRIC
            )
        )
        assertEquals(
            EntryVitals(heartRate = 70),
            ValidateVitals.toCategoryEntryVitals(raw, VitalCategory.HEART_RATE, UnitSystem.METRIC)
        )
        assertEquals(
            EntryVitals(bloodGlucoseMmol = 5.38),
            ValidateVitals.toCategoryEntryVitals(raw, VitalCategory.BLOOD_GLUCOSE, UnitSystem.IMPERIAL)
        )
        assertEquals(
            EntryVitals(bodyTemperatureC = 37.0),
            ValidateVitals.toCategoryEntryVitals(raw, VitalCategory.BODY_TEMPERATURE, UnitSystem.IMPERIAL)
        )
        assertEquals(
            EntryVitals(spo2Percent = 99),
            ValidateVitals.toCategoryEntryVitals(raw, VitalCategory.SPO2, UnitSystem.METRIC)
        )
    }

    @Test
    fun applyCategoryPatch_replacesOnlyActiveCategory_andPreservesOthers() {
        val existing = EntryVitals(
            bpSystolic = 120.0,
            bpDiastolic = 80.0,
            heartRate = 72,
            bloodGlucoseMmol = 5.4,
            bodyTemperatureC = 36.6,
            spo2Percent = 98
        )

        val patchedGlucose = ValidateVitals.applyCategoryPatch(
            existing = existing,
            patch = EntryVitals(bloodGlucoseMmol = 6.1),
            category = VitalCategory.BLOOD_GLUCOSE
        )
        assertEquals(120.0, patchedGlucose.bpSystolic!!, 0.001)
        assertEquals(80.0, patchedGlucose.bpDiastolic!!, 0.001)
        assertEquals(72, patchedGlucose.heartRate)
        assertEquals(6.1, patchedGlucose.bloodGlucoseMmol!!, 0.001)
        assertEquals(36.6, patchedGlucose.bodyTemperatureC!!, 0.001)
        assertEquals(98, patchedGlucose.spo2Percent)

        val clearedHr = ValidateVitals.applyCategoryPatch(
            existing = existing,
            patch = EntryVitals(),
            category = VitalCategory.HEART_RATE
        )
        assertNull(clearedHr.heartRate)
        assertEquals(120.0, clearedHr.bpSystolic!!, 0.001)
        assertEquals(80.0, clearedHr.bpDiastolic!!, 0.001)
        assertEquals(5.4, clearedHr.bloodGlucoseMmol!!, 0.001)
    }

    @Test
    fun clearCategory_preservesHeartRateWhenClearingBloodPressure() {
        val existing = EntryVitals(
            bpSystolic = 120.0,
            bpDiastolic = 80.0,
            heartRate = 72,
            spo2Percent = 98
        )

        val bpCleared = ValidateVitals.clearCategory(existing, VitalCategory.BLOOD_PRESSURE)
        assertNull(bpCleared.bpSystolic)
        assertNull(bpCleared.bpDiastolic)
        assertEquals(72, bpCleared.heartRate)
        assertEquals(98, bpCleared.spo2Percent)
    }

    @Test
    fun firstPopulatedCategory_andHasCategoryValue_behaveDeterministically() {
        assertEquals(VitalCategory.BLOOD_PRESSURE, ValidateVitals.firstPopulatedCategory(EntryVitals()))
        assertEquals(
            VitalCategory.HEART_RATE,
            ValidateVitals.firstPopulatedCategory(EntryVitals(heartRate = 72, spo2Percent = 98))
        )
        assertEquals(
            VitalCategory.BLOOD_GLUCOSE,
            ValidateVitals.firstPopulatedCategory(EntryVitals(bloodGlucoseMmol = 5.4, spo2Percent = 98))
        )
        // Incomplete BP alone does not count as populated Blood Pressure category
        assertFalse(ValidateVitals.hasCategoryValue(EntryVitals(bpSystolic = 120.0), VitalCategory.BLOOD_PRESSURE))
        assertTrue(
            ValidateVitals.hasCategoryValue(
                EntryVitals(bpSystolic = 120.0, bpDiastolic = 80.0),
                VitalCategory.BLOOD_PRESSURE
            )
        )
    }
}
