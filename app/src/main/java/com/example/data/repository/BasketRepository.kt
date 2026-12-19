package com.example.data.repository

import com.example.data.local.BasketDao
import com.example.data.local.BasketItemDto
import com.example.data.local.BasketItemEntity
import com.example.data.local.BasketOfferJsonCodec
import com.example.data.local.BasketOfferMapDto
import com.example.data.local.ShoppingBasketDto
import com.example.data.local.ShoppingBasketEntity
import com.example.domain.model.TargetQuantityMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class BasketRepository(private val dao: BasketDao) {

    fun observeBaskets(): Flow<List<ShoppingBasketDto>> {
        return dao.observeBaskets().map { list -> list.map { it.toDto() } }
    }

    fun observeBasketItems(basketId: String): Flow<List<BasketItemDto>> {
        return dao.observeBasketItems(basketId).map { list -> list.map { it.toDto() } }
    }

    suspend fun createBasket(name: String): String {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val entity = ShoppingBasketEntity(
            id = id,
            name = name.trim().ifBlank { "Weekly Basket" }.take(80),
            createdAtMillis = now,
            updatedAtMillis = now
        )
        dao.upsertBasket(entity)
        return id
    }

    suspend fun renameBasket(basketId: String, newName: String) {
        dao.renameBasket(
            basketId = basketId,
            name = newName.trim().ifBlank { "Weekly Basket" }.take(80),
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    suspend fun deleteBasket(basketId: String) {
        dao.deleteBasket(basketId)
    }

    suspend fun addBasketItem(
        basketId: String,
        queryName: String,
        targetMode: TargetQuantityMode,
        targetQuantity: Double,
        offers: List<BasketOfferMapDto>
    ): String {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val entity = BasketItemEntity(
            id = id,
            basketId = basketId,
            queryName = queryName.trim().take(160),
            targetMode = targetMode.name,
            targetQuantity = targetQuantity.coerceIn(0.1, 100000.0),
            checked = false,
            offersJson = BasketOfferJsonCodec.encode(offers.take(8)),
            createdAtMillis = now,
            updatedAtMillis = now
        )
        dao.upsertItem(entity)
        return id
    }

    suspend fun updateBasketItemQuantity(
        basketId: String,
        itemId: String,
        targetMode: TargetQuantityMode,
        targetQuantity: Double
    ) {
        dao.updateItemQuantity(
            itemId = itemId,
            targetMode = targetMode.name,
            targetQuantity = targetQuantity.coerceIn(0.1, 100000.0),
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    suspend fun toggleBasketItemChecked(
        basketId: String,
        itemId: String,
        checked: Boolean
    ) {
        dao.updateItemChecked(
            itemId = itemId,
            checked = checked,
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    suspend fun deleteBasketItem(
        basketId: String,
        itemId: String
    ) {
        dao.deleteItem(itemId)
    }
}
