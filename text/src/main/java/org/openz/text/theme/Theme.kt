package org.openz.text.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Colors = darkColorScheme(
    primary = Color(0xFFFF8F00),
    onPrimary = Color(0xFF141414),
    primaryContainer = Color(0xFF3A2A08),
    onPrimaryContainer = Color(0xFFFF8F00),
    secondary = Color(0xFF9CCC65),
    background = Color(0xFF121212),
    onBackground = Color(0xFFEDEDED),
    surface = Color(0xFF1B1B1B),
    onSurface = Color(0xFFEDEDED),
    surfaceVariant = Color(0xFF262626),
    onSurfaceVariant = Color(0xFFAFAFAF),
    outline = Color(0xFF3A3A3A),
    error = Color(0xFFEF5350)
)

@Composable
fun OpenZTextTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = Typography(), content = content)
}
