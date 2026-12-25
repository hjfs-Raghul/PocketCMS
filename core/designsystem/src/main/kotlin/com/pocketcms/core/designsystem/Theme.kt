package com.pocketcms.core.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/* Colours follow the launcher icon: indigo, teal and coral. */
private val Light = lightColorScheme(
    primary = Color(0xFF4355D6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDFE3FF),
    onPrimaryContainer = Color(0xFF0E1A66),
    secondary = Color(0xFF0F7F74),
    secondaryContainer = Color(0xFFCDF3EE),
    onSecondaryContainer = Color(0xFF00322D),
    tertiary = Color(0xFFC23B43),
    tertiaryContainer = Color(0xFFFFDAD9),
    onTertiaryContainer = Color(0xFF410008),
    background = Color(0xFFF6F7FD),
    onBackground = Color(0xFF191B24),
    surface = Color(0xFFF6F7FD),
    onSurface = Color(0xFF191B24),
    surfaceVariant = Color(0xFFE4E6F2),
    onSurfaceVariant = Color(0xFF494C5C),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFEDEFFA),
    surfaceContainerHigh = Color(0xFFE7E9F6),
    surfaceContainerHighest = Color(0xFFE1E3F1),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFBCC3FF),
    onPrimary = Color(0xFF12208A),
    primaryContainer = Color(0xFF2A3BBD),
    onPrimaryContainer = Color(0xFFDFE3FF),
    secondary = Color(0xFF7FD8CC),
    secondaryContainer = Color(0xFF005048),
    onSecondaryContainer = Color(0xFFCDF3EE),
    tertiary = Color(0xFFFFB3B1),
    tertiaryContainer = Color(0xFF8C1D2A),
    onTertiaryContainer = Color(0xFFFFDAD9),
    background = Color(0xFF11131B),
    onBackground = Color(0xFFE3E4F0),
    surface = Color(0xFF11131B),
    onSurface = Color(0xFFE3E4F0),
    surfaceVariant = Color(0xFF454859),
    onSurfaceVariant = Color(0xFFC5C7D8),
    surfaceContainerLowest = Color(0xFF0C0E15),
    surfaceContainerLow = Color(0xFF191C26),
    surfaceContainer = Color(0xFF1D202B),
    surfaceContainerHigh = Color(0xFF282A36),
    surfaceContainerHighest = Color(0xFF333541),
)

private val Type = Typography().let {
    it.copy(
        headlineSmall = it.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = it.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = it.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

private val Rounded = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
)

@Composable
fun PocketTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Type, shapes = Rounded, content = content)
}
