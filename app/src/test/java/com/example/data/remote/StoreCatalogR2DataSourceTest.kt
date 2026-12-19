package com.example.data.remote

import com.example.domain.model.CalculationMode
import com.example.domain.model.PriceUnitType
import com.example.domain.model.StoreChain
import com.example.domain.normalization.WeightNormalizationEngine
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.GZIPOutputStream

class StoreCatalogR2DataSourceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun gzip(text: String): ByteArray {
        return ByteArrayOutputStream().use { out ->
            GZIPOutputStream(out).use { gz -> gz.write(text.toByteArray(Charsets.UTF_8)) }
            out.toByteArray()
        }
    }

    private fun buildClient(handler: (String) -> Pair<Int, ByteArray>): OkHttpClient {
        val interceptor = Interceptor { chain ->
            val url = chain.request().url.toString()
            val (code, bodyBytes) = handler(url)
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code == 200) "OK" else "HTTP $code")
                .body(bytesOrEmpty(bodyBytes))
                .build()
        }
        return OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .build()
    }

    private fun bytesOrEmpty(bodyBytes: ByteArray) =
        bodyBytes.toResponseBody("application/json".toMediaType())

    private fun sampleIndexJson(
        updatedAt: String = "2026-12-18T21:55:03.371748Z",
        nelsonItemCount: Int = 8048
    ): String = """
        {
          "chain": "freshchoice",
          "updatedAt": "$updatedAt",
          "storeCount": 2,
          "stores": {
            "nelsoncity": {
              "chain": "freshchoice",
              "storeSlug": "nelsoncity",
              "branchName": "FreshChoice Nelson City",
              "updatedAt": "$updatedAt",
              "itemCount": $nelsonItemCount
            },
            "central-mall": {
              "chain": "freshchoice",
              "storeSlug": "central-mall",
              "branchName": "FreshChoice Central Mall",
              "updatedAt": "$updatedAt",
              "itemCount": 4200
            }
          }
        }
    """.trimIndent()

    private fun sampleSnapshotJson(
        slug: String = "nelsoncity",
        updatedAt: String = "2026-12-18T21:55:03.371748Z",
        avocadoPrice: Double = 2.49
    ): String = """
        {
          "chain": "freshchoice",
          "storeSlug": "$slug",
          "updatedAt": "$updatedAt",
          "itemCount": 8,
          "items": [
            {
              "id": "${slug}_avo1",
              "title": "Avocado Hass",
              "price": $avocadoPrice,
              "unitText": "each",
              "unitPriceText": "",
              "imageUrl": "https://cdn.example/avo.jpg",
              "searchTokens": ["avocado", "hass"]
            },
            {
              "id": "${slug}_bagel1",
              "title": "Abes Bagels Parmesan 4 Pack",
              "price": 4.2,
              "unitText": "each",
              "unitPriceText": "${'$'}1.17 per 100g",
              "imageUrl": "https://cdn.example/bagels.jpg",
              "searchTokens": ["abes", "bagels", "parmesan", "pack"]
            },
            {
              "id": "${slug}_cheese1",
              "title": "WW Cheese Everyday Cheddar 1kg",
              "price": 12.99,
              "unitText": "each",
              "unitPriceText": "${'$'}1.30 per 100g",
              "imageUrl": "",
              "searchTokens": ["ww", "cheese", "everyday", "cheddar", "1kg"]
            },
            {
              "id": "${slug}_banana_org",
              "title": "Bananas Organic",
              "price": 5.99,
              "unitText": "each",
              "unitPriceText": "${'$'}7.05 per kg",
              "imageUrl": "",
              "searchTokens": ["bananas", "organic"]
            },
            {
              "id": "${slug}_banana_loose",
              "title": "Bananas Loose Kg",
              "price": 4.49,
              "unitText": "per kg",
              "unitPriceText": "",
              "imageUrl": "",
              "searchTokens": ["bananas", "loose", "kg"]
            },
            {
              "id": "${slug}_onion",
              "title": "Onions Brown (\u200bApprox. 7 units per kg)",
              "price": 4.19,
              "unitText": "per kg",
              "unitPriceText": "",
              "imageUrl": "",
              "searchTokens": ["onions", "brown", "approx", "units", "per", "kg"]
            },
            {
              "id": "${slug}_tomato",
              "title": "Tomatoes Loose NZ",
              "price": 4.49,
              "unitText": "per kg",
              "unitPriceText": "",
              "imageUrl": "",
              "searchTokens": ["tomatoes", "loose", "nz"]
            },
            {
              "id": "${slug}_capsicum_pack",
              "title": "Capsicum Pre-Packed 500g",
              "price": 5.49,
              "unitText": "each",
              "unitPriceText": "${'$'}1.37 per unit",
              "imageUrl": "",
              "searchTokens": ["capsicum", "pre", "packed", "500g"]
            }
          ]
        }
    """.trimIndent()

    @Test
    fun parsesGzippedAndPlainJsonSnapshots() = runTest {
        val snapshotJson = sampleSnapshotJson()
        val gzippedClient = buildClient { url ->
            when {
                url.endsWith("/stores/freshchoice/index.json") -> 200 to sampleIndexJson().toByteArray()
                url.endsWith("/stores/freshchoice/nelsoncity.json.gz") -> 200 to gzip(snapshotJson)
                else -> 404 to ByteArray(0)
            }
        }
        val gzippedDs = StoreCatalogR2DataSource(
            chain = StoreChain.FRESH_CHOICE,
            client = gzippedClient,
            baseUrl = "https://r2.example",
            logWarn = {}
        )
        val gzResult = gzippedDs.searchProducts("avocado", "FreshChoice Nelson City")
        assertNull(gzResult.error)
        assertTrue(gzResult.exactBranchMatched)
        assertEquals("nelsoncity", gzResult.resolvedStoreSlug)
        assertEquals("FreshChoice Nelson City", gzResult.resolvedBranchName)
        assertEquals(1, gzResult.products.size)
        assertEquals(2.49, gzResult.products.first().rawPrice, 0.001)
        assertEquals("FreshChoice R2 (2026-12-18)", gzResult.products.first().observedAtText)

        // Plain UTF-8 JSON response (simulating OkHttp transparent gzip decompression)
        val plainClient = buildClient { url ->
            when {
                url.endsWith("/stores/freshchoice/index.json") -> 200 to sampleIndexJson().toByteArray()
                url.endsWith("/stores/freshchoice/nelsoncity.json.gz") -> 200 to snapshotJson.toByteArray()
                else -> 404 to ByteArray(0)
            }
        }
        val plainDs = StoreCatalogR2DataSource(
            chain = StoreChain.FRESH_CHOICE,
            client = plainClient,
            baseUrl = "https://r2.example",
            logWarn = {}
        )
        val plainResult = plainDs.searchProducts("avocado", "FreshChoice Nelson City")
        assertNull(plainResult.error)
        assertEquals(1, plainResult.products.size)
        assertEquals("Avocado Hass", plainResult.products.first().title)
    }

    @Test
    fun supportsPaknsaveAndNewWorldSchemasAndChainIsolatedDiskCache() = runTest {
        val rootCache = tempFolder.newFolder("catalog_r2")
        val pnsIndex = """
            {
              "chain": "paknsave",
              "updatedAt": "2026-12-19T08:22:51.095157Z",
              "storeCount": 1,
              "stores": {
                "albany": {
                  "chain": "paknsave",
                  "storeSlug": "albany",
                  "branchName": "PAK'nSAVE Albany",
                  "updatedAt": "2026-12-19T08:05:55.400653Z",
                  "itemCount": 13357
                }
              }
            }
        """.trimIndent()
        val pnsSnapshot = """
            {
              "chain": "paknsave",
              "storeSlug": "albany",
              "updatedAt": "2026-12-19T08:05:55.400653Z",
              "itemCount": 2,
              "items": [
                {
                  "id": "albany_5028110-EA-000",
                  "title": "Avocado ea",
                  "price": 1.49,
                  "unitText": "each",
                  "unitPriceText": "${'$'}1.49/ea",
                  "searchTokens": ["avocado", "ea"]
                },
                {
                  "id": "albany_cheese",
                  "title": "Mainland Cheese Block",
                  "price": 9.98,
                  "unitText": "each",
                  "unitPriceText": "${'$'}19.96/1kg",
                  "searchTokens": ["mainland", "cheese", "block"]
                }
              ]
            }
        """.trimIndent()

        val nwIndex = """
            {
              "chain": "newworld",
              "updatedAt": "2026-12-19T07:11:58.406101Z",
              "storeCount": 1,
              "stores": {
                "albany": {
                  "chain": "newworld",
                  "storeSlug": "albany",
                  "branchName": "New World Albany",
                  "updatedAt": "2026-12-19T06:26:01.194628Z",
                  "itemCount": 15140
                }
              }
            }
        """.trimIndent()
        val nwSnapshot = """
            {
              "chain": "newworld",
              "storeSlug": "albany",
              "updatedAt": "2026-12-19T06:26:01.194628Z",
              "itemCount": 1,
              "items": [
                {
                  "id": "albany_5028110-EA-000",
                  "title": "Avocado ea",
                  "price": 1.79,
                  "unitText": "each",
                  "unitPriceText": "",
                  "searchTokens": ["avocado", "ea"]
                }
              ]
            }
        """.trimIndent()

        val client = buildClient { url ->
            when {
                url.endsWith("/stores/paknsave/index.json") -> 200 to pnsIndex.toByteArray()
                url.endsWith("/stores/paknsave/albany.json.gz") -> 200 to gzip(pnsSnapshot)
                url.endsWith("/stores/newworld/index.json") -> 200 to nwIndex.toByteArray()
                url.endsWith("/stores/newworld/albany.json.gz") -> 200 to gzip(nwSnapshot)
                else -> 404 to ByteArray(0)
            }
        }

        val pnsDs = StoreCatalogR2DataSource(
            chain = StoreChain.PAKN_SAVE,
            client = client,
            baseUrl = "https://r2.example",
            cacheDir = File(rootCache, "paknsave"),
            logWarn = {}
        )
        val nwDs = StoreCatalogR2DataSource(
            chain = StoreChain.NEW_WORLD,
            client = client,
            baseUrl = "https://r2.example",
            cacheDir = File(rootCache, "newworld"),
            logWarn = {}
        )

        val pnsAvo = pnsDs.searchProducts("avocado", "PAK'nSAVE Albany")
        assertNull(pnsAvo.error)
        assertTrue(pnsAvo.exactBranchMatched)
        assertEquals(1.49, pnsAvo.products.single().rawPrice, 0.001)
        assertEquals(StoreChain.PAKN_SAVE, pnsAvo.products.single().chain)
        assertEquals("PAK'nSAVE R2 (2026-12-19)", pnsAvo.products.single().observedAtText)
        assertTrue(pnsAvo.products.single().id.startsWith("pns_"))

        val pnsCheese = pnsDs.searchProducts("cheese", "PAK'nSAVE Albany").products.single()
        assertEquals(500.0, pnsCheese.parsedGramsFromLabel!!, 0.01)

        val nwAvo = nwDs.searchProducts("avocado", "New World Albany")
        assertNull(nwAvo.error)
        assertTrue(nwAvo.exactBranchMatched)
        assertEquals(1.79, nwAvo.products.single().rawPrice, 0.001)
        assertEquals(StoreChain.NEW_WORLD, nwAvo.products.single().chain)
        assertEquals("New World R2 (2026-12-19)", nwAvo.products.single().observedAtText)
        assertTrue(nwAvo.products.single().id.startsWith("nw_"))

        // Re-check disk cache isolation: PAK'nSAVE price remains 1.49 and New World remains 1.79 on fresh instances
        val offlineClient = buildClient { _ -> 503 to ByteArray(0) }
        val pnsCached = StoreCatalogR2DataSource(
            chain = StoreChain.PAKN_SAVE,
            client = offlineClient,
            baseUrl = "https://r2.example",
            cacheDir = File(rootCache, "paknsave"),
            logWarn = {}
        )
        val nwCached = StoreCatalogR2DataSource(
            chain = StoreChain.NEW_WORLD,
            client = offlineClient,
            baseUrl = "https://r2.example",
            cacheDir = File(rootCache, "newworld"),
            logWarn = {}
        )
        assertEquals(1.49, pnsCached.searchProducts("avocado", "PAK'nSAVE Albany").products.single().rawPrice, 0.001)
        assertEquals(1.79, nwCached.searchProducts("avocado", "New World Albany").products.single().rawPrice, 0.001)
    }

    @Test
    fun memoryAndDiskCachesAvoidRedundantNetworkCallsAndInvalidateOnUpdatedAt() = runTest {
        val cacheDir = tempFolder.newFolder("r2_cache")
        var currentNow = 1_000_000L
        var indexVersion = "2026-12-18T21:55:03.371748Z"
        var avocadoPrice = 2.49
        val requestedUrls = mutableListOf<String>()

        val client = buildClient { url ->
            requestedUrls.add(url)
            when {
                url.endsWith("/stores/freshchoice/index.json") ->
                    200 to sampleIndexJson(updatedAt = indexVersion).toByteArray()
                url.endsWith("/stores/freshchoice/nelsoncity.json.gz") ->
                    200 to gzip(sampleSnapshotJson(updatedAt = indexVersion, avocadoPrice = avocadoPrice))
                else -> 404 to ByteArray(0)
            }
        }

        val ds1 = StoreCatalogR2DataSource(
            chain = StoreChain.FRESH_CHOICE,
            client = client,
            baseUrl = "https://r2.example",
            cacheDir = cacheDir,
            indexTtlMs = 60_000L,
            nowMs = { currentNow },
            logWarn = {}
        )

        val r1 = ds1.searchProducts("avocado", "FreshChoice Nelson City")
        assertEquals(2.49, r1.products.first().rawPrice, 0.001)
        assertEquals(2, requestedUrls.size) // index + snapshot

        // Second search within TTL -> 0 network calls (both index and snapshot hit memory)
        val r2 = ds1.searchProducts("bananas", "FreshChoice Nelson City")
        assertEquals(2, r2.products.size)
        assertEquals(2, requestedUrls.size)

        // New instance with empty memory cache, same updatedAt -> reads index (1 call) and loads snapshot from disk
        val ds2 = StoreCatalogR2DataSource(
            chain = StoreChain.FRESH_CHOICE,
            client = client,
            baseUrl = "https://r2.example",
            cacheDir = cacheDir,
            indexTtlMs = 60_000L,
            nowMs = { currentNow },
            logWarn = {}
        )
        val r3 = ds2.searchProducts("avocado", "FreshChoice Nelson City")
        assertEquals(2.49, r3.products.first().rawPrice, 0.001)
        assertEquals(3, requestedUrls.size) // only index.json fetched; snapshot served from disk

        // Advance time past TTL and bump updatedAt -> fetches updated index + new snapshot
        currentNow += 120_000L
        indexVersion = "2026-12-19T02:00:00.000000Z"
        avocadoPrice = 1.99
        val r4 = ds2.searchProducts("avocado", "FreshChoice Nelson City")
        assertEquals(1.99, r4.products.first().rawPrice, 0.001)
        assertEquals(5, requestedUrls.size)
        assertTrue(requestedUrls.last().endsWith("/stores/freshchoice/nelsoncity.json.gz"))
    }

    @Test
    fun offlineFallbackUsesStaleDiskCacheOnHttp503AndIOException() = runTest {
        val cacheDir = tempFolder.newFolder("r2_offline_cache")
        var failMode: String? = null

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                when (failMode) {
                    "io" -> throw IOException("No internet connection")
                    "503" -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(503)
                        .message("Service Unavailable")
                        .body(ByteArray(0).toResponseBody("application/json".toMediaType()))
                        .build()
                    else -> {
                        val bytes = when {
                            url.endsWith("/stores/freshchoice/index.json") -> sampleIndexJson().toByteArray()
                            url.endsWith("/stores/freshchoice/nelsoncity.json.gz") -> gzip(sampleSnapshotJson())
                            else -> ByteArray(0)
                        }
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(bytes.toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                }
            }
            .build()

        // Warm disk cache
        val warmer = StoreCatalogR2DataSource(
            chain = StoreChain.FRESH_CHOICE,
            client = client,
            baseUrl = "https://r2.example",
            cacheDir = cacheDir,
            logWarn = {}
        )
        val warmResult = warmer.searchProducts("avocado", "FreshChoice Nelson City")
        assertNull(warmResult.error)
        assertEquals(1, warmResult.products.size)

        // New instance while offline (503)
        failMode = "503"
        val offline503 = StoreCatalogR2DataSource(
            chain = StoreChain.FRESH_CHOICE,
            client = client,
            baseUrl = "https://r2.example",
            cacheDir = cacheDir,
            logWarn = {}
        )
        val res503 = offline503.searchProducts("avocado", "FreshChoice Nelson City")
        assertNull(res503.error)
        assertEquals(1, res503.products.size)

        // New instance while offline (IOException)
        failMode = "io"
        val offlineIo = StoreCatalogR2DataSource(
            chain = StoreChain.FRESH_CHOICE,
            client = client,
            baseUrl = "https://r2.example",
            cacheDir = cacheDir,
            logWarn = {}
        )
        val resIo = offlineIo.searchProducts("avocado", "FreshChoice Nelson City")
        assertNull(resIo.error)
        assertEquals(1, resIo.products.size)
    }

    @Test
    fun resolveStoreEntryHandlesNameSlugPunctuationAndChainPrefixNormalization() = runTest {
        assertEquals("albany", StoreCatalogR2DataSource.normalizeStoreKey("PAK'nSAVE Albany", StoreChain.PAKN_SAVE))
        assertEquals("albany", StoreCatalogR2DataSource.normalizeStoreKey("Pak n Save Albany", StoreChain.PAKN_SAVE))
        assertEquals("metrowillisst", StoreCatalogR2DataSource.normalizeStoreKey("New World Metro Willis St", StoreChain.NEW_WORLD))
        assertEquals("aucklandcity", StoreCatalogR2DataSource.normalizeStoreKey("Woolworths Auckland City", StoreChain.WOOLWORTHS))
        assertEquals("nelsoncity", StoreCatalogR2DataSource.normalizeStoreKey("FreshChoice Nelson City", StoreChain.FRESH_CHOICE))

        val client = buildClient { url ->
            when {
                url.endsWith("/stores/freshchoice/index.json") -> 200 to sampleIndexJson().toByteArray()
                url.endsWith("/stores/freshchoice/nelsoncity.json.gz") -> 200 to gzip(sampleSnapshotJson("nelsoncity"))
                url.endsWith("/stores/freshchoice/central-mall.json.gz") -> 200 to gzip(sampleSnapshotJson("central-mall"))
                else -> 404 to ByteArray(0)
            }
        }
        val ds = StoreCatalogR2DataSource(
            chain = StoreChain.FRESH_CHOICE,
            client = client,
            baseUrl = "https://r2.example",
            logWarn = {}
        )

        // Exact branch name
        val byName = ds.searchProducts("avocado", "FreshChoice Nelson City")
        assertTrue(byName.exactBranchMatched)
        assertEquals("nelsoncity", byName.resolvedStoreSlug)

        // Slug match
        val bySlug = ds.searchProducts("avocado", "central-mall")
        assertTrue(bySlug.exactBranchMatched)
        assertEquals("central-mall", bySlug.resolvedStoreSlug)
        assertEquals("FreshChoice Central Mall", bySlug.resolvedBranchName)

        // Punctuation/spacing normalization
        val byNormalized = ds.searchProducts("avocado", "FreshChoice Central Mall")
        assertTrue(byNormalized.exactBranchMatched)
        assertEquals("central-mall", byNormalized.resolvedStoreSlug)

        val byShortPunct = ds.searchProducts("avocado", "central mall")
        assertTrue(byShortPunct.exactBranchMatched)
        assertEquals("central-mall", byShortPunct.resolvedStoreSlug)

        // Unindexed store falls back to nelsoncity with exactBranchMatched = false
        val unindexed = ds.searchProducts("avocado", "FreshChoice Merivale")
        assertFalse(unindexed.exactBranchMatched)
        assertEquals("nelsoncity", unindexed.resolvedStoreSlug)
        assertEquals("FreshChoice Nelson City", unindexed.resolvedBranchName)
        assertEquals(1, unindexed.products.size)
    }

    @Test
    fun searchMatchesPluralsPrefixesMultiWordAndRanksWithCap() = runTest {
        val manyItems = (1..35).joinToString(",") { idx ->
            """
            {
              "id": "nelsoncity_apple_$idx",
              "title": "Apple Variety Extra Long Name $idx",
              "price": ${2.0 + idx * 0.1},
              "unitText": "per kg",
              "unitPriceText": "",
              "searchTokens": ["apple", "variety", "extra", "long", "name", "$idx"]
            }
            """.trimIndent()
        }
        val exactItem = """
            {
              "id": "nelsoncity_apple_exact",
              "title": "Apple",
              "price": 3.50,
              "unitText": "per kg",
              "unitPriceText": "",
              "searchTokens": ["apple"]
            }
        """.trimIndent()
        val snapshotWithMany = """
            {
              "storeSlug": "nelsoncity",
              "updatedAt": "2026-12-18T21:55:03.371748Z",
              "itemCount": 39,
              "items": [
                $manyItems,
                $exactItem,
                {
                  "id": "nelsoncity_banana1",
                  "title": "Banana Single",
                  "price": 3.99,
                  "unitText": "per kg",
                  "unitPriceText": "",
                  "searchTokens": ["banana", "single"]
                },
                {
                  "id": "nelsoncity_tomato1",
                  "title": "Tomato Vine",
                  "price": 6.49,
                  "unitText": "per kg",
                  "unitPriceText": "",
                  "searchTokens": ["tomato", "vine"]
                },
                {
                  "id": "nelsoncity_cheddar",
                  "title": "Mainland Cheddar Tasty Cheese 500g",
                  "price": 8.99,
                  "unitText": "each",
                  "unitPriceText": "${'$'}1.80 per 100g",
                  "searchTokens": ["mainland", "cheddar", "tasty", "cheese", "500g"]
                }
              ]
            }
        """.trimIndent()

        val client = buildClient { url ->
            when {
                url.endsWith("/stores/freshchoice/index.json") -> 200 to sampleIndexJson().toByteArray()
                url.endsWith("/stores/freshchoice/nelsoncity.json.gz") -> 200 to gzip(snapshotWithMany)
                else -> 404 to ByteArray(0)
            }
        }
        val ds = StoreCatalogR2DataSource(
            chain = StoreChain.FRESH_CHOICE,
            client = client,
            baseUrl = "https://r2.example",
            logWarn = {}
        )

        // Plural "bananas" matches "banana"
        val bananaRes = ds.searchProducts("bananas", "nelsoncity")
        assertEquals(1, bananaRes.products.size)
        assertEquals("Banana Single", bananaRes.products.first().title)

        // Plural -es "tomatoes" matches "tomato"
        val tomatoRes = ds.searchProducts("tomatoes", "nelsoncity")
        assertEquals(1, tomatoRes.products.size)
        assertEquals("Tomato Vine", tomatoRes.products.first().title)

        // Multi-word out-of-order match
        val cheeseRes = ds.searchProducts("cheddar cheese", "nelsoncity")
        assertEquals(1, cheeseRes.products.size)
        assertEquals("Mainland Cheddar Tasty Cheese 500g", cheeseRes.products.first().title)

        // Cap at MAX_SEARCH_RESULTS (25) and exact title ranks first
        val applesRes = ds.searchProducts("apple", "nelsoncity")
        assertEquals(StoreCatalogR2DataSource.MAX_SEARCH_RESULTS, applesRes.products.size)
        assertEquals("Apple", applesRes.products.first().title)
    }

    @Test
    fun unitPriceDerivationAndNormalizationRespectsTitleWeightAndZeroWidthChars() = runTest {
        assertEquals(
            359.0,
            StoreCatalogR2DataSource.deriveGramsFromUnitPrice(4.2, "$1.17 per 100g")!!,
            0.01
        )
        assertEquals(
            849.6,
            StoreCatalogR2DataSource.deriveGramsFromUnitPrice(5.99, "$7.05 per kg")!!,
            0.01
        )
        assertEquals(
            500.0,
            StoreCatalogR2DataSource.deriveGramsFromUnitPrice(9.98, "$19.96/1kg")!!,
            0.01
        )
        assertEquals(
            50.0,
            StoreCatalogR2DataSource.deriveGramsFromUnitPrice(3.89, "$7.78/100g")!!,
            0.01
        )
        assertEquals(
            1000.0,
            StoreCatalogR2DataSource.deriveGramsFromUnitPrice(3.99, "$3.99/1L")!!,
            0.01
        )
        assertEquals(
            440.5,
            StoreCatalogR2DataSource.deriveGramsFromUnitPrice(10.0, "$2.27 per 100ml")!!,
            0.01
        )
        assertEquals(
            2000.0,
            StoreCatalogR2DataSource.deriveGramsFromUnitPrice(5.0, "$2.50 per litre")!!,
            0.01
        )
        assertEquals(
            100.0,
            StoreCatalogR2DataSource.deriveGramsFromUnitPrice(1200.0, "$1,200.00 per 100g")!!,
            0.01
        )
        assertNull(StoreCatalogR2DataSource.deriveGramsFromUnitPrice(2.0, "$2.00 Each"))
        assertNull(StoreCatalogR2DataSource.deriveGramsFromUnitPrice(2.50, "$2.50/ea"))
        assertNull(StoreCatalogR2DataSource.deriveGramsFromUnitPrice(5.49, "$1.37 per unit"))
        assertNull(StoreCatalogR2DataSource.deriveGramsFromUnitPrice(4.0, "$0.02 per 100 sheets"))

        val client = buildClient { url ->
            when {
                url.endsWith("/stores/freshchoice/index.json") -> 200 to sampleIndexJson().toByteArray()
                url.endsWith("/stores/freshchoice/nelsoncity.json.gz") -> 200 to gzip(sampleSnapshotJson())
                else -> 404 to ByteArray(0)
            }
        }
        val ds = StoreCatalogR2DataSource(
            chain = StoreChain.FRESH_CHOICE,
            client = client,
            baseUrl = "https://r2.example",
            logWarn = {}
        )

        // Bagels 4 Pack has no weight in title -> derives ~359g from "$1.17 per 100g" & normalizes without estimator
        val bagels = ds.searchProducts("bagels", "nelsoncity").products.single()
        assertEquals(PriceUnitType.PER_PACK, bagels.unitType)
        assertEquals("each", bagels.rawSizeLabel)
        assertFalse(bagels.rawSizeLabel.contains("100g"))
        assertEquals(359.0, bagels.parsedGramsFromLabel!!, 0.01)
        val normBagels = WeightNormalizationEngine.normalize(bagels, null)
        assertNotNull(normBagels)
        assertEquals(CalculationMode.PARSED_LABEL_WEIGHT, normBagels!!.calculationMode)
        assertEquals(359.0, normBagels.typicalGramsUsed!!, 0.01)
        assertEquals((4.2 / 359.0) * 1000.0, normBagels.midPricePerKg, 0.01)

        // Cheddar 1kg has explicit 1kg in title -> uses exact 1000g instead of rounded "$1.30 per 100g"
        val cheddar = ds.searchProducts("cheddar", "nelsoncity").products.single()
        assertNull(cheddar.parsedGramsFromLabel)
        assertEquals("each", cheddar.rawSizeLabel)
        val normCheddar = WeightNormalizationEngine.normalize(cheddar, null)!!
        assertEquals(CalculationMode.PARSED_LABEL_WEIGHT, normCheddar.calculationMode)
        assertEquals(1000.0, normCheddar.typicalGramsUsed!!, 0.01)
        assertEquals(12.99, normCheddar.midPricePerKg, 0.001)

        // Capsicum Pre-Packed 500g with "$1.37 per unit" ignores "per unit" and parses 500g from title
        val capsicum = ds.searchProducts("capsicum", "nelsoncity").products.single()
        assertNull(capsicum.parsedGramsFromLabel)
        val normCapsicum = WeightNormalizationEngine.normalize(capsicum, null)!!
        assertEquals(500.0, normCapsicum.typicalGramsUsed!!, 0.01)
        assertEquals(10.98, normCapsicum.midPricePerKg, 0.01)

        // Zero-width space (\u200B) is stripped from titles
        val onion = ds.searchProducts("onions", "nelsoncity").products.single()
        assertFalse(onion.title.contains('\u200B'))
        assertEquals("Onions Brown (Approx. 7 units per kg)", onion.title)
        assertEquals(PriceUnitType.PER_KG, onion.unitType)

        // Avocado Hass has no explicit weight and no unitPriceText -> stays null so weight estimator runs
        val avocado = ds.searchProducts("avocado", "nelsoncity").products.single()
        assertNull(avocado.parsedGramsFromLabel)
        assertNull(WeightNormalizationEngine.extractExplicitGrams(avocado))
        assertNull(WeightNormalizationEngine.normalize(avocado, null))
    }

    @Test
    fun fetchStoreLocationsFormatsR2Metadata() = runTest {
        val client = buildClient { url ->
            when {
                url.endsWith("/stores/freshchoice/index.json") -> 200 to sampleIndexJson().toByteArray()
                else -> 404 to ByteArray(0)
            }
        }
        val ds = StoreCatalogR2DataSource(
            chain = StoreChain.FRESH_CHOICE,
            client = client,
            baseUrl = "https://r2.example",
            logWarn = {}
        )
        val locations = ds.fetchStoreLocations()
        assertEquals(2, locations.size)
        assertEquals("FreshChoice Central Mall", locations[0].name)
        assertEquals("R2 Live · 4,200 items", locations[0].region)
        assertEquals("FreshChoice Nelson City", locations[1].name)
        assertEquals("R2 Live · 8,048 items", locations[1].region)
        assertTrue(locations.all { it.chain == StoreChain.FRESH_CHOICE })
    }
}
