package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cached
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Store
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.CalculationMode
import com.example.domain.model.DisplayUnit
import com.example.domain.model.NormalizedPriceResult
import com.example.domain.model.PriceUnitType
import com.example.domain.model.StoreChain
import com.example.domain.model.StoreLocation
import com.example.domain.model.StoreProduct
import com.example.domain.model.WeightEstimate
import com.example.domain.model.WeightSource
import com.example.ui.components.StoreBrandPill
import com.example.ui.components.WeightInspectorSheet
import com.example.ui.theme.PriceFigureMediumStyle
import com.example.ui.viewmodel.WeightsAndStoresViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeightsAndStoresScreen(
    viewModel: WeightsAndStoresViewModel,
    modifier: Modifier = Modifier
) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val savedEstimates by viewModel.savedEstimates.collectAsStateWithLifecycle()
    val manualPrices by viewModel.manualPrices.collectAsStateWithLifecycle()
    val locations by viewModel.locations.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var editingEstimate by remember { mutableStateOf<WeightEstimate?>(null) }
    var pickingStoreChain by remember { mutableStateOf<StoreChain?>(null) }

    LaunchedEffect(feedback) {
        val msg = feedback
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearFeedback()
        }
    }

    val currentUnit = runCatching {
        DisplayUnit.valueOf(profile?.defaultUnit ?: "PER_KG")
    }.getOrDefault(DisplayUnit.PER_KG)

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 780.dp)
                .fillMaxSize()
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "KiwiBasket Preferences",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "Saved locally on this device",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Outlined.Store, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Preferred NZ Store Branches", style = MaterialTheme.typography.titleMedium)
                        }

                        StoreChain.entries.forEach { chain ->
                            val selectedBranch = when (chain) {
                                StoreChain.WOOLWORTHS -> profile?.preferredWoolworthsStore
                                StoreChain.PAKN_SAVE -> profile?.preferredPaknsaveStore
                                StoreChain.NEW_WORLD -> profile?.preferredNewWorldStore
                                StoreChain.FRESH_CHOICE -> profile?.preferredFreshChoiceStore
                            }.orEmpty().ifBlank { chain.defaultBranch }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StoreBrandPill(chain)
                                TextButton(
                                    onClick = { pickingStoreChain = chain },
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text(selectedBranch)
                                }
                            }
                        }

                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = currentUnit == DisplayUnit.PER_KG,
                                onClick = { viewModel.setDefaultUnit(DisplayUnit.PER_KG) },
                                label = { Text("Compare per kg ($/kg)") }
                            )
                            FilterChip(
                                selected = currentUnit == DisplayUnit.PER_100G,
                                onClick = { viewModel.setDefaultUnit(DisplayUnit.PER_100G) },
                                label = { Text("Compare per 100g ($/100g)") }
                            )
                        }
                    }
                }
            }

            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.Cached, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = "Saved Weight Library (${savedEstimates.size})",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                Text(
                    text = "Reused automatically for piece-priced items unless a product's name or unit changes. Tap the tune icon to adjust any weight.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (savedEstimates.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No cached piece-weight estimates yet. Search for loose produce like avocados or broccoli in Compare to build your reusable weight library.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(savedEstimates, key = { it.fingerprint }) { est ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(est.productTitle, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${est.minGrams.toInt()}g – ${est.maxGrams.toInt()}g (mid ${est.typicalGrams.toInt()}g) • ${
                                        if (est.source == WeightSource.USER_OVERRIDE) "User Override" else "Estimated"
                                    }",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = est.reasoning,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row {
                                IconButton(
                                    onClick = { editingEstimate = est },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Outlined.Tune, contentDescription = "Adjust ${est.productTitle} weight")
                                }
                                IconButton(
                                    onClick = { viewModel.deleteEstimate(est.fingerprint) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear cached estimate")
                                }
                            }
                        }
                    }
                }
            }

            if (manualPrices.isNotEmpty()) {
                item {
                    Text(
                        text = "Your Shelf Price Logs (${manualPrices.size})",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                items(manualPrices, key = { it.id }) { manual ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(manual.productName, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${manual.storeBranch} • $${"%.2f".format(manual.price)} (${manual.sizeLabel})",
                                    style = PriceFigureMediumStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { viewModel.deleteManualPrice(manual.id) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete shelf log")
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

    editingEstimate?.let { est ->
        val dummyProduct = StoreProduct(
            id = est.fingerprint,
            chain = est.chain ?: StoreChain.WOOLWORTHS,
            branchName = (est.chain ?: StoreChain.WOOLWORTHS).defaultBranch,
            sku = est.fingerprint,
            title = est.productTitle,
            rawPrice = 2.00,
            unitType = PriceUnitType.PER_PIECE,
            rawSizeLabel = "ea"
        )
        val previewResult = NormalizedPriceResult(
            product = dummyProduct,
            calculationMode = if (est.source == WeightSource.USER_OVERRIDE) {
                CalculationMode.USER_OVERRIDDEN
            } else {
                CalculationMode.AI_ESTIMATED_RANGE
            },
            minPricePerKg = (2.0 / est.maxGrams) * 1000.0,
            midPricePerKg = (2.0 / est.typicalGrams) * 1000.0,
            maxPricePerKg = (2.0 / est.minGrams) * 1000.0,
            minGramsUsed = est.minGrams,
            typicalGramsUsed = est.typicalGrams,
            maxGramsUsed = est.maxGrams,
            productFingerprint = est.fingerprint,
            estimate = est
        )
        WeightInspectorSheet(
            result = previewResult,
            displayUnit = currentUnit,
            onDismiss = { editingEstimate = null },
            onSaveOverride = { minG, typG, maxG ->
                editingEstimate = null
                viewModel.updateEstimateRange(est, minG, typG, maxG)
            }
        )
    }

    pickingStoreChain?.let { chain ->
        val chainLocations = locations.filter { it.chain == chain }
        val currentSelected = when (chain) {
            StoreChain.WOOLWORTHS -> profile?.preferredWoolworthsStore
            StoreChain.PAKN_SAVE -> profile?.preferredPaknsaveStore
            StoreChain.NEW_WORLD -> profile?.preferredNewWorldStore
            StoreChain.FRESH_CHOICE -> profile?.preferredFreshChoiceStore
        }.orEmpty().ifBlank { chain.defaultBranch }

        StorePickerDialog(
            chain = chain,
            selectedBranch = currentSelected,
            locations = chainLocations,
            onDismiss = { pickingStoreChain = null },
            onSelect = { branchName ->
                pickingStoreChain = null
                viewModel.selectStoreBranch(chain, branchName)
            }
        )
    }
}

@Composable
private fun StorePickerDialog(
    chain: StoreChain,
    selectedBranch: String,
    locations: List<StoreLocation>,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    var filterQuery by remember(chain) { mutableStateOf("") }
    val filtered = remember(locations, filterQuery) {
        val q = filterQuery.trim()
        if (q.isEmpty()) {
            locations
        } else {
            locations.filter {
                it.name.contains(q, ignoreCase = true) ||
                    it.region.contains(q, ignoreCase = true)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select ${chain.displayName} Store") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    placeholder = { Text("Search ${locations.size} branches...") },
                    leadingIcon = {
                        Icon(imageVector = Icons.Outlined.Search, contentDescription = null)
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                if (filtered.isEmpty()) {
                    Text(
                        text = "No branches matched \"$filterQuery\".",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 340.dp)
                    ) {
                        items(filtered, key = { it.id }) { loc ->
                            val isSelected = loc.name.equals(selectedBranch, ignoreCase = true)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelect(loc.name) }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = loc.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                    if (loc.region.isNotBlank()) {
                                        Text(
                                            text = loc.region,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Outlined.Check,
                                        contentDescription = "Selected",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}
