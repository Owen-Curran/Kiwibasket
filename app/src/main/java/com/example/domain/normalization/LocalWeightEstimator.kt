package com.example.domain.normalization

import com.example.domain.model.PriceUnitType
import com.example.domain.model.StoreProduct
import com.example.domain.model.WeightConfidence
import com.example.domain.model.WeightEstimate
import com.example.domain.model.WeightSource

object LocalWeightEstimator {

    private val PACK_COUNT_REGEX = Regex(
        """(\d+)\s*(?:pk|pack|pce|pcs|pieces?|trays?|count|ct)\b""",
        RegexOption.IGNORE_CASE
    )

    private data class WeightRule(
        val keywords: List<String>,
        val label: String,
        val minGrams: Double,
        val typicalGrams: Double,
        val maxGrams: Double,
        val defaultPackCount: Int? = null,
        val confidence: WeightConfidence = WeightConfidence.MEDIUM
    )

    // Ordered from more specific matches to broader terms.
    private val STAPLE_RULES = listOf(
        // Specific multi-word or prefix-sensitive items first
        WeightRule(listOf("eggplant", "aubergine"), "eggplant", 250.0, 320.0, 400.0),
        WeightRule(listOf("spring onion", "shallot"), "spring onion bunch", 90.0, 120.0, 160.0),
        WeightRule(listOf("chicken breast"), "chicken breast fillet", 180.0, 230.0, 280.0),
        WeightRule(listOf("whole chicken"), "whole chicken", 1300.0, 1600.0, 2000.0),
        WeightRule(listOf("sweetcorn", "sweet corn", "corn cob"), "sweetcorn cob", 220.0, 280.0, 340.0),
        WeightRule(listOf("garlic"), "garlic bulb", 45.0, 60.0, 80.0),
        WeightRule(listOf("coriander", "parsley", "basil", "mint", "herb bunch"), "fresh herb bunch", 40.0, 60.0, 85.0),

        // Eggs (per egg, multiplied by pack count or 12 by default for PER_PACK)
        WeightRule(listOf("egg"), "NZ egg", 50.0, 58.0, 66.0, defaultPackCount = 12, confidence = WeightConfidence.HIGH),

        // Bakery (sub-loaf items before generic bread/loaf)
        WeightRule(listOf("baguette"), "baguette", 230.0, 270.0, 320.0),
        WeightRule(listOf("croissant"), "croissant", 55.0, 70.0, 85.0),
        WeightRule(listOf("muffin"), "muffin", 90.0, 115.0, 140.0),
        WeightRule(listOf("wrap", "tortilla"), "wrap", 50.0, 62.0, 75.0, defaultPackCount = 8),
        WeightRule(listOf("bun", "roll"), "bakery roll/bun", 60.0, 75.0, 95.0),
        WeightRule(listOf("bread", "loaf"), "bread loaf", 650.0, 700.0, 750.0, confidence = WeightConfidence.HIGH),

        // Meat
        WeightRule(listOf("sausage"), "sausage", 65.0, 80.0, 95.0),

        // Produce
        WeightRule(listOf("avocado"), "avocado", 150.0, 185.0, 230.0),
        WeightRule(listOf("broccoli"), "broccoli head", 300.0, 380.0, 460.0),
        WeightRule(listOf("cauliflower"), "cauliflower head", 900.0, 1150.0, 1450.0),
        WeightRule(listOf("capsicum", "bell pepper"), "capsicum", 150.0, 190.0, 240.0),
        WeightRule(listOf("banana"), "banana", 110.0, 130.0, 155.0),
        WeightRule(listOf("apple"), "apple", 150.0, 175.0, 210.0),
        WeightRule(listOf("pear"), "pear", 150.0, 180.0, 215.0),
        WeightRule(listOf("mandarin"), "mandarin", 75.0, 95.0, 120.0),
        WeightRule(listOf("grapefruit"), "grapefruit", 260.0, 320.0, 390.0),
        WeightRule(listOf("orange"), "orange", 160.0, 195.0, 240.0),
        WeightRule(listOf("lemon"), "lemon", 85.0, 110.0, 140.0),
        WeightRule(listOf("lime"), "lime", 50.0, 65.0, 85.0),
        WeightRule(listOf("kiwifruit", "kiwi fruit"), "kiwifruit", 75.0, 95.0, 115.0),
        WeightRule(listOf("mango"), "mango", 280.0, 350.0, 430.0),
        WeightRule(listOf("pineapple"), "pineapple", 1100.0, 1400.0, 1750.0),
        WeightRule(listOf("watermelon"), "watermelon", 3500.0, 4500.0, 6000.0),
        WeightRule(listOf("rockmelon", "cantaloupe"), "rockmelon", 1000.0, 1300.0, 1600.0),
        WeightRule(listOf("cucumber"), "cucumber", 300.0, 370.0, 450.0),
        WeightRule(listOf("courgette", "zucchini"), "courgette", 160.0, 210.0, 270.0),
        WeightRule(listOf("lettuce", "iceberg", "cos", "fancy"), "lettuce head", 320.0, 420.0, 550.0),
        WeightRule(listOf("cabbage"), "cabbage", 900.0, 1200.0, 1600.0),
        WeightRule(listOf("celery"), "celery bunch", 500.0, 650.0, 850.0),
        WeightRule(listOf("silverbeet", "spinach"), "leafy greens bunch", 250.0, 320.0, 400.0),
        WeightRule(listOf("kumara"), "kumara", 220.0, 300.0, 400.0),
        WeightRule(listOf("potato"), "potato", 150.0, 200.0, 260.0),
        WeightRule(listOf("onion"), "onion", 120.0, 160.0, 210.0),
        WeightRule(listOf("carrot"), "carrot", 90.0, 125.0, 165.0),
        WeightRule(listOf("pumpkin", "butternut"), "pumpkin", 1200.0, 1600.0, 2200.0),
        WeightRule(listOf("tomato"), "tomato", 100.0, 130.0, 170.0),
        WeightRule(listOf("mushroom"), "mushroom", 20.0, 30.0, 45.0),
        WeightRule(listOf("leek"), "leek", 220.0, 300.0, 380.0),
        WeightRule(listOf("beetroot"), "beetroot", 120.0, 165.0, 220.0)
    )

