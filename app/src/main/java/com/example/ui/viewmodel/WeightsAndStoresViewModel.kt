package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.remote.ManualPriceDto
import com.example.data.remote.NzGroceryNetworkClient
import com.example.data.remote.UserProfileDto
import com.example.data.repository.ManualPriceRepository
import com.example.data.repository.UserProfileRepository
import com.example.data.repository.WeightEstimateRepository
import com.example.domain.model.DisplayUnit
import com.example.domain.model.StoreChain
import com.example.domain.model.StoreLocation
import com.example.domain.model.WeightEstimate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class WeightsAndStoresViewModel(
    private val currentUserId: String,
    private val userProfileRepository: UserProfileRepository,
    private val weightEstimateRepository: WeightEstimateRepository,
    private val manualPriceRepository: ManualPriceRepository,
    private val networkClient: NzGroceryNetworkClient
) : ViewModel() {

    val profile: StateFlow<UserProfileDto?> = userProfileRepository.observeProfile(currentUserId)
        .catch { emit(null) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = null
        )

    val savedEstimates: StateFlow<List<WeightEstimate>> = weightEstimateRepository.observeSavedEstimates(currentUserId)
        .catch { emit(emptyList()) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val manualPrices: StateFlow<List<ManualPriceDto>> = manualPriceRepository.observeManualPrices(currentUserId)
        .catch { emit(emptyList()) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    private val _locations = MutableStateFlow<List<StoreLocation>>(networkClient.defaultFallbackLocations())
    val locations: StateFlow<List<StoreLocation>> = _locations.asStateFlow()

    private val _feedback = MutableStateFlow<String?>(null)
    val feedback: StateFlow<String?> = _feedback.asStateFlow()

    init {
        viewModelScope.launch {
            _locations.value = networkClient.fetchLocations()
        }
    }

    fun selectStoreBranch(chain: StoreChain, branchName: String) {
        viewModelScope.launch {
            try {
                userProfileRepository.updateStorePreference(currentUserId, chain, branchName)
                _feedback.value = "Preferred ${chain.displayName} set to $branchName"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _feedback.value = e.localizedMessage ?: "Failed to update store branch"
            }
        }
    }

    fun setDefaultUnit(unit: DisplayUnit) {
        viewModelScope.launch {
            try {
                userProfileRepository.updateDefaultUnit(currentUserId, unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _feedback.value = e.localizedMessage ?: "Failed to update unit preference"
            }
        }
    }

    fun updateEstimateRange(
        estimate: WeightEstimate,
        minGrams: Double,
        typicalGrams: Double,
        maxGrams: Double
    ) {
        viewModelScope.launch {
            try {
                weightEstimateRepository.saveUserOverride(
                    userId = currentUserId,
                    existingEstimate = estimate,
                    minGrams = minGrams,
                    typicalGrams = typicalGrams,
                    maxGrams = maxGrams
                )
                _feedback.value = "Updated ${estimate.productTitle} to ${typicalGrams.toInt()}g"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _feedback.value = e.localizedMessage ?: "Failed to update weight estimate"
            }
        }
    }

    fun deleteEstimate(fingerprint: String) {
        viewModelScope.launch {
            try {
                weightEstimateRepository.deleteEstimate(currentUserId, fingerprint)
                _feedback.value = "Cleared cached weight estimate (will re-estimate on next miss)"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _feedback.value = e.localizedMessage ?: "Failed to delete cached estimate"
            }
        }
    }

    fun deleteManualPrice(priceId: String) {
        viewModelScope.launch {
            try {
                manualPriceRepository.deleteManualPrice(currentUserId, priceId)
                _feedback.value = "Removed shelf price entry"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _feedback.value = e.localizedMessage ?: "Failed to delete shelf price"
            }
        }
    }

    fun clearFeedback() {
        _feedback.value = null
    }
}
