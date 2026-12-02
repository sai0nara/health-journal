package com.example.healthjournal.data.remote

import com.example.healthjournal.BuildConfig
import com.example.healthjournal.data.local.FoodCatalogItem
import com.example.healthjournal.domain.ValidateEatDiary
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.concurrent.TimeUnit

sealed interface OffLookupResult {
    data class Found(val item: FoodCatalogItem) : OffLookupResult
    data object NotFound : OffLookupResult
    data object NetworkError : OffLookupResult
}

sealed interface OffSearchResult {
    data class Success(val items: List<FoodCatalogItem>) : OffSearchResult
    data object NetworkError : OffSearchResult
}

interface FoodRemoteDataSource {
    suspend fun lookupBarcode(barcode: String): OffLookupResult
    suspend fun searchProducts(query: String): OffSearchResult
}

/**
 * Open Food Facts API v2 HTTP client using OkHttp + Gson with a 5-second timeout,
 * descriptive `User-Agent`, restricted `fields` projections, and strict `per 100 g`
 * macro normalization/validation before local Room caching.
 */
class OpenFoodFactsClient(
    private val okHttpClient: OkHttpClient = defaultHttpClient(),
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val appVersion: String = BuildConfig.VERSION_NAME,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis
) : FoodRemoteDataSource {

    private val userAgent = "HealthJournal/$appVersion (Android)"

    override suspend fun lookupBarcode(barcode: String): OffLookupResult = withContext(ioDispatcher) {
        val clean = barcode.trim()
        if (clean.isEmpty()) return@withContext OffLookupResult.NotFound
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("api")
            .addPathSegment("v2")
            .addPathSegment("product")
            .addPathSegment("$clean.json")
            .addQueryParameter("fields", PRODUCT_FIELDS)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .get()
            .build()

        try {
            okHttpClient.newCall(request).execute().use { response ->
                if (response.code == 404) return@withContext OffLookupResult.NotFound
                if (!response.isSuccessful) {
                    return@withContext if (response.code >= 500) {
                        OffLookupResult.NetworkError
                    } else {
                        OffLookupResult.NotFound
                    }
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) return@withContext OffLookupResult.NotFound
                val root = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
                    ?: return@withContext OffLookupResult.NotFound
                val status = root.get("status")?.asIntOrNull() ?: 0
                if (status != 1) return@withContext OffLookupResult.NotFound
                val productObj = root.getAsJsonObject("product")
                    ?: return@withContext OffLookupResult.NotFound
                val item = normalizeProductToFoodCatalogItem(productObj, fallbackBarcode = clean, cachedAtMs = now())
                    ?: return@withContext OffLookupResult.NotFound
                OffLookupResult.Found(item)
            }
        } catch (_: IOException) {
            OffLookupResult.NetworkError
        }
    }

    override suspend fun searchProducts(query: String): OffSearchResult = withContext(ioDispatcher) {
        val cleanQuery = query.trim()
        if (cleanQuery.length < 2) return@withContext OffSearchResult.Success(emptyList())
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("cgi")
            .addPathSegment("search.pl")
            .addQueryParameter("search_terms", cleanQuery)
            .addQueryParameter("search_simple", "1")
            .addQueryParameter("action", "process")
            .addQueryParameter("json", "1")
            .addQueryParameter("page_size", SEARCH_PAGE_SIZE.toString())
            .addQueryParameter("fields", PRODUCT_FIELDS)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .get()
            .build()

        try {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext OffSearchResult.NetworkError
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) return@withContext OffSearchResult.Success(emptyList())
                val root = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
                    ?: return@withContext OffSearchResult.Success(emptyList())
                val productsArr = root.getAsJsonArray("products")
                    ?: return@withContext OffSearchResult.Success(emptyList())
                val timestamp = now()
                val items = productsArr.mapNotNull { elem ->
                    if (elem.isJsonObject) {
                        normalizeProductToFoodCatalogItem(elem.asJsonObject, cachedAtMs = timestamp)
                    } else {
                        null
                    }
                }
                OffSearchResult.Success(items)
            }
        } catch (_: IOException) {
            OffSearchResult.NetworkError
        }
    }

    internal fun normalizeProductToFoodCatalogItem(
        productObj: JsonObject,
        fallbackBarcode: String? = null,
        cachedAtMs: Long = now()
    ): FoodCatalogItem? {
        val primaryName = productObj.strOrNull("product_name")
            ?.trim()
            ?.take(ValidateEatDiary.MAX_NAME_LENGTH)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val ruName = productObj.strOrNull("product_name_ru")
            ?.trim()
            ?.take(ValidateEatDiary.MAX_NAME_LENGTH)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val resolvedName = primaryName ?: ruName ?: return null

        val brand = productObj.strOrNull("brands")
            ?.trim()
            ?.take(ValidateEatDiary.MAX_LABEL_LENGTH)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val barcode = (productObj.strOrNull("code") ?: fallbackBarcode)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        val nutriments = productObj.get("nutriments")?.takeIf { it.isJsonObject }?.asJsonObject
            ?: return null

        val rawKcal = nutriments.doubleOrNull("energy-kcal_100g")
            ?: nutriments.doubleOrNull("energy-kj_100g")?.div(KJ_PER_KCAL)
            ?: return null
        val rawProtein = nutriments.doubleOrNull("proteins_100g") ?: return null
        val rawCarbs = nutriments.doubleOrNull("carbohydrates_100g") ?: return null
        val rawFat = nutriments.doubleOrNull("fat_100g") ?: return null

        val kcal = round2(rawKcal)
        val protein = round2(rawProtein)
        val carbs = round2(rawCarbs)
        val fat = round2(rawFat)

        if (kcal < 0.0 || kcal > ValidateEatDiary.MAX_KCAL_PER_100G) return null
        if (protein < 0.0 || protein > ValidateEatDiary.MAX_MACRO_PER_100G) return null
        if (carbs < 0.0 || carbs > ValidateEatDiary.MAX_MACRO_PER_100G) return null
        if (fat < 0.0 || fat > ValidateEatDiary.MAX_MACRO_PER_100G) return null
        if (round2(protein + carbs + fat) > ValidateEatDiary.MAX_MACRO_SUM_PER_100G) return null

        val fiber = nutriments.doubleOrNull("fiber_100g")
            ?.coerceIn(0.0, ValidateEatDiary.MAX_MACRO_PER_100G)
            ?.let(::round2)
        val sugar = nutriments.doubleOrNull("sugars_100g")
            ?.coerceIn(0.0, carbs)
            ?.let(::round2)

        val validServingWeight = productObj.doubleOrNull("serving_quantity")
            ?.takeIf { it > 0.0 && it <= ValidateEatDiary.MAX_PORTION_GRAMS }
            ?.let(::round2)
        val validServingLabel = if (validServingWeight != null) {
            productObj.strOrNull("serving_size")
                ?.trim()
                ?.take(ValidateEatDiary.MAX_LABEL_LENGTH)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        } else {
            null
        }

        val id = barcode?.let { "off_$it" } ?: "off_q_${resolvedName.lowercase().hashCode()}"
        return FoodCatalogItem(
            id = id,
            name = resolvedName,
            nameRu = ruName,
            brand = brand,
            barcode = barcode,
            kcalPer100g = kcal,
            proteinPer100g = protein,
            carbsPer100g = carbs,
            fatPer100g = fat,
            fiberPer100g = fiber,
            sugarPer100g = sugar,
            defaultServingLabel = validServingLabel,
            defaultServingLabelRu = null,
            defaultServingWeightG = validServingWeight,
            isUserAdded = false,
            isArchived = false,
            deletedAt = null,
            cachedAt = cachedAtMs,
            lastModified = cachedAtMs,
            isSynced = false,
            syncStatus = LOCAL_CACHE_SYNC_STATUS
        )
    }

    private fun JsonObject.strOrNull(key: String): String? {
        val el = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        return runCatching { el.asString }.getOrNull()
    }

    private fun JsonObject.doubleOrNull(key: String): Double? {
        val el = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        val parsed = runCatching { el.asString.trim().replace(',', '.').toDouble() }.getOrNull()
            ?: runCatching { el.asDouble }.getOrNull()
        return parsed?.takeIf { it.isFinite() }
    }

    private fun JsonElement.asIntOrNull(): Int? =
        if (isJsonPrimitive) runCatching { asInt }.getOrNull() else null

    private fun round2(value: Double): Double =
        BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toDouble()

    companion object {
        const val DEFAULT_BASE_URL = "https://world.openfoodfacts.net"
        const val PRODUCT_FIELDS =
            "code,product_name,product_name_ru,brands,serving_size,serving_quantity,nutriments"
        const val TIMEOUT_SECONDS = 5L
        const val SEARCH_PAGE_SIZE = 20
        const val KJ_PER_KCAL = 4.184
        const val LOCAL_CACHE_SYNC_STATUS = "LOCAL_CACHE"

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }
}
