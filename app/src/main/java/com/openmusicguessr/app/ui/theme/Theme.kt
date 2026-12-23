package com.openmusicguessr.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DarkColors = darkColorScheme(
    primary = MagentaPrimaryDark,
    onPrimary = Obsidian,
    primaryContainer = ColorTokens.MagentaContainer,
    onPrimaryContainer = ColorTokens.MagentaOnContainer,
    secondary = ElectricCyan,
    onSecondary = Obsidian,
    secondaryContainer = ColorTokens.CyanContainer,
    onSecondaryContainer = ColorTokens.CyanOnContainer,
    tertiary = WarmGold,
    onTertiary = Obsidian,
    tertiaryContainer = ColorTokens.GoldContainer,
    onTertiaryContainer = ColorTokens.GoldOnContainer,
    background = Obsidian,
    onBackground = OffWhite,
    surface = Obsidian,
    onSurface = OffWhite,
    surfaceVariant = ColorTokens.SurfaceVariantDark,
    onSurfaceVariant = MutedLavender,
    surfaceContainerLowest = ColorTokens.DarkLowest,
    surfaceContainerLow = ColorTokens.DarkLow,
    surfaceContainer = ColorTokens.DarkContainer,
    surfaceContainerHigh = ColorTokens.DarkHigh,
    surfaceContainerHighest = ColorTokens.DarkHighest,
    outline = ColorTokens.OutlineDark,
    outlineVariant = ColorTokens.OutlineVariantDark,
    error = ErrorRed,
    onError = Obsidian,
    errorContainer = ColorTokens.ErrorContainerDark,
    onErrorContainer = ColorTokens.ErrorOnContainerDark,
)

private val LightColors = lightColorScheme(
    primary = ColorTokens.MagentaLight,
    onPrimary = Color.White,
    primaryContainer = ColorTokens.MagentaSoft,
    onPrimaryContainer = ColorTokens.MagentaDeep,
    secondary = ColorTokens.CyanLight,
    onSecondary = Color.White,
    secondaryContainer = ColorTokens.CyanSoft,
    onSecondaryContainer = ColorTokens.CyanDeep,
    tertiary = ColorTokens.GoldLight,
    onTertiary = Color.White,
    tertiaryContainer = ColorTokens.GoldSoft,
    onTertiaryContainer = ColorTokens.GoldDeep,
    background = LightLavender,
    onBackground = ColorTokens.Ink,
    surface = LightLavender,
    onSurface = ColorTokens.Ink,
    surfaceVariant = ColorTokens.SurfaceVariantLight,
    onSurfaceVariant = ColorTokens.InkMuted,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = ColorTokens.LightLow,
    surfaceContainer = ColorTokens.LightContainer,
    surfaceContainerHigh = ColorTokens.LightHigh,
    surfaceContainerHighest = ColorTokens.LightHighest,
    outline = LightOutline,
    outlineVariant = ColorTokens.OutlineVariantLight,
    error = ColorTokens.ErrorLight,
    onError = Color.White,
    errorContainer = ColorTokens.ErrorSoft,
    onErrorContainer = ColorTokens.ErrorDeep,
)

private object ColorTokens {
    // Dark tonal hierarchy
    val DarkLowest = Color(0xFF070610)
    val DarkLow = Color(0xFF121024)
    val DarkContainer = Color(0xFF18162E)
    val DarkHigh = Color(0xFF201D3B)
    val DarkHighest = Color(0xFF29264B)
    val SurfaceVariantDark = Color(0xFF232040)
    val OutlineDark = Color(0xFF7B74A8)
    val OutlineVariantDark = Color(0xFF2D294D)
    val MagentaContainer = Color(0xFF531336)
    val MagentaOnContainer = Color(0xFFFFD8E8)
    val CyanContainer = Color(0xFF003B44)
    val CyanOnContainer = Color(0xFFBDF8FF)
    val GoldContainer = Color(0xFF4A3700)
    val GoldOnContainer = Color(0xFFFFE59E)
    val ErrorContainerDark = Color(0xFF5C1524)
    val ErrorOnContainerDark = Color(0xFFFFD9DF)

    // Light tonal hierarchy
    val LightLow = Color(0xFFF3F0FA)
    val LightContainer = Color(0xFFEDE9F6)
    val LightHigh = Color(0xFFE7E2F2)
    val LightHighest = Color(0xFFE0DAEE)
    val SurfaceVariantLight = Color(0xFFE9E4F4)
    val OutlineVariantLight = Color(0xFFDDD7EC)
    val MagentaLight = Color(0xFFC00A66)
    val MagentaSoft = Color(0xFFFFD9E9)
    val MagentaDeep = Color(0xFF5A0030)
    val CyanLight = Color(0xFF006D7A)
    val CyanSoft = Color(0xFFC8F7FD)
    val CyanDeep = Color(0xFF00343B)
    val GoldLight = Color(0xFF8C6200)
    val GoldSoft = Color(0xFFFFF0C2)
    val GoldDeep = Color(0xFF422C00)
    val Ink = Color(0xFF19162E)
    val InkMuted = Color(0xFF5D577A)
    val ErrorLight = Color(0xFFB30D31)
    val ErrorSoft = Color(0xFFFFDCE2)
    val ErrorDeep = Color(0xFF5B0015)
}

@Composable
fun OpenMusicGuessrTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = OpenMusicGuessrTypography,
        shapes = OpenMusicGuessrShapes,
        content = content,
    )
}
