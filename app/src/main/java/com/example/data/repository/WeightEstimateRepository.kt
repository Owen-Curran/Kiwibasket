package com.example.data.repository

import android.util.Log
import com.example.data.local.WeightEstimateDao
import com.example.data.local.WeightEstimateEntity
import com.example.data.remote.WeightEstimateDto
import com.example.domain.model.StoreChain
import com.example.domain.model.StoreProduct
import com.example.domain.model.WeightConfidence
import com.example.domain.model.WeightEstimate
import com.example.domain.model.WeightSource
import com.example.domain.normalization.WeightNormalizationEngine
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

class WeightEstimateRepository(
    private val db: FirebaseFirestore,
    private val localDao: WeightEstimateDao? = null
) {
    private val weightSchema = Schema.obj(
        properties = mapOf(
            "minGrams" to Schema.double(
                description = "Conservative lower bound weight in grams for one sold piece or pack in NZ supermarkets"
            ),
            "typicalGrams" to Schema.double(
                description = "Most common typical weight in grams for one sold piece or pack in NZ supermarkets"
            ),
            "maxGrams" to Schema.double(
                description = "Upper bound weight in grams for one sold piece or pack in NZ supermarkets"
            ),
            "confidence" to Schema.enumeration(
                values = listOf("HIGH", "MEDIUM", "LOW"),
                description = "Estimation confidence based on standard NZ grocery sizes"
            ),
            "reasoning" to Schema.string(
                description = "Brief 1-sentence explanation of the NZ grocery weight estimate"
            )
        )
    )

    private val generativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = weightSchema
            }
        )
    }

    fun observeSavedEstimates(userId: String): Flow<List<WeightEstimate>> {
        val colRef = db.collection("users").document(userId).collection("weightEstimates")
        return colRef.snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    WeightEstimateDto::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ).map { dto -> dto.toDomain(servedFromCache = true) }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                handleFirestoreError(firestoreError ?: error, OperationType.LIST, colRef.path)
                throw error
            }
    }

    /**
     * Resolves a weight estimate using a two-tier quota-preserving cache:
     * 1) Local Room cache keyed by deterministic product fingerprint & exact product signature.
     * 2) Cloud Firestore cache under users/{uid}/weightEstimates/{fingerprint}.
     * 3) Only on cache miss (or if the product signature changed), invokes Gemini via Firebase AI Logic
     *    and stores the result in both Room and Firestore for future reuse.
     */
    suspend fun getOrEstimateWeight(
        userId: String,
        product: StoreProduct
    ): WeightEstimate {
        val signature = WeightNormalizationEngine.buildProductSignature(product)
        val fingerprint = WeightNormalizationEngine.computeFingerprint(signature)

        // Tier 1: Fast local Room cache
        localDao?.getByFingerprint(fingerprint)?.let { cached ->
            if (cached.productSignature == signature) {
                return cached.toDomain(servedFromCache = true)
            }
        }

        // Tier 2: Cloud Firestore cache (persists across reinstalls & devices)
        val docRef = db.collection("users").document(userId)
            .collection("weightEstimates").document(fingerprint)
        try {
            val snap = docRef.get().await()
            if (snap.exists()) {
                val dto = snap.toObject(
                    WeightEstimateDto::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                if (dto != null && dto.productSignature == signature && dto.minGrams > 0.0) {
                    val domain = dto.toDomain(servedFromCache = true)
                    localDao?.upsert(WeightEstimateEntity.fromDomain(domain))
                    return domain
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docRef.path)
        }

        // Tier 3: Cache miss -> Call Gemini via Firebase AI Logic
        val prompt = buildString {
            append("You are an expert on New Zealand supermarket groceries (Woolworths NZ, PAK'nSAVE, New World, FreshChoice). ")
            append("Estimate the realistic weight range in GRAMS for a single sold unit of this piece-priced or pack-priced product that does not list its weight on the label.\n")
            append("Product title: \"${product.title}\"\n")
            append("Store chain: ${product.chain.displayName}\n")
            append("Unit/size label: \"${product.rawSizeLabel}\" (${product.unitType.name})\n")
            append("Return minGrams, typicalGrams, maxGrams where 1 <= minGrams <= typicalGrams <= maxGrams <= 100000.")
        }

        val response = try {
            withTimeout(AI_TIMEOUT_MS) {
                generativeModel.generateContent(prompt)
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI weight estimation timed out for ${product.title}", e)
            throw IllegalStateException("Weight estimation timed out after 60 seconds. Please retry.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI weight estimation failed for ${product.title}", e)
            throw IllegalStateException(e.localizedMessage ?: "AI weight estimation failed.", e)
        }

        val jsonText = response.text?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("AI returned an empty weight estimate.")

        val json = JSONObject(jsonText)
        val rawMin = json.optDouble("minGrams", 100.0).coerceIn(1.0, 100000.0)
        val rawMax = json.optDouble("maxGrams", rawMin * 1.3).coerceIn(rawMin, 100000.0)
        val rawTyp = json.optDouble("typicalGrams", (rawMin + rawMax) / 2.0).coerceIn(rawMin, rawMax)
        val confidenceStr = json.optString("confidence", "MEDIUM").uppercase()
        val confidence = runCatching { WeightConfidence.valueOf(confidenceStr) }
            .getOrDefault(WeightConfidence.MEDIUM)
        val reasoning = json.optString("reasoning", "Estimated standard NZ supermarket unit weight.")
            .take(500)

        val newEstimate = WeightEstimate(
            fingerprint = fingerprint,
            productSignature = signature,
            productTitle = product.title.take(200),
            chain = product.chain,
            minGrams = rawMin,
            typicalGrams = rawTyp,
            maxGrams = rawMax,
            confidence = confidence,
            source = WeightSource.AI_ESTIMATED,
            reasoning = reasoning,
            servedFromCache = false
        )

        persistEstimate(userId, newEstimate)
        return newEstimate
    }

    suspend fun saveUserOverride(
        userId: String,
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
        persistEstimate(userId, updated)
        return updated
    }

    suspend fun deleteEstimate(userId: String, fingerprint: String) {
        localDao?.deleteByFingerprint(fingerprint)
        val docRef = db.collection("users").document(userId)
            .collection("weightEstimates").document(fingerprint)
        try {
            docRef.delete().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path)
            throw e
        }
    }

    private suspend fun persistEstimate(userId: String, estimate: WeightEstimate) {
        localDao?.upsert(WeightEstimateEntity.fromDomain(estimate))

        val docRef = db.collection("users").document(userId)
            .collection("weightEstimates").document(estimate.fingerprint)
        try {
            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                docRef.update(
                    mapOf(
                        "productSignature" to estimate.productSignature.take(300),
                        "productTitle" to estimate.productTitle.take(200),
                        "chain" to (estimate.chain?.name ?: "GENERIC"),
                        "minGrams" to estimate.minGrams,
                        "typicalGrams" to estimate.typicalGrams,
                        "maxGrams" to estimate.maxGrams,
                        "confidence" to estimate.confidence.name,
                        "source" to estimate.source.name,
                        "reasoning" to estimate.reasoning.take(500),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "fingerprint" to estimate.fingerprint,
                        "productSignature" to estimate.productSignature.take(300),
                        "productTitle" to estimate.productTitle.take(200),
                        "chain" to (estimate.chain?.name ?: "GENERIC"),
                        "minGrams" to estimate.minGrams,
                        "typicalGrams" to estimate.typicalGrams,
                        "maxGrams" to estimate.maxGrams,
                        "confidence" to estimate.confidence.name,
                        "source" to estimate.source.name,
                        "reasoning" to estimate.reasoning.take(500),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            throw e
        }
    }

    private fun WeightEstimateDto.toDomain(servedFromCache: Boolean): WeightEstimate {
        return WeightEstimate(
            fingerprint = fingerprint.ifBlank { id },
            productSignature = productSignature,
            productTitle = productTitle,
            chain = if (chain == "GENERIC") null else runCatching { StoreChain.valueOf(chain) }.getOrNull(),
            minGrams = minGrams,
            typicalGrams = typicalGrams,
            maxGrams = maxGrams,
            confidence = runCatching { WeightConfidence.valueOf(confidence) }.getOrDefault(WeightConfidence.MEDIUM),
            source = runCatching { WeightSource.valueOf(source) }.getOrDefault(WeightSource.AI_ESTIMATED),
            reasoning = reasoning,
            servedFromCache = servedFromCache
        )
    }

    private companion object {
        const val TAG = "WeightEstimateRepo"
        const val AI_TIMEOUT_MS = 60_000L
    }
}
