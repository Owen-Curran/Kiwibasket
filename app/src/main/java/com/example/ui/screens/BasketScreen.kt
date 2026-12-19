package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ShoppingBasket
import androidx.compose.material.icons.outlined.TrendingDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.TargetQuantityMode
import com.example.domain.normalization.WeightNormalizationEngine
import com.example.domain.optimizer.BasketLineOptimizationInput
import com.example.domain.optimizer.BasketOptimizationReport
import com.example.ui.components.StoreBrandPill
import com.example.ui.theme.PriceFigureLargeStyle
import com.example.ui.theme.PriceFigureMediumStyle
import com.example.ui.viewmodel.BasketUiState
import com.example.ui.viewmodel.BasketViewModel
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BasketScreen(
    viewModel: BasketViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val actionError by viewModel.actionError.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showCreateDialog by remember { mutableStateOf(false) }

    LaunchedEffect(actionError) {
        val msg = actionError
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearActionError()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .widthIn(max = 780.dp)
                .fillMaxSize()
                .align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Basket Optimizer",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        text = "Single-store vs. split-shop totals saved locally",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = { showCreateDialog = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("new_basket_button")
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("New List")
                }
            }

            when (val state = uiState) {
                is BasketUiState.Loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                is BasketUiState.Error -> {
                    Box(modifier = Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = state.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }

                is BasketUiState.Ready -> {
                    val activeBasketId = state.selectedBasketId
                    if (state.baskets.isNotEmpty()) {
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            state.baskets.forEach { basket ->
                                FilterChip(
                                    selected = basket.id == activeBasketId,
                                    onClick = { viewModel.selectBasket(basket.id) },
                                    label = { Text(basket.name) }
                                )
                            }
                        }
                    }

                    if (state.baskets.isEmpty() || state.items.isEmpty()) {
                        EmptyBasketState(
                            hasBaskets = state.baskets.isNotEmpty(),
                            onCreateBasket = { showCreateDialog = true }
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            item {
                                OptimizerSummaryCard(report = state.report)
                            }
                            items(state.items, key = { it.itemId }) { item ->
                                BasketItemCard(
                                    item = item,
                                    onToggleChecked = { checked ->
                                        if (activeBasketId != null) {
                                            viewModel.toggleItemChecked(activeBasketId, item.itemId, checked)
                                        }
                                    },
                                    onAdjustQuantity = { mode, qty ->
                                        if (activeBasketId != null) {
                                            viewModel.updateItemQuantity(activeBasketId, item.itemId, mode, qty)
                                        }
                                    },
                                    onDelete = {
                                        if (activeBasketId != null) {
                                            viewModel.deleteItem(activeBasketId, item.itemId)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp)
        )
    }

    if (showCreateDialog) {
        CreateBasketDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { name ->
                showCreateDialog = false
                viewModel.createBasket(name)
            }
        )
    }
}

@Composable
private fun EmptyBasketState(
    hasBaskets: Boolean,
    onCreateBasket: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = RoundedCornerShape(20.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ShoppingBasket,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(18.dp)
                        .size(36.dp)
                )
            }
            Text(
                text = if (hasBaskets) "Your basket is empty" else "No shopping baskets yet",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "Search groceries in the Compare tab and tap Add to Basket to compare cheapest single-store vs. split-shop totals.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!hasBaskets) {
                Button(onClick = onCreateBasket, modifier = Modifier.height(48.dp)) {
                    Text("Create First Basket")
                }
            }
        }
    }
}

