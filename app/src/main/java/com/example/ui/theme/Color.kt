package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Google Pixel Aesthetic — Material You inspired tonal palette (fallback when Dynamic Color is off or API < 31)

// Dark Scheme (Obsidian Graphite + Pixel Sky Blue + RAW Amber)
val PixelBlueDarkPrimary = Color(0xFFA8C7FA)
val PixelBlueDarkOnPrimary = Color(0xFF062E6F)
val PixelBlueDarkPrimaryContainer = Color(0xFF004A77)
val PixelBlueDarkOnPrimaryContainer = Color(0xFFD3E3FD)

val PixelSageDarkSecondary = Color(0xFFB7CECE)
val PixelSageDarkOnSecondary = Color(0xFF213536)
val PixelSageDarkSecondaryContainer = Color(0xFF374C4C)
val PixelSageDarkOnSecondaryContainer = Color(0xFFD3EAEA)

val PixelAmberDarkTertiary = Color(0xFFFFB951)
val PixelAmberDarkOnTertiary = Color(0xFF452B00)
val PixelAmberDarkTertiaryContainer = Color(0xFF633F00)
val PixelAmberDarkOnTertiaryContainer = Color(0xFFFFDDB3)

val PixelDarkBackground = Color(0xFF0E1013)
val PixelDarkSurface = Color(0xFF111418)
val PixelDarkSurfaceLowest = Color(0xFF090B0D)
val PixelDarkSurfaceLow = Color(0xFF16191F)
val PixelDarkSurfaceContainer = Color(0xFF1B1F26)
val PixelDarkSurfaceHigh = Color(0xFF242933)
val PixelDarkSurfaceHighest = Color(0xFF2E3440)
val PixelDarkOnSurface = Color(0xFFE6E8EC)
val PixelDarkOnSurfaceVariant = Color(0xFF9BA3AE)
val PixelDarkOutline = Color(0xFF434A55)
val PixelDarkOutlineVariant = Color(0xFF2A303A)

// Light Scheme (Porcelain Bone + Pixel Cobalt Blue + Warm RAW Amber)
val PixelBlueLightPrimary = Color(0xFF0B57D0)
val PixelBlueLightOnPrimary = Color(0xFFFFFFFF)
val PixelBlueLightPrimaryContainer = Color(0xFFD3E3FD)
val PixelBlueLightOnPrimaryContainer = Color(0xFF041E49)

val PixelSageLightSecondary = Color(0xFF4F6363)
val PixelSageLightOnSecondary = Color(0xFFFFFFFF)
val PixelSageLightSecondaryContainer = Color(0xFFD2E8E8)
val PixelSageLightOnSecondaryContainer = Color(0xFF0B1F1F)

val PixelAmberLightTertiary = Color(0xFF8C5000)
val PixelAmberLightOnTertiary = Color(0xFFFFFFFF)
val PixelAmberLightTertiaryContainer = Color(0xFFFFDCBE)
val PixelAmberLightOnTertiaryContainer = Color(0xFF2C1600)

val PixelLightBackground = Color(0xFFF6F7FB)
val PixelLightSurface = Color(0xFFF6F7FB)
val PixelLightSurfaceLowest = Color(0xFFFFFFFF)
val PixelLightSurfaceLow = Color(0xFFF0F2F7)
val PixelLightSurfaceContainer = Color(0xFFE9ECF3)
val PixelLightSurfaceHigh = Color(0xFFE1E5EE)
val PixelLightSurfaceHighest = Color(0xFFD9DEE9)
val PixelLightOnSurface = Color(0xFF181C22)
val PixelLightOnSurfaceVariant = Color(0xFF5A6270)
val PixelLightOutline = Color(0xFF747C8A)
val PixelLightOutlineVariant = Color(0xFFD5DAE3)

// Semantic studio colors used across histograms, curves, clipping indicators, and mask overlays
object StudioColors {
    val HistogramRed = Color(0xFFFF5F57)
    val HistogramGreen = Color(0xFF4ADE80)
    val HistogramBlue = Color(0xFF60A5FA)
    val HistogramLuma = Color(0xFFE6E8EC)
    val RawBadgeDark = Color(0xFFFFB951)
    val RawBadgeLight = Color(0xFF8C5000)
    val ClipHighlight = Color(0xFFFF3B30)
    val ClipShadow = Color(0xFF2563EB)
    val MaskRubylith = Color(0x88FF375F)
    val TempCool = Color(0xFF5BA4FF)
    val TempWarm = Color(0xFFFFC14D)
    val TintGreen = Color(0xFF4CD964)
    val TintMagenta = Color(0xFFFF5CB8)
    val HslColors = listOf(
        Color(0xFFEF4444), // Red
        Color(0xFFF97316), // Orange
        Color(0xFFEAB308), // Yellow
        Color(0xFF22C55E), // Green
        Color(0xFF06B6D4), // Aqua
        Color(0xFF3B82F6), // Blue
        Color(0xFF8B5CF6), // Purple
        Color(0xFFEC4899), // Magenta
    )
}
