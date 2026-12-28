package com.example.ui.theme

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

// Front Lock Screen Theme — Preserved Chocolate Brown & Blue
private val DolphinLockColorScheme = darkColorScheme(
    primary = Sapphire500,
    onPrimary = Cream50,
    primaryContainer = Sapphire900,
    onPrimaryContainer = Sapphire400,
    secondary = Cyan400,
    onSecondary = Chocolate950,
    secondaryContainer = Cyan900,
    onSecondaryContainer = Cyan400,
    tertiary = Amber400,
    onTertiary = Chocolate950,
    tertiaryContainer = Amber900,
    onTertiaryContainer = Amber400,
    background = Chocolate950,
    onBackground = Cream50,
    surface = Chocolate900,
    onSurface = Cream50,
    surfaceVariant = Chocolate850,
    onSurfaceVariant = Cream400,
    surfaceContainerLowest = Chocolate950,
    surfaceContainerLow = Chocolate900,
    surfaceContainer = Chocolate850,
    surfaceContainerHigh = Chocolate800,
    surfaceContainerHighest = Chocolate700,
    outline = Cocoa700,
    outlineVariant = Chocolate700,
    error = Rose400,
    onError = Chocolate950,
    errorContainer = Rose900,
    onErrorContainer = Rose400,
)

private val LockShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

// Inside App Theme — ROG Cyber-Blue Technology
private val RogCyberBlueColorScheme = darkColorScheme(
    primary = Sapphire500,
    onPrimary = Slate50,
    primaryContainer = Sapphire900,
    onPrimaryContainer = Cyan400,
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

private val RogTechShapes = Shapes(
    small = CutCornerShape(6.dp),
    medium = CutCornerShape(topStart = 10.dp, bottomEnd = 10.dp, topEnd = 3.dp, bottomStart = 3.dp),
    large = CutCornerShape(topStart = 14.dp, bottomEnd = 14.dp, topEnd = 4.dp, bottomStart = 4.dp),
    extraLarge = CutCornerShape(topStart = 18.dp, bottomEnd = 18.dp, topEnd = 6.dp, bottomStart = 6.dp),
)

@Composable
fun DolphinLockTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DolphinLockColorScheme,
        typography = AppTypography,
        shapes = LockShapes,
        content = content,
    )
}

@Composable
fun ForeverHeavenTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = RogCyberBlueColorScheme,
        typography = AppTypography,
        shapes = RogTechShapes,
        content = content,
    )
}
