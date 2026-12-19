package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.domain.model.StoreChain
import com.example.domain.model.WeightConfidence
import com.example.domain.model.WeightEstimate
import com.example.domain.model.WeightSource
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "user_profile")
data class UserProfileEntity(
    @PrimaryKey val id: String = UserProfileDto.LOCAL_PROFILE_ID,
    val displayName: String,
    val defaultUnit: String,
    val preferredWoolworthsStore: String,
    val preferredPaknsaveStore: String,
    val preferredNewWorldStore: String,
    val preferredFreshChoiceStore: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
) {
    fun toDto(): UserProfileDto {
        return UserProfileDto(
            id = id,
            displayName = displayName,
            defaultUnit = defaultUnit,
            preferredWoolworthsStore = preferredWoolworthsStore,
            preferredPaknsaveStore = preferredPaknsaveStore,
            preferredNewWorldStore = preferredNewWorldStore,
            preferredFreshChoiceStore = preferredFreshChoiceStore,
            createdAtMillis = createdAtMillis,
            updatedAtMillis = updatedAtMillis
        )
    }

    companion object {
        fun default(nowMillis: Long = System.currentTimeMillis()): UserProfileEntity {
            return UserProfileEntity(
                id = UserProfileDto.LOCAL_PROFILE_ID,
                displayName = UserProfileDto.DEFAULT_DISPLAY_NAME,
                defaultUnit = "PER_KG",
                preferredWoolworthsStore = StoreChain.WOOLWORTHS.defaultBranch,
                preferredPaknsaveStore = StoreChain.PAKN_SAVE.defaultBranch,
                preferredNewWorldStore = StoreChain.NEW_WORLD.defaultBranch,
                preferredFreshChoiceStore = StoreChain.FRESH_CHOICE.defaultBranch,
                createdAtMillis = nowMillis,
                updatedAtMillis = nowMillis
            )
        }
    }
}

@Entity(tableName = "weight_estimates")
data class WeightEstimateEntity(
    @PrimaryKey val fingerprint: String,
    val productSignature: String,
    val productTitle: String,
    val chainName: String,
    val minGrams: Double,
    val typicalGrams: Double,
    val maxGrams: Double,
    val confidence: String,
    val source: String,
    val reasoning: String,
    val updatedAtMillis: Long
) {
    fun toDomain(servedFromCache: Boolean = true): WeightEstimate {
        return WeightEstimate(
            fingerprint = fingerprint,
            productSignature = productSignature,
            productTitle = productTitle,
            chain = if (chainName == "GENERIC") null else runCatching { StoreChain.valueOf(chainName) }.getOrNull(),
            minGrams = minGrams,
            typicalGrams = typicalGrams,
            maxGrams = maxGrams,
            confidence = runCatching { WeightConfidence.valueOf(confidence) }.getOrDefault(WeightConfidence.MEDIUM),
            source = runCatching { WeightSource.valueOf(source) }.getOrDefault(WeightSource.AI_ESTIMATED),
            reasoning = reasoning,
            servedFromCache = servedFromCache
        )
    }

    companion object {
        fun fromDomain(estimate: WeightEstimate): WeightEstimateEntity {
            return WeightEstimateEntity(
                fingerprint = estimate.fingerprint,
                productSignature = estimate.productSignature,
                productTitle = estimate.productTitle,
                chainName = estimate.chain?.name ?: "GENERIC",
                minGrams = estimate.minGrams,
                typicalGrams = estimate.typicalGrams,
                maxGrams = estimate.maxGrams,
                confidence = estimate.confidence.name,
                source = estimate.source.name,
                reasoning = estimate.reasoning,
                updatedAtMillis = System.currentTimeMillis()
            )
        }
    }
}

@Entity(tableName = "shopping_baskets")
data class ShoppingBasketEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
) {
    fun toDto(): ShoppingBasketDto {
        return ShoppingBasketDto(
            id = id,
            name = name,
            createdAtMillis = createdAtMillis,
            updatedAtMillis = updatedAtMillis
        )
    }
}

