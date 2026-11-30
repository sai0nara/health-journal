package com.example.healthjournal.sync

import com.example.healthjournal.data.GoalsRepository
import com.example.healthjournal.data.local.BuiltInFoodCatalog
import com.example.healthjournal.data.local.FakeFoodCatalogDao
import com.example.healthjournal.data.local.FakeMealLogDao
import com.example.healthjournal.data.local.FakeWaterLogDao
import com.example.healthjournal.data.local.FoodCatalogItem
import com.example.healthjournal.data.local.FoodCatalogSeeder
import com.example.healthjournal.data.local.GoalEntity
import com.example.healthjournal.data.local.MealLogEntry
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.WaterLogEntry
import com.example.healthjournal.domain.MealSlot
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class EatDiarySyncTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun payloadCodecs_roundTripAndHandleMalformedOrLegacyInputs() {
        val meals = listOf(
            MealLogEntry(
                id = "m1",
                profileId = "",
                localDate = "2026-11-30",
                timestamp = 1_000L,
                mealSlot = MealSlot.BREAKFAST.name,
                foodId = "seeded_oats",
                foodNameSnapshot = "Oats",
                portionGrams = 100.0,
                kcal = 370.0,
                proteinG = 13.0,
                carbsG = 67.0,
                fatG = 7.0,
                photoUrls = listOf("file:///tmp/meal_1.jpg"),
                lastModified = 1_500L
            ),
            MealLogEntry(
                id = "m2",
                profileId = "sib-1",
                localDate = "2026-11-30",
                timestamp = 2_000L,
                mealSlot = MealSlot.LUNCH.name,
                foodNameSnapshot = "Deleted Soup",
                portionGrams = 0.0,
                kcal = 200.0,
                proteinG = 5.0,
                carbsG = 25.0,
                fatG = 8.0,
                deletedAt = 2_500L,
                lastModified = 2_500L
            )
        )
        val parsedMeals = MealLogSyncPayload.fromJson(
            MealLogSyncPayload.toJson(meals),
            defaultProfileId = "sib-default"
        )
        assertEquals(2, parsedMeals.size)
        assertEquals("sib-default", parsedMeals[0].profileId)
        assertEquals("sib-1", parsedMeals[1].profileId)
        assertEquals(2_500L, parsedMeals[1].deletedAt)
        assertTrue(MealLogSyncPayload.fromJson(null).isEmpty())
        assertTrue(MealLogSyncPayload.fromJson("{not-json}").isEmpty())

        val waters = listOf(
            WaterLogEntry(
                id = "w1",
                profileId = "",
                localDate = "2026-11-30",
                timestamp = 3_000L,
                createdAt = 3_000L,
                amountMl = 250,
                deletedAt = 3_500L,
                lastModified = 3_500L
            )
        )
        val parsedWaters = WaterLogSyncPayload.fromJson(
            WaterLogSyncPayload.toJson(waters),
            defaultProfileId = SELF_PROFILE_ID
        )
        assertEquals(1, parsedWaters.size)
        assertEquals(SELF_PROFILE_ID, parsedWaters.single().profileId)
        assertEquals(3_500L, parsedWaters.single().deletedAt)
        assertTrue(WaterLogSyncPayload.fromJson("invalid").isEmpty())

        val customFoods = listOf(
            FoodCatalogItem(
                id = "cf1",
                name = "Homemade Bar",
                kcalPer100g = 420.0,
                proteinPer100g = 15.0,
                carbsPer100g = 50.0,
                fatPer100g = 16.0,
                isUserAdded = false,
                lastModified = 4_000L
            )
        )
        val parsedFoods = CustomFoodSyncPayload.fromJson(CustomFoodSyncPayload.toJson(customFoods))
        assertEquals(1, parsedFoods.size)
        assertTrue("Synced custom foods must keep isUserAdded = true", parsedFoods.single().isUserAdded)
        assertTrue(CustomFoodSyncPayload.fromJson("bad").isEmpty())
    }

    @Test
    fun syncMerge_lwwCloudWinsTies_tombstonesAndProfileScoping() {
        val localMeals = listOf(
            MealLogEntry(
                id = "tie",
                profileId = "p1",
                localDate = "2026-11-30",
                timestamp = 1_000L,
                mealSlot = MealSlot.BREAKFAST.name,
                foodNameSnapshot = "Local Tie",
                portionGrams = 100.0,
                kcal = 100.0,
                proteinG = 1.0,
                carbsG = 10.0,
                fatG = 2.0,
                lastModified = 5_000L
            ),
            MealLogEntry(
                id = "local-newer",
                profileId = "p1",
                localDate = "2026-11-30",
                timestamp = 1_000L,
                mealSlot = MealSlot.LUNCH.name,
                foodNameSnapshot = "Local Newer",
                portionGrams = 150.0,
                kcal = 300.0,
                proteinG = 20.0,
                carbsG = 20.0,
                fatG = 10.0,
                lastModified = 9_000L
            )
        )
        val cloudMeals = listOf(
            MealLogEntry(
                id = "tie",
                profileId = "p1",
                localDate = "2026-11-30",
                timestamp = 1_000L,
                mealSlot = MealSlot.BREAKFAST.name,
                foodNameSnapshot = "Cloud Tie Winner",
                portionGrams = 100.0,
                kcal = 150.0,
                proteinG = 2.0,
                carbsG = 15.0,
                fatG = 3.0,
                deletedAt = 5_000L,
                lastModified = 5_000L
            ),
            MealLogEntry(
                id = "local-newer",
                profileId = "p1",
                localDate = "2026-11-30",
                timestamp = 1_000L,
                mealSlot = MealSlot.LUNCH.name,
                foodNameSnapshot = "Cloud Older",
                portionGrams = 100.0,
                kcal = 200.0,
                proteinG = 10.0,
                carbsG = 15.0,
                fatG = 5.0,
                lastModified = 4_000L
            ),
            MealLogEntry(
                id = "tie",
                profileId = "p2",
                localDate = "2026-11-30",
                timestamp = 1_000L,
                mealSlot = MealSlot.DINNER.name,
                foodNameSnapshot = "Profile 2 Same ID",
                portionGrams = 100.0,
                kcal = 250.0,
                proteinG = 12.0,
                carbsG = 20.0,
                fatG = 8.0,
                lastModified = 2_000L
            )
        )

        val mergedMeals = SyncMerge.mergeMealLogs(cloudMeals, localMeals).associateBy { it.profileId to it.id }
        assertEquals(3, mergedMeals.size)
        assertEquals("Cloud Tie Winner", mergedMeals.getValue("p1" to "tie").foodNameSnapshot)
        assertEquals(5_000L, mergedMeals.getValue("p1" to "tie").deletedAt)
        assertEquals("Local Newer", mergedMeals.getValue("p1" to "local-newer").foodNameSnapshot)
        assertEquals("Profile 2 Same ID", mergedMeals.getValue("p2" to "tie").foodNameSnapshot)

        val localWater = listOf(
            WaterLogEntry(id = "w-tie", profileId = "p1", localDate = "2026-11-30", timestamp = 1_000L, amountMl = 250, lastModified = 5_000L),
            WaterLogEntry(id = "w-local", profileId = "p1", localDate = "2026-11-30", timestamp = 2_000L, amountMl = 500, lastModified = 8_000L)
        )
        val cloudWater = listOf(
            WaterLogEntry(id = "w-tie", profileId = "p1", localDate = "2026-11-30", timestamp = 1_000L, amountMl = 250, deletedAt = 5_000L, lastModified = 5_000L),
            WaterLogEntry(id = "w-local", profileId = "p1", localDate = "2026-11-30", timestamp = 2_000L, amountMl = 300, lastModified = 6_000L)
        )
        val mergedWater = SyncMerge.mergeWaterLogs(cloudWater, localWater).associateBy { it.id }
        assertEquals(5_000L, mergedWater.getValue("w-tie").deletedAt)
        assertEquals(500, mergedWater.getValue("w-local").amountMl)

        val localFoods = listOf(
            BuiltInFoodCatalog.ITEMS.first(),
            FoodCatalogItem(id = "cf-1", name = "Local Muffin", kcalPer100g = 320.0, proteinPer100g = 6.0, carbsPer100g = 45.0, fatPer100g = 12.0, isUserAdded = true, lastModified = 2_000L)
        )
        val cloudFoods = listOf(
            FoodCatalogItem(id = "cf-1", name = "Archived Cloud Muffin", kcalPer100g = 320.0, proteinPer100g = 6.0, carbsPer100g = 45.0, fatPer100g = 12.0, isUserAdded = true, isArchived = true, deletedAt = 2_000L, lastModified = 2_000L)
        )
        val mergedFoods = SyncMerge.mergeCustomFoods(cloudFoods, localFoods)
        assertEquals(1, mergedFoods.size)
        assertTrue(mergedFoods.single().isArchived)
        assertEquals(2_000L, mergedFoods.single().deletedAt)

        val mergedGoals = SyncMerge.mergeGoals(
            cloudGoals = listOf(
                GoalEntity(GoalsRepository.CALORIES_DAILY_TARGET_KCAL, 2200.0, lastModified = 10_000L, profileId = "p1"),
                GoalEntity(GoalsRepository.WATER_DAILY_TARGET_ML, 3000.0, lastModified = 5_000L, profileId = "p1")
            ),
            localGoals = listOf(
                GoalEntity(GoalsRepository.CALORIES_DAILY_TARGET_KCAL, 1800.0, lastModified = 10_000L, profileId = "p1"),
                GoalEntity(GoalsRepository.WATER_DAILY_TARGET_ML, 2500.0, lastModified = 8_000L, profileId = "p1"),
                GoalEntity(GoalsRepository.PROTEIN_DAILY_TARGET_G, 140.0, lastModified = 9_000L, profileId = "p2")
            )
        ).associateBy { it.profileId to it.parameterId }
        assertEquals(2200.0, mergedGoals.getValue("p1" to GoalsRepository.CALORIES_DAILY_TARGET_KCAL).target, 0.01)
        assertEquals(2500.0, mergedGoals.getValue("p1" to GoalsRepository.WATER_DAILY_TARGET_ML).target, 0.01)
        assertEquals(140.0, mergedGoals.getValue("p2" to GoalsRepository.PROTEIN_DAILY_TARGET_G).target, 0.01)
    }

    @Test
    fun syncWorker_syncCustomFoodsAndEatDiary_mergesRemapsPhotosAndIsolatesProfiles() = runBlocking {
        val foodDao = FakeFoodCatalogDao()
        FoodCatalogSeeder.seed(foodDao)
        val mealDao = FakeMealLogDao()
        val waterDao = FakeWaterLogDao()
        val driveHelper = mockk<DriveServiceHelper>(relaxed = true)
        val filesDir = tempFolder.newFolder("app_files")

        val localCustom = FoodCatalogItem(
            id = "cf-local",
            name = "Local Flapjack",
            kcalPer100g = 410.0,
            proteinPer100g = 8.0,
            carbsPer100g = 58.0,
            fatPer100g = 15.0,
            isUserAdded = true,
            lastModified = 1_000L
        )
        foodDao.upsert(localCustom)
        val cloudCustom = FoodCatalogItem(
            id = "cf-cloud",
            name = "Cloud Protein Bar",
            kcalPer100g = 380.0,
            proteinPer100g = 30.0,
            carbsPer100g = 32.0,
            fatPer100g = 11.0,
            isUserAdded = true,
            lastModified = 2_000L
        )

        val uploadedFoodsSlot = slot<String>()
        coEvery { driveHelper.downloadDataFile(DriveServiceHelper.CUSTOM_FOODS_FILE) } returns
            CustomFoodSyncPayload.toJson(listOf(cloudCustom))
        coEvery { driveHelper.uploadDataFile(DriveServiceHelper.CUSTOM_FOODS_FILE, capture(uploadedFoodsSlot)) } returns "foods-id"

        assertTrue(SyncWorker.syncCustomFoods(foodDao, driveHelper))
        assertNotNull(foodDao.getById("cf-cloud"))
        assertEquals("SYNCED", foodDao.getById("cf-local")?.syncStatus)
        val uploadedFoods = CustomFoodSyncPayload.fromJson(uploadedFoodsSlot.captured)
        assertEquals(setOf("cf-local", "cf-cloud"), uploadedFoods.map { it.id }.toSet())

        val sib = "sib-1"
        val photosDir = File(filesDir, "photos").apply { mkdirs() }
        val localPhoto = File(photosDir, "local_meal.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val localMeal = MealLogEntry(
            id = "m-local",
            profileId = sib,
            localDate = "2026-11-30",
            timestamp = 1_000L,
            mealSlot = MealSlot.LUNCH.name,
            foodNameSnapshot = "Local Chicken",
            portionGrams = 150.0,
            kcal = 248.0,
            proteinG = 46.5,
            carbsG = 0.0,
            fatG = 5.4,
            photoUrls = listOf("file://${localPhoto.absolutePath}"),
            lastModified = 1_000L
        )
        val localWater = WaterLogEntry(
            id = "w-local",
            profileId = sib,
            localDate = "2026-11-30",
            timestamp = 1_000L,
            amountMl = 250,
            lastModified = 1_000L
        )
        mealDao.upsert(localMeal)
        waterDao.upsert(localWater)

        val cloudMeal = MealLogEntry(
            id = "m-cloud",
            profileId = sib,
            localDate = "2026-11-30",
            timestamp = 2_000L,
            mealSlot = MealSlot.DINNER.name,
            foodNameSnapshot = "Cloud Salmon",
            portionGrams = 120.0,
            kcal = 250.0,
            proteinG = 24.0,
            carbsG = 0.0,
            fatG = 17.0,
            photoUrls = listOf("file:///other_device/photos/cloud_meal.jpg"),
            lastModified = 2_000L
        )
        val cloudWater = WaterLogEntry(
            id = "w-cloud",
            profileId = sib,
            localDate = "2026-11-30",
            timestamp = 2_000L,
            amountMl = 500,
            deletedAt = 2_500L,
            lastModified = 2_500L
        )

        val mealsFile = DriveServiceHelper.mealLogsFileName(sib)
        val watersFile = DriveServiceHelper.waterLogsFileName(sib)
        val uploadedMealsSlot = slot<String>()
        val uploadedWatersSlot = slot<String>()
        coEvery { driveHelper.downloadDataFile(mealsFile) } returns MealLogSyncPayload.toJson(listOf(cloudMeal))
        coEvery { driveHelper.downloadDataFile(watersFile) } returns WaterLogSyncPayload.toJson(listOf(cloudWater))
        coEvery { driveHelper.findFileByName("cloud_meal.jpg") } returns "drive-cloud-photo-id"
        coEvery { driveHelper.downloadFile("drive-cloud-photo-id", any()) } answers {
            secondArg<File>().apply { parentFile?.mkdirs(); writeBytes(byteArrayOf(4, 5, 6)) }
            true
        }
        coEvery { driveHelper.uploadFile(any(), "image/jpeg") } returns "uploaded-photo-id"
        coEvery { driveHelper.uploadDataFile(mealsFile, capture(uploadedMealsSlot)) } returns "meals-id"
        coEvery { driveHelper.uploadDataFile(watersFile, capture(uploadedWatersSlot)) } returns "waters-id"

        assertTrue(SyncWorker.syncEatDiaryForProfile(sib, mealDao, waterDao, filesDir, driveHelper))

        val restoredCloudMeal = mealDao.getById(sib, "m-cloud")!!
        val expectedRemapped = File(photosDir, "cloud_meal.jpg").toURI().toString()
        assertEquals(listOf(expectedRemapped), restoredCloudMeal.photoUrls)
        assertTrue(File(photosDir, "cloud_meal.jpg").exists())
        coVerify { driveHelper.uploadFile(match { it.name == "local_meal.jpg" }, "image/jpeg") }
        assertEquals(2_500L, waterDao.getById(sib, "w-cloud")?.deletedAt)
        assertEquals(setOf("m-local", "m-cloud"), MealLogSyncPayload.fromJson(uploadedMealsSlot.captured, sib).map { it.id }.toSet())
        assertEquals(setOf("w-local", "w-cloud"), WaterLogSyncPayload.fromJson(uploadedWatersSlot.captured, sib).map { it.id }.toSet())
    }
}
