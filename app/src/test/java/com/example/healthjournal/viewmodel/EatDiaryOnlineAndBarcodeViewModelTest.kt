package com.example.healthjournal.viewmodel

import com.example.healthjournal.data.EatDiaryRepository
import com.example.healthjournal.data.FakeActiveProfileProvider
import com.example.healthjournal.data.GoalsRepository
import com.example.healthjournal.data.local.BuiltInFoodCatalog
import com.example.healthjournal.data.local.FakeFoodCatalogDao
import com.example.healthjournal.data.local.FakeFoodPortionMemoryDao
import com.example.healthjournal.data.local.FakeGoalDao
import com.example.healthjournal.data.local.FakeMealLogDao
import com.example.healthjournal.data.local.FakeWaterLogDao
import com.example.healthjournal.data.local.FoodCatalogItem
import com.example.healthjournal.data.local.UnitSystem
import com.example.healthjournal.data.remote.FoodRemoteDataSource
import com.example.healthjournal.data.remote.OffLookupResult
import com.example.healthjournal.data.remote.OffSearchResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class EatDiaryOnlineAndBarcodeViewModelTest {

    private class FakeFoodRemoteDataSource : FoodRemoteDataSource {
        val lookupCalls = mutableListOf<String>()
        val searchCalls = mutableListOf<String>()
        val productsByBarcode = mutableMapOf<String, OffLookupResult>()
        var searchHandler: (String) -> OffSearchResult = { OffSearchResult.Success(emptyList()) }

        override suspend fun lookupBarcode(barcode: String): OffLookupResult {
            lookupCalls += barcode
            return productsByBarcode[barcode] ?: OffLookupResult.NotFound
        }

        override suspend fun searchProducts(query: String): OffSearchResult {
            searchCalls += query
            return searchHandler(query)
        }
    }

    private class Harness(dispatcher: kotlinx.coroutines.test.TestDispatcher) {
        var nowMs = 1_795_800_000_000L
        val foodDao = FakeFoodCatalogDao().apply {
            runBlocking { insertAll(BuiltInFoodCatalog.ITEMS) }
        }
        val mealDao = FakeMealLogDao()
        val waterDao = FakeWaterLogDao()
        val portionDao = FakeFoodPortionMemoryDao()
        val goalDao = FakeGoalDao()
        val activeProfile = FakeActiveProfileProvider()
        val unitSystemFlow = MutableStateFlow(UnitSystem.METRIC)
        val remote = FakeFoodRemoteDataSource()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)

        val repository = EatDiaryRepository(
            foodCatalogDao = foodDao,
            mealLogDao = mealDao,
            waterLogDao = waterDao,
            portionMemoryDao = portionDao,
            activeProfile = activeProfile,
            remoteDataSource = remote,
            now = { nowMs }
        )
        val goalsRepository = GoalsRepository(goalDao, activeProfile)
        val viewModel = EatDiaryViewModel(
            repository = repository,
            goalsRepository = goalsRepository,
            activeProfileProvider = activeProfile,
            unitSystemFlow = unitSystemFlow,
            photoCleaner = object : MealPhotoCleaner {
                override fun deleteSandboxedPhotos(photoUrls: List<String>) = Unit
            },
            now = { nowMs },
            zoneId = ZoneOffset.UTC,
            timerDelay = { delay(it) },
            searchDebounceDelay = { delay(it) },
            initialDate = LocalDate.of(2026, 11, 27),
            coroutineScopeOverride = scope
        )
    }

    @Test
    fun freshLocalBarcodeCacheHit_returnsImmediatelyWithZeroRemoteCalls() = runTest {
        val h = Harness(StandardTestDispatcher(testScheduler))
        val cached = FoodCatalogItem(
            id = "off_4607065371234",
            name = "Kefir",
            barcode = "4607065371234",
            kcalPer100g = 40.0,
            proteinPer100g = 3.0,
            carbsPer100g = 4.0,
            fatPer100g = 1.0,
            cachedAt = h.nowMs - 5_000L
        )
        h.foodDao.upsert(cached)

        val state = h.viewModel.onBarcodeScanned("4607065371234")
        advanceUntilIdle()

        assertTrue(state is BarcodeLookupUiState.Found)
        assertEquals("Kefir", (state as BarcodeLookupUiState.Found).item.name)
        assertEquals(0, h.remote.lookupCalls.size)
    }

    @Test
    fun staleLocalBarcodeCacheHit_over30Days_returnsCachedImmediatelyAndRefreshesInBackground() = runTest {
        val h = Harness(StandardTestDispatcher(testScheduler))
        val staleMs = h.nowMs - (31L * 86_400_000L)
        h.foodDao.upsert(
            FoodCatalogItem(
                id = "off_12345",
                name = "Old Formula Bar",
                barcode = "12345",
                kcalPer100g = 350.0,
                proteinPer100g = 20.0,
                carbsPer100g = 40.0,
                fatPer100g = 10.0,
                cachedAt = staleMs
            )
        )
        h.remote.productsByBarcode["12345"] = OffLookupResult.Found(
            FoodCatalogItem(
                id = "off_12345",
                name = "Updated Formula Bar",
                barcode = "12345",
                kcalPer100g = 360.0,
                proteinPer100g = 22.0,
                carbsPer100g = 38.0,
                fatPer100g = 11.0,
                cachedAt = h.nowMs,
                syncStatus = "LOCAL_CACHE"
            )
        )

        val state = h.viewModel.onBarcodeScanned("12345")
        assertTrue(state is BarcodeLookupUiState.Found)
        assertEquals("Old Formula Bar", (state as BarcodeLookupUiState.Found).item.name)

        advanceUntilIdle()
        assertEquals(listOf("12345"), h.remote.lookupCalls)
        val refreshed = h.foodDao.findByBarcode("12345")
        assertNotNull(refreshed)
        assertEquals("Updated Formula Bar", refreshed!!.name)
        assertEquals(360.0, refreshed.kcalPer100g, 0.001)
    }

    @Test
    fun cacheMissRemoteHit_cachesIntoRoom_andNotFoundOrOfflineEmitsFallback() = runTest {
        val h = Harness(StandardTestDispatcher(testScheduler))
        h.remote.productsByBarcode["98765432"] = OffLookupResult.Found(
            FoodCatalogItem(
                id = "off_98765432",
                name = "Cottage Cheese",
                barcode = "98765432",
                kcalPer100g = 110.0,
                proteinPer100g = 18.0,
                carbsPer100g = 2.0,
                fatPer100g = 3.0,
                cachedAt = h.nowMs,
                syncStatus = "LOCAL_CACHE"
            )
        )
        h.remote.productsByBarcode["40440440"] = OffLookupResult.NotFound
        h.remote.productsByBarcode["50350350"] = OffLookupResult.NetworkError

        val foundState = h.viewModel.onBarcodeScanned("98765432")
        advanceUntilIdle()
        assertTrue(foundState is BarcodeLookupUiState.Found)
        assertNotNull(h.foodDao.findByBarcode("98765432"))

        // Subsequent scan hits local cache without calling remote again
        h.viewModel.onBarcodeScanned("98765432")
        advanceUntilIdle()
        assertEquals(1, h.remote.lookupCalls.count { it == "98765432" })

        val notFound = h.viewModel.onBarcodeScanned("40440440")
        assertTrue(notFound is BarcodeLookupUiState.NotFoundOrOffline)
        assertFalse((notFound as BarcodeLookupUiState.NotFoundOrOffline).isOffline)

        val offline = h.viewModel.onBarcodeScanned("50350350")
        assertTrue(offline is BarcodeLookupUiState.NotFoundOrOffline)
        assertTrue((offline as BarcodeLookupUiState.NotFoundOrOffline).isOffline)
    }

    @Test
    fun onlineSearch_enforcesMin2CharsAnd350MsDebounce_andCachesSelection() = runTest {
        val h = Harness(StandardTestDispatcher(testScheduler))
        val remoteOat = FoodCatalogItem(
            id = "off_oat_1",
            name = "Steel Cut Oats",
            barcode = "55555",
            kcalPer100g = 375.0,
            proteinPer100g = 12.5,
            carbsPer100g = 68.0,
            fatPer100g = 6.5,
            cachedAt = h.nowMs,
            syncStatus = "LOCAL_CACHE"
        )
        h.remote.searchHandler = { q ->
            if (q == "appl" || q == "oats") OffSearchResult.Success(listOf(remoteOat)) else OffSearchResult.Success(emptyList())
        }

        h.viewModel.updateOnlineSearchQuery("a")
        advanceTimeBy(400L)
        assertTrue(h.remote.searchCalls.isEmpty())

        h.viewModel.updateOnlineSearchQuery("ap")
        advanceTimeBy(100L)
        h.viewModel.updateOnlineSearchQuery("app")
        advanceTimeBy(100L)
        h.viewModel.updateOnlineSearchQuery("appl")
        advanceTimeBy(349L)
        assertEquals(0, h.remote.searchCalls.size)

        advanceTimeBy(1L)
        advanceUntilIdle()
        assertEquals(listOf("appl"), h.remote.searchCalls)
        assertEquals(listOf(remoteOat), h.viewModel.uiState.value.onlineSearchResults)

        h.viewModel.selectOnlineFood(remoteOat)
        advanceUntilIdle()
        assertNotNull(h.foodDao.getById("off_oat_1"))
    }
}