@Entity(
    tableName = "basket_items",
    foreignKeys = [
        ForeignKey(
            entity = ShoppingBasketEntity::class,
            parentColumns = ["id"],
            childColumns = ["basketId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("basketId")]
)
data class BasketItemEntity(
    @PrimaryKey val id: String,
    val basketId: String,
    val queryName: String,
    val targetMode: String,
    val targetQuantity: Double,
    val checked: Boolean,
    val offersJson: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
) {
    fun toDto(): BasketItemDto {
        return BasketItemDto(
            id = id,
            queryName = queryName,
            targetMode = targetMode,
            targetQuantity = targetQuantity,
            checked = checked,
            offers = BasketOfferJsonCodec.decode(offersJson),
            createdAtMillis = createdAtMillis,
            updatedAtMillis = updatedAtMillis
        )
    }
}

@Entity(tableName = "manual_prices")
data class ManualPriceEntity(
    @PrimaryKey val id: String,
    val chain: String,
    val storeBranch: String,
    val productName: String,
    val price: Double,
    val unitType: String,
    val listedGrams: Double,
    val sizeLabel: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
) {
    fun toDto(): ManualPriceDto {
        return ManualPriceDto(
            id = id,
            chain = chain,
            storeBranch = storeBranch,
            productName = productName,
            price = price,
            unitType = unitType,
            listedGrams = listedGrams,
            sizeLabel = sizeLabel,
            createdAtMillis = createdAtMillis,
            updatedAtMillis = updatedAtMillis
        )
    }
}

@Dao
interface UserProfileDao {
    @Query("SELECT * FROM user_profile WHERE id = :id LIMIT 1")
    fun observeProfile(id: String = UserProfileDto.LOCAL_PROFILE_ID): Flow<UserProfileEntity?>

    @Query("SELECT * FROM user_profile WHERE id = :id LIMIT 1")
    suspend fun getProfile(id: String = UserProfileDto.LOCAL_PROFILE_ID): UserProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: UserProfileEntity)
}

@Dao
interface WeightEstimateDao {
    @Query("SELECT * FROM weight_estimates WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun getByFingerprint(fingerprint: String): WeightEstimateEntity?

    @Query("SELECT * FROM weight_estimates ORDER BY updatedAtMillis DESC")
    fun observeAll(): Flow<List<WeightEstimateEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WeightEstimateEntity)

    @Query("DELETE FROM weight_estimates WHERE fingerprint = :fingerprint")
    suspend fun deleteByFingerprint(fingerprint: String)

    @Query("DELETE FROM weight_estimates")
    suspend fun clearAll()
}

@Dao
interface BasketDao {
    @Query("SELECT * FROM shopping_baskets ORDER BY createdAtMillis ASC")
    fun observeBaskets(): Flow<List<ShoppingBasketEntity>>

    @Query("SELECT * FROM basket_items WHERE basketId = :basketId ORDER BY createdAtMillis ASC")
    fun observeBasketItems(basketId: String): Flow<List<BasketItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBasket(entity: ShoppingBasketEntity)

    @Query("UPDATE shopping_baskets SET name = :name, updatedAtMillis = :updatedAtMillis WHERE id = :basketId")
    suspend fun renameBasket(basketId: String, name: String, updatedAtMillis: Long)

    @Query("DELETE FROM shopping_baskets WHERE id = :basketId")
    suspend fun deleteBasket(basketId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItem(entity: BasketItemEntity)

    @Query("UPDATE basket_items SET targetMode = :targetMode, targetQuantity = :targetQuantity, updatedAtMillis = :updatedAtMillis WHERE id = :itemId")
    suspend fun updateItemQuantity(itemId: String, targetMode: String, targetQuantity: Double, updatedAtMillis: Long)

    @Query("UPDATE basket_items SET checked = :checked, updatedAtMillis = :updatedAtMillis WHERE id = :itemId")
    suspend fun updateItemChecked(itemId: String, checked: Boolean, updatedAtMillis: Long)

    @Query("DELETE FROM basket_items WHERE id = :itemId")
    suspend fun deleteItem(itemId: String)
}

@Dao
interface ManualPriceDao {
    @Query("SELECT * FROM manual_prices ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<ManualPriceEntity>>

    @Query("SELECT * FROM manual_prices ORDER BY createdAtMillis DESC")
    suspend fun getAllOnce(): List<ManualPriceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ManualPriceEntity)

    @Query("DELETE FROM manual_prices WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Database(
    entities = [
        UserProfileEntity::class,
        WeightEstimateEntity::class,
        ShoppingBasketEntity::class,
        BasketItemEntity::class,
        ManualPriceEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class KiwiBasketDatabase : RoomDatabase() {
    abstract fun userProfileDao(): UserProfileDao
    abstract fun weightEstimateDao(): WeightEstimateDao
    abstract fun basketDao(): BasketDao
    abstract fun manualPriceDao(): ManualPriceDao

    companion object {
        @Volatile
        private var INSTANCE: KiwiBasketDatabase? = null

        fun getInstance(context: Context): KiwiBasketDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    KiwiBasketDatabase::class.java,
                    "kiwibasket_local.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
