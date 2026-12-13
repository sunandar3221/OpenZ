package org.openz.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Lavender = Color(0xFF8C88C8)
private val LavenderLight = Color(0xFFB5B0EB)
private val LavenderDim = Color(0xFF33314A)

private val DarkSlate = darkColorScheme(
    primary = Lavender,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = LavenderDim,
    onPrimaryContainer = LavenderLight,
    secondary = Color(0xFF9994D6),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFF141418),
    onBackground = Color(0xFFF0F0F4),
    surface = Color(0xFF252635),
    onSurface = Color(0xFFF0F0F4),
    surfaceVariant = Color(0xFF1E1E24),
    onSurfaceVariant = Color(0xFF9A9AA6),
    outline = Color(0xFF484858),
    error = Color(0xFFEF5350),
    onError = Color(0xFF1A1A1A)
)

private val Black = DarkSlate.copy(
    background = Color(0xFF000000),
    surface = Color(0xFF12121A),
    surfaceVariant = Color(0xFF101014)
)

private val OpenZTypography = Typography(
    titleLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.Medium),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 15.sp),
    bodyMedium = TextStyle(fontSize = 13.5.sp),
    bodySmall = TextStyle(fontSize = 11.5.sp),
    labelSmall = TextStyle(fontSize = 10.5.sp)
)

@Composable
fun OpenZTheme(amoled: Boolean = false, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (amoled) Black else DarkSlate,
        typography = OpenZTypography,
        content = content
    )
}
