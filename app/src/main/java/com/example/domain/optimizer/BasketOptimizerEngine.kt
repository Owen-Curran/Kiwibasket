package com.example.domain.optimizer

import com.example.domain.model.AdjustedBasketCost
import com.example.domain.model.NormalizedPriceResult
import com.example.domain.model.StoreChain
import com.example.domain.model.TargetQuantityMode
import com.example.domain.normalization.WeightNormalizationEngine

data class BasketLineOptimizationInput(
    val itemId: String,
    val queryName: String,
    val targetMode: TargetQuantityMode,
    val targetQuantity: Double,
    val checked: Boolean,
    val offers: List<NormalizedPriceResult>
)

data class SingleStoreSummary(
    val chain: StoreChain,
    val coveredCount: Int,
    val totalActiveCount: Int,
    val minTotal: Double,
    val midTotal: Double,
    val maxTotal: Double,
    val hasEstimatedItems: Boolean,
    val missingItems: List<String>
) {
    val isCompleteCoverage: Boolean get() = coveredCount == totalActiveCount && totalActiveCount > 0
}

data class SplitStoreAllocation(
    val itemId: String,
    val queryName: String,
    val chosenOffer: NormalizedPriceResult,
    val cost: AdjustedBasketCost
)

data class BasketOptimizationReport(
    val singleStoreRankings: List<SingleStoreSummary>,
    val bestSingleStore: SingleStoreSummary?,
    val splitAllocations: List<SplitStoreAllocation>,
    val splitMinTotal: Double,
    val splitMidTotal: Double,
    val splitMaxTotal: Double,
    val splitSavingsOverBestSingle: Double,
    val splitSavingsPercent: Double,
    val storesUsedInSplit: List<StoreChain>
)

object BasketOptimizerEngine {

    fun optimize(lines: List<BasketLineOptimizationInput>): BasketOptimizationReport {
        val activeLines = lines.filter { !it.checked }
        if (activeLines.isEmpty()) {
            return BasketOptimizationReport(
                singleStoreRankings = emptyList(),
                bestSingleStore = null,
                splitAllocations = emptyList(),
                splitMinTotal = 0.0,
                splitMidTotal = 0.0,
                splitMaxTotal = 0.0,
                splitSavingsOverBestSingle = 0.0,
                splitSavingsPercent = 0.0,
                storesUsedInSplit = emptyList()
            )
        }

        // Evaluate each supermarket chain as a single-store shop
        val singleSummaries = StoreChain.entries.map { chain ->
            var minSum = 0.0
            var midSum = 0.0
            var maxSum = 0.0
            var covered = 0
            var anyEstimated = false
            val missing = mutableListOf<String>()

            for (line in activeLines) {
                val chainOffers = line.offers.filter { it.product.chain == chain }
                val bestAtChain = chainOffers
                    .map { offer ->
                        offer to WeightNormalizationEngine.computeAdjustedBasketCost(
                            offer, line.targetMode, line.targetQuantity
                        )
                    }
                    .minByOrNull { it.second.midCost }

                if (bestAtChain != null) {
                    covered++
                    minSum += bestAtChain.second.minCost
                    midSum += bestAtChain.second.midCost
                    maxSum += bestAtChain.second.maxCost
                    if (bestAtChain.second.isEstimated) anyEstimated = true
                } else {
                    missing.add(line.queryName)
                }
            }

            SingleStoreSummary(
                chain = chain,
                coveredCount = covered,
                totalActiveCount = activeLines.size,
                minTotal = minSum,
                midTotal = midSum,
                maxTotal = maxSum,
                hasEstimatedItems = anyEstimated,
                missingItems = missing
            )
        }.sortedWith(
            compareByDescending<SingleStoreSummary> { it.coveredCount }
                .thenBy { it.midTotal }
        )

        val bestSingle = singleSummaries.firstOrNull { it.coveredCount > 0 }

        // Compute optimal split-shop across all chains
        val allocations = mutableListOf<SplitStoreAllocation>()
        var splitMin = 0.0
        var splitMid = 0.0
        var splitMax = 0.0

        for (line in activeLines) {
            val bestOverall = line.offers
                .map { offer ->
                    offer to WeightNormalizationEngine.computeAdjustedBasketCost(
                        offer, line.targetMode, line.targetQuantity
                    )
                }
                .minByOrNull { it.second.midCost }

            if (bestOverall != null) {
                allocations.add(
                    SplitStoreAllocation(
                        itemId = line.itemId,
                        queryName = line.queryName,
                        chosenOffer = bestOverall.first,
                        cost = bestOverall.second
                    )
                )
                splitMin += bestOverall.second.minCost
                splitMid += bestOverall.second.midCost
                splitMax += bestOverall.second.maxCost
            }
        }

        val savings = if (bestSingle != null && bestSingle.isCompleteCoverage && allocations.size == activeLines.size) {
            (bestSingle.midTotal - splitMid).coerceAtLeast(0.0)
        } else {
            0.0
        }
        val savingsPct = if (bestSingle != null && bestSingle.midTotal > 0.0 && savings > 0.0) {
            (savings / bestSingle.midTotal) * 100.0
        } else {
            0.0
        }

        return BasketOptimizationReport(
            singleStoreRankings = singleSummaries,
            bestSingleStore = bestSingle,
            splitAllocations = allocations,
            splitMinTotal = splitMin,
            splitMidTotal = splitMid,
            splitMaxTotal = splitMax,
            splitSavingsOverBestSingle = savings,
            splitSavingsPercent = savingsPct,
            storesUsedInSplit = allocations.map { it.chosenOffer.product.chain }.distinct()
        )
    }
}
