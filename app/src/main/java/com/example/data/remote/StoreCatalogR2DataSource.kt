package com.example.data.remote

import android.util.Log
import com.example.BuildConfig
import com.example.domain.model.PriceUnitType
import com.example.domain.model.StoreChain
import com.example.domain.model.StoreLocation
import com.example.domain.model.StoreProduct
import com.example.domain.normalization.WeightNormalizationEngine
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.buffer
import okio.source
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.round

@JsonClass(generateAdapter = true)
data class R2StoreIndexDto(
    val chain: String? = null,
    val updatedAt: String? = null,
    val storeCount: Int? = null,
    val stores: Map<String, R2StoreIndexEntryDto>? = null
)

@JsonClass(generateAdapter = true)
data class R2StoreIndexEntryDto(
    val chain: String? = null,
    val storeSlug: String? = null,
    val branchName: String? = null,
    val updatedAt: String? = null,
    val itemCount: Int? = null
)

@JsonClass(generateAdapter = true)
data class R2StoreSnapshotDto(
    val chain: String? = null,
    val storeSlug: String? = null,
    val updatedAt: String? = null,
    val itemCount: Int? = null,
    val items: List<R2CatalogItemDto>? = null
)

@JsonClass(generateAdapter = true)
data class R2CatalogItemDto(
    val id: String? = null,
    val title: String? = null,
    val price: Double? = null,
    val unitText: String? = null,
    val unitPriceText: String? = null,
    val imageUrl: String? = null,
    val searchTokens: List<String>? = null
)

data class R2StoreIndexEntry(
    val storeSlug: String,
    val branchName: String,
    val updatedAt: String,
    val itemCount: Int
)

data class R2StoreIndex(
    val updatedAt: String,
    val stores: Map<String, R2StoreIndexEntry>
)

data class R2StoreSnapshot(
    val storeSlug: String,
    val branchName: String,
    val updatedAt: String,
    val cacheStamp: String,
    val items: List<R2CatalogItemDto>
)

data class R2SearchResult(
    val products: List<StoreProduct>,
    val resolvedBranchName: String? = null,
    val resolvedStoreSlug: String? = null,
    val snapshotUpdatedAt: String? = null,
    val exactBranchMatched: Boolean = false,
    val error: String? = null
)

/**
 * Fetches, caches (memory + optional disk), searches, and maps supermarket store snapshots
 * served from Cloudflare R2 (`stores/{chain}/index.json` + `stores/{chain}/{storeSlug}.json.gz`).
 */