@Composable
private fun OptimizerSummaryCard(report: BasketOptimizationReport) {
    val bestSingle = report.bestSingleStore
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Cheapest Single Store",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (bestSingle != null) {
                        Spacer(Modifier.height(4.dp))
                        StoreBrandPill(bestSingle.chain)
                    }
                }
                if (bestSingle != null) {
                    Column(horizontalAlignment = Alignment.End) {
                        val uncertainty = (bestSingle.maxTotal - bestSingle.minTotal) / 2.0
                        Text(
                            text = if (bestSingle.hasEstimatedItems && uncertainty >= 0.05) {
                                "$${"%.2f".format(bestSingle.midTotal)} ± $${"%.2f".format(uncertainty)}"
                            } else {
                                "$${"%.2f".format(bestSingle.midTotal)}"
                            },
                            style = PriceFigureLargeStyle,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "${bestSingle.coveredCount}/${bestSingle.totalActiveCount} items covered",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (report.splitAllocations.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.TrendingDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column {
                                Text(
                                    text = "Smart Split-Shop (${report.storesUsedInSplit.size} stores)",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = if (report.splitSavingsOverBestSingle > 0.05) {
                                        "Saves $${"%.2f".format(report.splitSavingsOverBestSingle)} (${"%.0f".format(report.splitSavingsPercent)}%)"
                                    } else {
                                        "Single store already matches best split"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                        Text(
                            text = "$${"%.2f".format(report.splitMidTotal)}",
                            style = PriceFigureMediumStyle,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Text(
                text = "All NZ Store Rankings",
                style = MaterialTheme.typography.labelLarge
            )
            report.singleStoreRankings.forEach { summary ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StoreBrandPill(summary.chain)
                        Text(
                            text = "${summary.coveredCount}/${summary.totalActiveCount}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = if (summary.coveredCount > 0) {
                            if (abs(summary.maxTotal - summary.minTotal) > 0.05) {
                                "$${"%.2f".format(summary.minTotal)}–$${"%.2f".format(summary.maxTotal)}"
                            } else {
                                "$${"%.2f".format(summary.midTotal)}"
                            }
                        } else {
                            "No offers"
                        },
                        style = PriceFigureMediumStyle
                    )
                }
            }
        }
    }
}

@Composable
private fun BasketItemCard(
    item: BasketLineOptimizationInput,
    onToggleChecked: (Boolean) -> Unit,
    onAdjustQuantity: (TargetQuantityMode, Double) -> Unit,
    onDelete: () -> Unit
) {
    val bestOffer = item.offers
        .map { it to WeightNormalizationEngine.computeAdjustedBasketCost(it, item.targetMode, item.targetQuantity) }
        .minByOrNull { it.second.midCost }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = item.checked,
                    onCheckedChange = onToggleChecked
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.queryName,
                        style = MaterialTheme.typography.titleMedium,
                        textDecoration = if (item.checked) TextDecoration.LineThrough else TextDecoration.None
                    )
                    if (bestOffer != null) {
                        Text(
                            text = "Best at ${bestOffer.first.product.chain.displayName}: ${bestOffer.second.explanation}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (bestOffer != null) {
                    val cost = bestOffer.second
                    Text(
                        text = if (cost.isEstimated && abs(cost.maxCost - cost.minCost) > 0.05) {
                            "$${"%.2f".format(cost.minCost)}–$${"%.2f".format(cost.maxCost)}"
                        } else {
                            "$${"%.2f".format(cost.midCost)}"
                        },
                        style = PriceFigureMediumStyle,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Remove ${item.queryName}"
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = item.targetMode == TargetQuantityMode.BY_WEIGHT_GRAMS,
                    onClick = {
                        val nextQty = if (item.targetMode == TargetQuantityMode.BY_WEIGHT_GRAMS) item.targetQuantity else 1000.0
                        onAdjustQuantity(TargetQuantityMode.BY_WEIGHT_GRAMS, nextQty)
                    },
                    label = {
                        Text(
                            if (item.targetMode == TargetQuantityMode.BY_WEIGHT_GRAMS) {
                                "${item.targetQuantity.toInt()}g"
                            } else {
                                "By Weight"
                            }
                        )
                    }
                )
                FilterChip(
                    selected = item.targetMode == TargetQuantityMode.BY_PIECES,
                    onClick = {
                        val nextQty = if (item.targetMode == TargetQuantityMode.BY_PIECES) item.targetQuantity else 4.0
                        onAdjustQuantity(TargetQuantityMode.BY_PIECES, nextQty)
                    },
                    label = {
                        Text(
                            if (item.targetMode == TargetQuantityMode.BY_PIECES) {
                                "${item.targetQuantity.toInt()} pcs"
                            } else {
                                "By Pieces"
                            }
                        )
                    }
                )
                TextButton(
                    onClick = {
                        val step = if (item.targetMode == TargetQuantityMode.BY_WEIGHT_GRAMS) 250.0 else 1.0
                        onAdjustQuantity(item.targetMode, (item.targetQuantity + step).coerceAtMost(20000.0))
                    }
                ) {
                    Text("+")
                }
                TextButton(
                    onClick = {
                        val step = if (item.targetMode == TargetQuantityMode.BY_WEIGHT_GRAMS) 250.0 else 1.0
                        val minVal = if (item.targetMode == TargetQuantityMode.BY_WEIGHT_GRAMS) 250.0 else 1.0
                        onAdjustQuantity(item.targetMode, (item.targetQuantity - step).coerceAtLeast(minVal))
                    }
                ) {
                    Text("−")
                }
            }
        }
    }
}

@Composable
private fun CreateBasketDialog(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Shopping Basket") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Basket name (e.g. Weekly Groceries)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name.ifBlank { "Weekly Groceries" }) },
                modifier = Modifier.testTag("confirm_create_basket_button")
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
