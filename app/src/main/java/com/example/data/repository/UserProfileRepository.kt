package com.example.data.repository

import com.example.data.remote.UserProfileDto
import com.example.domain.model.DisplayUnit
import com.example.domain.model.StoreChain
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

class UserProfileRepository(private val db: FirebaseFirestore) {

    fun observeProfile(userId: String): Flow<UserProfileDto?> {
        val docRef = db.collection("users").document(userId)
        return docRef.snapshots()
            .map { snapshot ->
                if (snapshot.exists()) {
                    snapshot.toObject(
                        UserProfileDto::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                } else {
                    null
                }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                handleFirestoreError(firestoreError ?: error, OperationType.GET, docRef.path)
                throw error
            }
    }

    suspend fun ensureProfileInitialized(userId: String, displayName: String) {
        val docRef = db.collection("users").document(userId)
        try {
            val snap = docRef.get().await()
            if (!snap.exists()) {
                val safeName = displayName.ifBlank { "Kiwi Shopper" }.take(100)
                val payload = mapOf(
                    "userId" to userId,
                    "displayName" to safeName,
                    "defaultUnit" to DisplayUnit.PER_KG.name,
                    "preferredWoolworthsStore" to StoreChain.WOOLWORTHS.defaultBranch,
                    "preferredPaknsaveStore" to StoreChain.PAKN_SAVE.defaultBranch,
                    "preferredNewWorldStore" to StoreChain.NEW_WORLD.defaultBranch,
                    "preferredFreshChoiceStore" to StoreChain.FRESH_CHOICE.defaultBranch,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            throw e
        }
    }

    suspend fun updateStorePreference(
        userId: String,
        chain: StoreChain,
        storeName: String
    ) {
        val field = when (chain) {
            StoreChain.WOOLWORTHS -> "preferredWoolworthsStore"
            StoreChain.PAKN_SAVE -> "preferredPaknsaveStore"
            StoreChain.NEW_WORLD -> "preferredNewWorldStore"
            StoreChain.FRESH_CHOICE -> "preferredFreshChoiceStore"
        }
        val docRef = db.collection("users").document(userId)
        try {
            docRef.update(
                mapOf(
                    field to storeName.take(120),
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

    suspend fun updateDefaultUnit(userId: String, unit: DisplayUnit) {
        val docRef = db.collection("users").document(userId)
        try {
            docRef.update(
                mapOf(
                    "defaultUnit" to unit.name,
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
}
