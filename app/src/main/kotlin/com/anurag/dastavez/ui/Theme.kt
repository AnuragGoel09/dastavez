package com.anurag.dastavez.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.Receipt
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.TwoWheeler
import androidx.compose.material.icons.outlined.Work
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.anurag.dastavez.core.classify.Categories

private val light = lightColorScheme(
    primary = Color(0xFF17594A), onPrimary = Color.White,
    primaryContainer = Color(0xFFD3EBE2), onPrimaryContainer = Color(0xFF07372C),
    secondaryContainer = Color(0xFFD3EBE2), onSecondaryContainer = Color(0xFF07372C),
    background = Color(0xFFF4F6F4), onBackground = Color(0xFF17201D),
    surface = Color(0xFFF4F6F4), onSurface = Color(0xFF17201D),
    surfaceVariant = Color(0xFFE3E9E5), onSurfaceVariant = Color(0xFF52605A),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFEBEFEC),
    surfaceContainerHighest = Color(0xFFE3E9E5),
    outline = Color(0xFF84918B), outlineVariant = Color(0xFFD5DDD8),
    error = Color(0xFFB3261E), errorContainer = Color(0xFFFBE3E0), onErrorContainer = Color(0xFF6E1510),
)

private val dark = darkColorScheme(
    primary = Color(0xFF8FD3BE), onPrimary = Color(0xFF00382B),
    primaryContainer = Color(0xFF1D4A3D), onPrimaryContainer = Color(0xFFC5EDDF),
    secondaryContainer = Color(0xFF1D4A3D), onSecondaryContainer = Color(0xFFC5EDDF),
    background = Color(0xFF0F1412), onBackground = Color(0xFFE2E8E4),
    surface = Color(0xFF0F1412), onSurface = Color(0xFFE2E8E4),
    surfaceVariant = Color(0xFF2A332F), onSurfaceVariant = Color(0xFFA9B6B0),
    surfaceContainerLowest = Color(0xFF0B0F0D), surfaceContainerLow = Color(0xFF1A211E),
    surfaceContainer = Color(0xFF1A211E), surfaceContainerHigh = Color(0xFF242C29),
    surfaceContainerHighest = Color(0xFF2E3733),
    outline = Color(0xFF7C8984), outlineVariant = Color(0xFF333D39),
    error = Color(0xFFFFB4AB), errorContainer = Color(0xFF5C1A15), onErrorContainer = Color(0xFFFFDAD5),
)

private val type = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun DastavezTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (isSystemInDarkTheme()) dark else light,
    typography = type,
    shapes = Shapes(
        small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp),
    ),
    content = content,
)

data class CategoryStyle(val icon: ImageVector, val color: Color)

/** Categories made by the user or AI get a folder icon. */
fun categoryStyle(category: String): CategoryStyle = when (category) {
    Categories.BIKE -> CategoryStyle(Icons.Outlined.TwoWheeler, Color(0xFFD9762B))
    Categories.CAR -> CategoryStyle(Icons.Outlined.DirectionsCar, Color(0xFF3B7DD8))
    Categories.HOUSE -> CategoryStyle(Icons.Outlined.Home, Color(0xFF8A63D2))
    Categories.EDUCATION -> CategoryStyle(Icons.Outlined.School, Color(0xFF2C9C8F))
    Categories.IDENTITY -> CategoryStyle(Icons.Outlined.Badge, Color(0xFFC94F6D))
    Categories.WORK -> CategoryStyle(Icons.Outlined.Work, Color(0xFF9A7230))
    Categories.FINANCE -> CategoryStyle(Icons.Outlined.AccountBalance, Color(0xFF4A8B3C))
    Categories.BILLS -> CategoryStyle(Icons.Outlined.Receipt, Color(0xFF6A7BA2))
    Categories.HEALTH -> CategoryStyle(Icons.Outlined.LocalHospital, Color(0xFFD25548))
    Categories.TRAVEL -> CategoryStyle(Icons.Outlined.Flight, Color(0xFF3699BE))
    else -> CategoryStyle(Icons.Outlined.Folder, Color(0xFF7B8A83))
}
