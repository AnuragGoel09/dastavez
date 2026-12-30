package com.anurag.dastavez.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.Receipt
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.TwoWheeler
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Work
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.anurag.dastavez.R
import com.anurag.dastavez.core.classify.Categories
import com.anurag.dastavez.core.classify.DocumentKinds
import com.anurag.dastavez.data.ThemeChoice

val Ink = Color(0xFF131A2A)
val Navy = Color(0xFF14204A)
val NavyLight = Color(0xFF2B4594)
val Signal = Color(0xFFFFB020)
val Ready = Color(0xFF22B07D)
val PlateBlue = Color(0xFF2A55D9)

private val light = lightColorScheme(
    primary = PlateBlue, onPrimary = Color.White,
    primaryContainer = Color(0xFFE6EEFF), onPrimaryContainer = Color(0xFF1C3DA8),
    secondaryContainer = Color(0xFFE6EEFF), onSecondaryContainer = PlateBlue,
    tertiary = Color(0xFF0D7A5F), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE0F5EE), onTertiaryContainer = Ink,
    background = Color(0xFFF6F7FA), onBackground = Ink,
    surface = Color(0xFFF6F7FA), onSurface = Ink,
    surfaceVariant = Color(0xFFEEF1F7), onSurfaceVariant = Color(0xFF5B6579),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color.White, surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFEEF1F7),
    outline = Color(0xFF8A94A8), outlineVariant = Color(0xFFE4E8F0),
    error = Color(0xFFB3261E), errorContainer = Color(0xFFFDE8E6), onErrorContainer = Color(0xFF6E1510),
)

private val dark = darkColorScheme(
    primary = Color(0xFF9DB5FF), onPrimary = Color(0xFF0B1A55),
    primaryContainer = Color(0xFF22325F), onPrimaryContainer = Color(0xFFDDE6FF),
    secondaryContainer = Color(0xFF22325F), onSecondaryContainer = Color(0xFFDDE6FF),
    tertiary = Color(0xFF5CC9A7), onTertiary = Color(0xFF00382A),
    tertiaryContainer = Color(0xFF163D32), onTertiaryContainer = Color(0xFFDFF5EE),
    background = Color(0xFF0D111A), onBackground = Color(0xFFE7EAF1),
    surface = Color(0xFF0D111A), onSurface = Color(0xFFE7EAF1),
    surfaceVariant = Color(0xFF262D3B), onSurfaceVariant = Color(0xFFA7B0C2),
    surfaceContainerLowest = Color(0xFF090C13), surfaceContainerLow = Color(0xFF181E2A),
    surfaceContainer = Color(0xFF181E2A), surfaceContainerHigh = Color(0xFF202735),
    surfaceContainerHighest = Color(0xFF2A3242),
    outline = Color(0xFF7A859A), outlineVariant = Color(0xFF2B3343),
    error = Color(0xFFFFB4AB), errorContainer = Color(0xFF5C1A15), onErrorContainer = Color(0xFFFFDAD5),
)

private val inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal), Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold), Font(R.font.inter_bold, FontWeight.Bold),
)

private fun text(size: Int, line: Int, weight: FontWeight, spacing: Double = 0.0) =
    TextStyle(fontFamily = inter, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = spacing.sp)

private val type = Typography(
    headlineMedium = text(24, 30, FontWeight.Bold, -0.4),
    headlineSmall = text(20, 26, FontWeight.Bold, -0.3),
    titleLarge = text(18, 24, FontWeight.SemiBold, -0.2),
    titleMedium = text(15, 21, FontWeight.SemiBold),
    titleSmall = text(14, 20, FontWeight.SemiBold),
    bodyLarge = text(15, 22, FontWeight.Normal),
    bodyMedium = text(14, 20, FontWeight.Normal),
    bodySmall = text(13, 18, FontWeight.Normal),
    labelLarge = text(14, 20, FontWeight.SemiBold),
    labelMedium = text(12, 16, FontWeight.Medium),
    labelSmall = text(11, 14, FontWeight.Medium),
)

/** Whether the app is dark right now, which can differ from the phone's own setting. */
val LocalDark = staticCompositionLocalOf { false }

@Composable
fun DastavezTheme(choice: ThemeChoice, content: @Composable () -> Unit) {
    val isDark = when (choice) {
        ThemeChoice.SYSTEM -> isSystemInDarkTheme()
        ThemeChoice.LIGHT -> false
        ThemeChoice.DARK -> true
    }
    val view = LocalView.current
    // Not a LaunchedEffect: that would run after the dark screens inside set their own icons.
    DisposableEffect(view, isDark) {
        // The clock and battery icons must stay readable on the app's own background.
        (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }?.run {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }
        onDispose { }
    }
    CompositionLocalProvider(LocalDark provides isDark) { ThemeColors(isDark, content) }
}

@Composable
private fun ThemeColors(isDark: Boolean, content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (isDark) dark else light,
    typography = type,
    shapes = Shapes(
        small = RoundedCornerShape(14.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp),
    ),
    content = content,
)

data class CategoryStyle(val icon: ImageVector, val color: Color)

/** Categories made by the user or AI get a folder icon. */
fun categoryStyle(category: String): CategoryStyle = when (category) {
    Categories.BIKE -> CategoryStyle(Icons.Outlined.TwoWheeler, Color(0xFFC65A11))
    Categories.CAR -> CategoryStyle(Icons.Outlined.DirectionsCar, Color(0xFF2A55D9))
    Categories.HOUSE -> CategoryStyle(Icons.Outlined.Home, Color(0xFF7444CF))
    Categories.EDUCATION -> CategoryStyle(Icons.Outlined.School, Color(0xFF0D7A5F))
    Categories.IDENTITY -> CategoryStyle(Icons.Outlined.Badge, Color(0xFFBF3059))
    Categories.WORK -> CategoryStyle(Icons.Outlined.Work, Color(0xFF8D6500))
    Categories.FINANCE -> CategoryStyle(Icons.Outlined.AccountBalance, Color(0xFF0B7285))
    Categories.BILLS -> CategoryStyle(Icons.Outlined.Receipt, Color(0xFF4B5870))
    Categories.HEALTH -> CategoryStyle(Icons.Outlined.LocalHospital, Color(0xFFC2413A))
    Categories.TRAVEL -> CategoryStyle(Icons.Outlined.Flight, Color(0xFF1F7FB0))
    else -> CategoryStyle(Icons.Outlined.Folder, Color(0xFF7B8A83))
}

/** The icon for a document type, used where a preview would be too small. */
fun typeIcon(type: String): ImageVector = when (type) {
    DocumentKinds.LICENCE, DocumentKinds.AADHAAR, DocumentKinds.PAN, DocumentKinds.VOTER, "DL", "ID proof" -> Icons.Outlined.Badge
    DocumentKinds.INSURANCE, "Health Insurance" -> Icons.Outlined.VerifiedUser
    DocumentKinds.PUC -> Icons.Outlined.Air
    DocumentKinds.PASSPORT -> Icons.Outlined.Flight
    DocumentKinds.CLASS_10, DocumentKinds.CLASS_12, DocumentKinds.MARKSHEET, DocumentKinds.DEGREE -> Icons.Outlined.School
    DocumentKinds.RESUME, DocumentKinds.EXPERIENCE, DocumentKinds.OFFER -> Icons.Outlined.Work
    DocumentKinds.RENT_AGREEMENT -> Icons.Outlined.Home
    else -> Icons.Outlined.Description
}
