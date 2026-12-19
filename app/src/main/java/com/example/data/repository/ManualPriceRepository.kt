package com.example.data.repository

import com.example.data.local.ManualPriceDao
import com.example.data.local.ManualPriceDto
import com.example.data.local.ManualPriceEntity
import com.example.domain.model.PriceUnitType
import com.example.domain.model.StoreChain
import com.example.domain.model.StoreProduct
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class ManualPriceRepository(private val dao: ManualPriceDao) {

    fun observeManualPrices(): Flow<List<ManualPriceDto>> {
        return dao.observeAll().map { list -> list.map { it.toDto() } }
    }

    suspend fun getManualPricesOnce(): List<ManualPriceDto> {
        return dao.getAllOnce().map { it.toDto() }
    }

    suspend fun addManualPrice(
        chain: StoreChain,
        storeBranch: String,
        productName: String,
        price: Double,
        unitType: PriceUnitType,
        listedGrams: Double,
        sizeLabel: String
    ): String {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val entity = ManualPriceEntity(
            id = id,
            chain = chain.name,
            storeBranch = storeBranch.trim().ifBlank { chain.defaultBranch }.take(120),
            productName = productName.trim().take(160),
            price = price.coerceIn(0.01, 5000.0),
            unitType = unitType.name,
            listedGrams = listedGrams.coerceIn(0.0, 100000.0),
            sizeLabel = sizeLabel.trim().take(60),
            createdAtMillis = now,
            updatedAtMillis = now
        )
        dao.upsert(entity)
        return id
    }

    suspend fun deleteManualPrice(priceId: String) {
        dao.deleteById(priceId)
    }

    fun toStoreProduct(dto: ManualPriceDto): StoreProduct {
        val chain = runCatching { StoreChain.valueOf(dto.chain) }.getOrDefault(StoreChain.WOOLWORTHS)
        val unitType = runCatching { PriceUnitType.valueOf(dto.unitType) }.getOrDefault(PriceUnitType.PER_PIECE)
        return StoreProduct(
            id = "manual_${dto.id}",
            chain = chain,
            branchName = dto.storeBranch,
            sku = "manual_${dto.id}",
            title = dto.productName,
            brand = "User Shelf Log",
            rawPrice = dto.price,
            unitType = unitType,
            rawSizeLabel = dto.sizeLabel.ifBlank {
                when (unitType) {
                    PriceUnitType.PER_KG -> "per kg"
                    PriceUnitType.PER_100G -> "per 100g"
                    PriceUnitType.PER_PIECE -> if (dto.listedGrams > 0) "${dto.listedGrams.toInt()}g ea" else "ea"
                    PriceUnitType.PER_PACK -> if (dto.listedGrams > 0) "${dto.listedGrams.toInt()}g pack" else "pack"
                }
            },
            parsedGramsFromLabel = dto.listedGrams.takeIf { it > 0.0 },
            imageUrl = null,
            observedAtText = "Your shelf log",
            isManualEntry = true
        )
    }
}
