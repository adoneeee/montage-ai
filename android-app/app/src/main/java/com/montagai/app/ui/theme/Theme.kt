package com.montagai.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Ink900 = Color(0xFF08080C)
val Ink800 = Color(0xFF11121A)
val Ink700 = Color(0xFF1A1C28)
val Ink600 = Color(0xFF252838)
val Violet500 = Color(0xFF9D6BFF)
val Violet400 = Color(0xFFB894FF)
val Cyan400 = Color(0xFF4CD4E8)
val Rose400 = Color(0xFFFF6B9D)
val TextPrimary = Color(0xFFF2F3F8)
val TextSecondary = Color(0xFFA4A8BD)

private val MontageColors = darkColorScheme(
    primary = Violet500,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF352355),
    onPrimaryContainer = Violet400,
    secondary = Cyan400,
    onSecondary = Ink900,
    tertiary = Rose400,
    background = Ink900,
    onBackground = TextPrimary,
    surface = Ink800,
    onSurface = TextPrimary,
    surfaceVariant = Ink700,
    onSurfaceVariant = TextSecondary,
    outline = Color(0xFF363A4F),
    error = Color(0xFFFF6B6B),
)

@Composable
fun MontageTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MontageColors,
        content = content,
    )
}
