package com.example.domain.normalization

import com.example.domain.model.PriceUnitType
import com.example.domain.model.StoreChain
import com.example.domain.model.StoreProduct
import com.example.domain.model.WeightConfidence
import com.example.domain.model.WeightSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalWeightEstimatorTest {

    private fun product(
        title: String,
        unitType: PriceUnitType = PriceUnitType.PER_PIECE,
        sizeLabel: String = "ea"
    ) = StoreProduct(
        id = "id_$title",
        chain = StoreChain.WOOLWORTHS,
        branchName = "Woolworths Auckland City",
        sku = "sku_1",
        title = title,
        rawPrice = 3.00,
        unitType = unitType,
        rawSizeLabel = sizeLabel
    )

    @Test
    fun estimatesKnownNzProduceAndRespectsBounds() {
        val cases = listOf(
            product("Fresh Hass Avocado") to Triple(150.0, 185.0, 230.0),
            product("Fresh Broccoli Head") to Triple(300.0, 380.0, 460.0),
            product("Red Capsicum") to Triple(150.0, 190.0, 240.0)
        )

        for ((item, expected) in cases) {
            val estimate = LocalWeightEstimator.estimate(item)
            assertEquals(expected.first, estimate.minGrams, 0.01)
            assertEquals(expected.second, estimate.typicalGrams, 0.01)
            assertEquals(expected.third, estimate.maxGrams, 0.01)
            assertEquals(WeightConfidence.MEDIUM, estimate.confidence)
            assertEquals(WeightSource.AI_ESTIMATED, estimate.source)
            assertEquals(false, estimate.servedFromCache)
            assertTrue(estimate.minGrams in 1.0..estimate.typicalGrams)
            assertTrue(estimate.typicalGrams <= estimate.maxGrams && estimate.maxGrams <= 100000.0)
        }
    }

    @Test
    fun multipliesMultipackCountsForEggsAndBuns() {
        val eggs12 = LocalWeightEstimator.estimate(
            product("Free Range Size 7 Eggs", PriceUnitType.PER_PACK, "12 pack")
        )
        assertEquals(600.0, eggs12.minGrams, 0.01)
        assertEquals(696.0, eggs12.typicalGrams, 0.01)
        assertEquals(792.0, eggs12.maxGrams, 0.01)
        assertEquals(WeightConfidence.HIGH, eggs12.confidence)

        val buns6 = LocalWeightEstimator.estimate(
            product("Bakery Soft Burger Buns 6pk", PriceUnitType.PER_PACK, "6pk")
        )
        assertEquals(360.0, buns6.minGrams, 0.01)
        assertEquals(450.0, buns6.typicalGrams, 0.01)
        assertEquals(570.0, buns6.maxGrams, 0.01)
    }

    @Test
    fun eggplantDoesNotMatchEggRule() {
        val eggplant = LocalWeightEstimator.estimate(product("Fresh Eggplant"))
        assertEquals(250.0, eggplant.minGrams, 0.01)
        assertEquals(320.0, eggplant.typicalGrams, 0.01)
        assertEquals(400.0, eggplant.maxGrams, 0.01)
    }

    @Test
    fun unknownItemsUseSafeLowConfidenceFallbacks() {
        val unknownPiece = LocalWeightEstimator.estimate(
            product("Mystery Tropical Item", PriceUnitType.PER_PIECE, "ea")
        )
        assertEquals(WeightConfidence.LOW, unknownPiece.confidence)
        assertEquals(150.0, unknownPiece.minGrams, 0.01)
        assertEquals(220.0, unknownPiece.typicalGrams, 0.01)
        assertEquals(320.0, unknownPiece.maxGrams, 0.01)

        val unknownPack = LocalWeightEstimator.estimate(
            product("Artisan Specialty Box", PriceUnitType.PER_PACK, "pack")
        )
        assertEquals(WeightConfidence.LOW, unknownPack.confidence)
        assertEquals(250.0, unknownPack.minGrams, 0.01)
        assertEquals(375.0, unknownPack.typicalGrams, 0.01)
        assertEquals(550.0, unknownPack.maxGrams, 0.01)
    }
}