    fun estimate(product: StoreProduct): WeightEstimate {
        val signature = WeightNormalizationEngine.buildProductSignature(product)
        val fingerprint = WeightNormalizationEngine.computeFingerprint(signature)
        val normalizedTitle = WeightNormalizationEngine.normalizeText(product.title)
        val normalizedSize = WeightNormalizationEngine.normalizeText(product.rawSizeLabel)
        val explicitPackCount = detectPackCount(product.rawSizeLabel, product.title, normalizedTitle, normalizedSize)

        val matchedRule = STAPLE_RULES.firstOrNull { rule ->
            rule.keywords.any { keyword -> matchesKeyword(normalizedTitle, keyword) }
        }

        val rawMin: Double
        val rawTyp: Double
        val rawMax: Double
        val confidence: WeightConfidence
        val reasoning: String

        if (matchedRule != null) {
            val multiplier = when {
                explicitPackCount != null -> explicitPackCount
                product.unitType == PriceUnitType.PER_PACK && matchedRule.defaultPackCount != null -> matchedRule.defaultPackCount
                else -> 1
            }
            rawMin = matchedRule.minGrams * multiplier
            rawTyp = matchedRule.typicalGrams * multiplier
            rawMax = matchedRule.maxGrams * multiplier
            confidence = matchedRule.confidence
            reasoning = if (multiplier > 1) {
                "Estimated $multiplier x ${matchedRule.label} (${matchedRule.minGrams.toInt()}–${matchedRule.maxGrams.toInt()}g each)."
            } else {
                "Estimated typical NZ ${matchedRule.label} weight (${rawMin.toInt()}–${rawMax.toInt()}g)."
            }
        } else if (product.unitType == PriceUnitType.PER_PACK) {
            if (explicitPackCount != null && explicitPackCount > 1) {
                rawMin = 80.0 * explicitPackCount
                rawTyp = 120.0 * explicitPackCount
                rawMax = 170.0 * explicitPackCount
                confidence = WeightConfidence.LOW
                reasoning = "Estimated $explicitPackCount-pack NZ unit weight — tap to adjust grams."
            } else {
                rawMin = 250.0
                rawTyp = 375.0
                rawMax = 550.0
                confidence = WeightConfidence.LOW
                reasoning = "Estimated standard NZ pack weight — tap to adjust grams."
            }
        } else {
            rawMin = 150.0
            rawTyp = 220.0
            rawMax = 320.0
            confidence = WeightConfidence.LOW
            reasoning = "Estimated standard NZ unit weight — tap to adjust grams."
        }

        val safeMin = rawMin.coerceIn(1.0, 100000.0)
        val safeMax = rawMax.coerceIn(safeMin, 100000.0)
        val safeTyp = rawTyp.coerceIn(safeMin, safeMax)

        return WeightEstimate(
            fingerprint = fingerprint,
            productSignature = signature,
            productTitle = product.title.take(200),
            chain = product.chain,
            minGrams = safeMin,
            typicalGrams = safeTyp,
            maxGrams = safeMax,
            confidence = confidence,
            source = WeightSource.AI_ESTIMATED,
            reasoning = reasoning,
            servedFromCache = false
        )
    }

    private fun detectPackCount(
        rawSizeLabel: String,
        rawTitle: String,
        normalizedTitle: String,
        normalizedSize: String
    ): Int? {
        for (candidate in listOf(rawSizeLabel, rawTitle)) {
            if (candidate.isBlank()) continue
            val match = PACK_COUNT_REGEX.find(candidate)
            val parsed = match?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (parsed != null && parsed >= 1) {
                return parsed.coerceIn(1, 48)
            }
        }
        val combined = "$normalizedTitle $normalizedSize"
        return when {
            combined.contains("half dozen") -> 6
            combined.contains("dozen") -> 12
            else -> null
        }
    }

    private fun matchesKeyword(normalizedTitle: String, keyword: String): Boolean {
        val tokens = keyword.split(" ")
        if (tokens.size > 1) {
            return Regex("""\b${Regex.escape(keyword)}s?\b""").containsMatchIn(normalizedTitle)
        }
        val pluralPattern = when {
            keyword.endsWith("o") -> "${Regex.escape(keyword)}(?:es|s)?"
            keyword.endsWith("y") -> "${Regex.escape(keyword.dropLast(1))}(?:y|ies)"
            else -> "${Regex.escape(keyword)}s?"
        }
        return Regex("""\b$pluralPattern\b""").containsMatchIn(normalizedTitle)
    }
}
