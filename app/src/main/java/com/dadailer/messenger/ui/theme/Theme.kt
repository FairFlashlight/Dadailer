package com.dadailer.messenger.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Фирменные цвета не зависят от обоев телефона.
private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFC9A7FF), onPrimary = Color(0xFF2D124D),
    primaryContainer = Color(0xFF43256D), onPrimaryContainer = Color(0xFFF4E8FF),
    secondary = Color(0xFFD4C1F2), onSecondary = Color(0xFF352448),
    secondaryContainer = Color(0xFF30213F), onSecondaryContainer = Color(0xFFF0E6FF),
    tertiary = Color(0xFFF1B6E9), onTertiary = Color(0xFF47213F),
    background = Color(0xFF100D16), onBackground = Color(0xFFF7F1FF),
    surface = Color(0xFF1B1625), onSurface = Color(0xFFF7F1FF),
    surfaceVariant = Color(0xFF30273E), onSurfaceVariant = Color(0xFFD2C5E1),
    surfaceContainerLowest = Color(0xFF100D16), surfaceContainerLow = Color(0xFF1B1625),
    surfaceContainer = Color(0xFF221B2E), surfaceContainerHigh = Color(0xFF2B2238),
    surfaceContainerHighest = Color(0xFF352A45),
    outline = Color(0xFF9B88B1), outlineVariant = Color(0xFF473953),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)
private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF6D36B8), onPrimary = Color.White,
    primaryContainer = Color(0xFFE9D9FF), onPrimaryContainer = Color(0xFF321357),
    secondary = Color(0xFF725C8A), onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE3F8), onSecondaryContainer = Color(0xFF30213F),
    tertiary = Color(0xFF974E8D), onTertiary = Color.White,
    background = Color(0xFFF9F6FF), onBackground = Color(0xFF21182D),
    surface = Color(0xFFFFFCFF), onSurface = Color(0xFF21182D),
    surfaceVariant = Color(0xFFF0E9F7), onSurfaceVariant = Color(0xFF594A69),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF9F4FF),
    surfaceContainer = Color(0xFFF3EDF9), surfaceContainerHigh = Color(0xFFEDE5F5),
    surfaceContainerHighest = Color(0xFFE7DDF1),
    outline = Color(0xFF887696), outlineVariant = Color(0xFFDCD0E7),
    error = Color(0xFFBA1A1A), onError = Color.White
)
private val DadailerShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp), large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun DadailerTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = Typography, shapes = DadailerShapes, content = content)
}
