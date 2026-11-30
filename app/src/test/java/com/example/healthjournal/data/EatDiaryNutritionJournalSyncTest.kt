package com.example.healthjournal.data

import com.example.healthjournal.data.local.BuiltInFoodCatalog
import com.example.healthjournal.data.local.DeletedEntry
import com.example.healthjournal.data.local.EntryTagCrossRef
import com.example.healthjournal.data.local.FakeFoodCatalogDao
import com.example.healthjournal.data.local.FakeFoodPortionMemoryDao
import com.example.healthjournal.data.local.FakeMealLogDao
import com.example.healthjournal.data.local.FakeWaterLogDao
import com.example.healthjournal.data.local.FoodCatalogSeeder
import com.example.healthjournal.data.local.JournalDao
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.domain.EntryKindTag
import com.example.healthjournal.domain.MealSlot
import com.example.healthjournal.domain.PortionUnit
import com.example.healthjournal.domain.ValidateEatDiary
import com.example.healthjournal.domain.ValidatedQuickAdd
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class EatDiaryNutritionJournalSyncTest {

    private var clockMs = 1_764_496_800_000L // 2025-11-30T10:00:00Z
    private val zone = ZoneOffset.UTC

    private val entriesStore = linkedMapOf<Pair<String, String>, JournalEntry>()
    private val tagsStore = linkedMapOf<Pair<String, String>, MutableSet<String>>()
    private val deletedStore = linkedMapOf<Pair<String, String>, DeletedEntry>()

    private val journalDao: JournalDao = mockk(relaxed = true)
    private val foodDao = FakeFoodCatalogDao()
    private val mealDao = FakeMealLogDao()
    private val waterDao = FakeWaterLogDao()
    private val portionMemoryDao = FakeFoodPortionMemoryDao()
    private val activeProfile = FakeActiveProfileProvider(SELF_PROFILE_ID)

    private lateinit var journalRepository: JournalRepository
    private lateinit var eatDiaryRepository: EatDiaryRepository

    @Before
    fun setup() {
        coEvery { journalDao.insertEntry(any()) } coAnswers {
            val e = firstArg<JournalEntry>()
            entriesStore[e.profileId to e.entry_id] = e
        }
        coEvery { journalDao.getEntryById(any(), any()) } coAnswers {
            val pid = firstArg<String>()
            val eid = secondArg<String>()
            entriesStore[pid to eid]
        }
        coEvery { journalDao.insertTag(any()) } coAnswers {
            val ref = firstArg<EntryTagCrossRef>()
            val ownerPid = entriesStore.entries.firstOrNull { it.key.second == ref.entryId }?.key?.first
                ?: activeProfile.currentProfileId()
            tagsStore.getOrPut(ownerPid to ref.entryId) { linkedSetOf() }.add(ref.tag)
        }
        coEvery { journalDao.getTagsForEntry(any(), any()) } coAnswers {
            val pid = firstArg<String>()
            val eid = secondArg<String>()
            tagsStore[pid to eid]?.toList().orEmpty()
        }
        coEvery { journalDao.deleteEntriesWithTombstones(any(), any()) } coAnswers {
            val pid = firstArg<String>()
            val ids = secondArg<List<String>>()
            ids.forEach { eid ->
                entriesStore.remove(pid to eid)
                tagsStore.remove(pid to eid)
                deletedStore[pid to eid] = DeletedEntry(eid, deletedAt = clockMs, profileId = pid)
            }
        }
        coEvery { journalDao.removeDeletedEntries(any(), any()) } coAnswers {
            val pid = firstArg<String>()
            val ids = secondArg<List<String>>()
            ids.forEach { eid -> deletedStore.remove(pid to eid) }
        }
        coEvery { journalDao.getAllDeletedEntries(any()) } coAnswers {
            val pid = firstArg<String>()
            deletedStore.filterKeys { it.first == pid }.values.toList()
        }

        journalRepository = JournalRepository(journalDao, activeProfile)
        eatDiaryRepository = EatDiaryRepository(
            foodCatalogDao = foodDao,
            mealLogDao = mealDao,
            waterLogDao = waterDao,
            portionMemoryDao = portionMemoryDao,
            activeProfile = activeProfile,
            now = { clockMs },
            journalRepository = journalRepository
        )
    }

    @Test
    fun loggingMultipleMealsOnSameDayUpsertsSingleConsolidatedNutritionEntry() = runTest {
        FoodCatalogSeeder.seed(foodDao)
        val oats = BuiltInFoodCatalog.ITEMS.first { it.id == "seeded_oats" }
        val day = LocalDate.of(2026, 11, 20)
        val morningMs = day.atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
        val lunchMs = day.atTime(13, 15).atZone(zone).toInstant().toEpochMilli()

        val scaledOats = ValidateEatDiary.scaleFromGrams(
            portionGrams = 100.0,
            kcalPer100g = oats.kcalPer100g,
            proteinPer100g = oats.proteinPer100g,
            carbsPer100g = oats.carbsPer100g,
            fatPer100g = oats.fatPer100g,
            fiberPer100g = oats.fiberPer100g,
            sugarPer100g = oats.sugarPer100g
        )
        eatDiaryRepository.logCatalogMeal(
            food = oats,
            slot = MealSlot.BREAKFAST,
            quantity = 100.0,
            unit = PortionUnit.GRAMS,
            scaled = scaledOats,
            timestampMs = morningMs,
            photoUrls = listOf("file:///photos/oats.jpg"),
            zoneId = zone
        )
        eatDiaryRepository.logQuickAddMeal(
            slot = MealSlot.LUNCH,
            quickAdd = ValidatedQuickAdd("Cafe Soup", 400, 20.0, 45.0, 12.0, photoCount = 0),
            timestampMs = lunchMs,
            zoneId = zone
        )

        val expectedId = EatDiaryRepository.nutritionEntryId(SELF_PROFILE_ID, "2026-11-20")
        assertEquals("2026-11-20", EatDiaryRepository.parseNutritionEntryDate(expectedId))
        assertEquals("2026-11-20", EatDiaryRepository.parseNutritionEntryDate("nutrition_day_sibling_profile_2_2026-11-20"))
        assertNull(EatDiaryRepository.parseNutritionEntryDate("regular_journal_entry_1"))

        val profileEntries = entriesStore.filterKeys { it.first == SELF_PROFILE_ID }.values.toList()
        assertEquals(1, profileEntries.size)
        val consolidated = profileEntries.single()
        assertEquals(expectedId, consolidated.entry_id)
        assertEquals(lunchMs, consolidated.timestamp)
        assertEquals(listOf("file:///photos/oats.jpg"), consolidated.photo_urls)
        assertTrue(consolidated.description.contains("kcal"))
        assertTrue(consolidated.description.contains("2 meals"))
        assertEquals(listOf(EntryKindTag.forNutrition()), journalRepository.getTagsForEntry(SELF_PROFILE_ID, expectedId))
    }

    @Test
    fun editingMacrosAndMovingMealToNewDateUpdatesAndPrunesConsolidatedEntries() = runTest {
        val day1 = LocalDate.of(2026, 11, 21)
        val day2 = LocalDate.of(2026, 11, 22)
        val day1Ms = day1.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val day2Ms = day2.atTime(12, 30).atZone(zone).toInstant().toEpochMilli()

        val meal = eatDiaryRepository.logQuickAddMeal(
            slot = MealSlot.BREAKFAST,
            quickAdd = ValidatedQuickAdd("Smoothie", 300, 15.0, 40.0, 8.0, photoCount = 0),
            timestampMs = day1Ms,
            zoneId = zone
        )
        val day1Id = EatDiaryRepository.nutritionEntryId(SELF_PROFILE_ID, "2026-11-21")
        assertTrue(entriesStore[SELF_PROFILE_ID to day1Id]!!.description.contains("300 kcal"))

        eatDiaryRepository.updateMealEntry(
            meal.id,
            meal.copy(kcal = 550.0, proteinG = 30.0)
        )
        assertTrue(entriesStore[SELF_PROFILE_ID to day1Id]!!.description.contains("550 kcal"))

        eatDiaryRepository.updateMealEntry(
            meal.id,
            meal.copy(
                localDate = "2026-11-22",
                timestamp = day2Ms,
                kcal = 550.0,
                proteinG = 30.0
            )
        )
        val day2Id = EatDiaryRepository.nutritionEntryId(SELF_PROFILE_ID, "2026-11-22")
        assertNull(entriesStore[SELF_PROFILE_ID to day1Id])
        assertTrue(deletedStore.containsKey(SELF_PROFILE_ID to day1Id))
        assertNotNull(entriesStore[SELF_PROFILE_ID to day2Id])
        assertTrue(entriesStore[SELF_PROFILE_ID to day2Id]!!.description.contains("550 kcal"))
    }

    @Test
    fun deletingAndRestoringMealsUpdatesOrTombstonesAndClearsTombstone() = runTest {
        val day = LocalDate.of(2026, 11, 23)
        val m1Ms = day.atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
        val m2Ms = day.atTime(19, 0).atZone(zone).toInstant().toEpochMilli()

        val meal1 = eatDiaryRepository.logQuickAddMeal(
            slot = MealSlot.BREAKFAST,
            quickAdd = ValidatedQuickAdd("Toast", 250, 8.0, 40.0, 6.0, photoCount = 0),
            timestampMs = m1Ms,
            zoneId = zone
        )
        val meal2 = eatDiaryRepository.logQuickAddMeal(
            slot = MealSlot.DINNER,
            quickAdd = ValidatedQuickAdd("Salmon", 500, 45.0, 0.0, 32.0, photoCount = 0),
            timestampMs = m2Ms,
            zoneId = zone
        )

        val entryId = EatDiaryRepository.nutritionEntryId(SELF_PROFILE_ID, "2026-11-23")
        assertTrue(entriesStore[SELF_PROFILE_ID to entryId]!!.description.contains("750 kcal"))
        assertTrue(entriesStore[SELF_PROFILE_ID to entryId]!!.description.contains("2 meals"))

        eatDiaryRepository.markMealDeleted(meal1.id, deletedAt = m2Ms + 1_000L)
        val afterOneDelete = entriesStore[SELF_PROFILE_ID to entryId]!!
        assertTrue(afterOneDelete.description.contains("500 kcal"))
        assertTrue(afterOneDelete.description.contains("1 meal"))
        assertFalse(afterOneDelete.description.contains("1 meals"))

        eatDiaryRepository.markMealDeleted(meal2.id, deletedAt = m2Ms + 2_000L)
        assertNull(entriesStore[SELF_PROFILE_ID to entryId])
        assertTrue(deletedStore.containsKey(SELF_PROFILE_ID to entryId))

        eatDiaryRepository.restoreMeal(meal2.id)
        val afterRestore = entriesStore[SELF_PROFILE_ID to entryId]
        assertNotNull(afterRestore)
        assertTrue(afterRestore!!.description.contains("500 kcal"))
        assertFalse(deletedStore.containsKey(SELF_PROFILE_ID to entryId))
    }

    @Test
    fun siblingProfileIsolationKeepsSeparateConsolidatedNutritionEntries() = runTest {
        val day = LocalDate.of(2026, 11, 24)
        val ts = day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

        eatDiaryRepository.logQuickAddMeal(
            slot = MealSlot.LUNCH,
            quickAdd = ValidatedQuickAdd("Self Lunch", 600, 35.0, 60.0, 20.0, photoCount = 0),
            timestampMs = ts,
            zoneId = zone
        )

        activeProfile.switchTo("sibling_profile_b")
        eatDiaryRepository.logQuickAddMeal(
            slot = MealSlot.LUNCH,
            quickAdd = ValidatedQuickAdd("Sibling Lunch", 350, 15.0, 45.0, 10.0, photoCount = 0),
            timestampMs = ts,
            zoneId = zone
        )

        val selfEntryId = EatDiaryRepository.nutritionEntryId(SELF_PROFILE_ID, "2026-11-24")
        val siblingEntryId = EatDiaryRepository.nutritionEntryId("sibling_profile_b", "2026-11-24")
        assertTrue(entriesStore[SELF_PROFILE_ID to selfEntryId]!!.description.contains("600 kcal"))
        assertTrue(entriesStore["sibling_profile_b" to siblingEntryId]!!.description.contains("350 kcal"))
    }
}
