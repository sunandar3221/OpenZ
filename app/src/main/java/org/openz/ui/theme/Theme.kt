package org.openz.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import org.openz.data.ThemeMode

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

private val LightLavender = lightColorScheme(
    primary = Color(0xFF6762B8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE4E2F8),
    onPrimaryContainer = Color(0xFF28245E),
    secondary = Color(0xFF7B76C8),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF5F5FA),
    onBackground = Color(0xFF1A1A22),
    surface = Color(0xFFECEBF6),
    onSurface = Color(0xFF1A1A22),
    surfaceVariant = Color(0xFFFFFFFF),
    onSurfaceVariant = Color(0xFF5E5E6E),
    outline = Color(0xFFD0CFD9),
    error = Color(0xFFD32F2F),
    onError = Color(0xFFFFFFFF)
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
fun OpenZTheme(themeMode: ThemeMode = ThemeMode.DARK, content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    val scheme = when (themeMode) {
        ThemeMode.SYSTEM -> if (systemDark) DarkSlate else LightLavender
        ThemeMode.LIGHT -> LightLavender
        ThemeMode.DARK -> DarkSlate
        ThemeMode.AMOLED -> Black
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = OpenZTypography,
        content = content
    )
}
