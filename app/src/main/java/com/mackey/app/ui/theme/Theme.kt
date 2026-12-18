package com.mackey.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = MacBlueAccent,
    background = MacDarkBackground,
    surface = MacDarkSurface,
    surfaceVariant = MacDarkSurfaceVariant,
    onPrimary = Color.White,
    onBackground = MacDarkTextPrimary,
    onSurface = MacDarkTextPrimary,
    onSurfaceVariant = MacDarkTextSecondary
)

private val LightColorScheme = lightColorScheme(
    primary = MacBlueAccent,
    background = MacLightBackground,
    surface = MacLightSurface,
    surfaceVariant = MacLightSurfaceVariant,
    onPrimary = Color.White,
    onBackground = MacLightTextPrimary,
    onSurface = MacLightTextPrimary,
    onSurfaceVariant = MacLightTextSecondary
)

@Composable
fun MacKeyTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
