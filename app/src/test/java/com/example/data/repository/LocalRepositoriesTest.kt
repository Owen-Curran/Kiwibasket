package com.example.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.BasketOfferMapDto
import com.example.data.local.KiwiBasketDatabase
import com.example.domain.model.DisplayUnit
import com.example.domain.model.PriceUnitType
import com.example.domain.model.StoreChain
import com.example.domain.model.StoreProduct
import com.example.domain.model.TargetQuantityMode
import com.example.domain.model.WeightConfidence
import com.example.domain.model.WeightSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocalRepositoriesTest {

    private lateinit var db: KiwiBasketDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, KiwiBasketDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun userProfileRepository_initializesAndUpdatesPreferences() = runBlocking {
        val repo = UserProfileRepository(db.userProfileDao())

        repo.ensureProfileInitialized()
        val initial = repo.observeProfile().first()
        assertNotNull(initial)
        assertEquals("PER_KG", initial?.defaultUnit)
        assertEquals(StoreChain.WOOLWORTHS.defaultBranch, initial?.preferredWoolworthsStore)

        repo.updateDefaultUnit(DisplayUnit.PER_100G)
        repo.updateStorePreference(StoreChain.PAKN_SAVE, "PAK'nSAVE Moorhouse")

        val updated = repo.observeProfile().first()
        assertEquals("PER_100G", updated?.defaultUnit)
        assertEquals("PAK'nSAVE Moorhouse", updated?.preferredPaknsaveStore)
    }

    @Test
    fun basketRepository_persistsOffersRoundTripAndCascadesDelete() = runBlocking {
        val repo = BasketRepository(db.basketDao())

        val basketId = repo.createBasket("Weekly Shop")
        val offer = BasketOfferMapDto(
            chain = StoreChain.FRESH_CHOICE.name,
            branchName = "FreshChoice Nelson City",
            sku = "sku_avo",
            title = "Hass Avocado",
            rawPrice = 2.49,
            unitType = PriceUnitType.PER_PIECE.name,
            rawSizeLabel = "ea",
            calculationMode = "AI_ESTIMATED_RANGE",
            minPricePerKg = 10.83,
            midPricePerKg = 13.46,
            maxPricePerKg = 16.60,
            minGramsUsed = 150.0,
            typicalGramsUsed = 185.0,
            maxGramsUsed = 230.0,
            productFingerprint = "fp_test"
        )

        val itemId = repo.addBasketItem(
            basketId = basketId,
            queryName = "Hass Avocado",
            targetMode = TargetQuantityMode.BY_PIECES,
            targetQuantity = 4.0,
            offers = listOf(offer)
        )

        val itemsAfterAdd = repo.observeBasketItems(basketId).first()
        assertEquals(1, itemsAfterAdd.size)
        assertEquals("Hass Avocado", itemsAfterAdd.first().queryName)
        assertEquals(1, itemsAfterAdd.first().offers.size)
        assertEquals(2.49, itemsAfterAdd.first().offers.first().rawPrice, 0.001)
        assertEquals("fp_test", itemsAfterAdd.first().offers.first().productFingerprint)

        repo.toggleBasketItemChecked(basketId, itemId, true)
        repo.updateBasketItemQuantity(basketId, itemId, TargetQuantityMode.BY_WEIGHT_GRAMS, 750.0)

        val itemsAfterUpdate = repo.observeBasketItems(basketId).first()
        assertTrue(itemsAfterUpdate.first().checked)
        assertEquals("BY_WEIGHT_GRAMS", itemsAfterUpdate.first().targetMode)
        assertEquals(750.0, itemsAfterUpdate.first().targetQuantity, 0.01)

        repo.deleteBasket(basketId)
        assertTrue(repo.observeBaskets().first().isEmpty())
        assertTrue(repo.observeBasketItems(basketId).first().isEmpty())
    }

    @Test
    fun manualPriceRepository_addsReadsAndDeletesEntries() = runBlocking {
        val repo = ManualPriceRepository(db.manualPriceDao())

        val id = repo.addManualPrice(
            chain = StoreChain.NEW_WORLD,
            storeBranch = "New World Victoria Park",
            productName = "Loose Broccoli",
            price = 2.99,
            unitType = PriceUnitType.PER_PIECE,
            listedGrams = 0.0,
            sizeLabel = "ea"
        )

        val list = repo.getManualPricesOnce()
        assertEquals(1, list.size)
        assertEquals("Loose Broccoli", list.first().productName)

        val storeProduct = repo.toStoreProduct(list.first())
        assertEquals(StoreChain.NEW_WORLD, storeProduct.chain)
        assertEquals(2.99, storeProduct.rawPrice, 0.001)
        assertTrue(storeProduct.isManualEntry)

        repo.deleteManualPrice(id)
        assertTrue(repo.observeManualPrices().first().isEmpty())
    }

    @Test
    fun weightEstimateRepository_cachesOverridesAndDeletes() = runBlocking {
        val repo = WeightEstimateRepository(db.weightEstimateDao())
        val avocado = StoreProduct(
            id = "p_avo",
            chain = StoreChain.WOOLWORTHS,
            branchName = "Woolworths Ponsonby",
            sku = "sku_1",
            title = "Loose Hass Avocado",
            rawPrice = 2.00,
            unitType = PriceUnitType.PER_PIECE,
            rawSizeLabel = "ea"
        )

        val firstEstimate = repo.getOrEstimateWeight(avocado)
        assertFalse(firstEstimate.servedFromCache)
        assertEquals(185.0, firstEstimate.typicalGrams, 0.01)

        val cachedEstimate = repo.getOrEstimateWeight(avocado)
        assertTrue(cachedEstimate.servedFromCache)
        assertEquals(firstEstimate.fingerprint, cachedEstimate.fingerprint)

        val overridden = repo.saveUserOverride(
            existingEstimate = cachedEstimate,
            minGrams = 190.0,
            typicalGrams = 210.0,
            maxGrams = 240.0
        )
        assertEquals(WeightSource.USER_OVERRIDE, overridden.source)
        assertEquals(WeightConfidence.HIGH, overridden.confidence)

        val reloadedAfterOverride = repo.getOrEstimateWeight(avocado)
        assertTrue(reloadedAfterOverride.servedFromCache)
        assertEquals(210.0, reloadedAfterOverride.typicalGrams, 0.01)
        assertEquals(WeightSource.USER_OVERRIDE, reloadedAfterOverride.source)

        repo.deleteEstimate(firstEstimate.fingerprint)
        assertTrue(repo.observeSavedEstimates().first().isEmpty())
    }
}
