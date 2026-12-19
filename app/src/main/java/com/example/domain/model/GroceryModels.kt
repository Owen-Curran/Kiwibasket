package com.example.domain.model

enum class StoreChain(
    val displayName: String,
    val shortCode: String,
    val defaultBranch: String,
    val r2ChainSlug: String
) {
    WOOLWORTHS("Woolworths NZ", "WW", "Woolworths Auckland City", "woolworths"),
    PAKN_SAVE("PAK'nSAVE", "PNS", "PAK'nSAVE Albany", "paknsave"),
    NEW_WORLD("New World", "NW", "New World Albany", "newworld"),
    FRESH_CHOICE("FreshChoice", "FC", "FreshChoice Nelson City", "freshchoice");

    companion object {
        fun fromString(raw: String?): StoreChain {
            val norm = raw?.trim()?.lowercase().orEmpty()
            return when {
                norm.contains("woolworths") || norm.contains("countdown") || norm == "ww" -> WOOLWORTHS
                norm.contains("pak") || norm == "pns" -> PAKN_SAVE
                norm.contains("new world") || norm.contains("newworld") || norm == "nw" -> NEW_WORLD
                norm.contains("freshchoice") || norm.contains("fresh choice") || norm == "fc" -> FRESH_CHOICE
                else -> WOOLWORTHS
            }
        }
    }
}

enum class PriceUnitType {
    PER_KG,
    PER_100G,
    PER_PIECE,
    PER_PACK
}

enum class CalculationMode {
    EXACT_WEIGHT,
    PARSED_LABEL_WEIGHT,
    AI_ESTIMATED_RANGE,
    USER_OVERRIDDEN
}

enum class WeightConfidence {
    HIGH,
    MEDIUM,
    LOW
}

enum class WeightSource {
    AI_ESTIMATED,
    USER_OVERRIDE
}

enum class TargetQuantityMode {
    BY_PIECES,
    BY_WEIGHT_GRAMS
}

enum class DisplayUnit {
    PER_KG,
    PER_100G
}

data class StoreLocation(
    val id: String,
    val chain: StoreChain,
    val name: String,
    val region: String
)

data class StoreProduct(
    val id: String,
    val chain: StoreChain,
    val branchName: String,
    val sku: String,
    val title: String,
    val brand: String = "",
    val rawPrice: Double,
    val unitType: PriceUnitType,
    val rawSizeLabel: String,
    val parsedGramsFromLabel: Double? = null,
    val imageUrl: String? = null,
    val observedAtText: String = "",
    val isManualEntry: Boolean = false
)

data class WeightEstimate(
    val fingerprint: String,
    val productSignature: String,
    val productTitle: String,
    val chain: StoreChain?,
    val minGrams: Double,
    val typicalGrams: Double,
    val maxGrams: Double,
    val confidence: WeightConfidence,
    val source: WeightSource,
    val reasoning: String,
    val servedFromCache: Boolean = false
)

data class NormalizedPriceResult(
    val product: StoreProduct,
    val calculationMode: CalculationMode,
    val minPricePerKg: Double,
    val midPricePerKg: Double,
    val maxPricePerKg: Double,
    val minGramsUsed: Double?,
    val typicalGramsUsed: Double?,
    val maxGramsUsed: Double?,
    val productFingerprint: String,
    val estimate: WeightEstimate? = null
) {
    val isRange: Boolean
        get() = calculationMode == CalculationMode.AI_ESTIMATED_RANGE ||
            (calculationMode == CalculationMode.USER_OVERRIDDEN && minPricePerKg < maxPricePerKg - 0.01)

    fun formatPerDisplayUnit(unit: DisplayUnit): String {
        val factor = if (unit == DisplayUnit.PER_100G) 0.1 else 1.0
        val suffix = if (unit == DisplayUnit.PER_100G) "/100g" else "/kg"
        return if (!isRange || kotlin.math.abs(maxPricePerKg - minPricePerKg) < 0.02) {
            "$${"%.2f".format(midPricePerKg * factor)}$suffix"
        } else {
            "$${"%.2f".format(minPricePerKg * factor)}–$${"%.2f".format(maxPricePerKg * factor)}$suffix"
        }
    }

    fun formatMidPerDisplayUnit(unit: DisplayUnit): String {
        val factor = if (unit == DisplayUnit.PER_100G) 0.1 else 1.0
        val suffix = if (unit == DisplayUnit.PER_100G) "/100g" else "/kg"
        val prefix = if (isRange) "~" else ""
        return "$prefix$${"%.2f".format(midPricePerKg * factor)}$suffix"
    }
}

data class ComparisonGroup(
    val groupKey: String,
    val displayTitle: String,
    val offerings: List<NormalizedPriceResult>
) {
    val cheapestOffer: NormalizedPriceResult?
        get() = offerings.minByOrNull { it.midPricePerKg }

    val hasAnyEstimated: Boolean
        get() = offerings.any {
            it.calculationMode == CalculationMode.AI_ESTIMATED_RANGE ||
                it.calculationMode == CalculationMode.USER_OVERRIDDEN
        }

    val isCloseCall: Boolean
        get() {
            if (offerings.size < 2) return false
            val sorted = offerings.sortedBy { it.midPricePerKg }
            val first = sorted[0]
            val second = sorted[1]
            return first.maxPricePerKg >= second.minPricePerKg &&
                (first.isRange || second.isRange)
        }
}

data class AdjustedBasketCost(
    val minCost: Double,
    val midCost: Double,
    val maxCost: Double,
    val isEstimated: Boolean,
    val explanation: String
)
