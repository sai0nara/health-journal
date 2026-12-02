package com.example.healthjournal.data

import com.example.healthjournal.data.local.BuiltInFoodCatalog
import com.example.healthjournal.data.local.FakeFoodCatalogDao
import com.example.healthjournal.data.local.FakeFoodPortionMemoryDao
import com.example.healthjournal.data.local.FakeMealLogDao
import com.example.healthjournal.data.local.FakeWaterLogDao
import com.example.healthjournal.data.local.FoodCatalogSeeder
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.domain.MealSlot
import com.example.healthjournal.domain.PortionUnit
import com.example.healthjournal.domain.ValidateEatDiary
import com.example.healthjournal.domain.ValidatedCustomFood
import com.example.healthjournal.domain.ValidatedQuickAdd
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * Unit tests for [EatDiaryRepository]: seeded staple immutability (R3-C1),
 * custom food soft-archive & undo (R3-C2/C3/C4), Day 1 snapshot immutability (AC-6),
 * per-profile portion memory isolation (AC-2), and Water latest-entry ordering (G7).
 */
class EatDiaryRepositoryTest {

    private var clockMs = 1_764_250_000_000L
    private val foodDao = FakeFoodCatalogDao()
    private val mealDao = FakeMealLogDao()
    private val waterDao = FakeWaterLogDao()
    private val portionMemoryDao = FakeFoodPortionMemoryDao()
    private val activeProfile = FakeActiveProfileProvider()

    private val repository = EatDiaryRepository(
        foodCatalogDao = foodDao,
        mealLogDao = mealDao,
        waterLogDao = waterDao,
        portionMemoryDao = portionMemoryDao,
        activeProfile = activeProfile,
        now = { clockMs }
    )

    @Test
    fun seededStaple_rejectsEditArchiveAndDelete() = runTest {
        FoodCatalogSeeder.seed(foodDao)
        val updateRes = repository.updateCustomFood(
            id = "seeded_chicken_breast",
            food = ValidatedCustomFood("Hacked", null, 200.0, 20.0, 0.0, 10.0, null, null, null, null)
        )
        val archiveRes = repository.softArchiveCustomFood("seeded_chicken_breast")
        val restoreRes = repository.restoreCustomFood("seeded_chicken_breast")

        assertTrue(updateRes.isFailure)
        assertTrue(archiveRes.isFailure)
        assertTrue(restoreRes.isFailure)
        val seeded = foodDao.getById("seeded_chicken_breast")!!
        assertFalse(seeded.isArchived)
        assertNull(seeded.deletedAt)
        assertEquals(BuiltInFoodCatalog.ITEMS.first { it.id == "seeded_chicken_breast" }.kcalPer100g, seeded.kcalPer100g, 0.001)
    }

    @Test
    fun editingOrArchivingCustomFood_preservesHistoricalMealSnapshots() = runTest {
        val granola = repository.addCustomFood(
            ValidatedCustomFood("Granola", null, 400.0, 10.0, 60.0, 12.0, 8.0, 15.0, null, null)
        )
        val day1Ms = LocalDate.of(2026, 11, 26).atTime(8, 0).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli()
        val scaledDay1 = ValidateEatDiary.scaleFromGrams(100.0, 400.0, 10.0, 60.0, 12.0, 8.0, 15.0)
        repository.logCatalogMeal(granola, MealSlot.BREAKFAST, 100.0, PortionUnit.GRAMS, scaledDay1, day1Ms, zoneId = ZoneId.of("UTC"))

        val updated = repository.updateCustomFood(
            granola.id,
            ValidatedCustomFood("Granola", null, 500.0, 15.0, 65.0, 20.0, 12.0, 20.0, null, null)
        ).getOrThrow()

        val day2Ms = LocalDate.of(2026, 11, 27).atTime(8, 0).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli()
        val scaledDay2 = ValidateEatDiary.scaleFromGrams(100.0, 500.0, 15.0, 65.0, 20.0, 12.0, 20.0)
        repository.logCatalogMeal(updated, MealSlot.BREAKFAST, 100.0, PortionUnit.GRAMS, scaledDay2, day2Ms, zoneId = ZoneId.of("UTC"))

        repository.softArchiveCustomFood(granola.id, deletedAt = clockMs).getOrThrow()

        val archived = foodDao.getById(granola.id)!!
        assertTrue(archived.isArchived)
        assertEquals(clockMs, archived.deletedAt)
        val day1Entry = mealDao.getActiveForDate(SELF_PROFILE_ID, "2026-11-26").single()
        val day2Entry = mealDao.getActiveForDate(SELF_PROFILE_ID, "2026-11-27").single()
        assertEquals(400.0, day1Entry.kcal, 0.001)
        assertEquals(8.0, day1Entry.fiberG!!, 0.001)
        assertEquals(15.0, day1Entry.sugarG!!, 0.001)
        assertEquals(500.0, day2Entry.kcal, 0.001)
        assertEquals(12.0, day2Entry.fiberG!!, 0.001)
        assertEquals(20.0, day2Entry.sugarG!!, 0.001)
    }

