package com.example.healthjournal.data.remote

import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class OpenFoodFactsClientTest {

    private fun stubClient(handler: (Request) -> Response): Pair<OkHttpClient, List<Request>> {
        val captured = mutableListOf<Request>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                captured += req
                handler(req)
            })
            .build()
        return client to captured
    }

    private fun jsonResponse(request: Request, code: Int, json: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "Error")
            .body(json.toResponseBody("application/json".toMediaType()))
            .build()

    @Test
    fun defaultHttpClient_enforces5SecondTimeouts() {
        val defaultClient = OpenFoodFactsClient.defaultHttpClient()
        assertEquals(5_000, defaultClient.connectTimeoutMillis)
        assertEquals(5_000, defaultClient.readTimeoutMillis)
        assertEquals(5_000, defaultClient.callTimeoutMillis)
    }

    @Test
    fun lookupBarcode_sendsCustomUserAgentAndRestrictedFields_andNormalizesProduct() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val (httpClient, captured) = stubClient { req ->
            jsonResponse(
                req,
                200,
                """
                {
                  "status": 1,
                  "product": {
                    "code": "4607065371234",
                    "product_name": "Greek Yogurt",
                    "product_name_ru": "Греческий йогурт",
                    "brands": "Savushkin",
                    "serving_size": "1 cup",
                    "serving_quantity": 140.0,
                    "nutriments": {
                      "energy-kcal_100g": 66.456,
                      "proteins_100g": 8.234,
                      "carbohydrates_100g": 4.5,
                      "fat_100g": 2.0,
                      "fiber_100g": 0.5,
                      "sugars_100g": 4.2
                    }
                  }
                }
                """.trimIndent()
            )
        }
        val fixedNow = 1_795_800_000_000L
        val client = OpenFoodFactsClient(
            okHttpClient = httpClient,
            appVersion = "1.1",
            ioDispatcher = dispatcher,
            now = { fixedNow }
        )

        val result = client.lookupBarcode("4607065371234")

        assertEquals(1, captured.size)
        val req = captured.single()
        assertEquals("HealthJournal/1.1 (Android)", req.header("User-Agent"))
        assertEquals("/api/v2/product/4607065371234.json", req.url.encodedPath)
        assertEquals(OpenFoodFactsClient.PRODUCT_FIELDS, req.url.queryParameter("fields"))

        assertTrue(result is OffLookupResult.Found)
        val item = (result as OffLookupResult.Found).item
        assertEquals("off_4607065371234", item.id)
        assertEquals("Greek Yogurt", item.name)
        assertEquals("Греческий йогурт", item.nameRu)
        assertEquals("Savushkin", item.brand)
        assertEquals("4607065371234", item.barcode)
        assertEquals(66.46, item.kcalPer100g, 0.001)
        assertEquals(8.23, item.proteinPer100g, 0.001)
        assertEquals(4.5, item.carbsPer100g, 0.001)
        assertEquals(2.0, item.fatPer100g, 0.001)
        assertEquals(0.5, item.fiberPer100g!!, 0.001)
        assertEquals(4.2, item.sugarPer100g!!, 0.001)
        assertEquals("1 cup", item.defaultServingLabel)
        assertEquals(140.0, item.defaultServingWeightG!!, 0.001)
        assertFalse(item.isUserAdded)
        assertEquals("LOCAL_CACHE", item.syncStatus)
        assertEquals(fixedNow, item.cachedAt)
    }

    @Test
    fun lookupBarcode_fallsBackToKjConversionClampsSubMacrosAndDropsInvalidServingWeight() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val (httpClient, _) = stubClient { req ->
            jsonResponse(
                req,
                200,
                """
                {
                  "status": 1,
                  "product": {
                    "code": "12345678",
                    "product_name": "${"X".repeat(250)}",
                    "brands": "${"B".repeat(120)}",
                    "serving_size": "huge pack",
                    "serving_quantity": 9000.0,
                    "nutriments": {
                      "energy-kj_100g": 418.4,
                      "proteins_100g": 10.0,
                      "carbohydrates_100g": 5.0,
                      "fat_100g": 4.0,
                      "fiber_100g": 120.0,
                      "sugars_100g": 9.0
                    }
                  }
                }
                """.trimIndent()
            )
        }
        val client = OpenFoodFactsClient(okHttpClient = httpClient, ioDispatcher = dispatcher)

        val result = client.lookupBarcode("12345678")

        assertTrue(result is OffLookupResult.Found)
        val item = (result as OffLookupResult.Found).item
        assertEquals(200, item.name.length)
        assertEquals(100, item.brand!!.length)
        assertEquals(100.0, item.kcalPer100g, 0.05)
        assertEquals(100.0, item.fiberPer100g!!, 0.001)
        assertEquals(5.0, item.sugarPer100g!!, 0.001)
        assertNull(item.defaultServingWeightG)
        assertNull(item.defaultServingLabel)
    }

    @Test
    fun lookupBarcode_rejectsCorruptMacroBoundsOrMissingNutrimentsAsNotFound() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val (httpClient, _) = stubClient { req ->
            jsonResponse(
                req,
                200,
                """
                {
                  "status": 1,
                  "product": {
                    "code": "99999999",
                    "product_name": "Invalid Oil",
                    "nutriments": {
                      "energy-kcal_100g": 950.0,
                      "proteins_100g": 50.0,
                      "carbohydrates_100g": 40.0,
                      "fat_100g": 30.0
                    }
                  }
                }
                """.trimIndent()
            )
        }
        val client = OpenFoodFactsClient(okHttpClient = httpClient, ioDispatcher = dispatcher)

        val result = client.lookupBarcode("99999999")
        assertTrue(result is OffLookupResult.NotFound)
    }

    @Test
    fun lookupBarcode_returnsNotFoundOn404AndNetworkErrorOnIOException() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val (http404, _) = stubClient { req -> jsonResponse(req, 404, """{"status":0}""") }
        val (httpFail, _) = stubClient { throw IOException("timeout") }

        val notFound = OpenFoodFactsClient(okHttpClient = http404, ioDispatcher = dispatcher)
            .lookupBarcode("00000000")
        val netErr = OpenFoodFactsClient(okHttpClient = httpFail, ioDispatcher = dispatcher)
            .lookupBarcode("00000000")

        assertTrue(notFound is OffLookupResult.NotFound)
        assertTrue(netErr is OffLookupResult.NetworkError)
    }

    @Test
    fun searchProducts_sendsUserAgentAndFields_andFiltersIncompleteProducts() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val (httpClient, captured) = stubClient { req ->
            jsonResponse(
                req,
                200,
                """
                {
                  "products": [
                    {
                      "code": "111",
                      "product_name": "Rolled Oats",
                      "nutriments": {
                        "energy-kcal_100g": 370,
                        "proteins_100g": 13,
                        "carbohydrates_100g": 67,
                        "fat_100g": 7
                      }
                    },
                    {
                      "code": "222",
                      "product_name": "Incomplete Item",
                      "nutriments": {
                        "energy-kcal_100g": 100
                      }
                    }
                  ]
                }
                """.trimIndent()
            )
        }
        val client = OpenFoodFactsClient(okHttpClient = httpClient, appVersion = "1.1", ioDispatcher = dispatcher)

        val result = client.searchProducts("oats")

        assertEquals(1, captured.size)
        val req = captured.single()
        assertEquals("HealthJournal/1.1 (Android)", req.header("User-Agent"))
        assertEquals(OpenFoodFactsClient.PRODUCT_FIELDS, req.url.queryParameter("fields"))
        assertEquals("oats", req.url.queryParameter("search_terms"))

        assertTrue(result is OffSearchResult.Success)
        val items = (result as OffSearchResult.Success).items
        assertEquals(1, items.size)
        assertEquals("Rolled Oats", items.single().name)
    }
}
