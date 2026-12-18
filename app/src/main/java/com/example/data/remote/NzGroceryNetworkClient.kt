package com.example.data.remote

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.domain.model.PriceUnitType
import com.example.domain.model.StoreChain
import com.example.domain.model.StoreLocation
import com.example.domain.model.StoreProduct
import com.example.domain.normalization.WeightNormalizationEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class ScrapeResult(
    val products: List<StoreProduct>,
    val sourceStatus: List<ChainFetchStatus>
)

data class ChainFetchStatus(
    val chain: StoreChain,
    val succeeded: Boolean,
    val itemCount: Int,
    val statusNote: String
)

class NzGroceryNetworkClient(
    private val client: OkHttpClient = defaultOkHttpClient(),
    private val freshChoiceR2: FreshChoiceR2DataSource = FreshChoiceR2DataSource(
        client = client,
        baseUrl = BuildConfig.FRESHCHOICE_R2_BASE_URL,
        cacheDir = null
    ),
    private val basktBaseUrl: String = "https://baskt.nz",
    private val woolworthsBaseUrl: String = "https://www.woolworths.co.nz"
) {

    private val normalizedBasktBaseUrl = basktBaseUrl.trim().trimEnd('/')
    private val normalizedWoolworthsBaseUrl = woolworthsBaseUrl.trim().trimEnd('/')

    /**
     * Searches NZ grocery catalogs concurrently across:
     * 1) Cloudflare R2 FreshChoice snapshots (`stores/index.json` + `stores/{slug}.json.gz`)
     * 2) Baskt.nz public v1 REST aggregator (PAK'nSAVE, New World, Woolworths NZ, plus FreshChoice fallback)
     * 3) Direct Woolworths NZ web JSON API (`api/v1/products`) as a live secondary check
     */
    suspend fun searchProducts(
        query: String,
        preferredStores: Map<StoreChain, String>
    ): ScrapeResult = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            return@withContext ScrapeResult(emptyList(), emptyList())
        }

        coroutineScope {
            val freshChoiceR2Deferred = async {
                freshChoiceR2.searchProducts(trimmed, preferredStores[StoreChain.FRESH_CHOICE])
            }
            val basktItemsDeferred = async { fetchFromBasktSearch(trimmed, preferredStores) }
            val basktCompareDeferred = async { fetchFromBasktComparison(trimmed, preferredStores) }
            val woolworthsDeferred = async { fetchFromWoolworthsDirect(trimmed, preferredStores[StoreChain.WOOLWORTHS]) }

            val freshChoiceR2Result = freshChoiceR2Deferred.await()
            val basktItems = basktItemsDeferred.await()
            val basktCompare = basktCompareDeferred.await()
            val woolworthsDirect = woolworthsDeferred.await()

            val basktCombined = basktCompare.products + basktItems.products
            val basktFreshChoiceProducts = basktCombined.filter { it.chain == StoreChain.FRESH_CHOICE }
            val basktOtherProducts = basktCombined.filter { it.chain != StoreChain.FRESH_CHOICE }

            val r2HasExactStore = freshChoiceR2Result.error == null &&
                freshChoiceR2Result.resolvedStoreSlug != null &&
                freshChoiceR2Result.exactBranchMatched
            val r2UsedAsFallbackStore = freshChoiceR2Result.error == null &&
                freshChoiceR2Result.resolvedStoreSlug != null &&
                !freshChoiceR2Result.exactBranchMatched &&
                basktFreshChoiceProducts.isEmpty()
            val useR2ForFreshChoice = r2HasExactStore || r2UsedAsFallbackStore

            val freshChoiceProducts = if (useR2ForFreshChoice) {
                freshChoiceR2Result.products
            } else {
                basktFreshChoiceProducts
            }

            val merged = LinkedHashMap<String, StoreProduct>()
            (basktOtherProducts + woolworthsDirect.products + freshChoiceProducts).forEach { item ->
                val dedupKey = "${item.chain.name}|${WeightNormalizationEngine.normalizeText(item.title)}|${item.rawPrice}"
                if (!merged.containsKey(dedupKey)) {
                    merged[dedupKey] = item
                }
            }

            val allProducts = merged.values.toList()
            val statuses = StoreChain.entries.map { chain ->
                val count = allProducts.count { it.chain == chain }
                if (chain == StoreChain.FRESH_CHOICE) {
                    buildFreshChoiceStatus(
                        count = count,
                        useR2 = useR2ForFreshChoice,
                        r2HasExactStore = r2HasExactStore,
                        r2Result = freshChoiceR2Result,
                        basktItems = basktItems,
                        basktCompare = basktCompare
                    )
                } else {
                    val note = when {
                        count > 0 -> "Live catalog ($count items)"
                        chain == StoreChain.WOOLWORTHS && woolworthsDirect.error != null && basktItems.error != null ->
                            "Endpoint unreachable (${basktItems.error})"
                        basktItems.error != null -> "Aggregator error: ${basktItems.error}"
                        else -> "No matching items at selected store"
                    }
                    ChainFetchStatus(
                        chain = chain,
                        succeeded = count > 0 || (basktItems.error == null && basktCompare.error == null),
                        itemCount = count,
                        statusNote = note
                    )
                }
            }

            ScrapeResult(allProducts, statuses)
        }
    }

    private fun buildFreshChoiceStatus(
        count: Int,
        useR2: Boolean,
        r2HasExactStore: Boolean,
        r2Result: FreshChoiceR2SearchResult,
        basktItems: EndpointFetch,
        basktCompare: EndpointFetch
    ): ChainFetchStatus {
        return if (useR2) {
            val branchLabel = r2Result.resolvedBranchName ?: "FreshChoice R2"
            val note = when {
                count > 0 && r2HasExactStore -> "FreshChoice R2 ($count items)"
                count > 0 -> "R2 snapshot ($branchLabel: $count items)"
                else -> "No matching items in $branchLabel"
            }
            ChainFetchStatus(
                chain = StoreChain.FRESH_CHOICE,
                succeeded = true,
                itemCount = count,
                statusNote = note
            )
        } else {
            val note = when {
                count > 0 -> "Live catalog ($count items)"
                r2Result.error != null && basktItems.error != null ->
                    "Endpoint unreachable (R2: ${r2Result.error}; Baskt: ${basktItems.error})"
                basktItems.error != null -> "Aggregator error: ${basktItems.error}"
                else -> "No matching items at selected store"
            }
            ChainFetchStatus(
                chain = StoreChain.FRESH_CHOICE,
                succeeded = count > 0 || (basktItems.error == null && basktCompare.error == null),
                itemCount = count,
                statusNote = note
            )
        }
    }

    suspend fun fetchLocations(): List<StoreLocation> = withContext(Dispatchers.IO) {
        coroutineScope {
            val r2Deferred = async { freshChoiceR2.fetchStoreLocations() }
            val basktDeferred = async { fetchBasktLocations() }

            val r2FreshChoice = r2Deferred.await()
            val basktLocations = basktDeferred.await()

            val fallback = defaultFallbackLocations()
            val otherLocations = basktLocations
                .filter { it.chain != StoreChain.FRESH_CHOICE }
                .ifEmpty { fallback.filter { it.chain != StoreChain.FRESH_CHOICE } }

            val extraFreshChoice = basktLocations
                .filter { it.chain == StoreChain.FRESH_CHOICE }
                .ifEmpty { fallback.filter { it.chain == StoreChain.FRESH_CHOICE } }

            val seenFcKeys = LinkedHashSet<String>()
            val mergedFreshChoice = mutableListOf<StoreLocation>()
            for (loc in r2FreshChoice) {
                val key = FreshChoiceR2DataSource.normalizeStoreKey(loc.name)
                if (seenFcKeys.add(key)) {
                    mergedFreshChoice.add(loc)
                }
            }
            for (loc in extraFreshChoice) {
                val key = FreshChoiceR2DataSource.normalizeStoreKey(loc.name)
                if (seenFcKeys.add(key)) {
                    mergedFreshChoice.add(loc)
                }
            }

            otherLocations + mergedFreshChoice
        }
    }

    private fun fetchBasktLocations(): List<StoreLocation> {
        val url = "$normalizedBasktBaseUrl/api/v1/locations"
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "KiwiBasket-Android/1.0")
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    runCatching { Log.w(TAG, "Baskt locations returned HTTP ${response.code}") }
                    return emptyList()
                }
                val body = response.body?.string().orEmpty()
                parseLocationsJson(body)
            }
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "Failed to fetch live locations: ${e.message}") }
            emptyList()
        }
    }

    private data class EndpointFetch(
        val products: List<StoreProduct>,
        val error: String? = null
    )

    private fun fetchFromBasktSearch(
        query: String,
        preferredStores: Map<StoreChain, String>
    ): EndpointFetch {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "$normalizedBasktBaseUrl/api/v1/items?q=$encoded&search=$encoded&limit=30"
        return executeBasktGet(url, preferredStores)
    }

    private fun fetchFromBasktComparison(
        query: String,
        preferredStores: Map<StoreChain, String>
    ): EndpointFetch {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "$normalizedBasktBaseUrl/api/v1/items/comparison?q=$encoded&query=$encoded"
        return executeBasktGet(url, preferredStores)
    }

    private fun executeBasktGet(
        url: String,
        preferredStores: Map<StoreChain, String>
    ): EndpointFetch {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "KiwiBasket-Android/1.0")
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return EndpointFetch(emptyList(), "HTTP ${response.code}")
                }
                val body = response.body?.string().orEmpty()
                val products = parseFlexibleGroceryPayload(body, preferredStores)
                EndpointFetch(products, null)
            }
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "Baskt GET failed ($url): ${e.message}") }
            EndpointFetch(emptyList(), e.localizedMessage ?: "Network error")
        }
    }

    private fun fetchFromWoolworthsDirect(
        query: String,
        preferredBranch: String?
    ): EndpointFetch {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "$normalizedWoolworthsBaseUrl/api/v1/products?target=search&search=$encoded&page=1&size=20"
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("X-Requested-With", "OnlineShopping.WebApp")
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            )
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return EndpointFetch(emptyList(), "HTTP ${response.code}")
                }
                val body = response.body?.string().orEmpty()
                val parsed = parseWoolworthsPayload(body, preferredBranch ?: StoreChain.WOOLWORTHS.defaultBranch)
                EndpointFetch(parsed, null)
            }
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "Woolworths direct fetch failed: ${e.message}") }
            EndpointFetch(emptyList(), e.localizedMessage ?: "Network error")
        }
    }

    private fun parseWoolworthsPayload(
        rawJson: String,
        branchName: String
    ): List<StoreProduct> {
        if (rawJson.isBlank()) return emptyList()
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return emptyList()
        val productsObj = root.optJSONObject("products")
        val itemsArray = productsObj?.optJSONArray("items") ?: root.optJSONArray("items") ?: return emptyList()

        val result = mutableListOf<StoreProduct>()
        for (i in 0 until itemsArray.length()) {
            val obj = itemsArray.optJSONObject(i) ?: continue
            val type = obj.optString("type", "")
            if (type.equals("PromoTile", ignoreCase = true)) continue

            val sku = obj.optString("sku", "").ifBlank { "ww_$i" }
            val name = obj.optString("name", "").trim()
            if (name.isBlank()) continue
            val brand = obj.optString("brand", "").trim()

            val priceObj = obj.optJSONObject("price")
            val salePrice = priceObj?.optDouble("salePrice", Double.NaN)
            val originalPrice = priceObj?.optDouble("originalPrice", Double.NaN)
            val rawPrice = when {
                salePrice != null && !salePrice.isNaN() && salePrice > 0 -> salePrice
                originalPrice != null && !originalPrice.isNaN() && originalPrice > 0 -> originalPrice
                else -> obj.optDouble("salePrice", 0.0)
            }
            if (rawPrice <= 0.0) continue

            val unitString = obj.optString("unit", "").ifBlank {
                priceObj?.optString("unit", "").orEmpty()
            }
            val sizeObj = obj.optJSONObject("size")
            val volumeSize = sizeObj?.optString("volumeSize", "").orEmpty()
                .ifBlank { obj.optString("size", "") }

            val unitType = inferUnitType(unitString, volumeSize, name)
            val fullTitle = if (brand.isNotBlank() && !name.contains(brand, ignoreCase = true)) {
                "$brand $name"
            } else {
                name
            }

            result.add(
                StoreProduct(
                    id = "ww_$sku",
                    chain = StoreChain.WOOLWORTHS,
                    branchName = branchName,
                    sku = sku,
                    title = fullTitle,
                    brand = brand,
                    rawPrice = rawPrice,
                    unitType = unitType,
                    rawSizeLabel = volumeSize.ifBlank { unitString.ifBlank { "ea" } },
                    imageUrl = obj.optJSONObject("images")?.optString("small")?.takeIf { it.isNotBlank() },
                    observedAtText = "Woolworths live"
                )
            )
        }
        return result
    }

    private fun parseFlexibleGroceryPayload(
        rawJson: String,
        preferredStores: Map<StoreChain, String>
    ): List<StoreProduct> {
        if (rawJson.isBlank()) return emptyList()
        val trimmed = rawJson.trim()
        val arrays = mutableListOf<JSONArray>()

        if (trimmed.startsWith("[")) {
            runCatching { JSONArray(trimmed) }.getOrNull()?.let { arrays.add(it) }
        } else if (trimmed.startsWith("{")) {
            val root = runCatching { JSONObject(trimmed) }.getOrNull() ?: return emptyList()
            listOf("items", "data", "results", "products", "comparisons").forEach { key ->
                root.optJSONArray(key)?.let { arrays.add(it) }
            }
            root.optJSONObject("data")?.let { dataObj ->
                listOf("items", "results", "products", "comparisons").forEach { key ->
                    dataObj.optJSONArray(key)?.let { arrays.add(it) }
                }
            }
        }

        val out = mutableListOf<StoreProduct>()
        for (arr in arrays) {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                // Check if item wraps multiple store offers (e.g. comparison payload)
                val nestedOffers = obj.optJSONArray("offers")
                    ?: obj.optJSONArray("prices")
                    ?: obj.optJSONArray("stores")
                if (nestedOffers != null && nestedOffers.length() > 0) {
                    val parentTitle = obj.optString("name", obj.optString("title", "")).trim()
                    val parentSize = obj.optString("size", obj.optString("unitSize", "")).trim()
                    for (j in 0 until nestedOffers.length()) {
                        val offerObj = nestedOffers.optJSONObject(j) ?: continue
                        parseSingleBasktItem(offerObj, parentTitle, parentSize, preferredStores)?.let {
                            out.add(it)
                        }
                    }
                } else {
                    parseSingleBasktItem(obj, "", "", preferredStores)?.let { out.add(it) }
                }
            }
        }
        return out
    }

    private fun parseSingleBasktItem(
        obj: JSONObject,
        fallbackTitle: String,
        fallbackSize: String,
        preferredStores: Map<StoreChain, String>
    ): StoreProduct? {
        val title = obj.optString("name", obj.optString("title", fallbackTitle)).trim()
        if (title.isBlank()) return null

        val chainRaw = obj.optString(
            "chain",
            obj.optString("store", obj.optString("supermarket", obj.optString("retailer", "")))
        )
        val chain = StoreChain.fromString(chainRaw)

        val price = listOf("price", "salePrice", "currentPrice", "amount")
            .firstNotNullOfOrNull { key ->
                val v = obj.optDouble(key, Double.NaN)
                if (!v.isNaN() && v > 0.0) v else null
            } ?: return null

        val unitRaw = obj.optString("unit", obj.optString("priceUnit", obj.optString("unitType", "")))
        val sizeRaw = obj.optString("size", obj.optString("weight", fallbackSize))
        val unitType = inferUnitType(unitRaw, sizeRaw, title)
        val sku = obj.optString("sku", obj.optString("id", "${chain.shortCode}_${title.hashCode()}"))
        val branch = obj.optString("branch", obj.optString("location", ""))
            .ifBlank { preferredStores[chain] ?: chain.defaultBranch }
        val observed = obj.optString("observedAt", obj.optString("lastChecked", "Recent snapshot"))

        return StoreProduct(
            id = "${chain.shortCode}_$sku",
            chain = chain,
            branchName = branch,
            sku = sku,
            title = title,
            brand = obj.optString("brand", "").trim(),
            rawPrice = price,
            unitType = unitType,
            rawSizeLabel = sizeRaw.ifBlank { unitRaw.ifBlank { "ea" } },
            imageUrl = obj.optString("imageUrl", "").takeIf { it.isNotBlank() },
            observedAtText = observed
        )
    }

    private fun parseLocationsJson(rawJson: String): List<StoreLocation> {
        val trimmed = rawJson.trim()
        val array = when {
            trimmed.startsWith("[") -> runCatching { JSONArray(trimmed) }.getOrNull()
            trimmed.startsWith("{") -> {
                val obj = runCatching { JSONObject(trimmed) }.getOrNull()
                obj?.optJSONArray("locations") ?: obj?.optJSONArray("data") ?: obj?.optJSONArray("stores")
            }
            else -> null
        } ?: return emptyList()

        val locations = mutableListOf<StoreLocation>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val name = obj.optString("name", obj.optString("storeName", "")).trim()
            if (name.isBlank()) continue
            val chainRaw = obj.optString("chain", obj.optString("brand", name))
            val chain = StoreChain.fromString(chainRaw)
            locations.add(
                StoreLocation(
                    id = obj.optString("id", "loc_$i"),
                    chain = chain,
                    name = name,
                    region = obj.optString("region", obj.optString("city", "New Zealand"))
                )
            )
        }
        return locations
    }

    private fun inferUnitType(unitRaw: String, sizeRaw: String, title: String): PriceUnitType {
        val combined = "$unitRaw $sizeRaw".lowercase()
        return when {
            combined.contains("/kg") || combined == "kg" || combined.contains("per kg") || combined.contains("per_kg") ->
                PriceUnitType.PER_KG
            combined.contains("/100g") || combined.contains("100g") && combined.contains("per") ->
                PriceUnitType.PER_100G
            combined.contains("pack") || combined.contains("pk") || title.contains("pack", ignoreCase = true) ->
                PriceUnitType.PER_PACK
            else -> PriceUnitType.PER_PIECE
        }
    }

    fun defaultFallbackLocations(): List<StoreLocation> = listOf(
        StoreLocation("ww_akl", StoreChain.WOOLWORTHS, "Woolworths Auckland City", "Auckland"),
        StoreLocation("ww_pon", StoreChain.WOOLWORTHS, "Woolworths Ponsonby", "Auckland"),
        StoreLocation("ww_wlg", StoreChain.WOOLWORTHS, "Woolworths Lambton Quay", "Wellington"),
        StoreLocation("ww_chc", StoreChain.WOOLWORTHS, "Woolworths Moorhouse", "Christchurch"),
        StoreLocation("pns_alb", StoreChain.PAKN_SAVE, "PAK'nSAVE Albany", "Auckland"),
        StoreLocation("pns_syl", StoreChain.PAKN_SAVE, "PAK'nSAVE Sylvia Park", "Auckland"),
        StoreLocation("pns_kil", StoreChain.PAKN_SAVE, "PAK'nSAVE Kilbirnie", "Wellington"),
        StoreLocation("pns_ric", StoreChain.PAKN_SAVE, "PAK'nSAVE Riccarton", "Christchurch"),
        StoreLocation("nw_vic", StoreChain.NEW_WORLD, "New World Victoria Park", "Auckland"),
        StoreLocation("nw_met", StoreChain.NEW_WORLD, "New World Metro Willis St", "Wellington"),
        StoreLocation("nw_fend", StoreChain.NEW_WORLD, "New World Fendalton", "Christchurch"),
        StoreLocation("fc_nel", StoreChain.FRESH_CHOICE, "FreshChoice Nelson City", "Nelson"),
        StoreLocation("fc_mer", StoreChain.FRESH_CHOICE, "FreshChoice Merivale", "Christchurch"),
        StoreLocation("fc_ros", StoreChain.FRESH_CHOICE, "FreshChoice Roslyn", "Dunedin"),
        StoreLocation("fc_gre", StoreChain.FRESH_CHOICE, "FreshChoice Greenhithe", "Auckland")
    )

    companion object {
        private const val TAG = "NzGroceryNetwork"

        @Volatile
        private var INSTANCE: NzGroceryNetworkClient? = null

        private fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

        fun getInstance(context: Context): NzGroceryNetworkClient {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val httpClient = defaultOkHttpClient()
                    val cacheDir = File(context.applicationContext.cacheDir, "freshchoice_r2")
                    val r2 = FreshChoiceR2DataSource(
                        client = httpClient,
                        baseUrl = BuildConfig.FRESHCHOICE_R2_BASE_URL,
                        cacheDir = cacheDir
                    )
                    NzGroceryNetworkClient(
                        client = httpClient,
                        freshChoiceR2 = r2
                    )
                }.also { INSTANCE = it }
            }
        }
    }
}
