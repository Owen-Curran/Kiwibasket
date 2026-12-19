package com.example.data.repository

import com.example.data.local.WeightEstimateDao
import com.example.data.local.WeightEstimateEntity
import com.example.domain.model.StoreProduct
import com.example.domain.model.WeightConfidence
import com.example.domain.model.WeightEstimate
import com.example.domain.model.WeightSource
import com.example.domain.normalization.LocalWeightEstimator
import com.example.domain.normalization.WeightNormalizationEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class WeightEstimateRepository(
    private val localDao: WeightEstimateDao
) {
    fun observeSavedEstimates(): Flow<List<WeightEstimate>> {
        return localDao.observeAll().map { entities ->
            entities.map { it.toDomain(servedFromCache = true) }
        }
    }

    /**
     * Resolves a weight estimate using the local Room cache keyed by deterministic product
     * fingerprint & exact product signature, falling back to LocalWeightEstimator on cache miss.
     */
    suspend fun getOrEstimateWeight(product: StoreProduct): WeightEstimate {
        val signature = WeightNormalizationEngine.buildProductSignature(product)
        val fingerprint = WeightNormalizationEngine.computeFingerprint(signature)

        localDao.getByFingerprint(fingerprint)?.let { cached ->
            if (cached.productSignature == signature && cached.minGrams > 0.0) {
                return cached.toDomain(servedFromCache = true)
            }
        }

        val newEstimate = LocalWeightEstimator.estimate(product)
        localDao.upsert(WeightEstimateEntity.fromDomain(newEstimate))
        return newEstimate
    }

    suspend fun saveUserOverride(
        existingEstimate: WeightEstimate,
        minGrams: Double,
        typicalGrams: Double,
        maxGrams: Double
    ): WeightEstimate {
        val safeMin = minGrams.coerceIn(1.0, 100000.0)
        val safeMax = maxGrams.coerceIn(safeMin, 100000.0)
        val safeTyp = typicalGrams.coerceIn(safeMin, safeMax)

        val updated = existingEstimate.copy(
            minGrams = safeMin,
            typicalGrams = safeTyp,
            maxGrams = safeMax,
            confidence = WeightConfidence.HIGH,
            source = WeightSource.USER_OVERRIDE,
            reasoning = "Adjusted by user (${safeMin.toInt()}g–${safeMax.toInt()}g, typical ${safeTyp.toInt()}g).",
            servedFromCache = false
        )
        localDao.upsert(WeightEstimateEntity.fromDomain(updated))
        return updated
    }

    suspend fun deleteEstimate(fingerprint: String) {
        localDao.deleteByFingerprint(fingerprint)
    }
}