    @Test
    fun unreferencedCustomFood_softArchivesAndRestoresOnUndo() = runTest {
        val bar = repository.addCustomFood(
            ValidatedCustomFood("NeverLoggedBar", null, 350.0, 30.0, 35.0, 10.0, null, null, null, null)
        )

        repository.softArchiveCustomFood(bar.id, deletedAt = 1_000L).getOrThrow()
        assertTrue(foodDao.getById(bar.id)!!.isArchived)
        assertEquals(1_000L, foodDao.getById(bar.id)!!.deletedAt)

        repository.restoreCustomFood(bar.id).getOrThrow()
        assertFalse(foodDao.getById(bar.id)!!.isArchived)
        assertNull(foodDao.getById(bar.id)!!.deletedAt)
    }

    @Test
    fun portionMemory_andQuickAdd_stayIsolatedPerProfile() = runTest {
        FoodCatalogSeeder.seed(foodDao)
        val oats = foodDao.getById("seeded_oats")!!
        val scaledPrimary = ValidateEatDiary.scaleFromGrams(150.0, oats.kcalPer100g, oats.proteinPer100g, oats.carbsPer100g, oats.fatPer100g)
        repository.logCatalogMeal(oats, MealSlot.BREAKFAST, 150.0, PortionUnit.GRAMS, scaledPrimary, clockMs)

        activeProfile.switchTo("sibling_1")
        assertNull(repository.getPortionMemory("seeded_oats"))

        repository.logQuickAddMeal(MealSlot.SNACK, ValidatedQuickAdd("Snack", 200, 5.0, 30.0, 6.0, 0), clockMs)
        assertEquals(1, repository.observeMealsForDate(LocalDate.ofInstant(java.time.Instant.ofEpochMilli(clockMs), ZoneId.systemDefault()).toString()).first().size)

        activeProfile.switchTo(SELF_PROFILE_ID)
        assertEquals(150.0, repository.getPortionMemory("seeded_oats")!!.lastPortionGrams, 0.001)
    }

    @Test
    fun waterLog_ordersByTimestampThenCreatedAtAndSupportsDeleteRestore() = runTest {
        val zone = ZoneId.of("UTC")
        val t1000 = LocalDate.of(2026, 11, 27).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        clockMs = t1000
        val e1 = repository.logWater(200, t1000, zone)
        clockMs = t1000 + 100L
        val e2 = repository.logWater(500, t1000, zone)

        val latest = repository.getLatestActiveWaterForDate("2026-11-27")!!
        assertEquals(e2.id, latest.id)
        assertEquals(500, latest.amountMl)

        repository.markWaterDeleted(e2.id, deletedAt = clockMs + 10L).getOrThrow()
        assertEquals(e1.id, repository.getLatestActiveWaterForDate("2026-11-27")!!.id)

        repository.restoreWater(e2.id).getOrThrow()
        assertEquals(e2.id, repository.getLatestActiveWaterForDate("2026-11-27")!!.id)
    }

    @Test
    fun markMealDeleted_isIdempotentRejectOnAlreadyTombstonedRow() = runTest {
        val created = repository.logQuickAddMeal(MealSlot.DINNER, ValidatedQuickAdd("Steak", 600, 50.0, 0.0, 40.0, 0), clockMs)

        assertTrue(repository.markMealDeleted(created.id, deletedAt = 10_000L).isSuccess)
        assertNotNull(mealDao.getById(SELF_PROFILE_ID, created.id)!!.deletedAt)

        val secondAttempt = repository.markMealDeleted(created.id, deletedAt = 20_000L)
        assertTrue(secondAttempt.isFailure)
        assertEquals(10_000L, mealDao.getById(SELF_PROFILE_ID, created.id)!!.deletedAt)
    }

    @Test
    fun searchActiveFoods_matchesCyrillicCaseInsensitivelyAndTreatsWildcardsLiterally() = runTest {
        FoodCatalogSeeder.seed(foodDao)
        repository.addCustomFood(
            ValidatedCustomFood("Item 50", null, 100.0, 5.0, 15.0, 2.0, null, null, null, null)
        )

        val oats = repository.searchActiveFoods("овсянка")
        assertTrue(oats.any { it.id == "seeded_oats" })

        val buckwheat = repository.searchActiveFoods("гречка")
        assertTrue(buckwheat.any { it.id == "seeded_buckwheat" })

        val percentMatches = repository.searchActiveFoods("5%")
        assertTrue(percentMatches.any { it.id == "seeded_cottage_cheese" })
        assertTrue(percentMatches.any { it.id == "seeded_milk" })
        assertFalse(percentMatches.any { it.name == "Item 50" })
    }
}
