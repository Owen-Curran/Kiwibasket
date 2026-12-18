package com.example.domain.normalization

import com.example.domain.model.AdjustedBasketCost
import com.example.domain.model.CalculationMode
import com.example.domain.model.NormalizedPriceResult
import com.example.domain.model.PriceUnitType
import com.example.domain.model.StoreProduct
import com.example.domain.model.TargetQuantityMode
import com.example.domain.model.WeightEstimate
import com.example.domain.model.WeightSource
import java.security.MessageDigest
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

object WeightNormalizationEngine {

    private val MULTI_PACK_REGEX = Regex(
        """(\d+(?:\.\d+)?)\s*[x×*]\s*(\d+(?:\.\d+)?)\s*(kg|g|gm|gms|grams?|mg|ml|l|ltr)\b""",
        RegexOption.IGNORE_CASE
    )
    private val PACK_COUNT_REGEX = Regex(
        """(\d+)\s*(?:pk|pack|pce|pcs|pieces?|ea)\s*(?:[x×(]|of\s+)?\s*(\d+(?:\.\d+)?)\s*(kg|g|gm|gms|grams?|mg|ml|l|ltr)\b""",
        RegexOption.IGNORE_CASE
    )
    private val SINGLE_WEIGHT_REGEX = Regex(
        """(?<![\d.])(\d+(?:\.\d+)?)\s*(kg|g|gm|gms|grams?|mg|ml|l|ltr)\b""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Generates a canonical signature representing the product identity and listed size.
     * Any change to the title, chain, unit type, or size label yields a new signature so
     * cached AI weight estimates automatically invalidate when a product listing changes.
     */
    fun buildProductSignature(product: StoreProduct): String {
        val cleanTitle = normalizeText(product.title)
        val cleanSize = normalizeText(product.rawSizeLabel)
        return "${product.chain.name}|$cleanTitle|${product.unitType.name}|$cleanSize"
    }

    /**
     * Deterministic, Firestore-safe document ID derived from the product signature.
     */
    fun computeFingerprint(signature: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(signature.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return "fp_${hex.take(36)}"
    }

    /**
     * Extracts explicit total grams (or ml≈g) from a product's size label and title.
     * Returns null if the item is priced per piece/pack with no printed weight.
     */
    fun extractExplicitGrams(product: StoreProduct): Double? {
        product.parsedGramsFromLabel?.takeIf { it > 0.0 }?.let { return it }

        if (product.unitType == PriceUnitType.PER_KG) return 1000.0
        if (product.unitType == PriceUnitType.PER_100G) return 100.0

        val candidates = listOf(product.rawSizeLabel, product.title)
        for (text in candidates) {
            if (text.isBlank()) continue

            MULTI_PACK_REGEX.find(text)?.let { match ->
                val count = match.groupValues[1].toDoubleOrNull()
                val each = match.groupValues[2].toDoubleOrNull()
                val unit = match.groupValues[3]
                if (count != null && each != null && count > 0 && each > 0) {
                    val gramsEach = toGrams(each, unit)
                    if (gramsEach != null) return count * gramsEach
                }
            }

            PACK_COUNT_REGEX.find(text)?.let { match ->
                val count = match.groupValues[1].toDoubleOrNull()
                val each = match.groupValues[2].toDoubleOrNull()
                val unit = match.groupValues[3]
                if (count != null && each != null && count > 0 && each > 0) {
                    val gramsEach = toGrams(each, unit)
                    if (gramsEach != null) return count * gramsEach
                }
            }

            SINGLE_WEIGHT_REGEX.find(text)?.let { match ->
                val amount = match.groupValues[1].toDoubleOrNull()
                val unit = match.groupValues[2]
                if (amount != null && amount > 0) {
                    val grams = toGrams(amount, unit)
                    if (grams != null && grams >= 1.0) return grams
                }
            }
        }
        return null
    }

    /**
     * Normalizes a StoreProduct onto $/kg (exact if weight is known, or range if estimated).
     */
    fun normalize(
        product: StoreProduct,
        cachedEstimate: WeightEstimate?
    ): NormalizedPriceResult? {
        val signature = buildProductSignature(product)
        val fingerprint = computeFingerprint(signature)

        if (product.rawPrice <= 0.0) return null

        // Case 1: Already priced by weight
        if (product.unitType == PriceUnitType.PER_KG) {
            return NormalizedPriceResult(
                product = product,
                calculationMode = CalculationMode.EXACT_WEIGHT,
                minPricePerKg = product.rawPrice,
                midPricePerKg = product.rawPrice,
                maxPricePerKg = product.rawPrice,
                minGramsUsed = 1000.0,
                typicalGramsUsed = 1000.0,
                maxGramsUsed = 1000.0,
                productFingerprint = fingerprint,
                estimate = null
            )
        }
        if (product.unitType == PriceUnitType.PER_100G) {
            val perKg = product.rawPrice * 10.0
            return NormalizedPriceResult(
                product = product,
                calculationMode = CalculationMode.EXACT_WEIGHT,
                minPricePerKg = perKg,
                midPricePerKg = perKg,
                maxPricePerKg = perKg,
                minGramsUsed = 100.0,
                typicalGramsUsed = 100.0,
                maxGramsUsed = 100.0,
                productFingerprint = fingerprint,
                estimate = null
            )
        }

        // Case 2: Priced per piece/pack with explicit weight on label/title
        val explicitGrams = extractExplicitGrams(product)
        if (explicitGrams != null && explicitGrams > 0.0) {
            val perKg = (product.rawPrice / explicitGrams) * 1000.0
            return NormalizedPriceResult(
                product = product,
                calculationMode = CalculationMode.PARSED_LABEL_WEIGHT,
                minPricePerKg = perKg,
                midPricePerKg = perKg,
                maxPricePerKg = perKg,
                minGramsUsed = explicitGrams,
                typicalGramsUsed = explicitGrams,
                maxGramsUsed = explicitGrams,
                productFingerprint = fingerprint,
                estimate = null
            )
        }

        // Case 3: Priced per piece/pack without listed weight -> requires estimate
        val estimate = cachedEstimate ?: return null
        val safeMinG = max(1.0, estimate.minGrams)
        val safeTypG = max(safeMinG, min(estimate.typicalGrams, max(safeMinG, estimate.maxGrams)))
        val safeMaxG = max(safeTypG, estimate.maxGrams)

        // Note inverse relationship: heavier item -> lower $/kg; lighter item -> higher $/kg
        val minPerKg = (product.rawPrice / safeMaxG) * 1000.0
        val midPerKg = (product.rawPrice / safeTypG) * 1000.0
        val maxPerKg = (product.rawPrice / safeMinG) * 1000.0

        val mode = if (estimate.source == WeightSource.USER_OVERRIDE) {
            CalculationMode.USER_OVERRIDDEN
        } else {
            CalculationMode.AI_ESTIMATED_RANGE
        }

        return NormalizedPriceResult(
            product = product,
            calculationMode = mode,
            minPricePerKg = minPerKg,
            midPricePerKg = midPerKg,
            maxPricePerKg = maxPerKg,
            minGramsUsed = safeMinG,
            typicalGramsUsed = safeTypG,
            maxGramsUsed = safeMaxG,
            productFingerprint = fingerprint,
            estimate = estimate
        )
    }

    /**
     * Adjusts final basket item cost so per-piece and per-weight offers can be compared
     * cleanly for a user's target quantity (either N pieces or W grams).
     */
    fun computeAdjustedBasketCost(
        normalized: NormalizedPriceResult,
        targetMode: TargetQuantityMode,
        targetQuantity: Double
    ): AdjustedBasketCost {
        val product = normalized.product
        val safeTarget = max(0.1, targetQuantity)

        return when (targetMode) {
            TargetQuantityMode.BY_WEIGHT_GRAMS -> {
                val targetKg = safeTarget / 1000.0
                if (product.unitType == PriceUnitType.PER_KG || product.unitType == PriceUnitType.PER_100G) {
                    val cost = normalized.midPricePerKg * targetKg
                    AdjustedBasketCost(
                        minCost = cost,
                        midCost = cost,
                        maxCost = cost,
                        isEstimated = false,
                        explanation = "${safeTarget.toInt()}g at $${"%.2f".format(normalized.midPricePerKg)}/kg"
                    )
                } else {
                    val minG = normalized.minGramsUsed ?: 100.0
                    val typG = normalized.typicalGramsUsed ?: minG
                    val maxG = normalized.maxGramsUsed ?: typG
                    val minPacks = ceil(safeTarget / maxG).coerceAtLeast(1.0)
                    val typPacks = safeTarget / typG
                    val maxPacks = ceil(safeTarget / minG).coerceAtLeast(1.0)
                    val minCost = minPacks * product.rawPrice
                    val midCost = typPacks * product.rawPrice
                    val maxCost = maxPacks * product.rawPrice
                    val isEst = normalized.isRange
                    AdjustedBasketCost(
                        minCost = min(minCost, maxCost),
                        midCost = midCost,
                        maxCost = max(minCost, maxCost),
                        isEstimated = isEst,
                        explanation = if (isEst) {
                            "~${"%.1f".format(typPacks)} pcs (${minPacks.toInt()}–${maxPacks.toInt()} ea @ $${"%.2f".format(product.rawPrice)})"
                        } else {
                            "${"%.1f".format(typPacks)} x ${typG.toInt()}g @ $${"%.2f".format(product.rawPrice)}"
                        }
                    )
                }
            }

            TargetQuantityMode.BY_PIECES -> {
                if (product.unitType == PriceUnitType.PER_PIECE || product.unitType == PriceUnitType.PER_PACK) {
                    val cost = safeTarget * product.rawPrice
                    AdjustedBasketCost(
                        minCost = cost,
                        midCost = cost,
                        maxCost = cost,
                        isEstimated = false,
                        explanation = "${safeTarget.toInt()} x $${"%.2f".format(product.rawPrice)}"
                    )
                } else {
                    // Loose weight item vs piece target: use reference weight from estimate or 180g default
                    val minG = normalized.minGramsUsed ?: 150.0
                    val typG = normalized.typicalGramsUsed ?: 180.0
                    val maxG = normalized.maxGramsUsed ?: 210.0
                    val minCost = (safeTarget * minG / 1000.0) * normalized.midPricePerKg
                    val midCost = (safeTarget * typG / 1000.0) * normalized.midPricePerKg
                    val maxCost = (safeTarget * maxG / 1000.0) * normalized.midPricePerKg
                    AdjustedBasketCost(
                        minCost = minCost,
                        midCost = midCost,
                        maxCost = maxCost,
                        isEstimated = true,
                        explanation = "${safeTarget.toInt()} pcs (~${(safeTarget * typG).toInt()}g) @ $${"%.2f".format(normalized.midPricePerKg)}/kg"
                    )
                }
            }
        }
    }

    private fun toGrams(amount: Double, rawUnit: String): Double? {
        return when (rawUnit.lowercase()) {
            "kg" -> amount * 1000.0
            "g", "gm", "gms", "gram", "grams" -> amount
            "mg" -> amount / 1000.0
            "l", "ltr" -> amount * 1000.0
            "ml" -> amount
            else -> null
        }
    }

    fun normalizeText(input: String): String {
        return input.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
