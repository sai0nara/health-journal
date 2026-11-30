package com.example.healthjournal.ui.screens

import android.app.Application
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.healthjournal.data.EatDiaryRepository
import com.example.healthjournal.data.GoalsRepository
import com.example.healthjournal.data.local.FoodCatalogDao
import com.example.healthjournal.data.local.FoodCatalogItem
import com.example.healthjournal.data.local.FoodCatalogSeeder
import com.example.healthjournal.data.local.FoodPortionMemory
import com.example.healthjournal.data.local.FoodPortionMemoryDao
import com.example.healthjournal.data.local.JournalDatabase
import com.example.healthjournal.data.local.MealLogDao
import com.example.healthjournal.data.local.MealLogEntry
import com.example.healthjournal.data.local.ProfileEntity
import com.example.healthjournal.data.local.ProfileRelationship
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.domain.MealSlot
import com.example.healthjournal.domain.PortionUnit
import com.example.healthjournal.ui.theme.HealthJournalTheme
import com.example.healthjournal.util.FakeActiveProfileProvider
import com.example.healthjournal.viewmodel.AndroidMealPhotoCleaner
import com.example.healthjournal.viewmodel.EatDiaryViewModel
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.math.roundToInt

data class SeedMeal(
    val title: String,
    val slot: MealSlot,
    val kcal: Int,
    val photoFiles: List<String> = emptyList()
)

private class VirtualClockController(initialNowMs: Long) {
    private data class Waiter(
        val wakeAtVirtualMs: Long,
        val cont: CancellableContinuation<Unit>
    )

    private val currentMs = AtomicLong(initialNowMs)
    private val waiters = CopyOnWriteArrayList<Waiter>()

    fun nowMs(): Long = currentMs.get()

    suspend fun delayVirtual(durationMs: Long) {
        val wakeAt = currentMs.get() + durationMs
        suspendCancellableCoroutine { cont ->
            val waiter = Waiter(wakeAt, cont)
            waiters.add(waiter)
            cont.invokeOnCancellation { waiters.remove(waiter) }
            if (currentMs.get() >= wakeAt && waiters.remove(waiter) && cont.isActive) {
                cont.resume(Unit)
            }
        }
    }

    fun advanceBy(deltaMs: Long) {
        val target = currentMs.addAndGet(deltaMs)
        val due = waiters.filter { it.wakeAtVirtualMs <= target }
        due.forEach { waiter ->
            if (waiters.remove(waiter) && waiter.cont.isActive) {
                waiter.cont.resume(Unit)
            }
        }
    }
}

/**
 * Self-contained Compose UI + Room + real sandbox filesystem environment for Eat Diary P0 tests.
 */
