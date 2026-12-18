package com.example.data.repository

import com.example.data.remote.ManualPriceDto
import com.example.domain.model.PriceUnitType
import com.example.domain.model.StoreChain
import com.example.domain.model.StoreProduct
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class ManualPriceRepository(private val db: FirebaseFirestore) {

    fun observeManualPrices(userId: String): Flow<List<ManualPriceDto>> {
        val colRef = db.collection("users").document(userId).collection("manualPrices")
        return colRef.snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    ManualPriceDto::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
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

    suspend fun getManualPricesOnce(userId: String): List<ManualPriceDto> {
        val colRef = db.collection("users").document(userId).collection("manualPrices")
        return try {
            colRef.get().await().toObjects(
                ManualPriceDto::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, colRef.path)
            emptyList()
        }
    }

    suspend fun addManualPrice(
        userId: String,
        chain: StoreChain,
        storeBranch: String,
        productName: String,
        price: Double,
        unitType: PriceUnitType,
        listedGrams: Double,
        sizeLabel: String
    ): String {
        val docRef = db.collection("users").document(userId)
            .collection("manualPrices").document()
        val payload = mapOf(
            "chain" to chain.name,
            "storeBranch" to storeBranch.trim().ifBlank { chain.defaultBranch }.take(120),
            "productName" to productName.trim().take(160),
            "price" to price.coerceIn(0.01, 5000.0),
            "unitType" to unitType.name,
            "listedGrams" to listedGrams.coerceIn(0.0, 100000.0),
            "sizeLabel" to sizeLabel.trim().take(60),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        try {
            docRef.set(payload).await()
            return docRef.id
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            throw e
        }
    }

    suspend fun deleteManualPrice(userId: String, priceId: String) {
        val docRef = db.collection("users").document(userId)
            .collection("manualPrices").document(priceId)
        try {
            docRef.delete().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path)
            throw e
        }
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
