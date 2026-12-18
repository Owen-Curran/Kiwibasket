package com.example.data.remote

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@IgnoreExtraProperties
data class UserProfileDto(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val defaultUnit: String = "PER_KG",
    val preferredWoolworthsStore: String = "Woolworths Auckland City",
    val preferredPaknsaveStore: String = "PAK'nSAVE Albany",
    val preferredNewWorldStore: String = "New World Victoria Park",
    val preferredFreshChoiceStore: String = "FreshChoice Nelson City",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class WeightEstimateDto(
    @DocumentId val id: String = "",
    val fingerprint: String = "",
    val productSignature: String = "",
    val productTitle: String = "",
    val chain: String = "GENERIC",
    val minGrams: Double = 0.0,
    val typicalGrams: Double = 0.0,
    val maxGrams: Double = 0.0,
    val confidence: String = "MEDIUM",
    val source: String = "AI_ESTIMATED",
    val reasoning: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class ShoppingBasketDto(
    @DocumentId val id: String = "",
    val name: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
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

@IgnoreExtraProperties
data class BasketItemDto(
    @DocumentId val id: String = "",
    val queryName: String = "",
    val targetMode: String = "BY_WEIGHT_GRAMS",
    val targetQuantity: Double = 1000.0,
    val checked: Boolean = false,
    val offers: List<BasketOfferMapDto> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@IgnoreExtraProperties
data class ManualPriceDto(
    @DocumentId val id: String = "",
    val chain: String = "WOOLWORTHS",
    val storeBranch: String = "",
    val productName: String = "",
    val price: Double = 0.0,
    val unitType: String = "PER_PIECE",
    val listedGrams: Double = 0.0,
    val sizeLabel: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
