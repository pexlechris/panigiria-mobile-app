package dev.pexlechris.panigiria.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF8F2D22),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF6E3DE),
    onPrimaryContainer = Color(0xFF3B0A04),
    secondary = Color(0xFFB06F10),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFCE7C4),
    onSecondaryContainer = Color(0xFF3A2500),
    tertiary = Color(0xFF2F6B5E),
    background = Color(0xFFFAF6F1),
    onBackground = Color(0xFF241A16),
    surface = Color(0xFFFAF6F1),
    onSurface = Color(0xFF241A16),
    surfaceVariant = Color(0xFFF0E6DE),
    onSurfaceVariant = Color(0xFF6F625B),
    surfaceContainer = Color(0xFFF4ECE5),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFEFE5DD),
    outlineVariant = Color(0xFFEADFD6),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFFFB4A6),
    onPrimary = Color(0xFF5A1D16),
    primaryContainer = Color(0xFF73261C),
    onPrimaryContainer = Color(0xFFFFDAD3),
    secondary = Color(0xFFF0B04F),
    onSecondary = Color(0xFF452B00),
    secondaryContainer = Color(0xFF5E4100),
    onSecondaryContainer = Color(0xFFFFDDB0),
    tertiary = Color(0xFF93D3C2),
    background = Color(0xFF1A1412),
    onBackground = Color(0xFFF3EBE6),
    surface = Color(0xFF1A1412),
    onSurface = Color(0xFFF3EBE6),
    surfaceVariant = Color(0xFF3A2E29),
    onSurfaceVariant = Color(0xFFB6A79F),
    surfaceContainer = Color(0xFF221A17),
    surfaceContainerLow = Color(0xFF251D1A),
    surfaceContainerHigh = Color(0xFF2E2420),
    outlineVariant = Color(0xFF3A2E29),
)

@Composable
fun PanigiriaTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
