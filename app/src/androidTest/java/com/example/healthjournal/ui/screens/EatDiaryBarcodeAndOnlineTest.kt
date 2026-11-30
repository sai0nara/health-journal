package com.example.healthjournal.ui.screens

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.healthjournal.data.EatDiaryRepository
import com.example.healthjournal.data.GoalsRepository
import com.example.healthjournal.data.local.FoodCatalogItem
import com.example.healthjournal.data.local.FoodCatalogSeeder
import com.example.healthjournal.data.local.JournalDatabase
import com.example.healthjournal.data.local.ProfileEntity
import com.example.healthjournal.data.local.ProfileRelationship
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.data.remote.FoodRemoteDataSource
import com.example.healthjournal.data.remote.OffLookupResult
import com.example.healthjournal.data.remote.OffSearchResult
import com.example.healthjournal.ui.theme.HealthJournalTheme
import com.example.healthjournal.util.FakeActiveProfileProvider
import com.example.healthjournal.util.RecordingHapticFeedback
import com.example.healthjournal.viewmodel.AndroidMealPhotoCleaner
import com.example.healthjournal.viewmodel.EatDiaryViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.ZoneOffset
import java.util.UUID

class EatDiaryBarcodeAndOnlineTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class FakeRemoteDataSource : FoodRemoteDataSource {
        val lookupCalls = mutableListOf<String>()
        val products = mutableMapOf<String, OffLookupResult>()
        var searchResult: OffSearchResult = OffSearchResult.Success(emptyList())

        override suspend fun lookupBarcode(barcode: String): OffLookupResult {
            lookupCalls += barcode
            return products[barcode] ?: OffLookupResult.NotFound
        }

