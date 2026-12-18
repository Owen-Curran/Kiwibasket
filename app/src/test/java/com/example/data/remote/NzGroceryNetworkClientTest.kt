package com.example.data.remote

import com.example.BuildConfig
import com.example.domain.model.StoreChain
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NzGroceryNetworkClientTest {

    private fun gzip(text: String): ByteArray {
        return ByteArrayOutputStream().use { out ->
            GZIPOutputStream(out).use { gz -> gz.write(text.toByteArray(Charsets.UTF_8)) }
            out.toByteArray()
        }
    }

    private fun buildClient(handler: (String) -> Pair<Int, ByteArray>): OkHttpClient {
        val interceptor = Interceptor { chain ->
            val url = chain.request().url.toString()
            val (code, bytes) = handler(url)
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code == 200) "OK" else "HTTP $code")
                .body(bytes.toResponseBody("application/json".toMediaType()))
                .build()
        }
        return OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .build()
    }

    private val r2IndexJson = """
        {
          "updatedAt": "2026-12-18T21:55:03.371748Z",
          "storeCount": 1,
          "stores": {
            "nelsoncity": {
              "storeSlug": "nelsoncity",
              "branchName": "FreshChoice Nelson City",
              "updatedAt": "2026-12-18T21:55:03.371748Z",
              "itemCount": 8048
            }
          }
        }
    """.trimIndent()

    private val r2NelsonSnapshotJson = """
        {
          "storeSlug": "nelsoncity",
          "updatedAt": "2026-12-18T21:55:03.371748Z",
          "itemCount": 1,
          "items": [
            {
              "id": "nelsoncity_avo",
              "title": "R2 Hass Avocado",
              "price": 2.49,
              "unitText": "each",
              "unitPriceText": "",
              "searchTokens": ["r2", "hass", "avocado"]
            }
          ]
        }
    """.trimIndent()

    private val basktItemsJson = """
        {
          "items": [
            {
              "name": "Stale Baskt Avocado",
              "chain": "FreshChoice",
              "price": 9.99,
              "unit": "ea",
              "size": "ea"
            },
            {
              "name": "PAK'nSAVE Hass Avocado",
              "chain": "PAK'nSAVE",
              "price": 1.89,
              "unit": "ea",
              "size": "ea"
            },
            {
              "name": "New World Hass Avocado",
              "chain": "New World",
              "price": 2.29,
              "unit": "ea",
              "size": "ea"
            }
          ]
        }
    """.trimIndent()

    private val woolworthsJson = """
        {
          "products": {
            "items": [
              {
                "sku": "ww1",
                "name": "Hass Avocado",
                "brand": "Woolworths",
                "price": { "salePrice": 2.50, "originalPrice": 2.50 },
                "unit": "Each",
                "size": { "volumeSize": "ea" }
              }
            ]
          }
        }
    """.trimIndent()

    @Test
    fun buildConfigHasExpectedR2BaseUrl() {
        assertEquals(
            "https://pub-aaf7aa5733b4439b9fd967a9713afff7.r2.dev",
            BuildConfig.FRESHCHOICE_R2_BASE_URL
        )
    }

    @Test
    fun exactR2BranchUsesR2ExclusivelyForFreshChoiceWhileKeepingOtherChains() = runTest {
        val client = buildClient { url ->
            when {
                url.startsWith("https://r2.test/stores/index.json") -> 200 to r2IndexJson.toByteArray()
                url.startsWith("https://r2.test/stores/nelsoncity.json.gz") -> 200 to gzip(r2NelsonSnapshotJson)
                url.startsWith("https://baskt.test/api/v1/items/comparison") -> 200 to """{"items":[]}""".toByteArray()
                url.startsWith("https://baskt.test/api/v1/items") -> 200 to basktItemsJson.toByteArray()
                url.startsWith("https://ww.test/api/v1/products") -> 200 to woolworthsJson.toByteArray()
                else -> 404 to ByteArray(0)
            }
        }
        val r2 = FreshChoiceR2DataSource(client = client, baseUrl = "https://r2.test", logWarn = {})
        val net = NzGroceryNetworkClient(
            client = client,
            freshChoiceR2 = r2,
            basktBaseUrl = "https://baskt.test",
            woolworthsBaseUrl = "https://ww.test"
        )

        val result = net.searchProducts(
            query = "avocado",
            preferredStores = mapOf(StoreChain.FRESH_CHOICE to "FreshChoice Nelson City")
        )

        val fcProducts = result.products.filter { it.chain == StoreChain.FRESH_CHOICE }
        assertEquals(1, fcProducts.size)
        assertEquals("R2 Hass Avocado", fcProducts.first().title)
        assertFalse(fcProducts.any { it.title == "Stale Baskt Avocado" })

        assertTrue(result.products.any { it.chain == StoreChain.PAKN_SAVE && it.title == "PAK'nSAVE Hass Avocado" })
        assertTrue(result.products.any { it.chain == StoreChain.NEW_WORLD && it.title == "New World Hass Avocado" })
        assertTrue(result.products.any { it.chain == StoreChain.WOOLWORTHS })

        val fcStatus = result.sourceStatus.first { it.chain == StoreChain.FRESH_CHOICE }
        assertTrue(fcStatus.succeeded)
        assertEquals(1, fcStatus.itemCount)
        assertEquals("FreshChoice R2 (1 items)", fcStatus.statusNote)
    }

    @Test
    fun unindexedBranchUsesBasktWhenAvailableAndFallsBackToR2WhenBasktFails() = runTest {
        // Case A: Unindexed branch + Baskt returns FreshChoice items -> Baskt FreshChoice used
        val basktUpClient = buildClient { url ->
            when {
                url.startsWith("https://r2.test/stores/index.json") -> 200 to r2IndexJson.toByteArray()
                url.startsWith("https://r2.test/stores/nelsoncity.json.gz") -> 200 to gzip(r2NelsonSnapshotJson)
                url.startsWith("https://baskt.test/api/v1/items/comparison") -> 200 to """{"items":[]}""".toByteArray()
                url.startsWith("https://baskt.test/api/v1/items") -> 200 to basktItemsJson.toByteArray()
                url.startsWith("https://ww.test/api/v1/products") -> 503 to ByteArray(0)
                else -> 404 to ByteArray(0)
            }
        }
        val netBasktUp = NzGroceryNetworkClient(
            client = basktUpClient,
            freshChoiceR2 = FreshChoiceR2DataSource(client = basktUpClient, baseUrl = "https://r2.test", logWarn = {}),
            basktBaseUrl = "https://baskt.test",
            woolworthsBaseUrl = "https://ww.test"
        )
        val resWithBaskt = netBasktUp.searchProducts(
            query = "avocado",
            preferredStores = mapOf(StoreChain.FRESH_CHOICE to "FreshChoice Merivale")
        )
        val fcFromBaskt = resWithBaskt.products.filter { it.chain == StoreChain.FRESH_CHOICE }
        assertEquals(1, fcFromBaskt.size)
        assertEquals("Stale Baskt Avocado", fcFromBaskt.first().title)

        // Case B: Unindexed branch + Baskt returns 503 -> falls back to R2's Nelson City snapshot
        val basktDownClient = buildClient { url ->
            when {
                url.startsWith("https://r2.test/stores/index.json") -> 200 to r2IndexJson.toByteArray()
                url.startsWith("https://r2.test/stores/nelsoncity.json.gz") -> 200 to gzip(r2NelsonSnapshotJson)
                url.startsWith("https://baskt.test/") -> 503 to ByteArray(0)
                url.startsWith("https://ww.test/api/v1/products") -> 200 to woolworthsJson.toByteArray()
                else -> 404 to ByteArray(0)
            }
        }
        val netBasktDown = NzGroceryNetworkClient(
            client = basktDownClient,
            freshChoiceR2 = FreshChoiceR2DataSource(client = basktDownClient, baseUrl = "https://r2.test", logWarn = {}),
            basktBaseUrl = "https://baskt.test",
            woolworthsBaseUrl = "https://ww.test"
        )
        val resBasktDown = netBasktDown.searchProducts(
            query = "avocado",
            preferredStores = mapOf(StoreChain.FRESH_CHOICE to "FreshChoice Merivale")
        )
        val fcFallback = resBasktDown.products.filter { it.chain == StoreChain.FRESH_CHOICE }
        assertEquals(1, fcFallback.size)
        assertEquals("R2 Hass Avocado", fcFallback.first().title)
        assertEquals("FreshChoice Nelson City", fcFallback.first().branchName)
        val fcStatus = resBasktDown.sourceStatus.first { it.chain == StoreChain.FRESH_CHOICE }
        assertTrue(fcStatus.succeeded)
        assertEquals("R2 snapshot (FreshChoice Nelson City: 1 items)", fcStatus.statusNote)
    }

    @Test
    fun r2FailureFallsBackToBasktFreshChoice() = runTest {
        val client = buildClient { url ->
            when {
                url.startsWith("https://r2.test/") -> 503 to ByteArray(0)
                url.startsWith("https://baskt.test/api/v1/items/comparison") -> 200 to """{"items":[]}""".toByteArray()
                url.startsWith("https://baskt.test/api/v1/items") -> 200 to basktItemsJson.toByteArray()
                url.startsWith("https://ww.test/") -> 503 to ByteArray(0)
                else -> 404 to ByteArray(0)
            }
        }
        val net = NzGroceryNetworkClient(
            client = client,
            freshChoiceR2 = FreshChoiceR2DataSource(client = client, baseUrl = "https://r2.test", logWarn = {}),
            basktBaseUrl = "https://baskt.test",
            woolworthsBaseUrl = "https://ww.test"
        )
        val result = net.searchProducts(
            query = "avocado",
            preferredStores = mapOf(StoreChain.FRESH_CHOICE to "FreshChoice Nelson City")
        )
        val fc = result.products.filter { it.chain == StoreChain.FRESH_CHOICE }
        assertEquals(1, fc.size)
        assertEquals("Stale Baskt Avocado", fc.first().title)
    }

    @Test
    fun fetchLocationsPrioritizesR2DeduplicatesAndPreservesOtherChains() = runTest {
        // Case 1: Both R2 and Baskt succeed; Nelson City shouldn't duplicate, R2 comes first
        val basktLocsJson = """
            {
              "locations": [
                { "id": "p1", "chain": "PAK'nSAVE", "name": "PAK'nSAVE Albany", "region": "Auckland" },
                { "id": "fc1", "chain": "FreshChoice", "name": "FreshChoice Nelson City", "region": "Nelson" },
                { "id": "fc2", "chain": "FreshChoice", "name": "FreshChoice Merivale", "region": "Christchurch" }
              ]
            }
        """.trimIndent()
        val bothUpClient = buildClient { url ->
            when {
                url.startsWith("https://r2.test/stores/index.json") -> 200 to r2IndexJson.toByteArray()
                url.startsWith("https://baskt.test/api/v1/locations") -> 200 to basktLocsJson.toByteArray()
                else -> 404 to ByteArray(0)
            }
        }
        val netBoth = NzGroceryNetworkClient(
            client = bothUpClient,
            freshChoiceR2 = FreshChoiceR2DataSource(client = bothUpClient, baseUrl = "https://r2.test", logWarn = {}),
            basktBaseUrl = "https://baskt.test",
            woolworthsBaseUrl = "https://ww.test"
        )
        val locsBoth = netBoth.fetchLocations()
        val fcLocsBoth = locsBoth.filter { it.chain == StoreChain.FRESH_CHOICE }
        assertEquals(2, fcLocsBoth.size)
        assertEquals("FreshChoice Nelson City", fcLocsBoth[0].name)
        assertEquals("R2 Live · 8,048 items", fcLocsBoth[0].region)
        assertEquals("FreshChoice Merivale", fcLocsBoth[1].name)
        assertTrue(locsBoth.any { it.chain == StoreChain.PAKN_SAVE && it.name == "PAK'nSAVE Albany" })

        // Case 2: Baskt returns 500 -> non-FreshChoice fallbacks preserved, R2 FreshChoice first & deduplicated
        val basktDownClient = buildClient { url ->
            when {
                url.startsWith("https://r2.test/stores/index.json") -> 200 to r2IndexJson.toByteArray()
                url.startsWith("https://baskt.test/api/v1/locations") -> 500 to ByteArray(0)
                else -> 404 to ByteArray(0)
            }
        }
        val netBasktDown = NzGroceryNetworkClient(
            client = basktDownClient,
            freshChoiceR2 = FreshChoiceR2DataSource(client = basktDownClient, baseUrl = "https://r2.test", logWarn = {}),
            basktBaseUrl = "https://baskt.test",
            woolworthsBaseUrl = "https://ww.test"
        )
        val locsDown = netBasktDown.fetchLocations()
        val fcLocsDown = locsDown.filter { it.chain == StoreChain.FRESH_CHOICE }
        assertEquals("FreshChoice Nelson City", fcLocsDown.first().name)
        assertEquals("R2 Live · 8,048 items", fcLocsDown.first().region)
        assertEquals(1, fcLocsDown.count { it.name == "FreshChoice Nelson City" })
        assertTrue(locsDown.any { it.chain == StoreChain.WOOLWORTHS })
        assertTrue(locsDown.any { it.chain == StoreChain.PAKN_SAVE })
        assertTrue(locsDown.any { it.chain == StoreChain.NEW_WORLD })
    }
}
