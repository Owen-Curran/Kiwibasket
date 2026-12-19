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

    private fun createR2Sources(client: OkHttpClient): Map<StoreChain, StoreCatalogR2DataSource> {
        return StoreChain.entries.associateWith { chain ->
            StoreCatalogR2DataSource(
                chain = chain,
                client = client,
                baseUrl = "https://r2.test",
                logWarn = {}
            )
        }
    }

    private fun indexJson(chainSlug: String, storeSlug: String, branchName: String, itemCount: Int) = """
        {
          "chain": "$chainSlug",
          "updatedAt": "2026-12-19T08:00:00.000000Z",
          "storeCount": 1,
          "stores": {
            "$storeSlug": {
              "chain": "$chainSlug",
              "storeSlug": "$storeSlug",
              "branchName": "$branchName",
              "updatedAt": "2026-12-19T08:00:00.000000Z",
              "itemCount": $itemCount
            }
          }
        }
    """.trimIndent()

    private fun snapshotJson(chainSlug: String, storeSlug: String, id: String, title: String, price: Double) = """
        {
          "chain": "$chainSlug",
          "storeSlug": "$storeSlug",
          "updatedAt": "2026-12-19T08:00:00.000000Z",
          "itemCount": 1,
          "items": [
            {
              "id": "$id",
              "title": "$title",
              "price": $price,
              "unitText": "each",
              "unitPriceText": "",
              "searchTokens": ["hass", "avocado"]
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
              "name": "Stale Baskt PNS Avocado",
              "chain": "PAK'nSAVE",
              "price": 8.99,
              "unit": "ea",
              "size": "ea"
            },
            {
              "name": "Stale Baskt NW Avocado",
              "chain": "New World",
              "price": 8.49,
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
    fun allThreeR2ChainsWorkWhenBasktAndWoolworthsFail() = runTest {
        val client = buildClient { url ->
            when {
                url == "https://r2.test/stores/freshchoice/index.json" ->
                    200 to indexJson("freshchoice", "nelsoncity", "FreshChoice Nelson City", 8048).toByteArray()
                url == "https://r2.test/stores/freshchoice/nelsoncity.json.gz" ->
                    200 to gzip(snapshotJson("freshchoice", "nelsoncity", "fc_avo", "R2 FC Hass Avocado", 2.49))
                url == "https://r2.test/stores/paknsave/index.json" ->
                    200 to indexJson("paknsave", "albany", "PAK'nSAVE Albany", 13357).toByteArray()
                url == "https://r2.test/stores/paknsave/albany.json.gz" ->
                    200 to gzip(snapshotJson("paknsave", "albany", "pns_avo", "R2 PNS Hass Avocado", 1.49))
                url == "https://r2.test/stores/newworld/index.json" ->
                    200 to indexJson("newworld", "albany", "New World Albany", 15140).toByteArray()
                url == "https://r2.test/stores/newworld/albany.json.gz" ->
                    200 to gzip(snapshotJson("newworld", "albany", "nw_avo", "R2 NW Hass Avocado", 1.79))
                url == "https://r2.test/stores/woolworths/index.json" ->
                    404 to ByteArray(0)
                url.startsWith("https://baskt.test/") ->
                    503 to ByteArray(0)
                url.startsWith("https://ww.test/") ->
                    503 to ByteArray(0)
                else -> 404 to ByteArray(0)
            }
        }
        val net = NzGroceryNetworkClient(
            client = client,
            r2Sources = createR2Sources(client),
            basktBaseUrl = "https://baskt.test",
            woolworthsBaseUrl = "https://ww.test"
        )

        val result = net.searchProducts(
            query = "avocado",
            preferredStores = mapOf(
                StoreChain.FRESH_CHOICE to "FreshChoice Nelson City",
                StoreChain.PAKN_SAVE to "PAK'nSAVE Albany",
                StoreChain.NEW_WORLD to "New World Albany",
                StoreChain.WOOLWORTHS to "Woolworths Auckland City"
            )
        )

        assertEquals(1.49, result.products.first { it.chain == StoreChain.PAKN_SAVE }.rawPrice, 0.001)
        assertEquals(1.79, result.products.first { it.chain == StoreChain.NEW_WORLD }.rawPrice, 0.001)
        assertEquals(2.49, result.products.first { it.chain == StoreChain.FRESH_CHOICE }.rawPrice, 0.001)
        assertTrue(result.products.none { it.chain == StoreChain.WOOLWORTHS })

        val fcStatus = result.sourceStatus.first { it.chain == StoreChain.FRESH_CHOICE }
        val pnsStatus = result.sourceStatus.first { it.chain == StoreChain.PAKN_SAVE }
        val nwStatus = result.sourceStatus.first { it.chain == StoreChain.NEW_WORLD }
        val wwStatus = result.sourceStatus.first { it.chain == StoreChain.WOOLWORTHS }

        assertTrue(fcStatus.succeeded)
        assertEquals("FreshChoice R2 (1 items)", fcStatus.statusNote)
        assertTrue(pnsStatus.succeeded)
        assertEquals("PAK'nSAVE R2 (1 items)", pnsStatus.statusNote)
        assertTrue(nwStatus.succeeded)
        assertEquals("New World R2 (1 items)", nwStatus.statusNote)
        assertFalse(wwStatus.succeeded)
        assertEquals(0, wwStatus.itemCount)
    }

    @Test
    fun exactR2BranchExcludesStaleBasktWhileUsingOtherAvailableFeeds() = runTest {
        val client = buildClient { url ->
            when {
                url == "https://r2.test/stores/freshchoice/index.json" ->
                    200 to indexJson("freshchoice", "nelsoncity", "FreshChoice Nelson City", 8048).toByteArray()
                url == "https://r2.test/stores/freshchoice/nelsoncity.json.gz" ->
                    200 to gzip(snapshotJson("freshchoice", "nelsoncity", "fc_avo", "R2 Hass Avocado", 2.49))
                url.startsWith("https://r2.test/") ->
                    404 to ByteArray(0)
                url.startsWith("https://baskt.test/api/v1/items") ->
                    200 to basktItemsJson.toByteArray()
                url.startsWith("https://ww.test/api/v1/products") ->
                    200 to woolworthsJson.toByteArray()
                else -> 404 to ByteArray(0)
            }
        }
        val net = NzGroceryNetworkClient(
            client = client,
            r2Sources = createR2Sources(client),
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

        assertTrue(result.products.any { it.chain == StoreChain.PAKN_SAVE && it.title == "Stale Baskt PNS Avocado" })
        assertTrue(result.products.any { it.chain == StoreChain.NEW_WORLD && it.title == "Stale Baskt NW Avocado" })
        assertTrue(result.products.any { it.chain == StoreChain.WOOLWORTHS })
    }

    @Test
    fun unindexedBranchUsesBasktWhenAvailableAndFallsBackToR2WhenBasktFails() = runTest {
        val basktUpClient = buildClient { url ->
            when {
                url == "https://r2.test/stores/freshchoice/index.json" ->
                    200 to indexJson("freshchoice", "nelsoncity", "FreshChoice Nelson City", 8048).toByteArray()
                url == "https://r2.test/stores/freshchoice/nelsoncity.json.gz" ->
                    200 to gzip(snapshotJson("freshchoice", "nelsoncity", "fc_avo", "R2 Hass Avocado", 2.49))
                url.startsWith("https://r2.test/") -> 404 to ByteArray(0)
                url.startsWith("https://baskt.test/api/v1/items") -> 200 to basktItemsJson.toByteArray()
                url.startsWith("https://ww.test/api/v1/products") -> 503 to ByteArray(0)
                else -> 404 to ByteArray(0)
            }
        }
        val netBasktUp = NzGroceryNetworkClient(
            client = basktUpClient,
            r2Sources = createR2Sources(basktUpClient),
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

        val basktDownClient = buildClient { url ->
            when {
                url == "https://r2.test/stores/freshchoice/index.json" ->
                    200 to indexJson("freshchoice", "nelsoncity", "FreshChoice Nelson City", 8048).toByteArray()
                url == "https://r2.test/stores/freshchoice/nelsoncity.json.gz" ->
                    200 to gzip(snapshotJson("freshchoice", "nelsoncity", "fc_avo", "R2 Hass Avocado", 2.49))
                url.startsWith("https://r2.test/") -> 404 to ByteArray(0)
                url.startsWith("https://baskt.test/") -> 503 to ByteArray(0)
                url.startsWith("https://ww.test/api/v1/products") -> 200 to woolworthsJson.toByteArray()
                else -> 404 to ByteArray(0)
            }
        }
        val netBasktDown = NzGroceryNetworkClient(
            client = basktDownClient,
            r2Sources = createR2Sources(basktDownClient),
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
                url.startsWith("https://baskt.test/api/v1/items") -> 200 to basktItemsJson.toByteArray()
                url.startsWith("https://ww.test/") -> 503 to ByteArray(0)
                else -> 404 to ByteArray(0)
            }
        }
        val net = NzGroceryNetworkClient(
            client = client,
            r2Sources = createR2Sources(client),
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
    fun fetchLocationsPrioritizesR2PerChainDeduplicatesAndPreservesFallback() = runTest {
        val basktLocsJson = """
            {
              "locations": [
                { "id": "p1", "chain": "PAK'nSAVE", "name": "PAK'nSAVE Albany", "region": "Auckland" },
                { "id": "p2", "chain": "PAK'nSAVE", "name": "PAK'nSAVE Kilbirnie", "region": "Wellington" },
                { "id": "fc1", "chain": "FreshChoice", "name": "FreshChoice Nelson City", "region": "Nelson" },
                { "id": "fc2", "chain": "FreshChoice", "name": "FreshChoice Merivale", "region": "Christchurch" }
              ]
            }
        """.trimIndent()
        val bothUpClient = buildClient { url ->
            when {
                url == "https://r2.test/stores/freshchoice/index.json" ->
                    200 to indexJson("freshchoice", "nelsoncity", "FreshChoice Nelson City", 8048).toByteArray()
                url == "https://r2.test/stores/paknsave/index.json" ->
                    200 to indexJson("paknsave", "albany", "PAK'nSAVE Albany", 13357).toByteArray()
                url == "https://r2.test/stores/newworld/index.json" ->
                    200 to indexJson("newworld", "albany", "New World Albany", 15140).toByteArray()
                url.startsWith("https://baskt.test/api/v1/locations") -> 200 to basktLocsJson.toByteArray()
                else -> 404 to ByteArray(0)
            }
        }
        val netBoth = NzGroceryNetworkClient(
            client = bothUpClient,
            r2Sources = createR2Sources(bothUpClient),
            basktBaseUrl = "https://baskt.test",
            woolworthsBaseUrl = "https://ww.test"
        )
        val locsBoth = netBoth.fetchLocations()
        val fcLocsBoth = locsBoth.filter { it.chain == StoreChain.FRESH_CHOICE }
        assertEquals(2, fcLocsBoth.size)
        assertEquals("FreshChoice Nelson City", fcLocsBoth[0].name)
        assertEquals("R2 Live · 8,048 items", fcLocsBoth[0].region)
        assertEquals("FreshChoice Merivale", fcLocsBoth[1].name)

        val pnsLocsBoth = locsBoth.filter { it.chain == StoreChain.PAKN_SAVE }
        assertEquals(2, pnsLocsBoth.size)
        assertEquals("PAK'nSAVE Albany", pnsLocsBoth[0].name)
        assertEquals("R2 Live · 13,357 items", pnsLocsBoth[0].region)
        assertEquals("PAK'nSAVE Kilbirnie", pnsLocsBoth[1].name)

        val nwLocsBoth = locsBoth.filter { it.chain == StoreChain.NEW_WORLD }
        assertEquals(1, nwLocsBoth.size)
        assertEquals("New World Albany", nwLocsBoth[0].name)
        assertEquals("R2 Live · 15,140 items", nwLocsBoth[0].region)

        // Woolworths has no R2 or Baskt locations -> falls back to defaultFallbackLocations()
        val wwLocsBoth = locsBoth.filter { it.chain == StoreChain.WOOLWORTHS }
        assertTrue(wwLocsBoth.any { it.name == "Woolworths Auckland City" })

        // Baskt returns 500 -> R2 chains keep live stores, Woolworths gets fallback
        val basktDownClient = buildClient { url ->
            when {
                url == "https://r2.test/stores/freshchoice/index.json" ->
                    200 to indexJson("freshchoice", "nelsoncity", "FreshChoice Nelson City", 8048).toByteArray()
                url == "https://r2.test/stores/paknsave/index.json" ->
                    200 to indexJson("paknsave", "albany", "PAK'nSAVE Albany", 13357).toByteArray()
                url == "https://r2.test/stores/newworld/index.json" ->
                    200 to indexJson("newworld", "albany", "New World Albany", 15140).toByteArray()
                url.startsWith("https://baskt.test/api/v1/locations") -> 500 to ByteArray(0)
                else -> 404 to ByteArray(0)
            }
        }
        val netBasktDown = NzGroceryNetworkClient(
            client = basktDownClient,
            r2Sources = createR2Sources(basktDownClient),
            basktBaseUrl = "https://baskt.test",
            woolworthsBaseUrl = "https://ww.test"
        )
        val locsDown = netBasktDown.fetchLocations()
        assertEquals(1, locsDown.count { it.chain == StoreChain.FRESH_CHOICE && it.name == "FreshChoice Nelson City" })
        assertEquals(1, locsDown.count { it.chain == StoreChain.PAKN_SAVE && it.name == "PAK'nSAVE Albany" })
        assertEquals(1, locsDown.count { it.chain == StoreChain.NEW_WORLD && it.name == "New World Albany" })
        assertTrue(locsDown.any { it.chain == StoreChain.WOOLWORTHS })
    }
}
