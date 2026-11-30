package com.example.healthjournal.export

import android.content.Context
import com.example.healthjournal.R
import com.example.healthjournal.data.BodyMeasurementRepository
import com.example.healthjournal.data.GoalsRepository
import com.example.healthjournal.data.JournalRepository
import com.example.healthjournal.data.PersonalCardRepository
import com.example.healthjournal.data.local.BodyMeasurementDao
import com.example.healthjournal.data.local.FoodCatalogItem
import com.example.healthjournal.data.local.FoodPortionMemory
import com.example.healthjournal.data.local.FoodPortionMemoryDao
import com.example.healthjournal.data.local.GoalDao
import com.example.healthjournal.data.local.JournalDao
import com.example.healthjournal.data.local.JournalDatabase
import com.example.healthjournal.data.local.MealLogDao
import com.example.healthjournal.data.local.MealLogEntry
import com.example.healthjournal.data.local.PersonalCard
import com.example.healthjournal.data.local.PersonalCardDao
import com.example.healthjournal.data.local.ProfileDao
import com.example.healthjournal.data.local.ProfileEntity
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.WaterLogDao
import com.example.healthjournal.data.local.WaterLogEntry
import com.example.healthjournal.data.local.WorkoutPresetDao
import com.example.healthjournal.data.local.WorkoutSessionDao
import com.example.healthjournal.data.local.FakeFoodCatalogDao
import com.example.healthjournal.data.local.FakeFoodPortionMemoryDao
import com.example.healthjournal.data.local.FakeMealLogDao
import com.example.healthjournal.data.local.FakeWaterLogDao
import com.example.healthjournal.domain.MealSlot
import com.example.healthjournal.domain.PortionUnit
import com.google.gson.Gson
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor
import io.mockk.coEvery
import io.mockk.coJustRun
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class EatDiaryBackupAndPdfTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val gson = Gson()

    @Test
    fun backupWriterAndReader_roundTripEatDiaryEntities_andTolerateLegacyArchives() {
        val data = BackupData(
            profiles = listOf(ProfileEntity(id = SELF_PROFILE_ID, name = "Me", relationship = "SELF")),
            foodCatalog = listOf(
                FoodCatalogItem(
                    id = "custom_1",
                    name = "Protein Pancake",
                    kcalPer100g = 220.0,
                    proteinPer100g = 18.0,
                    carbsPer100g = 24.0,
                    fatPer100g = 5.0,
                    isUserAdded = true
                )
            ),
            mealLogs = listOf(
                MealLogEntry(
                    id = "meal_1",
                    profileId = SELF_PROFILE_ID,
                    localDate = "2026-11-30",
                    timestamp = 1_000L,
                    mealSlot = MealSlot.BREAKFAST.name,
                    foodId = "custom_1",
                    foodNameSnapshot = "Protein Pancake",
                    portionGrams = 120.0,
                    kcal = 264.0,
                    proteinG = 21.6,
                    carbsG = 28.8,
                    fatG = 6.0,
                    photoUrls = listOf("file:///tmp/pancake.jpg")
                )
            ),
            waterLogs = listOf(
                WaterLogEntry(
                    id = "water_1",
                    profileId = SELF_PROFILE_ID,
                    localDate = "2026-11-30",
                    timestamp = 1_500L,
                    amountMl = 350
                )
            ),
            foodPortionMemories = listOf(
                FoodPortionMemory(
                    profileId = SELF_PROFILE_ID,
                    foodId = "custom_1",
                    lastQuantity = 120.0,
                    lastUnit = PortionUnit.GRAMS.name,
                    lastPortionGrams = 120.0,
                    useCount = 2
                )
            )
        )

        val zip = tempFolder.newFile("eat_diary_backup.zip")
        val writer = BackupWriter(gson, schemaVersion = JournalDatabase.CURRENT_SCHEMA_VERSION)
        val manifest = ZipOutputStream(FileOutputStream(zip)).use { zos ->
            writer.writeBackup(zos, data, emptyList())
        }

        assertTrue(manifest.contents.contains(BackupWriter.EntityFile.FOOD_CATALOG))
        assertTrue(manifest.contents.contains(BackupWriter.EntityFile.MEAL_LOGS))
        assertTrue(manifest.contents.contains(BackupWriter.EntityFile.WATER_LOGS))
        assertTrue(manifest.contents.contains(BackupWriter.EntityFile.FOOD_PORTION_MEMORY))

        val staging = tempFolder.newFolder("staging")
        ZipFile(zip).use { zf ->
            zf.entries().asSequence().forEach { entry ->
                val out = File(staging, entry.name)
                if (entry.isDirectory) out.mkdirs() else zf.getInputStream(entry).use { it.copyTo(out.outputStream()) }
            }
        }
        val readBack = BackupDataReader(gson).read(staging)
        assertEquals(1, readBack.foodCatalog.size)
        assertEquals("Protein Pancake", readBack.foodCatalog.single().name)
        assertEquals(1, readBack.mealLogs.size)
        assertEquals("meal_1", readBack.mealLogs.single().id)
        assertEquals(1, readBack.waterLogs.size)
        assertEquals(350, readBack.waterLogs.single().amountMl)
        assertEquals(1, readBack.foodPortionMemories.size)

        // Legacy archive without Eat Diary files still reads safely with empty lists.
        File(staging, BackupWriter.EntityFile.FOOD_CATALOG).delete()
        File(staging, BackupWriter.EntityFile.MEAL_LOGS).delete()
        File(staging, BackupWriter.EntityFile.WATER_LOGS).delete()
        File(staging, BackupWriter.EntityFile.FOOD_PORTION_MEMORY).delete()
        val legacyRead = BackupDataReader(gson).read(staging)
        assertTrue(legacyRead.foodCatalog.isEmpty())
        assertTrue(legacyRead.mealLogs.isEmpty())
        assertTrue(legacyRead.waterLogs.isEmpty())
        assertTrue(legacyRead.foodPortionMemories.isEmpty())
    }

    @Test
    fun fullBackupAndRestore_roundTripsEatDiaryAndRemapsMealPhotos() = runTest {
        val rootDir = tempFolder.newFolder("app")
        val photosDir = File(rootDir, "photos").apply { mkdirs() }
        val mealPhoto = File(photosDir, "oats_photo.jpg").apply { writeBytes(byteArrayOf(7, 8, 9)) }

        val foodDao = FakeFoodCatalogDao()
        val mealDao = FakeMealLogDao()
        val waterDao = FakeWaterLogDao()
        val portionDao = FakeFoodPortionMemoryDao()

        val custom = FoodCatalogItem(
            id = "cf-1",
            name = "Overnight Oats",
            kcalPer100g = 150.0,
            proteinPer100g = 6.0,
            carbsPer100g = 22.0,
            fatPer100g = 4.0,
            isUserAdded = true
        )
        foodDao.upsert(custom)
        mealDao.upsert(
            MealLogEntry(
                id = "m-1",
                profileId = SELF_PROFILE_ID,
                localDate = "2026-11-30",
                timestamp = 1_000L,
                mealSlot = MealSlot.BREAKFAST.name,
                foodId = "cf-1",
                foodNameSnapshot = "Overnight Oats",
                portionGrams = 200.0,
                kcal = 300.0,
                proteinG = 12.0,
                carbsG = 44.0,
                fatG = 8.0,
                photoUrls = listOf("file://${mealPhoto.absolutePath}")
            )
        )
        waterDao.upsert(
            WaterLogEntry(
                id = "w-1",
                profileId = SELF_PROFILE_ID,
                localDate = "2026-11-30",
                timestamp = 1_200L,
                amountMl = 500
            )
        )
        portionDao.upsert(
            FoodPortionMemory(
                profileId = SELF_PROFILE_ID,
                foodId = "cf-1",
                lastQuantity = 200.0,
                lastUnit = PortionUnit.GRAMS.name,
                lastPortionGrams = 200.0
            )
        )

        val db = mockk<JournalDatabase>(relaxed = true)
        val helper = mockk<androidx.sqlite.db.SupportSQLiteOpenHelper>()
        val sqLite = mockk<androidx.sqlite.db.SupportSQLiteDatabase>()
        val journalDao = mockk<JournalDao>(relaxed = true)
        val bodyDao = mockk<BodyMeasurementDao>(relaxed = true)
        val goalDao = mockk<GoalDao>(relaxed = true)
        val personalCardDao = mockk<PersonalCardDao>(relaxed = true)
        val workoutDao = mockk<WorkoutSessionDao>(relaxed = true)
        val presetDao = mockk<WorkoutPresetDao>(relaxed = true)
        val profileDao = mockk<ProfileDao>(relaxed = true)

        coEvery { db.openHelper } returns helper
        coEvery { helper.readableDatabase } returns sqLite
        coEvery { sqLite.version } returns JournalDatabase.CURRENT_SCHEMA_VERSION
        coEvery { db.journalDao() } returns journalDao
        coEvery { db.bodyMeasurementDao() } returns bodyDao
        coEvery { db.goalDao() } returns goalDao
        coEvery { db.personalCardDao() } returns personalCardDao
        coEvery { db.workoutSessionDao() } returns workoutDao
        coEvery { db.workoutPresetDao() } returns presetDao
        coEvery { db.profileDao() } returns profileDao
        coEvery { db.foodCatalogDao() } returns foodDao
        coEvery { db.mealLogDao() } returns mealDao
        coEvery { db.waterLogDao() } returns waterDao
        coEvery { db.foodPortionMemoryDao() } returns portionDao
        coEvery { profileDao.getAll() } returns listOf(ProfileEntity(SELF_PROFILE_ID, "Me", "SELF"))
        coEvery { workoutDao.getAllSessions(SELF_PROFILE_ID) } returns flowOf(emptyList())
        coEvery { presetDao.getAllPresets(SELF_PROFILE_ID) } returns flowOf(emptyList())

        val journalRepo = mockk<JournalRepository>(relaxed = true)
        coEvery { journalRepo.getAllEntriesInDateRange(any(), any(), any()) } returns emptyList()
        val bodyRepo = mockk<BodyMeasurementRepository>(relaxed = true)
        coEvery { bodyRepo.getAllEntriesList(any()) } returns emptyList()
        val goalsRepo = mockk<GoalsRepository>(relaxed = true)
        coEvery { goalsRepo.getAll(any()) } returns emptyList()
        val pcRepo = mockk<PersonalCardRepository>(relaxed = true)
        coEvery { pcRepo.getPersonalCardSnapshot(any()) } returns PersonalCard(id = "personal_card")

        val exportsDir = tempFolder.newFolder("exports")
        val useCase = FullBackupUseCase(
            database = db,
            journalRepository = journalRepo,
            bodyMeasurementRepository = bodyRepo,
            goalsRepository = goalsRepo,
            personalCardRepository = pcRepo,
            filesDir = rootDir,
            exportsDir = exportsDir,
            gson = gson
        )
        val zip = useCase.execute()

        ZipFile(zip).use { zf ->
            assertNotNull(zf.getEntry("media/oats_photo.jpg"))
        }

        // Wipe and restore into a clean target filesDir
        val restoreFilesDir = tempFolder.newFolder("restored_app")
        val extractDir = tempFolder.newFolder("extracted")
        ZipFile(zip).use { zf ->
            zf.entries().asSequence().forEach { entry ->
                val out = File(extractDir, entry.name)
                if (entry.isDirectory) out.mkdirs() else {
                    out.parentFile?.mkdirs()
                    zf.getInputStream(entry).use { it.copyTo(out.outputStream()) }
                }
            }
        }
        val backupData = BackupDataReader(gson).read(extractDir)
        mealDao.clearAll(SELF_PROFILE_ID)
        waterDao.clearAll(SELF_PROFILE_ID)
        foodDao.clearAllUserAdded()
        portionDao.clearAll(SELF_PROFILE_ID)

        val restoreRepo = RestoreRepository(db, restoreFilesDir, runInTransaction = { block -> block() })
        val result = restoreRepo.restore(backupData, File(extractDir, "media"))

        assertEquals(1, result.mealLogCount)
        assertEquals(1, result.waterLogCount)
        assertEquals(1, result.customFoodCount)
        val expectedPhotoPath = File(restoreFilesDir, "photos/oats_photo.jpg")
        assertTrue(expectedPhotoPath.exists())
        assertEquals(
            listOf("file://${expectedPhotoPath.absolutePath}"),
            mealDao.getAllForProfile(SELF_PROFILE_ID).single().photoUrls
        )
        assertTrue("Built-in seeded staples should remain available after restore", foodDao.countAll() > 1)
    }

    @Test
    fun pdfExport_rendersNutritionAndHydrationSummaryScopedByProfileAndDateRange() = runTest {
        val context = mockk<Context>(relaxed = true)
        every { context.getString(R.string.pdf_report_title) } returns "Health Journal Report"
        every { context.getString(R.string.export_pdf_profile_section, any()) } answers {
            "Profile: ${secondArg<Array<Any?>>().firstOrNull() ?: ""}"
        }
        every { context.getString(R.string.export_pdf_no_entries) } returns "No entries in selected period."
        every { context.getString(R.string.export_pdf_nutrition_summary) } returns "Nutrition & Hydration Summary"

        val journalRepo = mockk<JournalRepository>(relaxed = true)
        coEvery { journalRepo.getAllEntriesInDateRange(any(), any(), any()) } returns emptyList()
        val imageResizer = mockk<ImageResizer>(relaxed = true)
        val mealDao = FakeMealLogDao()
        val waterDao = FakeWaterLogDao()

        val day1 = LocalDate.of(2026, 11, 29)
        val day2 = LocalDate.of(2026, 11, 30)
        val d1Breakfast = day1.atTime(8, 0).atZone(ZoneOffset.UTC).toInstant().toEpochMilli()
        val d2Lunch = day2.atTime(13, 0).atZone(ZoneOffset.UTC).toInstant().toEpochMilli()
        val outOfRange = day1.minusDays(5).atTime(10, 0).atZone(ZoneOffset.UTC).toInstant().toEpochMilli()

        mealDao.upsert(
            MealLogEntry(
                id = "m-in-range-1",
                profileId = "p-a",
                localDate = "2026-11-30",
                timestamp = d2Lunch,
                mealSlot = MealSlot.LUNCH.name,
                foodNameSnapshot = "Salmon Bowl",
                portionGrams = 250.0,
                kcal = 520.0,
                proteinG = 40.0,
                carbsG = 45.0,
                fatG = 18.0
            )
        )
        mealDao.upsert(
            MealLogEntry(
                id = "m-deleted",
                profileId = "p-a",
                localDate = "2026-11-30",
                timestamp = d2Lunch + 1_000L,
                mealSlot = MealSlot.SNACK.name,
                foodNameSnapshot = "Deleted Cake",
                portionGrams = 100.0,
                kcal = 999.0,
                proteinG = 5.0,
                carbsG = 80.0,
                fatG = 50.0,
                deletedAt = d2Lunch + 2_000L
            )
        )
        mealDao.upsert(
            MealLogEntry(
                id = "m-other-profile",
                profileId = "p-b",
                localDate = "2026-11-30",
                timestamp = d2Lunch,
                mealSlot = MealSlot.DINNER.name,
                foodNameSnapshot = "Other Steak",
                portionGrams = 300.0,
                kcal = 777.0,
                proteinG = 60.0,
                carbsG = 0.0,
                fatG = 55.0
            )
        )
        mealDao.upsert(
            MealLogEntry(
                id = "m-old",
                profileId = "p-a",
                localDate = "2026-11-24",
                timestamp = outOfRange,
                mealSlot = MealSlot.BREAKFAST.name,
                foodNameSnapshot = "Out of range",
                portionGrams = 100.0,
                kcal = 333.0,
                proteinG = 10.0,
                carbsG = 50.0,
                fatG = 10.0
            )
        )
        waterDao.upsert(
            WaterLogEntry(
                id = "w-in",
                profileId = "p-a",
                localDate = "2026-11-30",
                timestamp = d2Lunch,
                amountMl = 750
            )
        )

        val exportsDir = tempFolder.newFolder("pdf_out")
        val pdfUseCase = PdfExportUseCase(
            context = context,
            repository = journalRepo,
            exportsDir = exportsDir,
            imageResizer = imageResizer,
            mealLogDao = mealDao,
            waterLogDao = waterDao,
            zoneId = ZoneOffset.UTC
        )

        val pdfFile = pdfUseCase.execute(
            profileIds = listOf("p-a"),
            startDate = d1Breakfast,
            endDate = d2Lunch + 60_000L,
            profileNames = mapOf("p-a" to "Alex")
        )

        val text = PdfReader(pdfFile.absolutePath).use { reader ->
            val doc = PdfDocument(reader)
            (1..doc.numberOfPages).joinToString("\n") { PdfTextExtractor.getTextFromPage(doc.getPage(it)) }
        }
        assertTrue(text.contains("Nutrition & Hydration Summary"))
        assertTrue(text.contains("2026-11-30"))
        assertTrue(text.contains("520 kcal"))
        assertTrue(text.contains("P 40g"))
        assertTrue(text.contains("750 ml"))
        assertTrue(text.contains("Lunch"))
        assertFalse("Deleted meals must not appear in PDF", text.contains("999 kcal"))
        assertFalse("Other profile meals must not appear in PDF", text.contains("777 kcal"))
        assertFalse("Out-of-range meals must not appear in PDF", text.contains("333 kcal"))
        assertFalse("Should not show empty notice when nutrition summary exists", text.contains("No entries in selected period."))
    }
}
