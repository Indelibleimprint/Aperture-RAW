package com.example.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light"),
}

private val PixelDarkColorScheme = darkColorScheme(
    primary = PixelBlueDarkPrimary,
    onPrimary = PixelBlueDarkOnPrimary,
    primaryContainer = PixelBlueDarkPrimaryContainer,
    onPrimaryContainer = PixelBlueDarkOnPrimaryContainer,
    secondary = PixelSageDarkSecondary,
    onSecondary = PixelSageDarkOnSecondary,
    secondaryContainer = PixelSageDarkSecondaryContainer,
    onSecondaryContainer = PixelSageDarkOnSecondaryContainer,
    tertiary = PixelAmberDarkTertiary,
    onTertiary = PixelAmberDarkOnTertiary,
    tertiaryContainer = PixelAmberDarkTertiaryContainer,
    onTertiaryContainer = PixelAmberDarkOnTertiaryContainer,
    background = PixelDarkBackground,
    onBackground = PixelDarkOnSurface,
    surface = PixelDarkSurface,
    onSurface = PixelDarkOnSurface,
    surfaceVariant = PixelDarkSurfaceHigh,
    onSurfaceVariant = PixelDarkOnSurfaceVariant,
    surfaceContainerLowest = PixelDarkSurfaceLowest,
    surfaceContainerLow = PixelDarkSurfaceLow,
    surfaceContainer = PixelDarkSurfaceContainer,
    surfaceContainerHigh = PixelDarkSurfaceHigh,
    surfaceContainerHighest = PixelDarkSurfaceHighest,
    outline = PixelDarkOutline,
    outlineVariant = PixelDarkOutlineVariant,
)

private val PixelLightColorScheme = lightColorScheme(
    primary = PixelBlueLightPrimary,
    onPrimary = PixelBlueLightOnPrimary,
    primaryContainer = PixelBlueLightPrimaryContainer,
    onPrimaryContainer = PixelBlueLightOnPrimaryContainer,
    secondary = PixelSageLightSecondary,
    onSecondary = PixelSageLightOnSecondary,
    secondaryContainer = PixelSageLightSecondaryContainer,
    onSecondaryContainer = PixelSageLightOnSecondaryContainer,
    tertiary = PixelAmberLightTertiary,
    onTertiary = PixelAmberLightOnTertiary,
    tertiaryContainer = PixelAmberLightTertiaryContainer,
    onTertiaryContainer = PixelAmberLightOnTertiaryContainer,
    background = PixelLightBackground,
    onBackground = PixelLightOnSurface,
    surface = PixelLightSurface,
    onSurface = PixelLightOnSurface,
    surfaceVariant = PixelLightSurfaceHigh,
    onSurfaceVariant = PixelLightOnSurfaceVariant,
    surfaceContainerLowest = PixelLightSurfaceLowest,
    surfaceContainerLow = PixelLightSurfaceLow,
    surfaceContainer = PixelLightSurfaceContainer,
    surfaceContainerHigh = PixelLightSurfaceHigh,
    surfaceContainerHighest = PixelLightSurfaceHighest,
    outline = PixelLightOutline,
    outlineVariant = PixelLightOutlineVariant,
)

private val PixelShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun ApertureRawTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        useDark -> PixelDarkColorScheme
        else -> PixelLightColorScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useDark
                controller.isAppearanceLightNavigationBars = !useDark
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = PixelShapes,
        content = content,
    )
}