class StoreCatalogR2DataSource(
    val chain: StoreChain,
    private val client: OkHttpClient,
    baseUrl: String = BuildConfig.FRESHCHOICE_R2_BASE_URL,
    private val cacheDir: File? = null,
    private val indexTtlMs: Long = DEFAULT_INDEX_TTL_MS,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val logWarn: (String) -> Unit = { msg -> runCatching { Log.w(TAG, msg) } }
) {
    private val normalizedBaseUrl = baseUrl.trim().trimEnd('/')
    private val chainPrefixPath = "stores/${chain.r2ChainSlug}"
    private val moshi = Moshi.Builder().build()
    private val indexAdapter = moshi.adapter(R2StoreIndexDto::class.java)
    private val snapshotAdapter = moshi.adapter(R2StoreSnapshotDto::class.java)

    private val indexMutex = Mutex()
    private var cachedIndex: R2StoreIndex? = null
    private var cachedIndexFetchedAtMs: Long = Long.MIN_VALUE

    private val snapshotMutex = Mutex()
    private val cachedSnapshots = LinkedHashMap<String, R2StoreSnapshot>()

    private data class IndexFetchResult(
        val index: R2StoreIndex?,
        val error: String? = null
    )

    private data class SnapshotFetchResult(
        val snapshot: R2StoreSnapshot?,
        val error: String? = null
    )

    private data class ScoredCatalogItem(
        val score: Int,
        val item: R2CatalogItemDto,
        val cleanTitle: String,
        val price: Double
    )

    suspend fun fetchStoreLocations(): List<StoreLocation> {
        if (normalizedBaseUrl.isBlank()) return emptyList()
        val indexResult = getIndex()
        val index = indexResult.index ?: return emptyList()
        val idPrefix = chain.shortCode.lowercase(Locale.ROOT)
        return index.stores.values
            .sortedBy { it.branchName.lowercase(Locale.ROOT) }
            .map { entry ->
                StoreLocation(
                    id = "${idPrefix}_r2_${entry.storeSlug}",
                    chain = chain,
                    name = entry.branchName,
                    region = "R2 Live · ${formatItemCount(entry.itemCount)} items"
                )
            }
    }

    suspend fun searchProducts(
        query: String,
        preferredBranch: String?
    ): R2SearchResult {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isBlank()) {
            return R2SearchResult(emptyList())
        }
        if (normalizedBaseUrl.isBlank()) {
            return R2SearchResult(emptyList(), error = "R2 base URL not configured")
        }

        val indexResult = getIndex()
        val index = indexResult.index
            ?: return R2SearchResult(
                emptyList(),
                error = indexResult.error ?: "R2 store index unavailable"
            )

        val (entry, exactMatched) = resolveStoreEntry(index, preferredBranch, chain)
            ?: return R2SearchResult(
                emptyList(),
                error = "No ${chain.displayName} stores in R2 index"
            )

        val snapshotResult = getSnapshot(entry)
        val snapshot = snapshotResult.snapshot
            ?: return R2SearchResult(
                products = emptyList(),
                resolvedBranchName = entry.branchName,
                resolvedStoreSlug = entry.storeSlug,
                exactBranchMatched = exactMatched,
                error = snapshotResult.error ?: "Failed to load ${entry.storeSlug} snapshot"
            )

        val matchedProducts = searchSnapshotItems(
            snapshot = snapshot,
            entry = entry,
            query = trimmedQuery
        )

        return R2SearchResult(
            products = matchedProducts,
            resolvedBranchName = entry.branchName,
            resolvedStoreSlug = entry.storeSlug,
            snapshotUpdatedAt = snapshot.updatedAt.ifBlank { entry.updatedAt },
            exactBranchMatched = exactMatched,
            error = null
        )
    }

    private suspend fun getIndex(): IndexFetchResult = indexMutex.withLock {
        val current = cachedIndex
        val now = nowMs()
        if (current != null && cachedIndexFetchedAtMs != Long.MIN_VALUE && (now - cachedIndexFetchedAtMs) < indexTtlMs) {
            return@withLock IndexFetchResult(current)
        }

        val url = "$normalizedBaseUrl/$chainPrefixPath/index.json"
        val networkOutcome = executeGetBytes(url)
        if (networkOutcome.bytes != null) {
            val parsed = runCatching { parseIndexBytes(networkOutcome.bytes) }.getOrNull()
            if (parsed != null) {
                cachedIndex = parsed
                cachedIndexFetchedAtMs = nowMs()
                saveIndexToDisk(networkOutcome.bytes)
                return@withLock IndexFetchResult(parsed)
            }
            logWarn("Invalid R2 index JSON from $url")
        }

        val errorMsg = networkOutcome.error ?: "Invalid R2 index payload"
        if (current != null) {
            logWarn("Using stale in-memory R2 index for ${chain.r2ChainSlug} after fetch failure ($errorMsg)")
            return@withLock IndexFetchResult(current)
        }

        val diskIndex = loadIndexFromDisk()
        if (diskIndex != null) {
            logWarn("Using disk-cached R2 index for ${chain.r2ChainSlug} after fetch failure ($errorMsg)")
            cachedIndex = diskIndex
            // Keep cachedIndexFetchedAtMs unchanged so next search retries the network
            return@withLock IndexFetchResult(diskIndex)
        }

        IndexFetchResult(null, errorMsg)
    }

    private suspend fun getSnapshot(entry: R2StoreIndexEntry): SnapshotFetchResult = snapshotMutex.withLock {
        val slug = entry.storeSlug
        val expectedStamp = entry.updatedAt.trim()

        val inMemory = cachedSnapshots[slug]
        if (inMemory != null && expectedStamp.isNotEmpty() && inMemory.cacheStamp == expectedStamp) {
            return@withLock SnapshotFetchResult(inMemory)
        }

        if (expectedStamp.isNotEmpty()) {
            val diskFresh = loadSnapshotFromDisk(slug, expectedStamp = expectedStamp, fallbackBranch = entry.branchName)
            if (diskFresh != null) {
                cachedSnapshots[slug] = diskFresh
                return@withLock SnapshotFetchResult(diskFresh)
            }
        }

        val url = "$normalizedBaseUrl/$chainPrefixPath/$slug.json.gz"
        val networkOutcome = executeGetBytes(url)
        if (networkOutcome.bytes != null) {
            val parsed = runCatching {
                parseSnapshotBytes(
                    rawBytes = networkOutcome.bytes,
                    expectedSlug = slug,
                    branchName = entry.branchName,
                    cacheStamp = expectedStamp
                )
            }.getOrElse { err ->
                logWarn("Failed to parse R2 snapshot $url: ${err.message}")
                null
            }

            if (parsed != null) {
                cachedSnapshots[slug] = parsed
                saveSnapshotToDisk(slug, entry.branchName, parsed.cacheStamp, networkOutcome.bytes)
                return@withLock SnapshotFetchResult(parsed)
            }
        }

        val errorMsg = networkOutcome.error ?: "Invalid R2 snapshot payload for $slug"
        if (inMemory != null) {
            logWarn("Using stale in-memory snapshot for ${chain.r2ChainSlug}/$slug after fetch failure ($errorMsg)")
            return@withLock SnapshotFetchResult(inMemory)
        }

        val diskStale = loadSnapshotFromDisk(slug, expectedStamp = null, fallbackBranch = entry.branchName)
        if (diskStale != null) {
            logWarn("Using stale disk snapshot for ${chain.r2ChainSlug}/$slug after fetch failure ($errorMsg)")
            cachedSnapshots[slug] = diskStale
            return@withLock SnapshotFetchResult(diskStale)
        }

        SnapshotFetchResult(null, errorMsg)
    }

    private data class BytesOutcome(
        val bytes: ByteArray? = null,
        val error: String? = null
    )

    private suspend fun executeGetBytes(url: String): BytesOutcome = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "KiwiBasket-Android/1.0")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext BytesOutcome(error = "HTTP ${response.code}")
                }
                val bytes = response.body?.bytes()
                if (bytes == null || bytes.isEmpty()) {
                    return@withContext BytesOutcome(error = "Empty R2 response")
                }
                BytesOutcome(bytes = bytes)
            }
        } catch (e: Exception) {
            logWarn("R2 GET failed ($url): ${e.message}")
            BytesOutcome(error = e.localizedMessage ?: "Network error")
        }
    }

    private fun parseIndexBytes(rawBytes: ByteArray): R2StoreIndex? {
        val dto = decodeBytesWithAdapter(rawBytes, indexAdapter) ?: return null
        val indexUpdatedAt = dto.updatedAt?.trim().orEmpty()
        val entries = LinkedHashMap<String, R2StoreIndexEntry>()

        dto.stores?.forEach { (key, entryDto) ->
            val slug = entryDto.storeSlug?.trim()?.takeIf { it.isNotBlank() } ?: key.trim()
            if (slug.isBlank()) return@forEach
            val branchName = entryDto.branchName?.trim()?.takeIf { it.isNotBlank() }
                ?: formatFallbackBranchName(slug, chain)
            val entryUpdatedAt = entryDto.updatedAt?.trim().orEmpty().ifBlank { indexUpdatedAt }
            val count = (entryDto.itemCount ?: 0).coerceAtLeast(0)
            entries[slug] = R2StoreIndexEntry(
                storeSlug = slug,
                branchName = branchName,
                updatedAt = entryUpdatedAt,
                itemCount = count
            )
        }

        return R2StoreIndex(
            updatedAt = indexUpdatedAt,
            stores = entries
        )
    }

    private fun parseSnapshotBytes(
        rawBytes: ByteArray,
        expectedSlug: String,
        branchName: String,
        cacheStamp: String
    ): R2StoreSnapshot? {
        val dto = decodeBytesWithAdapter(rawBytes, snapshotAdapter) ?: return null
        val slug = dto.storeSlug?.trim()?.takeIf { it.isNotBlank() } ?: expectedSlug
        val snapshotUpdatedAt = dto.updatedAt?.trim().orEmpty().ifBlank { cacheStamp }
        val effectiveStamp = cacheStamp.ifBlank { snapshotUpdatedAt }
        return R2StoreSnapshot(
            storeSlug = slug,
            branchName = branchName,
            updatedAt = snapshotUpdatedAt,
            cacheStamp = effectiveStamp,
            items = dto.items.orEmpty()
        )
    }

    private fun <T> decodeBytesWithAdapter(
        rawBytes: ByteArray,
        adapter: com.squareup.moshi.JsonAdapter<T>
    ): T? {
        val stream = ByteArrayInputStream(rawBytes)
        val unwrapped = if (isGzipBytes(rawBytes)) GZIPInputStream(stream) else stream
        return unwrapped.source().buffer().use { buffered ->
            adapter.fromJson(buffered)
        }
    }

    private fun saveIndexToDisk(rawBytes: ByteArray) {
        val dir = cacheDir ?: return
        runCatching {
            dir.mkdirs()
            val plainBytes = if (isGzipBytes(rawBytes)) {
                GZIPInputStream(ByteArrayInputStream(rawBytes)).use { it.readBytes() }
            } else {
                rawBytes
            }
            atomicWriteBytes(File(dir, INDEX_CACHE_FILE), plainBytes)
        }.onFailure { err ->
            logWarn("Failed to save R2 index cache: ${err.message}")
        }
    }

    private fun loadIndexFromDisk(): R2StoreIndex? {
        val dir = cacheDir ?: return null
        val file = File(dir, INDEX_CACHE_FILE)
        if (!file.exists()) return null
        return runCatching {
            parseIndexBytes(file.readBytes())
        }.onFailure { err ->
            logWarn("Failed to read cached R2 index: ${err.message}")
        }.getOrNull()
    }

    private fun saveSnapshotToDisk(
        slug: String,
        branchName: String,
        cacheStamp: String,
        rawBytes: ByteArray
    ) {
        val dir = cacheDir ?: return
        val safe = sanitizeSlug(slug)
        runCatching {
            dir.mkdirs()
            val gzBytes = if (isGzipBytes(rawBytes)) {
                rawBytes
            } else {
                ByteArrayOutputStream().use { out ->
                    GZIPOutputStream(out).use { gz -> gz.write(rawBytes) }
                    out.toByteArray()
                }
            }
            val dataFile = File(dir, "snapshot_${safe}.json.gz")
            val metaFile = File(dir, "snapshot_${safe}.meta")
            atomicWriteBytes(dataFile, gzBytes)
            // Write metadata after payload so a partial crash never leaves an orphaned valid stamp
            atomicWriteBytes(metaFile, "$cacheStamp\n$branchName".toByteArray(Charsets.UTF_8))
        }.onFailure { err ->
            logWarn("Failed to save R2 snapshot cache for $slug: ${err.message}")
        }
    }

    private fun loadSnapshotFromDisk(
        slug: String,
        expectedStamp: String?,
        fallbackBranch: String
    ): R2StoreSnapshot? {
        val dir = cacheDir ?: return null
        val safe = sanitizeSlug(slug)
        val dataFile = File(dir, "snapshot_${safe}.json.gz")
        val metaFile = File(dir, "snapshot_${safe}.meta")
        if (!dataFile.exists()) return null

        return runCatching {
            val metaLines = if (metaFile.exists()) metaFile.readLines(Charsets.UTF_8) else emptyList()
            val cachedStamp = metaLines.getOrNull(0)?.trim().orEmpty()
            val cachedBranch = metaLines.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() } ?: fallbackBranch

            if (expectedStamp != null && cachedStamp != expectedStamp) {
                return@runCatching null
            }

            val bytes = dataFile.readBytes()
            parseSnapshotBytes(
                rawBytes = bytes,
                expectedSlug = slug,
                branchName = cachedBranch,
                cacheStamp = cachedStamp
            )
        }.onFailure { err ->
            logWarn("Failed to read cached R2 snapshot for $slug: ${err.message}")
        }.getOrNull()
    }

    private fun atomicWriteBytes(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            if (target.exists()) {
                target.delete()
            }
            if (!tmp.renameTo(target)) {
                target.writeBytes(bytes)
                tmp.delete()
            }
        }
    }

    private fun searchSnapshotItems(
        snapshot: R2StoreSnapshot,
        entry: R2StoreIndexEntry,
        query: String
    ): List<StoreProduct> {
        val allQueryTokens = TOKEN_REGEX.findAll(query.lowercase(Locale.ROOT))
            .map { it.value }
            .distinct()
            .toList()
        val queryTokens = allQueryTokens.filter { it.length >= 2 }.ifEmpty { allQueryTokens }
        if (queryTokens.isEmpty()) return emptyList()

        val normalizedQuery = queryTokens.joinToString(" ")
        val scored = mutableListOf<ScoredCatalogItem>()

        for (item in snapshot.items) {
            val cleanTitle = cleanTitle(item.title.orEmpty())
            if (cleanTitle.isBlank()) continue
            val price = item.price
            if (price == null || price.isNaN() || price <= 0.0) continue

            val itemTokens = item.searchTokens
                ?.mapNotNull { raw -> raw.trim().lowercase(Locale.ROOT).takeIf { it.isNotEmpty() } }
                ?.takeIf { it.isNotEmpty() }
                ?: TOKEN_REGEX.findAll(cleanTitle.lowercase(Locale.ROOT))
                    .map { it.value }
                    .distinct()
                    .toList()

            if (itemTokens.isEmpty()) continue

            var allMatched = true
            var tokenScore = 0
            for (qt in queryTokens) {
                if (itemTokens.any { it == qt }) {
                    tokenScore += 20
                } else if (itemTokens.any { tokenMatchesStemOrPrefix(it, qt) }) {
                    tokenScore += 10
                } else {
                    allMatched = false
                    break
                }
            }
            if (!allMatched) continue

            val normalizedTitle = WeightNormalizationEngine.normalizeText(cleanTitle)
            val phraseScore = when {
                normalizedTitle == normalizedQuery -> 200
                normalizedTitle.startsWith(normalizedQuery) -> 100
                normalizedTitle.contains(normalizedQuery) -> 60
                else -> 0
            }

            scored.add(
                ScoredCatalogItem(
                    score = phraseScore + tokenScore,
                    item = item,
                    cleanTitle = cleanTitle,
                    price = price
                )
            )
        }

        val effectiveUpdatedAt = snapshot.updatedAt.ifBlank { entry.updatedAt }
        return scored
            .sortedWith(
                compareByDescending<ScoredCatalogItem> { it.score }
                    .thenBy { it.cleanTitle.length }
                    .thenBy { it.price }
            )
            .take(MAX_SEARCH_RESULTS)
            .map { matched ->
                mapItemToStoreProduct(
                    item = matched.item,
                    cleanTitle = matched.cleanTitle,
                    price = matched.price,
                    entry = entry,
                    snapshotUpdatedAt = effectiveUpdatedAt
                )
            }
    }

    private fun mapItemToStoreProduct(
        item: R2CatalogItemDto,
        cleanTitle: String,
        price: Double,
        entry: R2StoreIndexEntry,
        snapshotUpdatedAt: String
    ): StoreProduct {
        val unitText = item.unitText?.trim().orEmpty()
        val unitType = inferUnitType(unitText, cleanTitle)
        // Keep rawSizeLabel strictly as unitText (never unitPriceText) so WeightNormalizationEngine
        // does not parse "$X per 100g" as package weight and cache keys stay price-independent.
        val rawSizeLabel = unitText.ifBlank { "ea" }
        val sku = item.id?.trim()?.takeIf { it.isNotBlank() }
            ?: "${entry.storeSlug}_${cleanTitle.hashCode()}"
        val idPrefix = chain.shortCode.lowercase(Locale.ROOT)
        val productId = if (sku.startsWith("${idPrefix}_")) sku else "${idPrefix}_$sku"

        val datePart = snapshotUpdatedAt
            .trim()
            .takeIf { it.length >= 10 && it[4] == '-' && it[7] == '-' }
            ?.substring(0, 10)
        val observedText = datePart?.let { "${chain.displayName} R2 ($it)" } ?: "${chain.displayName} R2"

        val baseProduct = StoreProduct(
            id = productId,
            chain = chain,
            branchName = entry.branchName,
            sku = sku,
            title = cleanTitle,
            brand = "",
            rawPrice = price,
            unitType = unitType,
            rawSizeLabel = rawSizeLabel,
            parsedGramsFromLabel = null,
            imageUrl = item.imageUrl?.trim()?.takeIf { it.isNotBlank() },
            observedAtText = observedText
        )

        if (unitType in setOf(PriceUnitType.PER_PIECE, PriceUnitType.PER_PACK) &&
            WeightNormalizationEngine.extractExplicitGrams(baseProduct) == null
        ) {
            val derivedGrams = deriveGramsFromUnitPrice(price, item.unitPriceText)
            if (derivedGrams != null) {
                return baseProduct.copy(parsedGramsFromLabel = derivedGrams)
            }
        }

        return baseProduct
    }

    internal companion object {
        const val TAG = "StoreCatalogR2"
        const val DEFAULT_INDEX_TTL_MS = 15L * 60L * 1000L
        const val MAX_SEARCH_RESULTS = 25
        private const val INDEX_CACHE_FILE = "index.json"

        private val TOKEN_REGEX = Regex("[a-z0-9]+")
        private val PACK_TITLE_REGEX = Regex("""\b(pack|pk)\b""", RegexOption.IGNORE_CASE)
        private val UNIT_PRICE_REGEX = Regex(
            """\$\s*([\d,]+(?:\.\d+)?)\s*(?:/|per)\s*(\d+(?:\.\d+)?)?\s*(kg|g|ml|l|litre|liter)\b""",
            RegexOption.IGNORE_CASE
        )

        private val FRESH_CHOICE_PREFIXES = listOf("freshchoice", "fresh choice")
        private val PAKN_SAVE_PREFIXES = listOf("pak'nsave", "pak'n save", "pak n save", "pak nsave", "paknsave")
        private val NEW_WORLD_PREFIXES = listOf("new world", "newworld")
        private val WOOLWORTHS_PREFIXES = listOf("woolworths nz", "woolworths", "countdown")
        private val ALL_CHAIN_PREFIXES = FRESH_CHOICE_PREFIXES + PAKN_SAVE_PREFIXES + NEW_WORLD_PREFIXES + WOOLWORTHS_PREFIXES

        internal fun resolveStoreEntry(
            index: R2StoreIndex,
            preferredBranch: String?,
            chain: StoreChain = StoreChain.FRESH_CHOICE
        ): Pair<R2StoreIndexEntry, Boolean>? {
            if (index.stores.isEmpty()) return null

            val preferred = preferredBranch?.trim().orEmpty()
            if (preferred.isNotEmpty()) {
                val lower = preferred.lowercase(Locale.ROOT)
                index.stores.values
                    .firstOrNull { it.storeSlug.lowercase(Locale.ROOT) == lower }
                    ?.let { return Pair(it, true) }

                index.stores.values
                    .firstOrNull { it.branchName.trim().lowercase(Locale.ROOT) == lower }
                    ?.let { return Pair(it, true) }

                val targetKey = normalizeStoreKey(preferred, chain)
                if (targetKey.isNotEmpty()) {
                    index.stores.values
                        .firstOrNull {
                            normalizeStoreKey(it.branchName, chain) == targetKey ||
                                normalizeStoreKey(it.storeSlug, chain) == targetKey
                        }
                        ?.let { return Pair(it, true) }
                }
            }

            val defaultKey = normalizeStoreKey(chain.defaultBranch, chain)
            val fallback = (if (defaultKey.isNotEmpty()) {
                index.stores[defaultKey]
                    ?: index.stores.values.firstOrNull {
                        normalizeStoreKey(it.storeSlug, chain) == defaultKey ||
                            normalizeStoreKey(it.branchName, chain) == defaultKey
                    }
            } else null)
                ?: index.stores.values.minByOrNull { it.storeSlug.lowercase(Locale.ROOT) }
                ?: return null
            return Pair(fallback, false)
        }

        internal fun normalizeStoreKey(raw: String, chain: StoreChain? = null): String {
            val lower = raw.trim().lowercase(Locale.ROOT)
            val prefixes = when (chain) {
                StoreChain.FRESH_CHOICE -> FRESH_CHOICE_PREFIXES
                StoreChain.PAKN_SAVE -> PAKN_SAVE_PREFIXES
                StoreChain.NEW_WORLD -> NEW_WORLD_PREFIXES
                StoreChain.WOOLWORTHS -> WOOLWORTHS_PREFIXES
                null -> ALL_CHAIN_PREFIXES
            }
            val matchedPrefix = prefixes.firstOrNull { lower.startsWith(it) }
            val withoutPrefix = if (matchedPrefix != null) {
                lower.removePrefix(matchedPrefix)
            } else {
                lower
            }
            return withoutPrefix.replace(Regex("[^a-z0-9]"), "")
        }

        internal fun deriveGramsFromUnitPrice(price: Double, unitPriceText: String?): Double? {
            if (price <= 0.0 || unitPriceText.isNullOrBlank()) return null
            val match = UNIT_PRICE_REGEX.find(unitPriceText) ?: return null
            val unitPrice = match.groupValues[1].replace(",", "").toDoubleOrNull()
                ?.takeIf { it > 0.0 } ?: return null
            val qty = match.groupValues[2].takeIf { it.isNotBlank() }?.toDoubleOrNull()
                ?.takeIf { it > 0.0 } ?: 1.0
            val baseGrams = when (match.groupValues[3].lowercase(Locale.ROOT)) {
                "kg", "l", "litre", "liter" -> qty * 1000.0
                "g", "ml" -> qty
                else -> return null
            }
            val grams = (price / unitPrice) * baseGrams
            if (grams < 1.0 || grams > 100000.0) return null
            return round(grams * 10.0) / 10.0
        }

        private fun inferUnitType(unitText: String, title: String): PriceUnitType {
            val u = unitText.trim().lowercase(Locale.ROOT)
            return when {
                u.contains("per kg") || u.contains("/kg") || u == "kg" || u.contains("per kilo") ->
                    PriceUnitType.PER_KG
                u.contains("per 100g") || u.contains("/100g") || u == "100g" ->
                    PriceUnitType.PER_100G
                u.contains("pack") || u.contains("pk") || PACK_TITLE_REGEX.containsMatchIn(title) ->
                    PriceUnitType.PER_PACK
                else -> PriceUnitType.PER_PIECE
            }
        }

        private fun tokenMatchesStemOrPrefix(itemToken: String, queryToken: String): Boolean {
            if (itemToken.startsWith(queryToken)) return true
            if (queryToken.length >= 4 && queryToken.endsWith("es")) {
                if (itemToken.startsWith(queryToken.dropLast(2))) return true
            }
            if (queryToken.length >= 4 && queryToken.endsWith("s")) {
                if (itemToken.startsWith(queryToken.dropLast(1))) return true
            }
            return false
        }

        private fun cleanTitle(raw: String): String {
            return raw
                .replace("\u200B", "")
                .replace("\u200C", "")
                .replace("\u200D", "")
                .replace("\uFEFF", "")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        private fun isGzipBytes(bytes: ByteArray): Boolean {
            return bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()
        }

        private fun sanitizeSlug(slug: String): String {
            return slug.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9_-]"), "_")
        }

        private fun formatFallbackBranchName(slug: String, chain: StoreChain): String {
            val words = slug.trim().replace('-', ' ').split(Regex("\\s+"))
                .filter { it.isNotBlank() }
                .joinToString(" ") { word ->
                    word.replaceFirstChar { ch ->
                        if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
                    }
                }
            return if (words.isBlank()) chain.displayName else "${chain.displayName} $words"
        }

        private fun formatItemCount(count: Int): String {
            return String.format(Locale.US, "%,d", count)
        }
    }
}
