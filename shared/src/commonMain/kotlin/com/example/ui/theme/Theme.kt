package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class OrbiExtendedColors(
    val thinking: Color = WarmAmber,
    val thinkingContainer: Color = WarmAmberContainer,
    val speaking: Color = LuminousCyan,
    val speakingContainer: Color = LuminousCyanContainer,
    val surfaceElevated: Color = ObsidianSurfaceHigh,
    val surfaceHighest: Color = ObsidianSurfaceHighest,
    val borderSubtle: Color = ObsidianOutlineSubtle,
    val textTertiary: Color = TextTertiary,
    val claudeAccent: Color = WarmAmber,
    val codeBackground: Color = Color(0xFF0D0F14),
)

val LocalOrbiColors = staticCompositionLocalOf { OrbiExtendedColors() }

private val OrbiDarkColorScheme = darkColorScheme(
    primary = ElectricLime,
    onPrimary = OnElectricLime,
    primaryContainer = ElectricLimeContainer,
    onPrimaryContainer = ElectricLime,
    secondary = LuminousCyan,
    onSecondary = OnElectricLime,
    secondaryContainer = LuminousCyanContainer,
    onSecondaryContainer = LuminousCyan,
    tertiary = WarmAmber,
    onTertiary = OnElectricLime,
    tertiaryContainer = WarmAmberContainer,
    onTertiaryContainer = WarmAmber,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceHigh,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineSubtle,
    error = SoftCoral,
    onError = OnElectricLime,
    errorContainer = SoftCoralContainer,
    onErrorContainer = SoftCoral,
)

private val OrbiShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun OrbiTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalOrbiColors provides OrbiExtendedColors()) {
        MaterialTheme(
            colorScheme = OrbiDarkColorScheme,
            typography = OrbiTypography,
            shapes = OrbiShapes,
        ) {
            CompositionLocalProvider(LocalContentColor provides OrbiDarkColorScheme.onSurface) {
                content()
            }
        }
    }
}

object OrbiThemeTokens {
    val extended: OrbiExtendedColors
        @Composable get() = LocalOrbiColors.current
}
