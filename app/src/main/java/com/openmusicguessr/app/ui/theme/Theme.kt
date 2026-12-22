package com.openmusicguessr.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DarkColors = darkColorScheme(
    primary = NeonMagenta,
    onPrimary = Obsidian,
    primaryContainer = ColorTokens.MagentaContainer,
    onPrimaryContainer = OffWhite,
    secondary = ElectricCyan,
    onSecondary = Obsidian,
    secondaryContainer = ColorTokens.CyanContainer,
    onSecondaryContainer = OffWhite,
    tertiary = WarmGold,
    onTertiary = Obsidian,
    background = Obsidian,
    onBackground = OffWhite,
    surface = ElevatedIndigo,
    onSurface = OffWhite,
    surfaceVariant = ColorTokens.SurfaceVariantDark,
    onSurfaceVariant = MutedLavender,
    outline = ColorTokens.OutlineDark,
    error = ErrorRed,
    onError = Obsidian,
)

private val LightColors = lightColorScheme(
    primary = ColorTokens.MagentaDark,
    onPrimary = LightSurface,
    primaryContainer = ColorTokens.MagentaSoft,
    onPrimaryContainer = ColorTokens.MagentaDeep,
    secondary = ColorTokens.CyanDark,
    onSecondary = LightSurface,
    secondaryContainer = ColorTokens.CyanSoft,
    onSecondaryContainer = ColorTokens.CyanDeep,
    tertiary = ColorTokens.GoldDark,
    onTertiary = LightSurface,
    background = LightLavender,
    onBackground = ColorTokens.Ink,
    surface = LightSurface,
    onSurface = ColorTokens.Ink,
    surfaceVariant = ColorTokens.SurfaceVariantLight,
    onSurfaceVariant = ColorTokens.InkMuted,
    outline = LightOutline,
    error = ColorTokens.ErrorDark,
    onError = LightSurface,
)

private object ColorTokens {
    val MagentaContainer = androidx.compose.ui.graphics.Color(0xFF4B1030)
    val CyanContainer = androidx.compose.ui.graphics.Color(0xFF00363D)
    val SurfaceVariantDark = androidx.compose.ui.graphics.Color(0xFF221F3B)
    val OutlineDark = androidx.compose.ui.graphics.Color(0xFF3B3760)
    val MagentaDark = androidx.compose.ui.graphics.Color(0xFFC1006B)
    val MagentaSoft = androidx.compose.ui.graphics.Color(0xFFFFD9EA)
    val MagentaDeep = androidx.compose.ui.graphics.Color(0xFF5C0033)
    val CyanDark = androidx.compose.ui.graphics.Color(0xFF00707D)
    val CyanSoft = androidx.compose.ui.graphics.Color(0xFFC9FBFF)
    val CyanDeep = androidx.compose.ui.graphics.Color(0xFF00363D)
    val GoldDark = androidx.compose.ui.graphics.Color(0xFF8A6100)
    val Ink = androidx.compose.ui.graphics.Color(0xFF1A1730)
    val InkMuted = androidx.compose.ui.graphics.Color(0xFF5E5878)
    val SurfaceVariantLight = androidx.compose.ui.graphics.Color(0xFFEDE9FA)
    val ErrorDark = androidx.compose.ui.graphics.Color(0xFFB3002D)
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
            window.statusBarColor = colorScheme.background.toArgb()
            window.navigationBarColor = colorScheme.background.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = OpenMusicGuessrTypography,
        content = content,
    )
}
