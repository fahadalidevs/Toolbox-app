package com.example.toolbox.core.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val LightColors = lightColorScheme(
    primary = Teal40,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFB2DFDB),
    onPrimaryContainer = Teal20,
    secondary = Cyan40,
    secondaryContainer = Color(0xFFCCEEF4),
    tertiary = Amber40,
    tertiaryContainer = Color(0xFFFFE0B2),
    background = Mist,
    surface = Color.White,
    surfaceVariant = Color(0xFFE7EBEC),
    error = ErrorRed,
)

private val DarkColors = darkColorScheme(
    primary = Teal80,
    onPrimary = Teal20,
    primaryContainer = Color(0xFF005148),
    onPrimaryContainer = Color(0xFFB2DFDB),
    secondary = Cyan80,
    secondaryContainer = Color(0xFF004A57),
    tertiary = Amber80,
    tertiaryContainer = Color(0xFF603C00),
    background = Slate,
    surface = Color(0xFF121619),
    surfaceVariant = Color(0xFF2A2F34),
    error = Color(0xFFFF6B6B),
)

/**
 * App theme: Material 3 with dynamic colour (Android 12+) and a hand tuned teal fallback.
 */
@Composable
fun ToolBoxTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colors,
        typography = AppTypography,
        content = content,
    )
}
