package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import com.example.domain.model.StoreChain

// Fresh Market Editorial & Utility Palette
val FernGreen = Color(0xFF1B5E3A)
val FernGreenDark = Color(0xFF13442A)
val FernMintContainer = Color(0xFFD8F0E1)
val OnFernMintContainer = Color(0xFF0A2E1A)

val WarmCanvas = Color(0xFFF7F8F4)
val ElevatedWhite = Color(0xFFFFFFFF)
val SoftStoneSurface = Color(0xFFEEF1EA)
val CrispOutline = Color(0xFFD7DDD0)

val DarkSlateCanvas = Color(0xFF101613)
val DarkCardSurface = Color(0xFF18221D)
val DarkSurfaceVariant = Color(0xFF223029)
val DarkOutline = Color(0xFF33443B)

val AmberEstimate = Color(0xFFD97706)
val AmberEstimateBg = Color(0xFFFEF3C7)
val AmberEstimateDarkBg = Color(0xFF452806)
val AmberEstimateDarkText = Color(0xFFFBBF24)

val ExactGreenText = Color(0xFF166534)
val ExactGreenBg = Color(0xFFDCFCE7)
val ExactGreenDarkBg = Color(0xFF123821)
val ExactGreenDarkText = Color(0xFF6EE7B7)

val ErrorRed = Color(0xFFBA1A1A)
val ErrorContainer = Color(0xFFFFDAD6)

data class StoreBrandStyle(
    val container: Color,
    val onContainer: Color,
    val accentBorder: Color
)

fun StoreChain.brandStyle(): StoreBrandStyle = when (this) {
    StoreChain.WOOLWORTHS -> StoreBrandStyle(
        container = Color(0xFF127A3E),
        onContainer = Color.White,
        accentBorder = Color(0xFF127A3E)
    )
    StoreChain.PAKN_SAVE -> StoreBrandStyle(
        container = Color(0xFFF5B800),
        onContainer = Color(0xFF1A1A1A),
        accentBorder = Color(0xFFD49B00)
    )
    StoreChain.NEW_WORLD -> StoreBrandStyle(
        container = Color(0xFFC8102E),
        onContainer = Color.White,
        accentBorder = Color(0xFFC8102E)
    )
    StoreChain.FRESH_CHOICE -> StoreBrandStyle(
        container = Color(0xFF00796B),
        onContainer = Color.White,
        accentBorder = Color(0xFF00796B)
    )
}