        override suspend fun searchProducts(query: String): OffSearchResult = searchResult
    }

    private lateinit var db: JournalDatabase
    private lateinit var vmJob: Job
    private lateinit var testFilesDir: File
    private lateinit var remote: FakeRemoteDataSource
    private lateinit var haptics: RecordingHapticFeedback
    private var nextBarcode by mutableStateOf("4607065371234")
    private var grantOnRequest by mutableStateOf(true)
    private var initialPermissionGranted by mutableStateOf(true)

    private fun launchEnv(initialGranted: Boolean = true): EatDiaryViewModel {
        val app = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(app, JournalDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        testFilesDir = File(app.filesDir, "eat_diary_bc_${UUID.randomUUID()}").apply { mkdirs() }
        remote = FakeRemoteDataSource()
        haptics = RecordingHapticFeedback()
        initialPermissionGranted = initialGranted

        runBlocking {
            FoodCatalogSeeder.seed(db.foodCatalogDao())
            db.profileDao().upsert(
                ProfileEntity(SELF_PROFILE_ID, "Me", ProfileRelationship.SELF.name)
            )
        }

        val activeProfile = FakeActiveProfileProvider(SELF_PROFILE_ID)
        val repository = EatDiaryRepository(
            foodCatalogDao = db.foodCatalogDao(),
            mealLogDao = db.mealLogDao(),
            waterLogDao = db.waterLogDao(),
            portionMemoryDao = db.foodPortionMemoryDao(),
            activeProfile = activeProfile,
            remoteDataSource = remote
        )
        val goalsRepository = GoalsRepository(db.goalDao(), activeProfile)
        vmJob = SupervisorJob()
        val viewModel = EatDiaryViewModel(
            repository = repository,
            goalsRepository = goalsRepository,
            activeProfileProvider = activeProfile,
            unitSystemFlow = MutableStateFlow(UnitSystem.METRIC),
            photoCleaner = AndroidMealPhotoCleaner(testFilesDir),
            zoneId = ZoneOffset.UTC,
            coroutineScopeOverride = CoroutineScope(vmJob + Dispatchers.Main.immediate)
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides haptics) {
                HealthJournalTheme {
                    EatDiaryScreen(
                        viewModel = viewModel,
                        onBack = {},
                        initialCameraPermissionGranted = initialPermissionGranted,
                        onRequestPermissionOverride = { onResult -> onResult(grantOnRequest) },
                        cameraPreviewContent = { onDetected ->
                            Box(modifier = Modifier.testTag("barcode_camera_preview")) {
                                Button(
                                    onClick = { onDetected(nextBarcode) },
                                    modifier = Modifier.testTag("fake_camera_emit_barcode")
                                ) {
                                    Text("Emit Barcode")
                                }
                            }
                        }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        return viewModel
    }

    @After
    fun tearDown() {
        if (::vmJob.isInitialized) {
            runBlocking { runCatching { vmJob.cancelAndJoin() } }
        }
        if (::db.isInitialized) {
            runCatching { db.close() }
        }
        if (::testFilesDir.isInitialized) {
            runCatching { testFilesDir.deleteRecursively() }
        }
    }

    @Test
    fun cameraPermissionDenied_showsRationaleWithoutBlockingManualSearch_andGrantOpensPreview() {
        launchEnv(initialGranted = false)
        grantOnRequest = true

        composeRule.onNodeWithTag("meal_slot_add_BREAKFAST").performScrollTo().performClick()
        composeRule.onNodeWithTag("add_food_scan_barcode_btn").performClick()

        composeRule.onNodeWithTag("barcode_permission_rationale").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("barcode_scanner_close_btn").performScrollTo().performClick()

        composeRule.onNodeWithTag("add_food_search_input").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("add_food_scan_barcode_btn").performScrollTo().performClick()
        composeRule.onNodeWithTag("barcode_request_permission_btn").performScrollTo().performClick()

        composeRule.onNodeWithTag("barcode_camera_preview").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun barcodeScan_ean13Decode_firesHaptic_cachesOnlineProduct_andLogsMeal() {
        launchEnv(initialGranted = true)
        nextBarcode = "4607065371234"
        remote.products["4607065371234"] = OffLookupResult.Found(
            FoodCatalogItem(
                id = "off_4607065371234",
                name = "Kefir Drink",
                barcode = "4607065371234",
                kcalPer100g = 45.0,
                proteinPer100g = 3.2,
                carbsPer100g = 4.1,
                fatPer100g = 1.5,
                cachedAt = System.currentTimeMillis(),
                syncStatus = "LOCAL_CACHE"
            )
        )

        composeRule.onNodeWithTag("meal_slot_add_BREAKFAST").performScrollTo().performClick()
        composeRule.onNodeWithTag("add_food_scan_barcode_btn").performClick()
        composeRule.onNodeWithTag("fake_camera_emit_barcode").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("portion_quantity_input", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        assertTrue(haptics.events.contains(HapticFeedbackType.LongPress))
        composeRule.onNodeWithText("Kefir Drink", substring = true).performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("meal_save_btn").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("meal_save_btn", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        }

        val cached = runBlocking { db.foodCatalogDao().findByBarcode("4607065371234") }
        assertNotNull(cached)
        assertEquals("Kefir Drink", cached!!.name)
        val logged = runBlocking { db.mealLogDao().getAllForProfile(SELF_PROFILE_ID).filter { it.deletedAt == null } }
        assertEquals(1, logged.size)
        assertEquals("Kefir Drink", logged.single().foodNameSnapshot)
    }

    @Test
    fun barcodeScan_localCacheHit_worksOfflineWithZeroRemoteCalls() {
        launchEnv(initialGranted = true)
        nextBarcode = "012345678905"
        runBlocking {
            db.foodCatalogDao().upsert(
                FoodCatalogItem(
                    id = "local_upc_oatmeal",
                    name = "Local UPC Oatmeal",
                    barcode = "012345678905",
                    kcalPer100g = 360.0,
                    proteinPer100g = 12.0,
                    carbsPer100g = 64.0,
                    fatPer100g = 6.0,
                    cachedAt = System.currentTimeMillis(),
                    syncStatus = "LOCAL_CACHE"
                )
            )
        }

        composeRule.onNodeWithTag("meal_slot_add_LUNCH").performScrollTo().performClick()
        composeRule.onNodeWithTag("add_food_scan_barcode_btn").performClick()
        composeRule.onNodeWithTag("fake_camera_emit_barcode").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("portion_quantity_input", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        assertEquals(0, remote.lookupCalls.size)
        composeRule.onNodeWithText("Local UPC Oatmeal", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun barcodeScan_notFoundOrOffline_opensCustomFoodPrefilledWithBarcode_andPersists() {
        launchEnv(initialGranted = true)
        nextBarcode = "96385074"
        remote.products["96385074"] = OffLookupResult.NotFound

        composeRule.onNodeWithTag("meal_slot_add_SNACK").performScrollTo().performClick()
        composeRule.onNodeWithTag("add_food_scan_barcode_btn").performClick()
        composeRule.onNodeWithTag("fake_camera_emit_barcode").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("barcode_not_found_banner", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("barcode_create_custom_btn").performScrollTo().performClick()
        composeRule.onNodeWithTag("custom_food_barcode").performScrollTo()
            .assertTextContains("96385074", substring = true)

        composeRule.onNodeWithTag("custom_food_name").performScrollTo().performTextInput("Energy Gel")
        composeRule.onNodeWithTag("custom_food_kcal_100g").performScrollTo().performTextInput("300")
        composeRule.onNodeWithTag("custom_food_protein_100g").performScrollTo().performTextInput("0")
        composeRule.onNodeWithTag("custom_food_carbs_100g").performScrollTo().performTextInput("75")
        composeRule.onNodeWithTag("custom_food_fat_100g").performScrollTo().performTextInput("0")

        composeRule.onNodeWithTag("custom_food_save_btn").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("custom_food_save_btn", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        }

        val created = runBlocking { db.foodCatalogDao().findByBarcode("96385074") }
        assertNotNull(created)
        assertEquals("Energy Gel", created!!.name)
        assertTrue(created.isUserAdded)
    }

    @Test
    fun onlineTabSearch_displaysRemoteResults_cachesOnSelect_andHandlesOfflineGracefully() {
        launchEnv(initialGranted = true)
        val oatItem = FoodCatalogItem(
            id = "off_oat_1",
            name = "Steel Cut Oats",
            barcode = "55555111",
            kcalPer100g = 375.0,
            proteinPer100g = 12.5,
            carbsPer100g = 68.0,
            fatPer100g = 6.5,
            cachedAt = System.currentTimeMillis(),
            syncStatus = "LOCAL_CACHE"
        )
        remote.searchResult = OffSearchResult.Success(listOf(oatItem))

        composeRule.onNodeWithTag("meal_slot_add_LUNCH").performScrollTo().performClick()
        composeRule.onNodeWithTag("add_food_tab_ONLINE").performScrollTo().performClick()
        composeRule.onNodeWithTag("add_food_search_input").performScrollTo().performTextInput("oat")

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Steel Cut Oats", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("online_food_name", useUnmergedTree = true).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("portion_quantity_input", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("meal_save_btn").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("meal_save_btn", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        }

        val cached = runBlocking { db.foodCatalogDao().getById("off_oat_1") }
        assertNotNull(cached)

        remote.searchResult = OffSearchResult.NetworkError
        composeRule.onNodeWithTag("meal_slot_add_LUNCH").performScrollTo().performClick()
        composeRule.onNodeWithTag("add_food_tab_ONLINE").performScrollTo().performClick()
        composeRule.onNodeWithTag("add_food_search_input").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("add_food_search_input").performScrollTo().performTextInput("milk")

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("online_search_error", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("online_search_error").performScrollTo().assertIsDisplayed()
    }
}
