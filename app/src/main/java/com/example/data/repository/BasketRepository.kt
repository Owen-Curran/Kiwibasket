package com.example.data.repository

import com.example.data.remote.BasketItemDto
import com.example.data.remote.BasketOfferMapDto
import com.example.data.remote.ShoppingBasketDto
import com.example.domain.model.TargetQuantityMode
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

class BasketRepository(private val db: FirebaseFirestore) {

    fun observeBaskets(userId: String): Flow<List<ShoppingBasketDto>> {
        val colRef = db.collection("users").document(userId).collection("baskets")
        return colRef.snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    ShoppingBasketDto::class.java,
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

    fun observeBasketItems(userId: String, basketId: String): Flow<List<BasketItemDto>> {
        val colRef = db.collection("users").document(userId)
            .collection("baskets").document(basketId)
            .collection("items")
        return colRef.snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    BasketItemDto::class.java,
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

    suspend fun createBasket(userId: String, name: String): String {
        val docRef = db.collection("users").document(userId)
            .collection("baskets").document()
        val payload = mapOf(
            "name" to name.trim().ifBlank { "Weekly Basket" }.take(80),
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

    suspend fun renameBasket(userId: String, basketId: String, newName: String) {
        val docRef = db.collection("users").document(userId)
            .collection("baskets").document(basketId)
        try {
            docRef.update(
                mapOf(
                    "name" to newName.trim().ifBlank { "Weekly Basket" }.take(80),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            throw e
        }
    }

    suspend fun deleteBasket(userId: String, basketId: String) {
        val basketRef = db.collection("users").document(userId)
            .collection("baskets").document(basketId)
        try {
            val itemsSnap = basketRef.collection("items").get().await()
            for (doc in itemsSnap.documents) {
                doc.reference.delete().await()
            }
            basketRef.delete().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, basketRef.path)
            throw e
        }
    }

    suspend fun addBasketItem(
        userId: String,
        basketId: String,
        queryName: String,
        targetMode: TargetQuantityMode,
        targetQuantity: Double,
        offers: List<BasketOfferMapDto>
    ): String {
        val itemRef = db.collection("users").document(userId)
            .collection("baskets").document(basketId)
            .collection("items").document()
        val boundedOffers = offers.take(8).map { offer ->
            mapOf(
                "chain" to offer.chain,
                "branchName" to offer.branchName,
                "sku" to offer.sku,
                "title" to offer.title,
                "rawPrice" to offer.rawPrice,
                "unitType" to offer.unitType,
                "rawSizeLabel" to offer.rawSizeLabel,
                "calculationMode" to offer.calculationMode,
                "minPricePerKg" to offer.minPricePerKg,
                "midPricePerKg" to offer.midPricePerKg,
                "maxPricePerKg" to offer.maxPricePerKg,
                "minGramsUsed" to offer.minGramsUsed,
                "typicalGramsUsed" to offer.typicalGramsUsed,
                "maxGramsUsed" to offer.maxGramsUsed,
                "productFingerprint" to offer.productFingerprint
            )
        }
        val payload = mapOf(
            "queryName" to queryName.trim().take(160),
            "targetMode" to targetMode.name,
            "targetQuantity" to targetQuantity.coerceIn(0.1, 100000.0),
            "checked" to false,
            "offers" to boundedOffers,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        try {
            itemRef.set(payload).await()
            return itemRef.id
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, itemRef.path)
            throw e
        }
    }

    suspend fun updateBasketItemQuantity(
        userId: String,
        basketId: String,
        itemId: String,
        targetMode: TargetQuantityMode,
        targetQuantity: Double
    ) {
        val itemRef = db.collection("users").document(userId)
            .collection("baskets").document(basketId)
            .collection("items").document(itemId)
        try {
            itemRef.update(
                mapOf(
                    "targetMode" to targetMode.name,
                    "targetQuantity" to targetQuantity.coerceIn(0.1, 100000.0),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, itemRef.path)
            throw e
        }
    }

    suspend fun toggleBasketItemChecked(
        userId: String,
        basketId: String,
        itemId: String,
        checked: Boolean
    ) {
        val itemRef = db.collection("users").document(userId)
            .collection("baskets").document(basketId)
            .collection("items").document(itemId)
        try {
            itemRef.update(
                mapOf(
                    "checked" to checked,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, itemRef.path)
            throw e
        }
    }

    suspend fun deleteBasketItem(
        userId: String,
        basketId: String,
        itemId: String
    ) {
        val itemRef = db.collection("users").document(userId)
            .collection("baskets").document(basketId)
            .collection("items").document(itemId)
        try {
            itemRef.delete().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, itemRef.path)
            throw e
        }
    }
}
