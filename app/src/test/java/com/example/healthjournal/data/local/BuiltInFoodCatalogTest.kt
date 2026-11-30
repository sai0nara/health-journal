package com.example.healthjournal.data.local

import com.example.healthjournal.domain.EatDiaryValidationResult
import com.example.healthjournal.domain.ValidateEatDiary
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [BuiltInFoodCatalog] and [FoodCatalogSeeder]: bilingual EN/RU parity,
 * valid macro bounds across every staple, idempotent seeding, and preservation of user foods.
 */
class BuiltInFoodCatalogTest {

    @Test
    fun catalog_isVersionedAndCoversStaples() {
        assertTrue(BuiltInFoodCatalog.CATALOG_VERSION > 0)
        assertTrue(BuiltInFoodCatalog.ITEMS.size >= 18)
    }

    @Test
    fun catalog_hasUniqueStableIdsAndBilingualNames() {
        val ids = BuiltInFoodCatalog.ITEMS.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
        for (item in BuiltInFoodCatalog.ITEMS) {
            assertTrue("EN name blank on ${item.id}", item.name.isNotBlank())
            assertTrue("RU name blank on ${item.id}", !item.nameRu.isNullOrBlank())
            assertFalse("Built-in ${item.id} must have isUserAdded = false", item.isUserAdded)
        }
    }

    @Test
    fun catalog_seededOatsMatchesQaFixtureContract() {
        val oats = BuiltInFoodCatalog.ITEMS.single { it.id == "seeded_oats" }
        assertEquals("Oats", oats.name)
        assertEquals("Овсянка", oats.nameRu)
        assertEquals(370.0, oats.kcalPer100g, 0.001)
        assertEquals(13.0, oats.proteinPer100g, 0.001)
        assertEquals(67.0, oats.carbsPer100g, 0.001)
        assertEquals(7.0, oats.fatPer100g, 0.001)
        assertEquals(10.0, oats.fiberPer100g!!, 0.001)
        assertEquals(1.0, oats.sugarPer100g!!, 0.001)
        assertNull(oats.defaultServingWeightG)
    }

    @Test
    fun catalog_everyItemPassesValidateEatDiaryBounds() {
        for (item in BuiltInFoodCatalog.ITEMS) {
            val res = ValidateEatDiary.validateCustomFood(
                name = item.name,
                brand = item.brand,
                kcalPer100g = item.kcalPer100g.toString(),
                proteinPer100g = item.proteinPer100g.toString(),
                carbsPer100g = item.carbsPer100g.toString(),
                fatPer100g = item.fatPer100g.toString(),
                fiberPer100g = item.fiberPer100g?.toString(),
                sugarPer100g = item.sugarPer100g?.toString(),
                servingLabel = item.defaultServingLabel,
                servingWeightG = item.defaultServingWeightG?.toString()
            )
            assertTrue("Invalid built-in staple ${item.id}: $res", res is EatDiaryValidationResult.Valid)
        }
    }

    @Test
    fun seeding_isIdempotentAndPreservesUserFoods() = runBlocking {
        val dao = FakeFoodCatalogDao()
        val custom = FoodCatalogItem(
            id = "custom_1",
            name = "My Granola",
            kcalPer100g = 400.0,
            proteinPer100g = 10.0,
            carbsPer100g = 60.0,
            fatPer100g = 12.0,
            isUserAdded = true
        )
        dao.upsert(custom)

        FoodCatalogSeeder.seed(dao)
        val afterFirst = dao.observeActiveFoods().first()
        FoodCatalogSeeder.seed(dao)
        val afterSecond = dao.observeActiveFoods().first()

        assertEquals(afterFirst, afterSecond)
        assertEquals(BuiltInFoodCatalog.ITEMS.size + 1, afterFirst.size)
        assertTrue(afterSecond.any { it.id == "custom_1" && it.isUserAdded })
    }
}
