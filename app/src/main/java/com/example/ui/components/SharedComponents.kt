package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Cached
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.domain.model.CalculationMode
import com.example.domain.model.DisplayUnit
import com.example.domain.model.NormalizedPriceResult
import com.example.domain.model.PriceUnitType
import com.example.domain.model.StoreChain
import com.example.domain.model.TargetQuantityMode
import com.example.ui.theme.AmberEstimate
import com.example.ui.theme.AmberEstimateBg
import com.example.ui.theme.AmberEstimateDarkBg
import com.example.ui.theme.AmberEstimateDarkText
import com.example.ui.theme.ExactGreenBg
import com.example.ui.theme.ExactGreenDarkBg
import com.example.ui.theme.ExactGreenDarkText
import com.example.ui.theme.ExactGreenText
import com.example.ui.theme.PriceFigureMediumStyle
import com.example.ui.theme.brandStyle
import kotlin.math.max
import kotlin.math.min

@Composable
fun StoreBrandPill(
    chain: StoreChain,
    modifier: Modifier = Modifier
) {
    val style = chain.brandStyle()
    Surface(
        color = style.container,
        contentColor = style.onContainer,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
    ) {
        Text(
            text = chain.displayName,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun CalculationBadge(
    mode: CalculationMode,
    servedFromCache: Boolean,
    modifier: Modifier = Modifier
) {
    val dark = isSystemInDarkTheme()
    val (bg, fg, label, icon) = when (mode) {
        CalculationMode.EXACT_WEIGHT -> Quad(
            if (dark) ExactGreenDarkBg else ExactGreenBg,
            if (dark) ExactGreenDarkText else ExactGreenText,
            "Sold by weight",
            Icons.Outlined.CheckCircle
        )
        CalculationMode.PARSED_LABEL_WEIGHT -> Quad(
            if (dark) ExactGreenDarkBg else ExactGreenBg,
            if (dark) ExactGreenDarkText else ExactGreenText,
            "Exact from label",
            Icons.Outlined.CheckCircle
        )
        CalculationMode.AI_ESTIMATED_RANGE -> Quad(
            if (dark) AmberEstimateDarkBg else AmberEstimateBg,
            if (dark) AmberEstimateDarkText else Color(0xFF92400E),
            if (servedFromCache) "Cached AI range" else "AI estimated range",
            if (servedFromCache) Icons.Outlined.Cached else Icons.Outlined.AutoAwesome
        )
        CalculationMode.USER_OVERRIDDEN -> Quad(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            "Custom weight",
            Icons.Outlined.Tune
        )
    }

    Surface(
        color = bg,
        contentColor = fg,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

/**
 * Visualizes where a product's $/kg (or $/kg range) sits relative to all compared offerings.
 */
@Composable
fun NormalizedRangeBar(
    minPricePerKg: Double,
    midPricePerKg: Double,
    maxPricePerKg: Double,
    groupMinPricePerKg: Double,
    groupMaxPricePerKg: Double,
    isEstimatedRange: Boolean,
    isCheapest: Boolean,
    modifier: Modifier = Modifier
) {
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val activeColor = when {
        isCheapest && !isEstimatedRange -> MaterialTheme.colorScheme.primary
        isEstimatedRange -> AmberEstimate
        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp)
    ) {
        val barHeight = 6.dp.toPx()
        val yOffset = (size.height - barHeight) / 2f
        val corner = CornerRadius(barHeight / 2f, barHeight / 2f)

        drawRoundRect(
            color = trackColor,
            topLeft = Offset(0f, yOffset),
            size = Size(size.width, barHeight),
            cornerRadius = corner
        )

        val span = max(0.5, groupMaxPricePerKg - groupMinPricePerKg)
        val startFrac = ((minPricePerKg - groupMinPricePerKg) / span).toFloat().coerceIn(0f, 1f)
        val endFrac = ((maxPricePerKg - groupMinPricePerKg) / span).toFloat().coerceIn(startFrac, 1f)
        val midFrac = ((midPricePerKg - groupMinPricePerKg) / span).toFloat().coerceIn(0f, 1f)

        if (isEstimatedRange) {
            val leftPx = startFrac * size.width
            val widthPx = max(12.dp.toPx(), (endFrac - startFrac) * size.width)
            drawRoundRect(
                color = activeColor.copy(alpha = 0.35f),
                topLeft = Offset(leftPx.coerceAtMost(size.width - widthPx), yOffset),
                size = Size(widthPx, barHeight),
                cornerRadius = corner
            )
        }

        val dotX = (midFrac * (size.width - 10.dp.toPx())) + 5.dp.toPx()
        drawCircle(
            color = activeColor,
            radius = 5.dp.toPx(),
            center = Offset(dotX, size.height / 2f)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeightInspectorSheet(
    result: NormalizedPriceResult,
    displayUnit: DisplayUnit,
    onDismiss: () -> Unit,
    onSaveOverride: (minG: Double, typG: Double, maxG: Double) -> Unit
) {
    val estimate = result.estimate
    val initialMin = (result.minGramsUsed ?: 100.0).toFloat()
    val initialTyp = (result.typicalGramsUsed ?: 150.0).toFloat()
    val initialMax = (result.maxGramsUsed ?: 200.0).toFloat()

    var minGrams by remember(result.productFingerprint) { mutableFloatStateOf(initialMin) }
    var typicalGrams by remember(result.productFingerprint) { mutableFloatStateOf(initialTyp) }
    var maxGrams by remember(result.productFingerprint) { mutableFloatStateOf(initialMax) }

    val sliderUpperBound = remember(initialMax) { max(600f, initialMax * 2.2f) }

    val factor = if (displayUnit == DisplayUnit.PER_100G) 0.1 else 1.0
    val suffix = if (displayUnit == DisplayUnit.PER_100G) "/100g" else "/kg"
    val previewMinPrice = (result.product.rawPrice / maxGrams) * 1000.0 * factor
    val previewMidPrice = (result.product.rawPrice / typicalGrams) * 1000.0 * factor
    val previewMaxPrice = (result.product.rawPrice / minGrams) * 1000.0 * factor

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StoreBrandPill(result.product.chain)
                CalculationBadge(
                    mode = result.calculationMode,
                    servedFromCache = estimate?.servedFromCache == true
                )
            }

            Text(
                text = result.product.title,
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "Shelf price: $${"%.2f".format(result.product.rawPrice)} (${result.product.rawSizeLabel})",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Adjusted Normalized Value",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "$${"%.2f".format(previewMinPrice)} – $${"%.2f".format(previewMaxPrice)}$suffix (mid ~$${"%.2f".format(previewMidPrice)}$suffix)",
                        style = PriceFigureMediumStyle,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (estimate != null) {
                        Text(
                            text = estimate.reasoning,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (estimate != null) {
                Text(
                    text = "Fine-tune Weight Range (saved & reused)",
                    style = MaterialTheme.typography.titleMedium
                )

                Text(
                    text = "Min weight: ${minGrams.toInt()}g",
                    style = MaterialTheme.typography.labelLarge
                )
                Slider(
                    value = minGrams,
                    onValueChange = { value ->
                        minGrams = value.coerceIn(10f, typicalGrams)
                    },
                    valueRange = 10f..sliderUpperBound,
                    colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.primary)
                )

                Text(
                    text = "Typical weight: ${typicalGrams.toInt()}g",
                    style = MaterialTheme.typography.labelLarge
                )
                Slider(
                    value = typicalGrams,
                    onValueChange = { value ->
                        typicalGrams = value.coerceIn(minGrams, maxGrams)
                    },
                    valueRange = 10f..sliderUpperBound
                )

                Text(
                    text = "Max weight: ${maxGrams.toInt()}g",
                    style = MaterialTheme.typography.labelLarge
                )
                Slider(
                    value = maxGrams,
                    onValueChange = { value ->
                        maxGrams = value.coerceIn(typicalGrams, sliderUpperBound)
                    },
                    valueRange = 10f..sliderUpperBound
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("Close")
                    }
                    Button(
                        onClick = {
                            onSaveOverride(
                                minGrams.toDouble(),
                                typicalGrams.toDouble(),
                                maxGrams.toDouble()
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("save_weight_override_button")
                    ) {
                        Text("Save Range")
                    }
                }
            } else {
                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Done")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LogManualPriceDialog(
    onDismiss: () -> Unit,
    onSubmit: (
        chain: StoreChain,
        branch: String,
        name: String,
        price: Double,
        unitType: PriceUnitType,
        listedGrams: Double,
        sizeLabel: String
    ) -> Unit
) {
    var selectedChain by remember { mutableStateOf(StoreChain.PAKN_SAVE) }
    var branch by remember { mutableStateOf(StoreChain.PAKN_SAVE.defaultBranch) }
    var productName by remember { mutableStateOf("") }
    var priceText by remember { mutableStateOf("") }
    var unitType by remember { mutableStateOf(PriceUnitType.PER_PIECE) }
    var listedGramsText by remember { mutableStateOf("") }
    var sizeLabel by remember { mutableStateOf("ea") }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log Local Shelf Price") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Add a local store price (e.g. a piece-priced special) to compare alongside live feeds.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StoreChain.entries.forEach { chain ->
                        FilterChip(
                            selected = selectedChain == chain,
                            onClick = {
                                selectedChain = chain
                                branch = chain.defaultBranch
                            },
                            label = { Text(chain.shortCode) }
                        )
                    }
                }
                OutlinedTextField(
                    value = productName,
                    onValueChange = { productName = it },
                    label = { Text("Product name (e.g. Loose Hass Avocado)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { priceText = it },
                    label = { Text("Shelf price (NZD, e.g. 2.49)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        PriceUnitType.PER_PIECE to "Per Piece",
                        PriceUnitType.PER_PACK to "Per Pack",
                        PriceUnitType.PER_KG to "Per kg",
                        PriceUnitType.PER_100G to "Per 100g"
                    ).forEach { (type, label) ->
                        FilterChip(
                            selected = unitType == type,
                            onClick = {
                                unitType = type
                                sizeLabel = when (type) {
                                    PriceUnitType.PER_PIECE -> "ea"
                                    PriceUnitType.PER_PACK -> "pack"
                                    PriceUnitType.PER_KG -> "kg"
                                    PriceUnitType.PER_100G -> "100g"
                                }
                            },
                            label = { Text(label) }
                        )
                    }
                }
                if (unitType == PriceUnitType.PER_PIECE || unitType == PriceUnitType.PER_PACK) {
                    OutlinedTextField(
                        value = listedGramsText,
                        onValueChange = { listedGramsText = it },
                        label = { Text("Printed weight in grams (leave blank for AI estimate)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = branch,
                    onValueChange = { branch = it },
                    label = { Text("Store branch") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (validationError != null) {
                    Text(
                        text = validationError.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val price = priceText.toDoubleOrNull()
                    if (productName.isBlank()) {
                        validationError = "Enter a product name."
                        return@Button
                    }
                    if (price == null || price <= 0.0) {
                        validationError = "Enter a valid NZD price greater than 0."
                        return@Button
                    }
                    val grams = listedGramsText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                    onSubmit(
                        selectedChain,
                        branch,
                        productName.trim(),
                        price,
                        unitType,
                        grams,
                        sizeLabel.ifBlank { "ea" }
                    )
                },
                modifier = Modifier.testTag("submit_manual_price_button")
            ) {
                Text("Save Price")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun AddToBasketDialog(
    productTitle: String,
    onDismiss: () -> Unit,
    onConfirm: (TargetQuantityMode, Double) -> Unit
) {
    var mode by remember { mutableStateOf(TargetQuantityMode.BY_WEIGHT_GRAMS) }
    var quantityText by remember { mutableStateOf("1000") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to Basket") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = productTitle,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "Compare stores by target weight (e.g. 1000g) or piece count (e.g. 4 pieces).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = mode == TargetQuantityMode.BY_WEIGHT_GRAMS,
                        onClick = {
                            mode = TargetQuantityMode.BY_WEIGHT_GRAMS
                            quantityText = "1000"
                        },
                        label = { Text("Target Weight (g)") }
                    )
                    FilterChip(
                        selected = mode == TargetQuantityMode.BY_PIECES,
                        onClick = {
                            mode = TargetQuantityMode.BY_PIECES
                            quantityText = "4"
                        },
                        label = { Text("Piece Count") }
                    )
                }
                OutlinedTextField(
                    value = quantityText,
                    onValueChange = { quantityText = it },
                    label = {
                        Text(
                            if (mode == TargetQuantityMode.BY_WEIGHT_GRAMS) "Grams needed (e.g. 1000)" else "Pieces needed (e.g. 4)"
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorText != null) {
                    Text(
                        text = errorText.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val qty = quantityText.toDoubleOrNull()
                    if (qty == null || qty <= 0.0) {
                        errorText = "Enter a positive quantity."
                        return@Button
                    }
                    onConfirm(mode, qty)
                },
                modifier = Modifier.testTag("confirm_add_basket_button")
            ) {
                Text("Add Item")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
