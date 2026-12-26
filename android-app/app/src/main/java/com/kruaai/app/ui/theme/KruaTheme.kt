package com.kruaai.app.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Warm Appetizing Kitchen Palette (Expressive Samsung One UI Bento)
val KruaTerracotta = Color(0xFFE05A2B)
val KruaTerracottaLight = Color(0xFFFF7A4D)
val KruaTerracottaTint = Color(0xFFFFEFE8)
val KruaTerracottaDark = Color(0xFFB83E17)

val KruaBasil = Color(0xFF2E8B57)
val KruaBasilBg = Color(0xFFE5F6EC)
val KruaSaffron = Color(0xFFD97706)
val KruaSaffronBg = Color(0xFFFEF3C7)
val KruaChili = Color(0xFFDC2626)
val KruaChiliBg = Color(0xFFFEE2E2)
val KruaBerry = Color(0xFF7C3AED)
val KruaBerryBg = Color(0xFFEDE9FE)

val KruaBgLight = Color(0xFFFDFBF7)
val KruaCardLight = Color(0xFFFFFFFF)
val KruaDividerLight = Color(0xFFECE4DA)

val KruaBgDark = Color(0xFF000000)
val KruaCardDark = Color(0xFF171514)
val KruaCardElevatedDark = Color(0xFF221F1D)
val KruaDividerDark = Color(0xFF302B28)

private val LightColors = lightColorScheme(
    primary = KruaTerracotta,
    onPrimary = Color.White,
    primaryContainer = KruaTerracottaTint,
    onPrimaryContainer = Color(0xFF6B2108),
    secondary = KruaBasil,
    onSecondary = Color.White,
    secondaryContainer = KruaBasilBg,
    onSecondaryContainer = Color(0xFF14452B),
    background = KruaBgLight,
    onBackground = Color(0xFF1D1613),
    surface = KruaCardLight,
    onSurface = Color(0xFF1D1613),
    surfaceVariant = Color(0xFFF5EFE8),
    onSurfaceVariant = Color(0xFF6B5D54),
    surfaceContainerLow = Color(0xFFFAF6F0),
    surfaceContainer = KruaCardLight,
    surfaceContainerHigh = Color(0xFFF3ECE4),
    outline = KruaDividerLight,
    error = KruaChili
)

private val DarkColors = darkColorScheme(
    primary = KruaTerracottaLight,
    onPrimary = Color(0xFF3E1002),
    primaryContainer = Color(0xFF421E12),
    onPrimaryContainer = Color(0xFFFFD8C9),
    secondary = Color(0xFF4ADE80),
    onSecondary = Color(0xFF06321B),
    secondaryContainer = Color(0xFF132E1F),
    onSecondaryContainer = Color(0xFFBBF7D0),
    background = KruaBgDark,
    onBackground = Color(0xFFFAF6F2),
    surface = KruaCardDark,
    onSurface = Color(0xFFFAF6F2),
    surfaceVariant = Color(0xFF262220),
    onSurfaceVariant = Color(0xFFB3A69C),
    surfaceContainerLow = Color(0xFF12100F),
    surfaceContainer = KruaCardDark,
    surfaceContainerHigh = KruaCardElevatedDark,
    outline = KruaDividerDark,
    error = Color(0xFFF87171)
)

val KruaCardShape = RoundedCornerShape(24.dp)
val KruaBentoShape = RoundedCornerShape(28.dp)
val KruaChipShape = RoundedCornerShape(16.dp)
val KruaPillShape = RoundedCornerShape(50)

@Composable
fun kruaBorder(): BorderStroke =
    BorderStroke(0.9.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.72f))

@Composable
fun KruaAiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
