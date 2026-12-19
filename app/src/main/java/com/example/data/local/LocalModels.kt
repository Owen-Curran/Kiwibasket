package com.example.data.local

import com.example.domain.model.StoreChain
import org.json.JSONArray
import org.json.JSONObject

data class UserProfileDto(
    val id: String = LOCAL_PROFILE_ID,
    val displayName: String = DEFAULT_DISPLAY_NAME,
    val defaultUnit: String = "PER_KG",
    val preferredWoolworthsStore: String = StoreChain.WOOLWORTHS.defaultBranch,
    val preferredPaknsaveStore: String = StoreChain.PAKN_SAVE.defaultBranch,
    val preferredNewWorldStore: String = StoreChain.NEW_WORLD.defaultBranch,
    val preferredFreshChoiceStore: String = StoreChain.FRESH_CHOICE.defaultBranch,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L
) {
    companion object {
        const val LOCAL_PROFILE_ID = "local"
        const val DEFAULT_DISPLAY_NAME = "Kiwi Shopper"
    }
}

data class ShoppingBasketDto(
    val id: String = "",
    val name: String = "",
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L
)

data class BasketOfferMapDto(
    val chain: String = "WOOLWORTHS",
    val branchName: String = "",
    val sku: String = "",
    val title: String = "",
    val rawPrice: Double = 0.0,
    val unitType: String = "PER_KG",
    val rawSizeLabel: String = "",
    val calculationMode: String = "EXACT_WEIGHT",
    val minPricePerKg: Double = 0.0,
    val midPricePerKg: Double = 0.0,
    val maxPricePerKg: Double = 0.0,
    val minGramsUsed: Double = 1000.0,
    val typicalGramsUsed: Double = 1000.0,
    val maxGramsUsed: Double = 1000.0,
    val productFingerprint: String = ""
)

data class BasketItemDto(
    val id: String = "",
    val queryName: String = "",
    val targetMode: String = "BY_WEIGHT_GRAMS",
    val targetQuantity: Double = 1000.0,
    val checked: Boolean = false,
    val offers: List<BasketOfferMapDto> = emptyList(),
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L
)

data class ManualPriceDto(
    val id: String = "",
    val chain: String = "WOOLWORTHS",
    val storeBranch: String = "",
    val productName: String = "",
    val price: Double = 0.0,
    val unitType: String = "PER_PIECE",
    val listedGrams: Double = 0.0,
    val sizeLabel: String = "",
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L
)

object BasketOfferJsonCodec {

    fun encode(offers: List<BasketOfferMapDto>): String {
        val array = JSONArray()
        for (offer in offers) {
            val obj = JSONObject().apply {
                put("chain", offer.chain)
                put("branchName", offer.branchName)
                put("sku", offer.sku)
                put("title", offer.title)
                put("rawPrice", offer.rawPrice)
                put("unitType", offer.unitType)
                put("rawSizeLabel", offer.rawSizeLabel)
                put("calculationMode", offer.calculationMode)
                put("minPricePerKg", offer.minPricePerKg)
                put("midPricePerKg", offer.midPricePerKg)
                put("maxPricePerKg", offer.maxPricePerKg)
                put("minGramsUsed", offer.minGramsUsed)
                put("typicalGramsUsed", offer.typicalGramsUsed)
                put("maxGramsUsed", offer.maxGramsUsed)
                put("productFingerprint", offer.productFingerprint)
            }
            array.put(obj)
        }
        return array.toString()
    }

    fun decode(rawJson: String): List<BasketOfferMapDto> {
        if (rawJson.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(rawJson)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    add(
                        BasketOfferMapDto(
                            chain = obj.optString("chain", "WOOLWORTHS"),
                            branchName = obj.optString("branchName", ""),
                            sku = obj.optString("sku", ""),
                            title = obj.optString("title", ""),
                            rawPrice = obj.optDouble("rawPrice", 0.0),
                            unitType = obj.optString("unitType", "PER_KG"),
                            rawSizeLabel = obj.optString("rawSizeLabel", ""),
                            calculationMode = obj.optString("calculationMode", "EXACT_WEIGHT"),
                            minPricePerKg = obj.optDouble("minPricePerKg", 0.0),
                            midPricePerKg = obj.optDouble("midPricePerKg", 0.0),
                            maxPricePerKg = obj.optDouble("maxPricePerKg", 0.0),
                            minGramsUsed = obj.optDouble("minGramsUsed", 1000.0),
                            typicalGramsUsed = obj.optDouble("typicalGramsUsed", 1000.0),
                            maxGramsUsed = obj.optDouble("maxGramsUsed", 1000.0),
                            productFingerprint = obj.optString("productFingerprint", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
