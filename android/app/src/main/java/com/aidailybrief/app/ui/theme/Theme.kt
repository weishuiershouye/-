package com.aidailybrief.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF145EA8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E8FF),
    onPrimaryContainer = Color(0xFF001C38),
    secondary = Color(0xFF4F6478),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3E5F9),
    onSecondaryContainer = Color(0xFF0B1D2B),
    background = Color(0xFFF5F7FB),
    onBackground = Color(0xFF171C22),
    surface = Color(0xFFF5F7FB),
    onSurface = Color(0xFF171C22),
    surfaceVariant = Color(0xFFE4E9F0),
    onSurfaceVariant = Color(0xFF424A55),
    outline = Color(0xFF727A86),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9FCBFF),
    onPrimary = Color(0xFF00325B),
    primaryContainer = Color(0xFF00497F),
    onPrimaryContainer = Color(0xFFD6E8FF),
    secondary = Color(0xFFB7C9DD),
    onSecondary = Color(0xFF223545),
    secondaryContainer = Color(0xFF394C5D),
    onSecondaryContainer = Color(0xFFD3E5F9),
    background = Color(0xFF0F141A),
    onBackground = Color(0xFFE0E5EC),
    surface = Color(0xFF0F141A),
    onSurface = Color(0xFFE0E5EC),
    surfaceVariant = Color(0xFF1B232D),
    onSurfaceVariant = Color(0xFFBEC7D3),
    outline = Color(0xFF8892A0),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

/** 深浅色只跟随系统 isSystemInDarkTheme，不提供应用内独立开关。 */
@Composable
fun AiDailyBriefTheme(content: @Composable () -> Unit) {
    val darkTheme = isSystemInDarkTheme()
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
