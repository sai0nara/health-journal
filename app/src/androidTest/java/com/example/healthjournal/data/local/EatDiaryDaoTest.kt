package com.example.healthjournal.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.healthjournal.data.EatDiaryRepository
import com.example.healthjournal.data.RoomProfileDataEraser
import com.example.healthjournal.domain.ValidatedCustomFood
import com.example.healthjournal.util.FakeActiveProfileProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class EatDiaryDaoTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: JournalDatabase

    @Before
    fun createDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, JournalDatabase::class.java).build()
    }

    @After
    @Throws(IOException::class)
    fun closeDb() {
        db.close()
    }

    @Test
    fun searchActiveFoods_parameterizesSqlInjectionAndRespectsSoftArchive() = runBlocking {
        val foodDao = db.foodCatalogDao()
        FoodCatalogSeeder.seed(foodDao)
        val sqli = "' OR '1'='1'; DROP TABLE food_catalog;--"
        val custom = FoodCatalogItem(
            id = "custom_sqli",
            name = sqli,
            kcalPer100g = 120.0,
            proteinPer100g = 4.0,
            carbsPer100g = 20.0,
            fatPer100g = 2.0,
            isUserAdded = true
        )
        foodDao.upsert(custom)

        val matches = foodDao.searchActiveFoods(sqli)
        assertEquals(listOf("custom_sqli"), matches.map { it.id })
        assertTrue(foodDao.countAll() > BuiltInFoodCatalog.ITEMS.size)

        foodDao.softArchive("custom_sqli", deletedAt = 5_000L, lastModified = 5_000L)
        assertTrue(foodDao.searchActiveFoods(sqli).isEmpty())
        assertTrue(foodDao.getById("custom_sqli")!!.isArchived)
    }

    @Test
    fun mealLogsWaterLogsAndPortionMemory_stayProfileIsolated() = runBlocking {
        val mealDao = db.mealLogDao()
        val waterDao = db.waterLogDao()
        val memoryDao = db.foodPortionMemoryDao()

        mealDao.upsert(
            MealLogEntry(
                id = "m_self",
                profileId = SELF_PROFILE_ID,
                localDate = "2026-11-27",
                timestamp = 1_000L,
                mealSlot = "BREAKFAST",
                foodId = "seeded_oats",
                foodNameSnapshot = "Oats",
                portionGrams = 150.0,
                kcal = 555.0,
                proteinG = 19.5,
                carbsG = 100.5,
                fatG = 10.5
            )
        )
        mealDao.upsert(
            MealLogEntry(
                id = "m_sib",
                profileId = "sibling",
                localDate = "2026-11-27",
                timestamp = 2_000L,
                mealSlot = "LUNCH",
                foodId = "seeded_oats",
                foodNameSnapshot = "Oats",
                portionGrams = 80.0,
                kcal = 296.0,
                proteinG = 10.4,
                carbsG = 53.6,
                fatG = 5.6
            )
        )
        waterDao.upsert(
            WaterLogEntry(
                id = "w1",
                profileId = SELF_PROFILE_ID,
                localDate = "2026-11-27",
                timestamp = 1_000L,
                createdAt = 100L,
                amountMl = 200
            )
        )
        waterDao.upsert(
            WaterLogEntry(
                id = "w2",
                profileId = SELF_PROFILE_ID,
                localDate = "2026-11-27",
                timestamp = 1_000L,
                createdAt = 200L,
                amountMl = 500
            )
        )
        waterDao.upsert(
            WaterLogEntry(
                id = "w_sib",
                profileId = "sibling",
                localDate = "2026-11-27",
                timestamp = 2_000L,
                createdAt = 300L,
                amountMl = 300
            )
        )
        memoryDao.upsert(FoodPortionMemory(SELF_PROFILE_ID, "seeded_oats", 150.0, "GRAMS", 150.0, 1, 1_000L))
        memoryDao.upsert(FoodPortionMemory("sibling", "seeded_oats", 80.0, "GRAMS", 80.0, 1, 2_000L))

        assertEquals(listOf("m_self"), mealDao.observeActiveForDate(SELF_PROFILE_ID, "2026-11-27").first().map { it.id })
        assertEquals(listOf("m_sib"), mealDao.observeActiveForDate("sibling", "2026-11-27").first().map { it.id })
        assertEquals("w2", waterDao.getLatestActiveForDate(SELF_PROFILE_ID, "2026-11-27")?.id)
        assertEquals(80.0, memoryDao.get("sibling", "seeded_oats")!!.lastPortionGrams, 0.001)
    }

    @Test
    fun roomProfileDataEraser_clearsEatDiaryRowsAndPhotosOnlyForTargetProfile() = runBlocking {
        val sandboxRoot = tempFolder.newFolder("filesDir")
        val photosDir = File(sandboxRoot, "photos").apply { mkdirs() }
        val doomedPhoto = File(photosDir, "sibling_meal.jpg").apply { writeText("jpg") }
        val keptPhoto = File(photosDir, "self_meal.jpg").apply { writeText("jpg") }

        db.profileDao().upsert(ProfileEntity(id = SELF_PROFILE_ID, name = "Me", relationship = ProfileRelationship.SELF.name))
        db.profileDao().upsert(ProfileEntity(id = "sibling", name = "Alex", relationship = ProfileRelationship.SIBLING.name))

        db.mealLogDao().upsert(
            MealLogEntry(
                id = "m_self",
                profileId = SELF_PROFILE_ID,
                localDate = "2026-11-27",
                timestamp = 1_000L,
                mealSlot = "BREAKFAST",
                foodNameSnapshot = "Oats",
                portionGrams = 100.0,
                kcal = 370.0,
                proteinG = 13.0,
                carbsG = 67.0,
                fatG = 7.0,
                photoUrls = listOf(keptPhoto.absolutePath)
            )
        )
        db.mealLogDao().upsert(
            MealLogEntry(
                id = "m_sib",
                profileId = "sibling",
                localDate = "2026-11-27",
                timestamp = 1_000L,
                mealSlot = "LUNCH",
                foodNameSnapshot = "Chicken",
                portionGrams = 150.0,
                kcal = 247.5,
                proteinG = 46.5,
                carbsG = 0.0,
                fatG = 5.4,
                photoUrls = listOf(doomedPhoto.absolutePath)
            )
        )
        db.waterLogDao().upsert(WaterLogEntry(id = "w_sib", profileId = "sibling", localDate = "2026-11-27", timestamp = 1_000L, amountMl = 250))
        db.foodPortionMemoryDao().upsert(FoodPortionMemory("sibling", "seeded_oats", 100.0, "GRAMS", 100.0, 1, 1_000L))

        val eraser = RoomProfileDataEraser(db, sandboxRoot)
        eraser.erase("sibling")

        assertTrue(db.mealLogDao().getAllForProfile("sibling").isEmpty())
        assertTrue(db.waterLogDao().getAllForProfile("sibling").isEmpty())
        assertNull(db.foodPortionMemoryDao().get("sibling", "seeded_oats"))
        assertFalse(doomedPhoto.exists())

        assertEquals(1, db.mealLogDao().getAllForProfile(SELF_PROFILE_ID).size)
        assertTrue(keptPhoto.exists())
    }

    @Test
    fun repositorySearchActiveFoods_matchesLowercaseCyrillicAndLiteralPercentOnSqlite() = runBlocking {
        FoodCatalogSeeder.seed(db.foodCatalogDao())
        val repository = EatDiaryRepository(
            foodCatalogDao = db.foodCatalogDao(),
            mealLogDao = db.mealLogDao(),
            waterLogDao = db.waterLogDao(),
            portionMemoryDao = db.foodPortionMemoryDao(),
            activeProfile = FakeActiveProfileProvider(SELF_PROFILE_ID)
        )
        repository.addCustomFood(
            ValidatedCustomFood("Item 50", null, 100.0, 5.0, 15.0, 2.0, null, null, null, null)
        )

        val oatsMatches = repository.searchActiveFoods("овсянка")
        assertTrue(oatsMatches.any { it.id == "seeded_oats" })

        val buckwheatMatches = repository.searchActiveFoods("гречка")
        assertTrue(buckwheatMatches.any { it.id == "seeded_buckwheat" })

        val percentMatches = repository.searchActiveFoods("5%")
        assertTrue(percentMatches.any { it.id == "seeded_cottage_cheese" })
        assertTrue(percentMatches.any { it.id == "seeded_milk" })
        assertFalse(percentMatches.any { it.name == "Item 50" })
    }
}
