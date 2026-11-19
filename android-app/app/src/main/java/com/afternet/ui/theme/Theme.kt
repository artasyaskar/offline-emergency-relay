package com.afternet.ui.theme

import android.app.Activity
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

val LocalAfternetColors = staticCompositionLocalOf { LightAfternetSemanticColors }
val LocalReducedMotion = staticCompositionLocalOf { false }

val AfternetShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

private val LightColorScheme = lightColorScheme(
    primary = AfternetPalette.DeepTeal,
    onPrimary = Color.White,
    primaryContainer = AfternetPalette.SoftMintTintLight,
    onPrimaryContainer = Color(0xFF044A46),
    secondary = AfternetPalette.DeepNavy,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE5EE),
    onSecondaryContainer = AfternetPalette.DeepNavy,
    tertiary = AfternetPalette.SoftMint,
    onTertiary = AfternetPalette.DeepNavy,
    error = AfternetPalette.EmergencyRed,
    onError = Color.White,
    errorContainer = AfternetPalette.EmergencyRedLightContainer,
    onErrorContainer = Color(0xFF8F1D31),
    background = AfternetPalette.WarmWhite,
    onBackground = AfternetPalette.PrimaryText,
    surface = AfternetPalette.PureSurface,
    onSurface = AfternetPalette.PrimaryText,
    surfaceVariant = AfternetPalette.WarmRecessed,
    onSurfaceVariant = AfternetPalette.SecondaryText,
    outline = AfternetPalette.LightBorder,
    outlineVariant = Color(0xFFE3EAE8),
)

private val DarkColorScheme = darkColorScheme(
    primary = AfternetPalette.SoftMint,
    onPrimary = AfternetPalette.DeepNavy,
    primaryContainer = AfternetPalette.SoftMintTintDark,
    onPrimaryContainer = Color(0xFFAEEDE2),
    secondary = AfternetPalette.DeepTeal,
    onSecondary = Color.White,
    secondaryContainer = AfternetPalette.DeepNavyHigh,
    onSecondaryContainer = AfternetPalette.DarkPrimaryText,
    tertiary = Color(0xFF9DE6DA),
    onTertiary = AfternetPalette.DeepNavy,
    error = Color(0xFFF06A7E),
    onError = Color(0xFF3E0A13),
    errorContainer = AfternetPalette.EmergencyRedDarkContainer,
    onErrorContainer = Color(0xFFFFC1CA),
    background = AfternetPalette.DeepNavy,
    onBackground = AfternetPalette.DarkPrimaryText,
    surface = AfternetPalette.DeepNavyElevated,
    onSurface = AfternetPalette.DarkPrimaryText,
    surfaceVariant = AfternetPalette.DeepNavyHigh,
    onSurfaceVariant = AfternetPalette.DarkSecondaryText,
    outline = AfternetPalette.DeepNavyBorder,
    outlineVariant = Color(0xFF1D3248),
)

object AfternetTheme {
    val colors: AfternetSemanticColors
        @Composable
        @ReadOnlyComposable
        get() = LocalAfternetColors.current

    val reducedMotion: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalReducedMotion.current
}

@Composable
fun AFTERNETTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    reducedMotionOverride: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val reducedMotion = reducedMotionOverride ?: remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }

    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val semanticColors = if (darkTheme) DarkAfternetSemanticColors else LightAfternetSemanticColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            @Suppress("DEPRECATION")
            window.statusBarColor = semanticColors.surfaceCanvas.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = semanticColors.surfaceRaised.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(
        LocalAfternetColors provides semanticColors,
        LocalReducedMotion provides reducedMotion,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AfternetTypography,
            shapes = AfternetShapes,
            content = content,
        )
    }
}
