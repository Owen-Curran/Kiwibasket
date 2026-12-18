package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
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

@Database(
    entities = [WeightEstimateEntity::class],
    version = 1,
    exportSchema = false
)
abstract class WeightCacheDatabase : RoomDatabase() {
    abstract fun weightEstimateDao(): WeightEstimateDao

    companion object {
        @Volatile
        private var INSTANCE: WeightCacheDatabase? = null

        fun getInstance(context: Context): WeightCacheDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WeightCacheDatabase::class.java,
                    "kiwibasket_weight_cache.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
