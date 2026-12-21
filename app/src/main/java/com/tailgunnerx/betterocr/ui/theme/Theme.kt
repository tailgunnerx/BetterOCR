package com.tailgunnerx.betterocr.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Palantir Blueprint-inspired neutral graphite/charcoal palette with >=4.5:1 contrast
private val BlueprintDarkColors = darkColorScheme(
    primary = Color(0xFF4C90F0),            // Blueprint Blue 4
    onPrimary = Color(0xFF111418),
    primaryContainer = Color(0xFF1D3557),
    onPrimaryContainer = Color(0xFFD8E6FA),
    secondary = Color(0xFF32A467),          // Blueprint Green 4
    onSecondary = Color(0xFF0A1F14),
    secondaryContainer = Color(0xFF163826),
    onSecondaryContainer = Color(0xFFCFF5DF),
    background = Color(0xFF1C2127),         // Blueprint Dark Gray 1
    onBackground = Color(0xFFF6F7F9),       // Blueprint Light Gray 5
    surface = Color(0xFF252A31),            // Blueprint Dark Gray 2
    onSurface = Color(0xFFF6F7F9),
    surfaceVariant = Color(0xFF2F343C),     // Blueprint Dark Gray 3
    onSurfaceVariant = Color(0xFFABB3BF),   // Blueprint Gray 4
    outline = Color(0xFF383E47),            // Blueprint Dark Gray 4 (crisp 1dp hairlines)
    outlineVariant = Color(0xFF2F343C),
    error = Color(0xFFE76A6E)
)

private val BlueprintLightColors = lightColorScheme(
    primary = Color(0xFF2D72D2),            // Blueprint Blue 3
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFEBF1F5),
    onPrimaryContainer = Color(0xFF184A90),
    secondary = Color(0xFF238551),          // Blueprint Green 3
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE4F4EB),
    onSecondaryContainer = Color(0xFF165A36),
    background = Color(0xFFF6F7F9),         // Blueprint Light Gray 5
    onBackground = Color(0xFF1C2127),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1C2127),
    surfaceVariant = Color(0xFFEDEFF2),
    onSurfaceVariant = Color(0xFF5F6B7C),   // Blueprint Gray 1
    outline = Color(0xFFD3D8DE),
    outlineVariant = Color(0xFFE5E8EB),
    error = Color(0xFFCD4246)
)

@Composable
fun BetterOcrTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) BlueprintDarkColors else BlueprintLightColors,
        content = content
    )
}
