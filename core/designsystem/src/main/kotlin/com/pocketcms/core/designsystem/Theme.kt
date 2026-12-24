package com.pocketcms.core.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight

private val Light = lightColorScheme(
    primary = Color(0xFF1F5F55),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDE8E1),
    onPrimaryContainer = Color(0xFF06201B),
    secondaryContainer = Color(0xFFDDE5E2),
    onSecondaryContainer = Color(0xFF131D1A),
    background = Color(0xFFF8FAF9),
    surface = Color(0xFFF8FAF9),
    onSurface = Color(0xFF181C1B),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF93D3C4),
    onPrimary = Color(0xFF00382F),
    primaryContainer = Color(0xFF0B4F44),
    onPrimaryContainer = Color(0xFFCDE8E1),
    secondaryContainer = Color(0xFF34403C),
    onSecondaryContainer = Color(0xFFDDE5E2),
    background = Color(0xFF101413),
    surface = Color(0xFF101413),
    onSurface = Color(0xFFE0E3E1),
)

private val Type = Typography().let {
    it.copy(
        titleLarge = it.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = it.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun PocketTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Type, content = content)
}
