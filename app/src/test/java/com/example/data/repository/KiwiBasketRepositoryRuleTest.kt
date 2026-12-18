package com.example.data.repository

import com.example.base.FirestoreEmulatorTestBase
import com.example.data.remote.BasketOfferMapDto
import com.example.domain.model.PriceUnitType
import com.example.domain.model.StoreChain
import com.example.domain.model.TargetQuantityMode
import com.example.domain.model.WeightConfidence
import com.example.domain.model.WeightEstimate
import com.example.domain.model.WeightSource
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class KiwiBasketRepositoryRuleTest : FirestoreEmulatorTestBase() {

    @Test
    fun profile_initAndUpdate_succeedsForOwner() = runBlocking {
        val uid = signInTestUser("alice_${UUID.randomUUID()}@test.com")
        val repo = UserProfileRepository(firestore)

        withTimeout(DEFAULT_TIMEOUT_MS) {
            repo.ensureProfileInitialized(uid, "Alice Kiwi")
            repo.updateStorePreference(uid, StoreChain.PAKN_SAVE, "PAK'nSAVE Kilbirnie")
        }

        val profile = withTimeout(FLOW_TIMEOUT_MS) {
            repo.observeProfile(uid).first { it != null }
        }
        assertEquals("PAK'nSAVE Kilbirnie", profile?.preferredPaknsaveStore)
    }

    @Test
    fun basket_createAddItemAndObserve_succeedsForOwner() = runBlocking {
        val uid = signInTestUser("alice_${UUID.randomUUID()}@test.com")
        val repo = BasketRepository(firestore)

        val basketId = withTimeout(DEFAULT_TIMEOUT_MS) {
            repo.createBasket(uid, "Weekly Groceries ${UUID.randomUUID().toString().take(4)}")
        }
        assertTrue(basketId.isNotBlank())

        val itemId = withTimeout(DEFAULT_TIMEOUT_MS) {
            repo.addBasketItem(
                userId = uid,
                basketId = basketId,
                queryName = "Hass Avocado",
                targetMode = TargetQuantityMode.BY_PIECES,
                targetQuantity = 4.0,
                offers = listOf(
                    BasketOfferMapDto(
                        chain = StoreChain.PAKN_SAVE.name,
                        branchName = "PAK'nSAVE Albany",
                        sku = "av_1",
                        title = "Loose Hass Avocado",
                        rawPrice = 1.99,
                        unitType = PriceUnitType.PER_PIECE.name,
                        rawSizeLabel = "ea",
                        calculationMode = "AI_ESTIMATED_RANGE",
                        minPricePerKg = 9.05,
                        midPricePerKg = 11.06,
                        maxPricePerKg = 13.27,
                        minGramsUsed = 150.0,
                        typicalGramsUsed = 180.0,
                        maxGramsUsed = 220.0,
                        productFingerprint = "fp_test_avo"
                    )
                )
            )
        }
        assertTrue(itemId.isNotBlank())

        val items = withTimeout(FLOW_TIMEOUT_MS) {
            repo.observeBasketItems(uid, basketId).first { list -> list.any { it.id == itemId } }
        }
        assertEquals(1, items.size)
        assertEquals("Hass Avocado", items.first().queryName)
    }

    @Test
    fun basket_crossUserAccess_failsWithPermissionDenied() = runBlocking {
        val aliceUid = signInTestUser("alice_${UUID.randomUUID()}@test.com")
        val repo = BasketRepository(firestore)
        val basketId = withTimeout(DEFAULT_TIMEOUT_MS) {
            repo.createBasket(aliceUid, "Alice Private List")
        }

        // Switch to Bob
        signInTestUser("bob_${UUID.randomUUID()}@test.com")
        var thrown: Throwable? = null
        try {
            withTimeout(FLOW_TIMEOUT_MS) {
                repo.observeBasketItems(aliceUid, basketId).first()
            }
        } catch (e: Exception) {
            thrown = e
        }
        val firestoreEx = checkNotNull(thrown?.unwrapFirestoreException()) {
            "Expected FirebaseFirestoreException, got $thrown"
        }
        assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED, firestoreEx.code)
    }

    @Test
    fun manualPrices_unauthenticated_failsWithPermissionDenied() = runBlocking {
        auth.signOut()
        val repo = ManualPriceRepository(firestore)
        var thrown: Throwable? = null
        try {
            withTimeout(FLOW_TIMEOUT_MS) {
                repo.observeManualPrices("some_uid_123").first()
            }
        } catch (e: Exception) {
            thrown = e
        }
        val firestoreEx = checkNotNull(thrown?.unwrapFirestoreException()) {
            "Expected FirebaseFirestoreException, got $thrown"
        }
        assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED, firestoreEx.code)
    }

    @Test
    fun weightEstimate_saveUserOverride_persistsToFirestore() = runBlocking {
        val uid = signInTestUser("alice_${UUID.randomUUID()}@test.com")
        val repo = WeightEstimateRepository(firestore, localDao = null)
        val fp = "fp_${UUID.randomUUID().toString().replace("-", "").take(16)}"

        val seed = WeightEstimate(
            fingerprint = fp,
            productSignature = "WOOLWORTHS|broccoli head|PER_PIECE|ea",
            productTitle = "Broccoli Head",
            chain = StoreChain.WOOLWORTHS,
            minGrams = 250.0,
            typicalGrams = 320.0,
            maxGrams = 400.0,
            confidence = WeightConfidence.MEDIUM,
            source = WeightSource.AI_ESTIMATED,
            reasoning = "Standard NZ broccoli head averages 250-400g."
        )

        val saved = withTimeout(DEFAULT_TIMEOUT_MS) {
            repo.saveUserOverride(uid, seed, 280.0, 340.0, 410.0)
        }
        assertEquals(340.0, saved.typicalGrams, 0.01)

        val list = withTimeout(FLOW_TIMEOUT_MS) {
            repo.observeSavedEstimates(uid).first { items -> items.any { it.fingerprint == fp } }
        }
        assertEquals(WeightSource.USER_OVERRIDE, list.first { it.fingerprint == fp }.source)
    }

    private companion object {
        const val DEFAULT_TIMEOUT_MS = 6000L
        const val FLOW_TIMEOUT_MS = 4000L
    }
}
