package org.openz.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Amber = Color(0xFFFF8F00)
private val AmberDim = Color(0xFF3A2A08)

private val Slate = darkColorScheme(
    primary = Amber,
    onPrimary = Color(0xFF141414),
    primaryContainer = AmberDim,
    onPrimaryContainer = Amber,
    secondary = Color(0xFF9CCC65),
    onSecondary = Color(0xFF141414),
    background = Color(0xFF121212),
    onBackground = Color(0xFFEDEDED),
    surface = Color(0xFF1B1B1B),
    onSurface = Color(0xFFEDEDED),
    surfaceVariant = Color(0xFF262626),
    onSurfaceVariant = Color(0xFFAFAFAF),
    outline = Color(0xFF3A3A3A),
    error = Color(0xFFEF5350),
    onError = Color(0xFF1A1A1A)
)

private val Black = Slate.copy(
    background = Color(0xFF000000),
    surface = Color(0xFF0A0A0A),
    surfaceVariant = Color(0xFF161616)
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
        colorScheme = if (amoled) Black else Slate,
        typography = OpenZTypography,
        content = content
    )
}