class EatDiaryInstrumentedEnv private constructor(
    private val composeRule: ComposeContentTestRule,
    private val db: JournalDatabase,
    private val vmJob: Job,
    private val testFilesDir: File,
    private val photosDir: File,
    private val virtualClock: VirtualClockController,
    private val unitSystemFlow: MutableStateFlow<UnitSystem>,
    val nowEpochMs: Long,
    val tomorrowIsoDate: String
) : AutoCloseable {

    val mealDao = MealDaoInspector(db.mealLogDao())
    val catalogDao = CatalogDaoInspector(db.foodCatalogDao())
    val portionMemoryDao = PortionMemoryDaoInspector(db.foodPortionMemoryDao())

    fun toggleUnitSystem(unitSystem: UnitSystem) {
        unitSystemFlow.value = unitSystem
        composeRule.waitForIdle()
    }

    fun photoFilesOnDisk(): List<File> =
        photosDir.listFiles()?.filter { it.isFile }?.toList().orEmpty()

    fun photoFileExists(fileName: String): Boolean =
        File(photosDir, fileName).exists()

    fun advanceVirtualClockMs(deltaMs: Long) {
        composeRule.runOnIdle {
            virtualClock.advanceBy(deltaMs)
        }
        composeRule.waitForIdle()
    }

    fun performRapidDoubleTap(tag: String, intervalMs: Long = 15L) {
        val node = composeRule.onNodeWithTag(tag, useUnmergedTree = true)
        node.performScrollTo()
        node.performTouchInput {
            click()
            advanceEventTime(intervalMs)
            click()
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag(tag, useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        }
        composeRule.waitForIdle()
    }

    override fun close() {
        runBlocking {
            runCatching { vmJob.cancelAndJoin() }
        }
        runCatching { db.close() }
        runCatching { testFilesDir.deleteRecursively() }
    }

    class MealDaoInspector(private val dao: MealLogDao) {
        fun activeForProfile(profileId: String): List<MealLogEntry> = runBlocking {
            dao.getAllForProfile(profileId).filter { it.deletedAt == null }
        }

        fun allForProfileIncludingTombstones(profileId: String): List<MealLogEntry> = runBlocking {
            dao.getAllForProfile(profileId)
        }

        fun totalKcalForProfile(profileId: String): Int = runBlocking {
            dao.getAllForProfile(profileId)
                .filter { it.deletedAt == null }
                .sumOf { it.kcal }
                .roundToInt()
        }

        fun countAllIncludingTombstones(): Int = runBlocking {
            dao.getAllForProfile(SELF_PROFILE_ID).size +
                dao.getAllForProfile("sibling_1").size
        }
    }

    class CatalogDaoInspector(private val dao: FoodCatalogDao) {
        fun countAll(): Int = runBlocking { dao.countAll() }

        fun findByName(name: String): FoodCatalogItem? = runBlocking {
            dao.searchActiveFoods(name).firstOrNull { it.name == name }
        }
    }

    class PortionMemoryDaoInspector(private val dao: FoodPortionMemoryDao) {
        fun lastGrams(profileId: String, foodId: String): Double? = runBlocking {
            dao.get(profileId, foodId)?.lastPortionGrams
        }
    }

    companion object {
        private val activeEnvs = mutableListOf<EatDiaryInstrumentedEnv>()

        fun closeAll() {
            activeEnvs.forEach { it.close() }
            activeEnvs.clear()
        }

        fun launch(
            composeRule: ComposeContentTestRule,
            profileId: String = SELF_PROFILE_ID,
            unitSystem: UnitSystem = UnitSystem.METRIC,
            localeTag: String = "en",
            seedPrimaryMealKcal: Int? = null,
            priorRecentFoodId: String? = null,
            priorPortionGrams: Double? = null
        ): EatDiaryInstrumentedEnv = launchInternal(
            composeRule = composeRule,
            profileId = profileId,
            unitSystem = unitSystem,
            localeTag = localeTag,
            initialIsoDate = null,
            seedPrimaryMealKcal = seedPrimaryMealKcal,
            priorRecentFoodId = priorRecentFoodId,
            priorPortionGrams = priorPortionGrams,
            meals = emptyList()
        )

        fun launchOnDate(
            composeRule: ComposeContentTestRule,
            profileId: String = SELF_PROFILE_ID,
            unitSystem: UnitSystem = UnitSystem.METRIC,
            localeTag: String = "en",
            isoDate: String,
            priorRecentFoodId: String? = null,
            priorPortionGrams: Double? = null
        ): EatDiaryInstrumentedEnv = launchInternal(
            composeRule = composeRule,
            profileId = profileId,
            unitSystem = unitSystem,
            localeTag = localeTag,
            initialIsoDate = isoDate,
            seedPrimaryMealKcal = null,
            priorRecentFoodId = priorRecentFoodId,
            priorPortionGrams = priorPortionGrams,
            meals = emptyList()
        )

        fun launchWithMeals(
            composeRule: ComposeContentTestRule,
            meals: List<SeedMeal>,
            profileId: String = SELF_PROFILE_ID,
            unitSystem: UnitSystem = UnitSystem.METRIC,
            localeTag: String = "en"
        ): EatDiaryInstrumentedEnv = launchInternal(
            composeRule = composeRule,
            profileId = profileId,
            unitSystem = unitSystem,
            localeTag = localeTag,
            initialIsoDate = null,
            seedPrimaryMealKcal = null,
            priorRecentFoodId = null,
            priorPortionGrams = null,
            meals = meals
        )

        private fun launchInternal(
            composeRule: ComposeContentTestRule,
            profileId: String,
            unitSystem: UnitSystem,
            localeTag: String,
            initialIsoDate: String?,
            seedPrimaryMealKcal: Int?,
            priorRecentFoodId: String?,
            priorPortionGrams: Double?,
            meals: List<SeedMeal>
        ): EatDiaryInstrumentedEnv {
            val app = ApplicationProvider.getApplicationContext<Application>()
            val db = Room.inMemoryDatabaseBuilder(app, JournalDatabase::class.java)
                .allowMainThreadQueries()
                .build()

            val testFilesDir = File(app.filesDir, "eat_diary_p0_${UUID.randomUUID()}")
            val photosDir = File(testFilesDir, "photos").apply { mkdirs() }
            val nowMs = 1_795_780_800_000L // 2026-11-27T12:00:00Z
            val todayDate = LocalDate.of(2026, 11, 27)
            val initialDate = initialIsoDate?.let { LocalDate.parse(it) } ?: todayDate
            val tomorrowIso = todayDate.plusDays(1).toString()
            val virtualClock = VirtualClockController(nowMs)

            runBlocking {
                FoodCatalogSeeder.seed(db.foodCatalogDao())
                db.profileDao().upsert(
                    ProfileEntity(
                        id = SELF_PROFILE_ID,
                        name = "Me",
                        relationship = ProfileRelationship.SELF.name
                    )
                )
                db.profileDao().upsert(
                    ProfileEntity(
                        id = "sibling_1",
                        name = "Alex",
                        relationship = ProfileRelationship.SIBLING.name
                    )
                )
                if (seedPrimaryMealKcal != null) {
                    db.mealLogDao().upsert(
                        MealLogEntry(
                            profileId = SELF_PROFILE_ID,
                            localDate = todayDate.toString(),
                            timestamp = nowMs - 10_000L,
                            mealSlot = MealSlot.BREAKFAST.name,
                            foodNameSnapshot = "Primary Oats",
                            portionGrams = 150.0,
                            kcal = seedPrimaryMealKcal.toDouble(),
                            proteinG = 19.5,
                            carbsG = 100.5,
                            fatG = 10.5
                        )
                    )
                }
                if (priorRecentFoodId != null && priorPortionGrams != null) {
                    db.foodPortionMemoryDao().upsert(
                        FoodPortionMemory(
                            profileId = profileId,
                            foodId = priorRecentFoodId,
                            lastQuantity = priorPortionGrams,
                            lastUnit = PortionUnit.GRAMS.name,
                            lastPortionGrams = priorPortionGrams,
                            useCount = 1,
                            lastUsedAt = nowMs - 3_600_000L
                        )
                    )
                }
                meals.forEachIndexed { index, seed ->
                    val photoUris = seed.photoFiles.map { fileName ->
                        val file = File(photosDir, fileName)
                        writeTinyJpeg(file)
                        "file://${file.absolutePath}"
                    }
                    db.mealLogDao().upsert(
                        MealLogEntry(
                            profileId = profileId,
                            localDate = initialDate.toString(),
                            timestamp = nowMs - 60_000L + index * 1_000L,
                            mealSlot = seed.slot.name,
                            foodNameSnapshot = seed.title,
                            portionGrams = 0.0,
                            kcal = seed.kcal.toDouble(),
                            proteinG = 0.0,
                            carbsG = 0.0,
                            fatG = 0.0,
                            photoUrls = photoUris
                        )
                    )
                }
            }

            val activeProfile = FakeActiveProfileProvider(profileId)
            val unitSystemFlow = MutableStateFlow(unitSystem)
            val repository = EatDiaryRepository(
                foodCatalogDao = db.foodCatalogDao(),
                mealLogDao = db.mealLogDao(),
                waterLogDao = db.waterLogDao(),
                portionMemoryDao = db.foodPortionMemoryDao(),
                activeProfile = activeProfile,
                now = { virtualClock.nowMs() }
            )
            val goalsRepository = GoalsRepository(db.goalDao(), activeProfile)
            val vmJob = SupervisorJob()
            val vmScope = CoroutineScope(vmJob + Dispatchers.Main.immediate)
            val viewModel = EatDiaryViewModel(
                repository = repository,
                goalsRepository = goalsRepository,
                activeProfileProvider = activeProfile,
                unitSystemFlow = unitSystemFlow,
                photoCleaner = AndroidMealPhotoCleaner(testFilesDir),
                now = { virtualClock.nowMs() },
                zoneId = ZoneOffset.UTC,
                timerDelay = { durationMs -> virtualClock.delayVirtual(durationMs) },
                initialDate = initialDate,
                coroutineScopeOverride = vmScope
            )

            val locale = Locale.forLanguageTag(localeTag)
            val localizedConfig = Configuration(app.resources.configuration).apply {
                setLocale(locale)
            }
            val localizedContext = app.createConfigurationContext(localizedConfig)

            composeRule.setContent {
                CompositionLocalProvider(
                    LocalContext provides localizedContext,
                    LocalConfiguration provides localizedConfig
                ) {
                    HealthJournalTheme {
                        EatDiaryScreen(
                            viewModel = viewModel,
                            onBack = {},
                            useRuLocale = localeTag.startsWith("ru", ignoreCase = true),
                            showEpochTimestampField = true,
                            onPickPhoto = {
                                val file = File(photosDir, "media_${UUID.randomUUID()}.jpg")
                                writeTinyJpeg(file)
                                "file://${file.absolutePath}"
                            }
                        )
                    }
                }
            }
            composeRule.waitForIdle()

            return EatDiaryInstrumentedEnv(
                composeRule = composeRule,
                db = db,
                vmJob = vmJob,
                testFilesDir = testFilesDir,
                photosDir = photosDir,
                virtualClock = virtualClock,
                unitSystemFlow = unitSystemFlow,
                nowEpochMs = nowMs,
                tomorrowIsoDate = tomorrowIso
            ).also { activeEnvs.add(it) }
        }

        private fun writeTinyJpeg(dest: File) {
            dest.parentFile?.mkdirs()
            val bmp = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            FileOutputStream(dest).use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 80, out)
            }
            bmp.recycle()
        }
    }
}
