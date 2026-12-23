package com.recipeapp.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.recipeapp.app.resources.Res
import com.recipeapp.app.resources.figtree_medium
import com.recipeapp.app.resources.figtree_regular
import com.recipeapp.app.resources.figtree_semibold
import org.jetbrains.compose.resources.Font

private val Background = Color(0xFFF6F9F3)
private val White = Color(0xFFFFFFFF)
private val Ink = Color(0xFF12301F)
private val Muted = Color(0xFF53645A)
private val Green = Color(0xFF0B5132)
private val Selected = Color(0xFFE1ECDB)
private val Divider = Color(0xFFD7E1D2)
private val Outline = Color(0xFF7C8D80)
private val Red = Color(0xFFB3261E)
private val PaleRed = Color(0xFFF9DEDC)
private val DarkRed = Color(0xFF410E0B)

/** Light only. Every role is set, because any one left out shows Material's baseline purple. */
internal val AppColors: ColorScheme = lightColorScheme(
    primary = Green, onPrimary = White, primaryContainer = Selected, onPrimaryContainer = Ink,
    inversePrimary = Color(0xFF9FD3B4),
    secondary = Green, onSecondary = White, secondaryContainer = Selected, onSecondaryContainer = Ink,
    tertiary = Green, onTertiary = White, tertiaryContainer = Selected, onTertiaryContainer = Ink,
    background = Background, onBackground = Ink,
    surface = White, onSurface = Ink, surfaceVariant = Selected, onSurfaceVariant = Muted,
    // Elevated surfaces stay white instead of taking a tint.
    surfaceTint = White,
    surfaceBright = White, surfaceDim = Divider,
    surfaceContainerLowest = White, surfaceContainerLow = White, surfaceContainer = White,
    surfaceContainerHigh = White, surfaceContainerHighest = Selected,
    inverseSurface = Ink, inverseOnSurface = Background,
    error = Red, onError = White, errorContainer = PaleRed, onErrorContainer = DarkRed,
    outline = Outline, outlineVariant = Divider, scrim = Color.Black,
    primaryFixed = Selected, primaryFixedDim = Divider, onPrimaryFixed = Ink, onPrimaryFixedVariant = Green,
    secondaryFixed = Selected, secondaryFixedDim = Divider, onSecondaryFixed = Ink, onSecondaryFixedVariant = Green,
    tertiaryFixed = Selected, tertiaryFixedDim = Divider, onTertiaryFixed = Ink, onTertiaryFixedVariant = Green,
)

private val AppShapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp))

/** Material's type scale in [font] without letter spacing, with the sizes the design sets. */
private fun typography(font: FontFamily): Typography {
    fun TextStyle.plain() = copy(fontFamily = font, letterSpacing = 0.sp)
    fun TextStyle.sized(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
        plain().copy(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)
    return with(Typography()) {
        Typography(
            displayLarge = displayLarge.plain(), displayMedium = displayMedium.plain(), displaySmall = displaySmall.plain(),
            headlineLarge = headlineLarge.plain(),
            headlineMedium = headlineMedium.sized(30, 35, FontWeight.SemiBold),
            headlineSmall = headlineSmall.plain(),
            titleLarge = titleLarge.sized(22, 27, FontWeight.SemiBold),
            titleMedium = titleMedium.sized(17, 23, FontWeight.SemiBold),
            titleSmall = titleSmall.plain(),
            bodyLarge = bodyLarge.sized(17, 25), bodyMedium = bodyMedium.sized(16, 23), bodySmall = bodySmall.sized(14, 20),
            labelLarge = labelLarge.sized(16, 20, FontWeight.SemiBold),
            labelMedium = labelMedium.plain(), labelSmall = labelSmall.plain(),
        )
    }
}

/** The app's colors, type and corners. Figtree is bundled, so it needs no network. */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val figtree = FontFamily(
        Font(Res.font.figtree_regular, FontWeight.Normal),
        Font(Res.font.figtree_medium, FontWeight.Medium),
        Font(Res.font.figtree_semibold, FontWeight.SemiBold),
    )
    MaterialTheme(colorScheme = AppColors, shapes = AppShapes, typography = typography(figtree), content = content)
}
