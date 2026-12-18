package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.remote.BasketOfferMapDto
import com.example.data.remote.ChainFetchStatus
import com.example.data.remote.NzGroceryNetworkClient
import com.example.data.repository.BasketRepository
import com.example.data.repository.ManualPriceRepository
import com.example.data.repository.UserProfileRepository
import com.example.data.repository.WeightEstimateRepository
import com.example.domain.model.ComparisonGroup
import com.example.domain.model.DisplayUnit
import com.example.domain.model.NormalizedPriceResult
import com.example.domain.model.PriceUnitType
import com.example.domain.model.StoreChain
import com.example.domain.model.StoreProduct
import com.example.domain.model.TargetQuantityMode
import com.example.domain.normalization.WeightNormalizationEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface CompareUiState {
    data object Idle : CompareUiState
    data object Loading : CompareUiState
    data class Success(
        val query: String,
        val groups: List<ComparisonGroup>,
        val chainStatuses: List<ChainFetchStatus>,
        val cacheHits: Int,
        val aiCallsMade: Int,
        val rawProductCount: Int
    ) : CompareUiState
    data class Error(val message: String) : CompareUiState
}

class CompareViewModel(
    private val currentUserId: String,
    private val networkClient: NzGroceryNetworkClient,
    private val weightEstimateRepository: WeightEstimateRepository,
    private val basketRepository: BasketRepository,
    private val manualPriceRepository: ManualPriceRepository,
    private val userProfileRepository: UserProfileRepository
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedChains = MutableStateFlow(StoreChain.entries.toSet())
    val selectedChains: StateFlow<Set<StoreChain>> = _selectedChains.asStateFlow()

    private val _uiState = MutableStateFlow<CompareUiState>(CompareUiState.Idle)
    val uiState: StateFlow<CompareUiState> = _uiState.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _inspectingResult = MutableStateFlow<NormalizedPriceResult?>(null)
    val inspectingResult: StateFlow<NormalizedPriceResult?> = _inspectingResult.asStateFlow()

    val displayUnit: StateFlow<DisplayUnit> = userProfileRepository.observeProfile(currentUserId)
        .map { dto ->
            runCatching { DisplayUnit.valueOf(dto?.defaultUnit ?: "PER_KG") }
                .getOrDefault(DisplayUnit.PER_KG)
        }
        .catch { emit(DisplayUnit.PER_KG) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = DisplayUnit.PER_KG
        )

    private var lastPreferredStores: Map<StoreChain, String> = StoreChain.entries.associateWith { it.defaultBranch }
    private var lastRawProducts: List<StoreProduct> = emptyList()
    private var lastChainStatuses: List<ChainFetchStatus> = emptyList()

    init {
        viewModelScope.launch {
            userProfileRepository.observeProfile(currentUserId)
                .catch { /* logged in repository */ }
                .collect { profile ->
                    if (profile != null) {
                        lastPreferredStores = mapOf(
                            StoreChain.WOOLWORTHS to profile.preferredWoolworthsStore.ifBlank { StoreChain.WOOLWORTHS.defaultBranch },
                            StoreChain.PAKN_SAVE to profile.preferredPaknsaveStore.ifBlank { StoreChain.PAKN_SAVE.defaultBranch },
                            StoreChain.NEW_WORLD to profile.preferredNewWorldStore.ifBlank { StoreChain.NEW_WORLD.defaultBranch },
                            StoreChain.FRESH_CHOICE to profile.preferredFreshChoiceStore.ifBlank { StoreChain.FRESH_CHOICE.defaultBranch }
                        )
                    }
                }
        }
    }

    fun onQueryChanged(newQuery: String) {
        _searchQuery.value = newQuery
    }

    fun toggleChainFilter(chain: StoreChain) {
        val current = _selectedChains.value
        val updated = if (chain in current) {
            if (current.size > 1) current - chain else current
        } else {
            current + chain
        }
        _selectedChains.value = updated
        if (lastRawProducts.isNotEmpty()) {
            viewModelScope.launch {
                recomputeGroupsFromProducts(
                    query = _searchQuery.value,
                    rawProducts = lastRawProducts,
                    statuses = lastChainStatuses
                )
            }
        }
    }

    fun toggleDisplayUnit() {
        val next = if (displayUnit.value == DisplayUnit.PER_KG) DisplayUnit.PER_100G else DisplayUnit.PER_KG
        viewModelScope.launch {
            try {
                userProfileRepository.updateDefaultUnit(currentUserId, next)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _statusMessage.value = e.localizedMessage ?: "Failed to update display unit"
            }
        }
    }

    fun search(queryOverride: String? = null) {
        val query = (queryOverride ?: _searchQuery.value).trim()
        if (queryOverride != null) {
            _searchQuery.value = query
        }
        if (query.isBlank()) return

        viewModelScope.launch {
            _uiState.value = CompareUiState.Loading
            _statusMessage.value = null
            try {
                val scrapeResult = networkClient.searchProducts(query, lastPreferredStores)
                val manualMatches = manualPriceRepository.getManualPricesOnce(currentUserId)
                    .map { manualPriceRepository.toStoreProduct(it) }
                    .filter { it.title.contains(query, ignoreCase = true) }

                val combined = scrapeResult.products + manualMatches
                lastRawProducts = combined
                lastChainStatuses = scrapeResult.sourceStatus

                recomputeGroupsFromProducts(
                    query = query,
                    rawProducts = combined,
                    statuses = scrapeResult.sourceStatus
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Search failed for '$query'", e)
                _uiState.value = CompareUiState.Error(
                    e.localizedMessage ?: "Unable to fetch store prices right now."
                )
            }
        }
    }

    private suspend fun recomputeGroupsFromProducts(
        query: String,
        rawProducts: List<StoreProduct>,
        statuses: List<ChainFetchStatus>
    ) {
        val activeChains = _selectedChains.value
        val filtered = rawProducts.filter { it.chain in activeChains }
        var cacheHits = 0
        var aiCallsMade = 0
        var firstAiError: String? = null

        val normalizedList = mutableListOf<NormalizedPriceResult>()
        for (product in filtered) {
            val needsEstimate = product.unitType in setOf(PriceUnitType.PER_PIECE, PriceUnitType.PER_PACK) &&
                WeightNormalizationEngine.extractExplicitGrams(product) == null

            if (!needsEstimate) {
                WeightNormalizationEngine.normalize(product, null)?.let { normalizedList.add(it) }
            } else {
                try {
                    val estimate = weightEstimateRepository.getOrEstimateWeight(currentUserId, product)
                    if (estimate.servedFromCache) cacheHits++ else aiCallsMade++
                    WeightNormalizationEngine.normalize(product, estimate)?.let { normalizedList.add(it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Weight estimation failed for ${product.title}", e)
                    if (firstAiError == null) {
                        firstAiError = e.localizedMessage ?: "AI weight estimation failed."
                    }
                }
            }
        }

        if (firstAiError != null && normalizedList.isEmpty()) {
            _uiState.value = CompareUiState.Error(firstAiError)
            return
        }
        if (firstAiError != null) {
            _statusMessage.value = "Some piece-priced items could not be estimated: $firstAiError"
        }

        val groups = groupNormalizedProducts(normalizedList)
        _uiState.value = CompareUiState.Success(
            query = query,
            groups = groups,
            chainStatuses = statuses,
            cacheHits = cacheHits,
            aiCallsMade = aiCallsMade,
            rawProductCount = filtered.size
        )
    }

    private fun groupNormalizedProducts(items: List<NormalizedPriceResult>): List<ComparisonGroup> {
        if (items.isEmpty()) return emptyList()
        val buckets = LinkedHashMap<String, MutableList<NormalizedPriceResult>>()
        for (item in items) {
            val key = buildComparisonGroupKey(item.product.title)
            buckets.getOrPut(key) { mutableListOf() }.add(item)
        }
        return buckets.entries.map { (key, offers) ->
            val sortedOffers = offers.sortedBy { it.midPricePerKg }
            val title = sortedOffers.first().product.title
            ComparisonGroup(
                groupKey = key,
                displayTitle = title,
                offerings = sortedOffers
            )
        }.sortedBy { it.cheapestOffer?.midPricePerKg ?: Double.MAX_VALUE }
    }

    private fun buildComparisonGroupKey(title: String): String {
        val tokens = WeightNormalizationEngine.normalizeText(title)
            .split(" ")
            .filter { token ->
                token.length > 2 &&
                    token !in STOP_WORDS &&
                    !token.all { it.isDigit() } &&
                    !token.endsWith("g") &&
                    !token.endsWith("kg") &&
                    !token.endsWith("ml")
            }
            .distinct()
            .sorted()
            .take(3)
        return if (tokens.isNotEmpty()) tokens.joinToString("_") else WeightNormalizationEngine.normalizeText(title)
    }

    fun openWeightInspector(result: NormalizedPriceResult) {
        _inspectingResult.value = result
    }

    fun closeWeightInspector() {
        _inspectingResult.value = null
    }

    fun saveUserWeightOverride(
        result: NormalizedPriceResult,
        minGrams: Double,
        typicalGrams: Double,
        maxGrams: Double
    ) {
        val currentEstimate = result.estimate ?: return
        viewModelScope.launch {
            try {
                weightEstimateRepository.saveUserOverride(
                    userId = currentUserId,
                    existingEstimate = currentEstimate,
                    minGrams = minGrams,
                    typicalGrams = typicalGrams,
                    maxGrams = maxGrams
                )
                _inspectingResult.value = null
                _statusMessage.value = "Saved custom weight (${typicalGrams.toInt()}g) to cloud cache."
                if (lastRawProducts.isNotEmpty()) {
                    recomputeGroupsFromProducts(
                        query = _searchQuery.value,
                        rawProducts = lastRawProducts,
                        statuses = lastChainStatuses
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _statusMessage.value = e.localizedMessage ?: "Failed to save weight override."
            }
        }
    }

    fun logManualShelfPrice(
        chain: StoreChain,
        storeBranch: String,
        productName: String,
        price: Double,
        unitType: PriceUnitType,
        listedGrams: Double,
        sizeLabel: String
    ) {
        viewModelScope.launch {
            try {
                manualPriceRepository.addManualPrice(
                    userId = currentUserId,
                    chain = chain,
                    storeBranch = storeBranch,
                    productName = productName,
                    price = price,
                    unitType = unitType,
                    listedGrams = listedGrams,
                    sizeLabel = sizeLabel
                )
                _statusMessage.value = "Logged \"$productName\" at ${chain.displayName}."
                if (_searchQuery.value.isNotBlank()) {
                    search(_searchQuery.value)
                } else {
                    val manual = manualPriceRepository.getManualPricesOnce(currentUserId)
                        .map { manualPriceRepository.toStoreProduct(it) }
                    lastRawProducts = manual
                    recomputeGroupsFromProducts(
                        query = productName,
                        rawProducts = manual,
                        statuses = emptyList()
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _statusMessage.value = e.localizedMessage ?: "Failed to save shelf price."
            }
        }
    }

    fun addToActiveBasket(
        group: ComparisonGroup,
        targetMode: TargetQuantityMode,
        targetQuantity: Double
    ) {
        viewModelScope.launch {
            try {
                val baskets = basketRepository.observeBaskets(currentUserId).first()
                val basketId = if (baskets.isNotEmpty()) {
                    baskets.first().id
                } else {
                    basketRepository.createBasket(currentUserId, "Weekly Groceries")
                }

                val offerDtos = group.offerings.take(8).map { norm ->
                    BasketOfferMapDto(
                        chain = norm.product.chain.name,
                        branchName = norm.product.branchName,
                        sku = norm.product.sku,
                        title = norm.product.title,
                        rawPrice = norm.product.rawPrice,
                        unitType = norm.product.unitType.name,
                        rawSizeLabel = norm.product.rawSizeLabel,
                        calculationMode = norm.calculationMode.name,
                        minPricePerKg = norm.minPricePerKg,
                        midPricePerKg = norm.midPricePerKg,
                        maxPricePerKg = norm.maxPricePerKg,
                        minGramsUsed = norm.minGramsUsed ?: 1000.0,
                        typicalGramsUsed = norm.typicalGramsUsed ?: 1000.0,
                        maxGramsUsed = norm.maxGramsUsed ?: 1000.0,
                        productFingerprint = norm.productFingerprint
                    )
                }

                basketRepository.addBasketItem(
                    userId = currentUserId,
                    basketId = basketId,
                    queryName = group.displayTitle,
                    targetMode = targetMode,
                    targetQuantity = targetQuantity,
                    offers = offerDtos
                )
                _statusMessage.value = "Added \"${group.displayTitle}\" to your basket."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _statusMessage.value = e.localizedMessage ?: "Failed to add item to basket."
            }
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    private companion object {
        const val TAG = "CompareVM"
        val STOP_WORDS = setOf(
            "the", "and", "with", "fresh", "loose", "each", "pack", "bag",
            "nz", "new", "zealand", "countdown", "woolworths", "paknsave", "pams", "value"
        )
    }
}
