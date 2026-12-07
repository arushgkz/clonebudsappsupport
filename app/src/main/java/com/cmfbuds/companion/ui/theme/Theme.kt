package com.cmfbuds.companion.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val CmfOrange = Color(0xFFFF5C1A)
val CmfOrangeSoft = Color(0xFFFF824D)

private val DarkColors = darkColorScheme(
    primary = CmfOrange,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF33190E),
    onPrimaryContainer = Color(0xFFFFB494),
    secondary = CmfOrangeSoft,
    background = Color(0xFF0B0C0F),
    surface = Color(0xFF16181E),
    surfaceVariant = Color(0xFF232630),
    outline = Color(0xFF2B2F3B),
    onBackground = Color(0xFFF5F5F7),
    onSurface = Color(0xFFF5F5F7),
    onSurfaceVariant = Color(0xFF9398A6)
)

private val LightColors = lightColorScheme(
    primary = CmfOrange,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE6DC),
    onPrimaryContainer = Color(0xFF7A2605),
    secondary = Color(0xFFD94A11),
    background = Color(0xFFF2F2F7),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFE9EAEF),
    outline = Color(0xFFE1E3EA),
    onBackground = Color(0xFF1C1C1E),
    onSurface = Color(0xFF1C1C1E),
    onSurfaceVariant = Color(0xFF6E6E73)
)

@Composable
fun CMFBudsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
