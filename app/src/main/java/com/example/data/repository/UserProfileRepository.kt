package com.example.data.repository

import com.example.data.local.UserProfileDao
import com.example.data.local.UserProfileDto
import com.example.data.local.UserProfileEntity
import com.example.domain.model.DisplayUnit
import com.example.domain.model.StoreChain
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class UserProfileRepository(private val dao: UserProfileDao) {

    fun observeProfile(): Flow<UserProfileDto?> {
        return dao.observeProfile().map { entity -> entity?.toDto() }
    }

    suspend fun ensureProfileInitialized() {
        if (dao.getProfile() == null) {
            dao.upsert(UserProfileEntity.default())
        }
    }

    suspend fun updateStorePreference(
        chain: StoreChain,
        storeName: String
    ) {
        val now = System.currentTimeMillis()
        val existing = dao.getProfile() ?: UserProfileEntity.default(now)
        val trimmedStore = storeName.take(120)
        val updated = when (chain) {
            StoreChain.WOOLWORTHS -> existing.copy(preferredWoolworthsStore = trimmedStore, updatedAtMillis = now)
            StoreChain.PAKN_SAVE -> existing.copy(preferredPaknsaveStore = trimmedStore, updatedAtMillis = now)
            StoreChain.NEW_WORLD -> existing.copy(preferredNewWorldStore = trimmedStore, updatedAtMillis = now)
            StoreChain.FRESH_CHOICE -> existing.copy(preferredFreshChoiceStore = trimmedStore, updatedAtMillis = now)
        }
        dao.upsert(updated)
    }

    suspend fun updateDefaultUnit(unit: DisplayUnit) {
        val now = System.currentTimeMillis()
        val existing = dao.getProfile() ?: UserProfileEntity.default(now)
        dao.upsert(
            existing.copy(
                defaultUnit = unit.name,
                updatedAtMillis = now
            )
        )
    }
}
