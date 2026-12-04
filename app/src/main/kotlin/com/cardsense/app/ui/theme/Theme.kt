package com.cardsense.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Palette {
    val Navy = Color(0xFF0B1426)
    val Navy2 = Color(0xFF101B3A)
    val Violet = Color(0xFF7C5CFF)
    val Mint = Color(0xFF5BF5C3)
    val Charcoal = Color(0xFF141B2B)
    val Charcoal2 = Color(0xFF1B2436)
    val Line = Color(0xFF2A3550)
    val ElectricBlue = Color(0xFF2F7BFF)
    val Cyan = Color(0xFF22D3EE)
    val TextHigh = Color(0xFFE8EEF9)
    val TextMid = Color(0xFF9BA7BB)
    val Good = Color(0xFF2BD99F)
    val Warning = Color(0xFFFFB020)
    val Critical = Color(0xFFFF5A6E)
}

/** Budget/status colors that Material's scheme has no slot for. */
@Immutable
data class StatusColors(val good: Color, val warning: Color, val critical: Color)

val LocalStatusColors = staticCompositionLocalOf {
    StatusColors(Palette.Good, Palette.Warning, Palette.Critical)
}

private val DarkScheme = darkColorScheme(
    primary = Palette.ElectricBlue,
    onPrimary = Color.White,
    secondary = Palette.Cyan,
    onSecondary = Palette.Navy,
    tertiary = Palette.Violet,
    background = Palette.Navy,
    onBackground = Palette.TextHigh,
    surface = Palette.Navy,
    onSurface = Palette.TextHigh,
    surfaceVariant = Palette.Charcoal2,
    onSurfaceVariant = Palette.TextMid,
    surfaceContainerLowest = Palette.Navy,
    surfaceContainerLow = Palette.Charcoal,
    surfaceContainer = Palette.Charcoal,
    surfaceContainerHigh = Palette.Charcoal2,
    surfaceContainerHighest = Palette.Charcoal2,
    outline = Palette.Line,
    outlineVariant = Palette.Line,
    error = Palette.Critical,
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF1F5FE0),
    onPrimary = Color.White,
    secondary = Color(0xFF0891B2),
    tertiary = Color(0xFF0891B2),
    background = Color(0xFFF4F7FC),
    onBackground = Color(0xFF0B1426),
    surface = Color(0xFFF4F7FC),
    onSurface = Color(0xFF0B1426),
    surfaceVariant = Color(0xFFE6ECF6),
    onSurfaceVariant = Color(0xFF4D5B73),
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFEDF2FA),
    outline = Color(0xFFD3DCEB),
    outlineVariant = Color(0xFFD3DCEB),
    error = Color(0xFFD92D44),
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
)

private val Base = Typography()
private val AppTypography = Base.copy(
    displaySmall = Base.displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp),
    headlineMedium = Base.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    headlineSmall = Base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = Base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
)

@Composable
fun CardSenseTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    val status = if (darkTheme) StatusColors(Palette.Good, Palette.Warning, Palette.Critical)
    else StatusColors(Color(0xFF0E9F6E), Color(0xFFB7791F), Color(0xFFD92D44))
    CompositionLocalProvider(LocalStatusColors provides status) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkScheme else LightScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
