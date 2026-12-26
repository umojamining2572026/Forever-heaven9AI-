package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ForeverHeavenDarkColorScheme = darkColorScheme(
    primary = Sapphire500,
    onPrimary = Slate50,
    primaryContainer = Sapphire900,
    onPrimaryContainer = Sapphire400,
    secondary = Cyan400,
    onSecondary = Obsidian950,
    secondaryContainer = Cyan900,
    onSecondaryContainer = Cyan400,
    tertiary = Amber400,
    onTertiary = Obsidian950,
    tertiaryContainer = Amber900,
    onTertiaryContainer = Amber400,
    background = Obsidian950,
    onBackground = Slate50,
    surface = Obsidian900,
    onSurface = Slate50,
    surfaceVariant = Obsidian850,
    onSurfaceVariant = Slate400,
    surfaceContainerLowest = Obsidian950,
    surfaceContainerLow = Obsidian900,
    surfaceContainer = Obsidian850,
    surfaceContainerHigh = Obsidian800,
    surfaceContainerHighest = Obsidian700,
    outline = Slate700,
    outlineVariant = Obsidian700,
    error = Rose400,
    onError = Obsidian950,
    errorContainer = Rose900,
    onErrorContainer = Rose400,
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun ForeverHeavenTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ForeverHeavenDarkColorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
