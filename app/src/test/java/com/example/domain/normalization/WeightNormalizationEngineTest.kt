package com.example.domain.normalization

import com.example.domain.model.CalculationMode
import com.example.domain.model.PriceUnitType
import com.example.domain.model.StoreChain
import com.example.domain.model.StoreProduct
import com.example.domain.model.TargetQuantityMode
import com.example.domain.model.WeightConfidence
import com.example.domain.model.WeightEstimate
import com.example.domain.model.WeightSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WeightNormalizationEngineTest {

    @Test
    fun extractExplicitGrams_handlesMultipacksAndGramsAndKg() {
        val multi = StoreProduct(
            id = "1",
            chain = StoreChain.WOOLWORTHS,
            branchName = "Test",
            sku = "1",
            title = "Anchor Yoghurt 6 x 125g",
            rawPrice = 6.50,
            unitType = PriceUnitType.PER_PACK,
            rawSizeLabel = "6 x 125g"
        )
        assertEquals(750.0, WeightNormalizationEngine.extractExplicitGrams(multi)!!, 0.01)

        val kgItem = StoreProduct(
            id = "2",
            chain = StoreChain.PAKN_SAVE,
            branchName = "Test",
            sku = "2",
            title = "Mainland Tasty Cheese 1kg",
            rawPrice = 14.99,
            unitType = PriceUnitType.PER_PIECE,
            rawSizeLabel = "1kg"
        )
        assertEquals(1000.0, WeightNormalizationEngine.extractExplicitGrams(kgItem)!!, 0.01)

        val pieceNoWeight = StoreProduct(
            id = "3",
            chain = StoreChain.NEW_WORLD,
            branchName = "Test",
            sku = "3",
            title = "Fresh Hass Avocado",
            rawPrice = 2.49,
            unitType = PriceUnitType.PER_PIECE,
            rawSizeLabel = "ea"
        )
        assertNull(WeightNormalizationEngine.extractExplicitGrams(pieceNoWeight))
    }

    @Test
    fun normalize_pieceWithWeightVsPieceWithEstimatedRange() {
        val labelledPack = StoreProduct(
            id = "p1",
            chain = StoreChain.PAKN_SAVE,
            branchName = "PAK'nSAVE Albany",
            sku = "p1",
            title = "Avocado Mesh Bag 600g",
            rawPrice = 4.99,
            unitType = PriceUnitType.PER_PACK,
            rawSizeLabel = "600g"
        )
        val exactNorm = WeightNormalizationEngine.normalize(labelledPack, null)!!
        assertEquals(CalculationMode.PARSED_LABEL_WEIGHT, exactNorm.calculationMode)
        assertEquals(8.316, exactNorm.midPricePerKg, 0.02)

        val loosePiece = StoreProduct(
            id = "p2",
            chain = StoreChain.WOOLWORTHS,
            branchName = "Woolworths Ponsonby",
            sku = "p2",
            title = "Loose Hass Avocado",
            rawPrice = 2.00,
            unitType = PriceUnitType.PER_PIECE,
            rawSizeLabel = "ea"
        )
        val est = WeightEstimate(
            fingerprint = WeightNormalizationEngine.computeFingerprint(
                WeightNormalizationEngine.buildProductSignature(loosePiece)
            ),
            productSignature = WeightNormalizationEngine.buildProductSignature(loosePiece),
            productTitle = loosePiece.title,
            chain = loosePiece.chain,
            minGrams = 150.0,
            typicalGrams = 180.0,
            maxGrams = 220.0,
            confidence = WeightConfidence.HIGH,
            source = WeightSource.AI_ESTIMATED,
            reasoning = "Standard avocado"
        )
        val estNorm = WeightNormalizationEngine.normalize(loosePiece, est)!!
        assertEquals(CalculationMode.AI_ESTIMATED_RANGE, estNorm.calculationMode)
        assertEquals(9.09, estNorm.minPricePerKg, 0.02)
        assertEquals(11.11, estNorm.midPricePerKg, 0.02)
        assertEquals(13.33, estNorm.maxPricePerKg, 0.02)

        val basketCost = WeightNormalizationEngine.computeAdjustedBasketCost(
            estNorm,
            TargetQuantityMode.BY_WEIGHT_GRAMS,
            1000.0
        )
        assertEquals(true, basketCost.isEstimated)
        assertNotNull(basketCost.explanation)
    }

    @Test
    fun signatureChangesWhenProductChanges() {
        val a = StoreProduct("1", StoreChain.WOOLWORTHS, "B", "1", "Broccoli", rawPrice = 2.50, unitType = PriceUnitType.PER_PIECE, rawSizeLabel = "ea")
        val b = a.copy(title = "Broccoli Large Crown")
        assertNotEquals(
            WeightNormalizationEngine.buildProductSignature(a),
            WeightNormalizationEngine.buildProductSignature(b)
        )
    }
}
