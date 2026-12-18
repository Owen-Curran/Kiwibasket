package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.remote.BasketItemDto
import com.example.data.remote.ShoppingBasketDto
import com.example.data.repository.BasketRepository
import com.example.data.repository.WeightEstimateRepository
import com.example.domain.model.CalculationMode
import com.example.domain.model.NormalizedPriceResult
import com.example.domain.model.PriceUnitType
import com.example.domain.model.StoreChain
import com.example.domain.model.StoreProduct
import com.example.domain.model.TargetQuantityMode
import com.example.domain.model.WeightEstimate
import com.example.domain.model.WeightSource
import com.example.domain.normalization.WeightNormalizationEngine
import com.example.domain.optimizer.BasketLineOptimizationInput
import com.example.domain.optimizer.BasketOptimizationReport
import com.example.domain.optimizer.BasketOptimizerEngine
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface BasketUiState {
    data object Loading : BasketUiState
    data class Ready(
        val baskets: List<ShoppingBasketDto>,
        val selectedBasketId: String?,
        val items: List<BasketLineOptimizationInput>,
        val report: BasketOptimizationReport
    ) : BasketUiState
    data class Error(val message: String) : BasketUiState
}

class BasketViewModel(
    private val currentUserId: String,
    private val basketRepository: BasketRepository,
    private val weightEstimateRepository: WeightEstimateRepository
) : ViewModel() {

    private val _selectedBasketId = MutableStateFlow<String?>(null)
    private val _actionError = MutableStateFlow<String?>(null)
    val actionError: StateFlow<String?> = _actionError.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val basketsFlow = basketRepository.observeBaskets(currentUserId)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val activeItemsFlow = combine(basketsFlow, _selectedBasketId) { baskets, chosenId ->
        val effectiveId = chosenId?.takeIf { id -> baskets.any { it.id == id } }
            ?: baskets.firstOrNull()?.id
        baskets to effectiveId
    }.flatMapLatest { (baskets, effectiveId) ->
        if (effectiveId == null) {
            flowOf(Triple(baskets, null, emptyList<BasketItemDto>()))
        } else {
            basketRepository.observeBasketItems(currentUserId, effectiveId)
                .map { items -> Triple(baskets, effectiveId, items) }
        }
    }

    private val savedEstimatesFlow = weightEstimateRepository.observeSavedEstimates(currentUserId)
        .catch { emit(emptyList()) }

    val uiState: StateFlow<BasketUiState> = combine(activeItemsFlow, savedEstimatesFlow) { triple, estimates ->
        val (baskets, selectedId, itemDtos) = triple
        val estimateMap = estimates.associateBy { it.fingerprint }
        val lines = itemDtos.map { dto -> mapDtoToOptimizationInput(dto, estimateMap) }
        val report = BasketOptimizerEngine.optimize(lines)
        BasketUiState.Ready(
            baskets = baskets,
            selectedBasketId = selectedId,
            items = lines,
            report = report
        ) as BasketUiState
    }.catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, "Error observing baskets", rootError)
        emit(BasketUiState.Error(rootError.message ?: "Failed to load baskets"))
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = BasketUiState.Loading
    )

    private fun mapDtoToOptimizationInput(
        dto: BasketItemDto,
        estimateMap: Map<String, WeightEstimate>
    ): BasketLineOptimizationInput {
        val mode = runCatching { TargetQuantityMode.valueOf(dto.targetMode) }
            .getOrDefault(TargetQuantityMode.BY_WEIGHT_GRAMS)

        val offers = dto.offers.map { offer ->
            val chain = runCatching { StoreChain.valueOf(offer.chain) }.getOrDefault(StoreChain.WOOLWORTHS)
            val unitType = runCatching { PriceUnitType.valueOf(offer.unitType) }.getOrDefault(PriceUnitType.PER_KG)
            val product = StoreProduct(
                id = "${chain.shortCode}_${offer.sku}",
                chain = chain,
                branchName = offer.branchName,
                sku = offer.sku,
                title = offer.title,
                rawPrice = offer.rawPrice,
                unitType = unitType,
                rawSizeLabel = offer.rawSizeLabel
            )

            // Re-apply latest cached/overridden weight estimate if present for this fingerprint
            val liveEstimate = estimateMap[offer.productFingerprint]
            if (liveEstimate != null && unitType in setOf(PriceUnitType.PER_PIECE, PriceUnitType.PER_PACK) &&
                WeightNormalizationEngine.extractExplicitGrams(product) == null
            ) {
                WeightNormalizationEngine.normalize(product, liveEstimate) ?: buildSavedNormalized(product, offer)
            } else {
                buildSavedNormalized(product, offer)
            }
        }

        return BasketLineOptimizationInput(
            itemId = dto.id,
            queryName = dto.queryName,
            targetMode = mode,
            targetQuantity = dto.targetQuantity,
            checked = dto.checked,
            offers = offers
        )
    }

    private fun buildSavedNormalized(
        product: StoreProduct,
        offer: com.example.data.remote.BasketOfferMapDto
    ): NormalizedPriceResult {
        val calcMode = runCatching { CalculationMode.valueOf(offer.calculationMode) }
            .getOrDefault(CalculationMode.EXACT_WEIGHT)
        return NormalizedPriceResult(
            product = product,
            calculationMode = calcMode,
            minPricePerKg = offer.minPricePerKg,
            midPricePerKg = offer.midPricePerKg,
            maxPricePerKg = offer.maxPricePerKg,
            minGramsUsed = offer.minGramsUsed,
            typicalGramsUsed = offer.typicalGramsUsed,
            maxGramsUsed = offer.maxGramsUsed,
            productFingerprint = offer.productFingerprint,
            estimate = null
        )
    }

    fun selectBasket(basketId: String) {
        _selectedBasketId.value = basketId
    }

    fun createBasket(name: String) {
        viewModelScope.launch {
            try {
                val id = basketRepository.createBasket(currentUserId, name)
                _selectedBasketId.value = id
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = e.localizedMessage ?: "Could not create basket"
            }
        }
    }

    fun deleteBasket(basketId: String) {
        viewModelScope.launch {
            try {
                basketRepository.deleteBasket(currentUserId, basketId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = e.localizedMessage ?: "Could not delete basket"
            }
        }
    }

    fun updateItemQuantity(
        basketId: String,
        itemId: String,
        targetMode: TargetQuantityMode,
        targetQuantity: Double
    ) {
        viewModelScope.launch {
            try {
                basketRepository.updateBasketItemQuantity(
                    userId = currentUserId,
                    basketId = basketId,
                    itemId = itemId,
                    targetMode = targetMode,
                    targetQuantity = targetQuantity
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = e.localizedMessage ?: "Could not update item quantity"
            }
        }
    }

    fun toggleItemChecked(basketId: String, itemId: String, checked: Boolean) {
        viewModelScope.launch {
            try {
                basketRepository.toggleBasketItemChecked(currentUserId, basketId, itemId, checked)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = e.localizedMessage ?: "Could not update item"
            }
        }
    }

    fun deleteItem(basketId: String, itemId: String) {
        viewModelScope.launch {
            try {
                basketRepository.deleteBasketItem(currentUserId, basketId, itemId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = e.localizedMessage ?: "Could not remove item"
            }
        }
    }

    fun clearActionError() {
        _actionError.value = null
    }

    private companion object {
        const val TAG = "BasketVM"
    }
}
