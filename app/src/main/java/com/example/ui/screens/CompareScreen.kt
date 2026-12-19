package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddShoppingCart
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.domain.model.CalculationMode
import com.example.domain.model.ComparisonGroup
import com.example.domain.model.DisplayUnit
import com.example.domain.model.NormalizedPriceResult
import com.example.domain.model.StoreChain
import com.example.ui.components.AddToBasketDialog
import com.example.ui.components.CalculationBadge
import com.example.ui.components.LogManualPriceDialog
import com.example.ui.components.NormalizedRangeBar
import com.example.ui.components.StoreBrandPill
import com.example.ui.components.WeightInspectorSheet
import com.example.ui.theme.PriceFigureLargeStyle
import com.example.ui.theme.PriceFigureMediumStyle
import com.example.ui.theme.brandStyle
import com.example.ui.viewmodel.CompareUiState
import com.example.ui.viewmodel.CompareViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompareScreen(
    viewModel: CompareViewModel,
    modifier: Modifier = Modifier
) {
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedChains by viewModel.selectedChains.collectAsStateWithLifecycle()
    val displayUnit by viewModel.displayUnit.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val inspectingResult by viewModel.inspectingResult.collectAsStateWithLifecycle()

    val focusManager = LocalFocusManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showLogPriceDialog by remember { mutableStateOf(false) }
    var addingGroup by remember { mutableStateOf<ComparisonGroup?>(null) }

    LaunchedEffect(statusMessage) {
        val msg = statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .widthIn(max = 780.dp)
                .fillMaxSize()
                .align(Alignment.TopCenter)
        ) {
            // Sticky Search & Filter Header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "NZ Price Compare",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            text = "Piece & weight prices normalized to ${if (displayUnit == DisplayUnit.PER_KG) "$/kg" else "$/100g"}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { viewModel.toggleDisplayUnit() },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("unit_toggle_button")
                        ) {
                            Text(
                                text = if (displayUnit == DisplayUnit.PER_KG) "$/kg" else "$/100g",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        IconButton(
                            onClick = { showLogPriceDialog = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("log_shelf_price_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = "Log local shelf price"
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = viewModel::onQueryChanged,
                    placeholder = { Text(stringResource(id = R.string.search_hint)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null
                        )
                    },
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                focusManager.clearFocus()
                                viewModel.search()
                            },
                            modifier = Modifier.testTag("search_submit_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Search supermarkets"
                            )
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            focusManager.clearFocus()
                            viewModel.search()
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("search_input")
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StoreChain.entries.forEach { chain ->
                        val active = chain in selectedChains
                        val style = chain.brandStyle()
                        FilterChip(
                            selected = active,
                            onClick = { viewModel.toggleChainFilter(chain) },
                            label = { Text(chain.displayName) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = style.container,
                                selectedLabelColor = style.onContainer
                            ),
                            modifier = Modifier.testTag("chain_filter_${chain.shortCode}")
                        )
                    }
                }
            }

            when (val state = uiState) {
                is CompareUiState.Idle -> {
                    CompareIdleContent(
                        onQuickSearch = { term ->
                            focusManager.clearFocus()
                            viewModel.search(term)
                        },
                        onLogManual = { showLogPriceDialog = true }
                    )
                }

                is CompareUiState.Loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = "Fetching NZ store prices & normalizing weights...",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Reusing cached product weight signatures where available.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                is CompareUiState.Error -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer
                            ),
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = "Could not load comparison",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = state.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(onClick = { viewModel.search() }) {
                                        Text("Retry")
                                    }
                                    OutlinedButton(onClick = { showLogPriceDialog = true }) {
                                        Text("Log Shelf Price")
                                    }
                                }
                            }
                        }
                    }
                }

                is CompareUiState.Success -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = 96.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${state.groups.size} normalized groups (${state.rawProductCount} listings)",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    Text(
                                        text = "${state.cacheHits} cached • ${state.estimatedCount} estimated",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }

                        val unavailableChains = state.chainStatuses.filter { status ->
                            status.chain in selectedChains && !status.succeeded && status.itemCount == 0
                        }
                        if (unavailableChains.isNotEmpty()) {
                            item {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Feed unavailable: ${unavailableChains.joinToString(", ") { it.chain.displayName }}",
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }

                        if (state.groups.isEmpty()) {
                            item {
                                Card(
                                    shape = RoundedCornerShape(20.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(20.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(
                                            text = "No live listings matched \"${state.query}\"",
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            text = "Store endpoints can be rate-limited or a local branch may not list this item online. You can log a shelf price directly to compare piece vs. weight.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Button(onClick = { showLogPriceDialog = true }) {
                                            Text("Log Local Shelf Price")
                                        }
                                    }
                                }
                            }
                        } else {
                            items(state.groups, key = { it.groupKey }) { group ->
                                ComparisonGroupCard(
                                    group = group,
                                    displayUnit = displayUnit,
                                    onInspectResult = viewModel::openWeightInspector,
                                    onAddToBasket = { addingGroup = group }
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

    inspectingResult?.let { result ->
        WeightInspectorSheet(
            result = result,
            displayUnit = displayUnit,
            onDismiss = viewModel::closeWeightInspector,
            onSaveOverride = { minG, typG, maxG ->
                viewModel.saveUserWeightOverride(result, minG, typG, maxG)
            }
        )
    }

    if (showLogPriceDialog) {
        LogManualPriceDialog(
            onDismiss = { showLogPriceDialog = false },
            onSubmit = { chain, branch, name, price, unitType, grams, sizeLabel ->
                showLogPriceDialog = false
                viewModel.logManualShelfPrice(
                    chain = chain,
                    storeBranch = branch,
                    productName = name,
                    price = price,
                    unitType = unitType,
                    listedGrams = grams,
                    sizeLabel = sizeLabel
                )
            }
        )
    }

    addingGroup?.let { group ->
        AddToBasketDialog(
            productTitle = group.displayTitle,
            onDismiss = { addingGroup = null },
            onConfirm = { mode, qty ->
                addingGroup = null
                viewModel.addToActiveBasket(group, mode, qty)
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompareIdleContent(
    onQuickSearch: (String) -> Unit,
    onLogManual: () -> Unit
) {
    val quickStaples = listOf("Avocado", "Broccoli", "Cheddar Cheese", "Chicken Breast", "Bananas", "Capsicum")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Image(
                painter = painterResource(id = R.drawable.img_market_hero),
                contentDescription = "Fresh NZ grocery comparison banner",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp)
                    .clip(RoundedCornerShape(20.dp)),
                contentScale = ContentScale.Crop
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Popular NZ staples to compare",
                    style = MaterialTheme.typography.titleMedium
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    quickStaples.forEach { term ->
                        AssistChip(
                            onClick = { onQuickSearch(term) },
                            label = { Text(term) },
                            modifier = Modifier.testTag("quick_chip_${term.lowercase().replace(" ", "_")}")
                        )
                    }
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
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "How KiwiBasket solves piece vs. weight",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "1. If a piece or pack prints its weight (e.g. \"6 x 125g\" or \"400g\"), KiwiBasket calculates the exact $/kg.\n2. If no weight is given (e.g. \"$2.49 ea\"), KiwiBasket estimates a typical NZ weight range locally and caches it for future searches.\n3. Tap any estimated item to adjust the gram range yourself.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = onLogManual,
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Log a Shelf Price Manually")
                    }
                }
            }
        }
    }
}

@Composable
private fun ComparisonGroupCard(
    group: ComparisonGroup,
    displayUnit: DisplayUnit,
    onInspectResult: (NormalizedPriceResult) -> Unit,
    onAddToBasket: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val groupMin = group.offerings.minOf { it.minPricePerKg }
    val groupMax = group.offerings.maxOf { it.maxPricePerKg }
    val cheapest = group.cheapestOffer

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = group.displayTitle,
                        style = MaterialTheme.typography.titleLarge
                    )
                    if (cheapest != null) {
                        Text(
                            text = "Best value: ${cheapest.product.chain.displayName} (${cheapest.formatMidPerDisplayUnit(displayUnit)})",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                IconButton(
                    onClick = onAddToBasket,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("add_basket_${group.groupKey}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AddShoppingCart,
                        contentDescription = "Add ${group.displayTitle} to basket",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (group.isCloseCall) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Close call: overlapping estimated weight ranges across stores. Tap an estimated item to refine grams.",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            group.offerings.forEachIndexed { idx, offer ->
                val isCheapest = idx == 0
                if (idx > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onInspectResult(offer) }
                        .padding(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            StoreBrandPill(offer.product.chain)
                            CalculationBadge(
                                mode = offer.calculationMode,
                                servedFromCache = offer.estimate?.servedFromCache == true
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = offer.formatPerDisplayUnit(displayUnit),
                                style = if (isCheapest) PriceFigureLargeStyle else PriceFigureMediumStyle,
                                color = if (isCheapest) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Shelf: $${"%.2f".format(offer.product.rawPrice)} (${offer.product.rawSizeLabel})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (group.offerings.size > 1 || offer.isRange) {
                        NormalizedRangeBar(
                            minPricePerKg = offer.minPricePerKg,
                            midPricePerKg = offer.midPricePerKg,
                            maxPricePerKg = offer.maxPricePerKg,
                            groupMinPricePerKg = groupMin,
                            groupMaxPricePerKg = groupMax,
                            isEstimatedRange = offer.isRange,
                            isCheapest = isCheapest
                        )
                    }

                    AnimatedVisibility(
                        visible = expanded,
                        enter = androidx.compose.animation.fadeIn(spring(stiffness = Spring.StiffnessMediumLow)),
                        exit = androidx.compose.animation.fadeOut()
                    ) {
                        val gramsNote = when (offer.calculationMode) {
                            CalculationMode.EXACT_WEIGHT -> "Listed directly by weight."
                            CalculationMode.PARSED_LABEL_WEIGHT -> "Parsed ${offer.typicalGramsUsed?.toInt()}g from product label."
                            CalculationMode.AI_ESTIMATED_RANGE, CalculationMode.USER_OVERRIDDEN ->
                                "Using ${offer.minGramsUsed?.toInt()}–${offer.maxGramsUsed?.toInt()}g (mid ${offer.typicalGramsUsed?.toInt()}g). ${offer.estimate?.reasoning.orEmpty()}"
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "$gramsNote • ${offer.product.branchName}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            if (offer.estimate != null) {
                                TextButton(onClick = { onInspectResult(offer) }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Tune,
                                        contentDescription = "Edit weight range",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.size(4.dp))
                                    Text("Adjust")
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.height(40.dp)
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(if (expanded) "Hide math" else "Show weight math")
                }
                Button(
                    onClick = onAddToBasket,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.height(42.dp)
                ) {
                    Text("Add to Basket")
                }
            }
        }
    }
}
