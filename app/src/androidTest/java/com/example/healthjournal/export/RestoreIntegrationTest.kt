package com.example.healthjournal.export

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.healthjournal.data.GoalsRepository
import com.example.healthjournal.data.local.BodyMeasurementEntry
import com.example.healthjournal.data.local.DeletedEntry
import com.example.healthjournal.data.local.EntryTagCrossRef
import com.example.healthjournal.data.local.FoodCatalogItem
import com.example.healthjournal.data.local.FoodCatalogSeeder
import com.example.healthjournal.data.local.FoodPortionMemory
import com.example.healthjournal.data.local.GoalEntity
import com.example.healthjournal.data.local.JournalDatabase
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.MealLogEntry
import com.example.healthjournal.data.local.ProfileEntity
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.PersonalCard
import com.example.healthjournal.data.local.WaterLogEntry
import com.example.healthjournal.data.local.WorkoutPreset
import com.example.healthjournal.domain.MealSlot
import com.example.healthjournal.domain.PortionUnit
import com.google.gson.Gson
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RestoreIntegrationTest {

    private lateinit var db: JournalDatabase
    private lateinit var filesDir: File
    private lateinit var scratchDir: File
    private var syncTriggered = false

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, JournalDatabase::class.java).build()
        filesDir = File(context.cacheDir, "restore_it_files_${System.nanoTime()}").apply { mkdirs() }
        scratchDir = File(context.cacheDir, "restore_it_scratch_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        db.close()
        filesDir.deleteRecursively()
        scratchDir.deleteRecursively()
    }

    private fun buildBackup(data: BackupData, mediaFile: File?, target: File): File {
        FileOutputStream(target).use { fos ->
            ZipOutputStream(fos).use { zos ->
                val media = if (mediaFile != null) listOf("media/photo_b.jpg" to mediaFile) else emptyList()
                BackupWriter(Gson(), JournalDatabase.CURRENT_SCHEMA_VERSION).writeBackup(zos, data, media)
            }
        }
        return target
    }

    private fun coordinator(): RestoreCoordinator {
        val repo = RestoreRepository(db, filesDir)
        return RestoreCoordinator(
            scratchDir = scratchDir,
            backupReader = BackupReader(Gson()),
            manifestValidator = ManifestValidator(JournalDatabase.CURRENT_SCHEMA_VERSION),
            extractor = SafeBackupExtractor(),
            backupDataReader = BackupDataReader(Gson()),
            restoreRepository = repo,
            onRestoreFinished = { syncTriggered = true }
        )
    }

    private fun backupWith(entry: JournalEntry, mediaFile: File? = null): File {
        val data = BackupData(
            journalEntries = listOf(entry),
            bodyMeasurements = emptyList(),
            goals = emptyList(),
            personalCards = emptyList(),
            deletedEntries = emptyList(),
            entryTags = emptyList()
        )
        return buildBackup(data, mediaFile, File(filesDir, "backup_${System.nanoTime()}.zip"))
    }

    @Test
    fun restore_replacesDatabaseAtomically_andReImportsMedia() = runBlocking {
        val journalDao = db.journalDao()
        // Seed a pre-existing entry A that the restore must wipe out
        journalDao.insertEntry(JournalEntry(description = "ENTRY_A"))

        val mediaSource = File(filesDir, "src_photo_b.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val entryB = JournalEntry(
            description = "ENTRY_B",
            photo_urls = listOf("file:///original/device/photos/photo_b.jpg")
        )
        val archive = backupWith(entryB, mediaFile = mediaSource)

        val outcome = coordinator().run(archive, passphrase = null)

        assertTrue(outcome is RestoreCoordinator.Outcome.Success)
        assertEquals(1, (outcome as RestoreCoordinator.Outcome.Success).result.journalEntryCount)

        val after = journalDao.getAllEntries(SELF_PROFILE_ID).first()
        assertEquals(1, after.size)
        assertEquals("ENTRY_B", after.single().description)
        assertFalse("Pre-existing data must be wiped by atomic replace", after.any { it.description == "ENTRY_A" })

        // Media re-imported into filesDir/photos with URI remapped
        val copiedPhoto = File(filesDir, "photos/photo_b.jpg")
        assertTrue("Media file should be re-imported", copiedPhoto.exists())
        val remappedUri = "file://${copiedPhoto.absolutePath}"
        assertTrue(after.single().photo_urls!!.single().startsWith("file://"))
        assertEquals(remappedUri, after.single().photo_urls!!.single())

        // Post-restore sync callback fired
        assertTrue("Post-restore sync should be triggered", syncTriggered)
        // Staging/scratch cleaned up
        assertFalse(scratchDir.exists())
    }

    @Test
    fun restore_roundTripsPresetWarmupFields() = runBlocking {
        db.workoutPresetDao().upsertPreset(WorkoutPreset(id = "old", name = "Old routine"))
        val restored = WorkoutPreset(
            id = "p1",
            name = "Leg day",
            warmupName = "Rowing",
            warmupDurationSeconds = 300,
            lastModified = 3L
        )
        val archive = buildBackup(
            BackupData(presets = listOf(restored)),
            mediaFile = null,
            target = File(filesDir, "preset_${System.nanoTime()}.zip")
        )

        val outcome = coordinator().run(archive, passphrase = null)

        assertTrue(outcome is RestoreCoordinator.Outcome.Success)
        val presets = db.workoutPresetDao().getAllPresets(SELF_PROFILE_ID).first()
        assertEquals(listOf("p1"), presets.map { it.id })
        assertEquals("Rowing", presets.single().warmupName)
        assertEquals(300, presets.single().warmupDurationSeconds)
        assertEquals(1, (outcome as RestoreCoordinator.Outcome.Success).result.presetCount)
    }

    @Test
    fun restore_encryptedBackup_withCorrectPassphrase_succeeds() = runBlocking {
        val journalDao = db.journalDao()
        val entryB = JournalEntry(description = "ENCRYPTED_ENTRY")
        val plain = backupWith(entryB)
        val encrypted = File(filesDir, "enc_${System.nanoTime()}.zip")
        BackupEncryptor().encrypt(plain, encrypted, "super-secret")

        val outcome = coordinator().run(encrypted, passphrase = "super-secret")

        assertTrue(outcome is RestoreCoordinator.Outcome.Success)
        assertEquals("ENCRYPTED_ENTRY", journalDao.getAllEntries(SELF_PROFILE_ID).first().single().description)
    }

    @Test
    fun restore_wrongPassphrase_failsAndLeavesOriginalDataIntact() = runBlocking {
        val journalDao = db.journalDao()
        journalDao.insertEntry(JournalEntry(description = "ORIGINAL"))

        val entryB = JournalEntry(description = "NEVER_APPLIED")
        val plain = backupWith(entryB)
        val encrypted = File(filesDir, "enc_${System.nanoTime()}.zip")
        BackupEncryptor().encrypt(plain, encrypted, "super-secret")

        val outcome = coordinator().run(encrypted, passphrase = "wrong-passphrase")

        assertTrue(outcome is RestoreCoordinator.Outcome.Failure)
        assertTrue((outcome as RestoreCoordinator.Outcome.Failure).error is RestoreError.WrongPassphrase)

        val after = journalDao.getAllEntries(SELF_PROFILE_ID).first()
        assertEquals("Original data must remain intact", 1, after.size)
        assertEquals("ORIGINAL", after.single().description)
        // Media import must not have happened
        assertFalse(File(filesDir, "photos").exists())
    }

    @Test
    fun restore_versionMismatch_failsWithoutRestoring() = runBlocking {
        val journalDao = db.journalDao()
        journalDao.insertEntry(JournalEntry(description = "KEEP_ME"))

        val data = BackupData(journalEntries = listOf(JournalEntry(description = "FUTURE")))
        val target = File(filesDir, "legacy_${System.nanoTime()}.zip")
        FileOutputStream(target).use { fos ->
            ZipOutputStream(fos).use { zos ->
                // mismatched (future) schema version
                BackupWriter(Gson(), JournalDatabase.CURRENT_SCHEMA_VERSION + 1).writeBackup(zos, data, emptyList())
            }
        }

        val outcome = coordinator().run(target, passphrase = null)

        assertTrue(outcome is RestoreCoordinator.Outcome.Failure)
        assertTrue((outcome as RestoreCoordinator.Outcome.Failure).error is RestoreError.VersionMismatch)
        assertEquals("KEEP_ME", journalDao.getAllEntries(SELF_PROFILE_ID).first().single().description)
    }

    @Test
    fun restore_v2ReplacesAllProfilesAndBoundaries() = runBlocking {
        val profileDao = db.profileDao()
        val journalDao = db.journalDao()
        profileDao.upsert(ProfileEntity(id = SELF_PROFILE_ID, name = "Me", relationship = "SELF"))
        profileDao.upsert(ProfileEntity(id = "sib-old", name = "Old Sibling", relationship = "SIBLING"))
        journalDao.insertEntry(JournalEntry(entry_id = "e-old", profileId = "sib-old", description = "Old Sibling Entry"))

        val v2Profiles = listOf(
            ProfileEntity(id = SELF_PROFILE_ID, name = "Me", relationship = "SELF"),
            ProfileEntity(id = "sib-new", name = "Alex", relationship = "SIBLING")
        )
        val v2Data = BackupData(
            profiles = v2Profiles,
            journalEntries = listOf(
                JournalEntry(entry_id = "e-self", profileId = SELF_PROFILE_ID, description = "Self Restored"),
                JournalEntry(entry_id = "e-alex", profileId = "sib-new", description = "Alex Restored")
            )
        )
        val archive = buildBackup(v2Data, mediaFile = null, target = File(filesDir, "v2_${System.nanoTime()}.zip"))

        val outcome = coordinator().run(archive, passphrase = null)

        assertTrue(outcome is RestoreCoordinator.Outcome.Success)
        assertEquals(2, (outcome as RestoreCoordinator.Outcome.Success).result.profileCount)
        assertEquals(setOf(SELF_PROFILE_ID, "sib-new"), profileDao.getAll().map { it.id }.toSet())
        assertTrue(journalDao.getAllEntries("sib-old").first().isEmpty())
        assertEquals(listOf("Self Restored"), journalDao.getAllEntries(SELF_PROFILE_ID).first().map { it.description })
        assertEquals(listOf("Alex Restored"), journalDao.getAllEntries("sib-new").first().map { it.description })
    }

    @Test
    fun restore_v1ClearsAndRestoresOnlySelfWhilePreservingOtherProfiles() = runBlocking {
        val profileDao = db.profileDao()
        val journalDao = db.journalDao()
        profileDao.upsert(ProfileEntity(id = SELF_PROFILE_ID, name = "Me", relationship = "SELF"))
        profileDao.upsert(ProfileEntity(id = "sib-keep", name = "Keep Me Sibling", relationship = "SIBLING"))
        journalDao.insertEntry(JournalEntry(entry_id = "e-self-old", profileId = SELF_PROFILE_ID, description = "Old Self"))
        journalDao.insertEntry(JournalEntry(entry_id = "e-sib-keep", profileId = "sib-keep", description = "Keep Sibling Entry"))

        val v1Archive = File(filesDir, "v1_${System.nanoTime()}.zip")
        FileOutputStream(v1Archive).use { fos ->
            ZipOutputStream(fos).use { zos ->
                BackupWriter(
                    gson = Gson(),
                    schemaVersion = JournalDatabase.CURRENT_SCHEMA_VERSION,
                    formatVersion = 1
                ).writeBackup(
                    zos,
                    BackupData(
                        journalEntries = listOf(JournalEntry(entry_id = "e-self-new", description = "New Self From V1"))
                    ),
                    emptyList()
                )
            }
        }

        val outcome = coordinator().run(v1Archive, passphrase = null)

        assertTrue(outcome is RestoreCoordinator.Outcome.Success)
        assertEquals(1, (outcome as RestoreCoordinator.Outcome.Success).result.profileCount)
        assertEquals(listOf("New Self From V1"), journalDao.getAllEntries(SELF_PROFILE_ID).first().map { it.description })
        assertEquals(listOf("Keep Sibling Entry"), journalDao.getAllEntries("sib-keep").first().map { it.description })
        assertTrue(profileDao.getAll().any { it.id == "sib-keep" })
    }

    @Test
    fun restore_clearsStaleTagsWhenReplacingEntries() = runBlocking {
        val journalDao = db.journalDao()
        journalDao.insertEntry(JournalEntry(entry_id = "e-old", description = "Old entry"))
        journalDao.insertTag(EntryTagCrossRef("e-old", "stale_tag"))
        journalDao.insertTag(EntryTagCrossRef("e-old", "old_tag"))

        val archive = buildBackup(
            BackupData(
                journalEntries = listOf(JournalEntry(entry_id = "e-new", description = "Fresh entry")),
                entryTags = listOf(EntryTagCrossRef("e-new", "fresh_tag"))
            ),
            mediaFile = null,
            target = File(filesDir, "tags_${System.nanoTime()}.zip")
        )

        val outcome = coordinator().run(archive, passphrase = null)

        assertTrue(outcome is RestoreCoordinator.Outcome.Success)
        assertEquals(
            listOf(EntryTagCrossRef("e-new", "fresh_tag")),
            journalDao.getAllTags(SELF_PROFILE_ID)
        )
    }

    @Test
    fun restore_roundTripsEatDiaryEntitiesAndRemapsMealPhotos() = runBlocking {
        val mealPhotoSource = File(filesDir, "src_meal.jpg").apply { writeBytes(byteArrayOf(9, 8, 7)) }
        val customFood = FoodCatalogItem(
            id = "cf-it-1",
            name = "Custom Muesli",
            barcode = "1234567890128",
            kcalPer100g = 380.0,
            proteinPer100g = 11.0,
            carbsPer100g = 62.0,
            fatPer100g = 8.0,
            isUserAdded = true
        )
        val selfMeal = MealLogEntry(
            id = "meal-it-self",
            profileId = SELF_PROFILE_ID,
            localDate = "2026-11-30",
            timestamp = 10_000L,
            mealSlot = MealSlot.BREAKFAST.name,
            foodId = "cf-it-1",
            foodNameSnapshot = "Custom Muesli",
            portionGrams = 100.0,
            kcal = 380.0,
            proteinG = 11.0,
            carbsG = 62.0,
            fatG = 8.0,
            photoUrls = listOf("file:///old/device/photos/src_meal.jpg")
        )
        val sibWater = WaterLogEntry(
            id = "water-it-sib",
            profileId = "sib-eat",
            localDate = "2026-11-30",
            timestamp = 12_000L,
            amountMl = 500
        )
        val memory = FoodPortionMemory(
            profileId = SELF_PROFILE_ID,
            foodId = "cf-it-1",
            lastQuantity = 100.0,
            lastUnit = PortionUnit.GRAMS.name,
            lastPortionGrams = 100.0
        )
        val goals = listOf(
            GoalEntity(GoalsRepository.CALORIES_DAILY_TARGET_KCAL, 2300.0, lastModified = 5L, profileId = SELF_PROFILE_ID),
            GoalEntity(GoalsRepository.WATER_DAILY_TARGET_ML, 2600.0, lastModified = 5L, profileId = "sib-eat")
        )
        val data = BackupData(
            profiles = listOf(
                ProfileEntity(SELF_PROFILE_ID, "Me", "SELF"),
                ProfileEntity("sib-eat", "Sam", "SIBLING")
            ),
            goals = goals,
            foodCatalog = listOf(customFood),
            mealLogs = listOf(selfMeal),
            waterLogs = listOf(sibWater),
            foodPortionMemories = listOf(memory)
        )
        val target = File(filesDir, "eat_diary_it_${System.nanoTime()}.zip")
        FileOutputStream(target).use { fos ->
            ZipOutputStream(fos).use { zos ->
                BackupWriter(Gson(), JournalDatabase.CURRENT_SCHEMA_VERSION).writeBackup(
                    zos,
                    data,
                    listOf("media/src_meal.jpg" to mealPhotoSource)
                )
            }
        }

        val outcome = coordinator().run(target, passphrase = null)

        assertTrue(outcome is RestoreCoordinator.Outcome.Success)
        val result = (outcome as RestoreCoordinator.Outcome.Success).result
        assertEquals(1, result.mealLogCount)
        assertEquals(1, result.waterLogCount)
        assertEquals(1, result.customFoodCount)

        val restoredPhoto = File(filesDir, "photos/src_meal.jpg")
        assertTrue(restoredPhoto.exists())
        val restoredMeals = db.mealLogDao().getAllForProfile(SELF_PROFILE_ID)
        assertEquals(1, restoredMeals.size)
        assertEquals(listOf("file://${restoredPhoto.absolutePath}"), restoredMeals.single().photoUrls)
        assertEquals(listOf(500), db.waterLogDao().getAllForProfile("sib-eat").map { it.amountMl })
        assertEquals("Custom Muesli", db.foodCatalogDao().getById("cf-it-1")?.name)
        assertTrue("Built-in staples should be seeded after restore", db.foodCatalogDao().countAll() > 1)
        assertEquals(100.0, db.foodPortionMemoryDao().get(SELF_PROFILE_ID, "cf-it-1")!!.lastPortionGrams, 0.01)
    }
}
