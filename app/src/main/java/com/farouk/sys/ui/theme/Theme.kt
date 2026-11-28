package com.farouk.sys.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val DarkColors = darkColorScheme(
    primary = VaultTeal,
    onPrimary = Color(0xFF00201A),
    primaryContainer = Color(0xFF063A32),
    onPrimaryContainer = Color(0xFFA7F3D0),
    secondary = VaultCyan,
    onSecondary = Color(0xFF00202E),
    secondaryContainer = Color(0xFF0C2D42),
    onSecondaryContainer = Color(0xFFBAE6FD),
    background = VaultObsidian,
    onBackground = Color(0xFFE8EEF6),
    surface = VaultSurfaceDark,
    onSurface = Color(0xFFE8EEF6),
    surfaceVariant = VaultSurfaceElevated,
    onSurfaceVariant = Color(0xFF9FB0C7),
    outline = VaultBorderDark,
    error = StatusCrimson
)

private val LightColors = lightColorScheme(
    primary = VaultTealDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF002B24),
    secondary = Color(0xFF0284C7),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0F2FE),
    onSecondaryContainer = Color(0xFF082F49),
    background = VaultLightBg,
    onBackground = Color(0xFF0F172A),
    surface = VaultLightSurface,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = VaultLightElevated,
    onSurfaceVariant = Color(0xFF475569),
    outline = VaultLightBorder,
    error = StatusCrimson
)

private val Backup6Shapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun Backup6Theme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val scheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = scheme,
        typography = Backup6Typography,
        shapes = Backup6Shapes,
        content = content
    )
}
