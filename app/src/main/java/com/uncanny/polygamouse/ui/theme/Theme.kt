package com.uncanny.polygamouse.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import com.uncanny.polygamouse.domain.model.AppThemeMode

// Rich hardware-inspired precision palette with guaranteed WCAG AA contrast across dark & light
private val PolyDarkColorScheme = darkColorScheme(
    primary = Color(0xFFAFC4FF),
    onPrimary = Color(0xFF002469),
    primaryContainer = Color(0xFF1F42AD),
    onPrimaryContainer = Color(0xFFE6EBFF),
    secondary = Color(0xFFC8CEE8),
    onSecondary = Color(0xFF232B42),
    secondaryContainer = Color(0xFF39425B),
    onSecondaryContainer = Color(0xFFE7EBFF),
    tertiary = Color(0xFF6FE0D0),
    onTertiary = Color(0xFF003831),
    tertiaryContainer = Color(0xFF00574D),
    onTertiaryContainer = Color(0xFFA6F8EB),
    background = Color(0xFF0E1117),
    onBackground = Color(0xFFEDF0F7),
    surface = Color(0xFF0E1117),
    onSurface = Color(0xFFEDF0F7),
    surfaceVariant = Color(0xFF1F2430),
    onSurfaceVariant = Color(0xFFCDD3E2),
    surfaceContainerLowest = Color(0xFF090B10),
    surfaceContainerLow = Color(0xFF151922),
    surfaceContainer = Color(0xFF1C212C),
    surfaceContainerHigh = Color(0xFF262C3A),
    surfaceContainerHighest = Color(0xFF32394A),
    outline = Color(0xFF939BB0),
    outlineVariant = Color(0xFF40485C),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val PolyLightColorScheme = lightColorScheme(
    primary = Color(0xFF234BC2),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCE4FF),
    onPrimaryContainer = Color(0xFF00184D),
    secondary = Color(0xFF4A5572),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE0E6F8),
    onSecondaryContainer = Color(0xFF111A30),
    tertiary = Color(0xFF006B60),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFF9EF5E7),
    onTertiaryContainer = Color(0xFF00201C),
    background = Color(0xFFF4F6FC),
    onBackground = Color(0xFF121620),
    surface = Color(0xFFF4F6FC),
    onSurface = Color(0xFF121620),
    surfaceVariant = Color(0xFFDDE3F2),
    onSurfaceVariant = Color(0xFF3B4355),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFECEFF8),
    surfaceContainer = Color(0xFFE5E9F5),
    surfaceContainerHigh = Color(0xFFDCE2F0),
    surfaceContainerHighest = Color(0xFFD2D9EA),
    outline = Color(0xFF697186),
    outlineVariant = Color(0xFFB9C0D2),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002)
)

private val PolygamouseShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp)
)

private val PolygamouseTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.6).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 23.sp,
        lineHeight = 29.sp,
        letterSpacing = (-0.25).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.05.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.5.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.35.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.3.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp
    )
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PolygamouseTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        AppThemeMode.SYSTEM -> darkTheme
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val baseScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        useDark -> PolyDarkColorScheme
        else -> PolyLightColorScheme
    }
    // Gently lift onSurfaceVariant toward onSurface so muted dynamic wallpaper palettes stay WCAG AA crisp
    val boostedOnSurfaceVariant = androidx.compose.ui.graphics.lerp(
        baseScheme.onSurfaceVariant,
        baseScheme.onSurface,
        0.24f
    )
    val colorScheme = baseScheme.copy(
        onSurfaceVariant = boostedOnSurfaceVariant
    )

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        shapes = PolygamouseShapes,
        typography = PolygamouseTypography,
        content = content
    )
}
