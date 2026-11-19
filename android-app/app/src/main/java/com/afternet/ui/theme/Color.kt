package com.afternet.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** Official AFTERNET brand palette tokens. */
object AfternetPalette {
    val DeepNavy = Color(0xFF0D1B2A)
    val DeepNavyElevated = Color(0xFF13263A)
    val DeepNavyHigh = Color(0xFF1B334D)
    val DeepNavyRecessed = Color(0xFF091420)
    val DeepNavyBorder = Color(0xFF26405B)
    val DeepNavyRim = Color(0xFF335475)

    val DeepTeal = Color(0xFF087F78)
    val DeepTealDark = Color(0xFF06645E)
    val SoftMint = Color(0xFF74D3C3)
    val SoftMintTintLight = Color(0xFFE2F5F1)
    val SoftMintTintDark = Color(0xFF103838)

    val WarmWhite = Color(0xFFF4F6F5)
    val PureSurface = Color(0xFFFFFFFF)
    val WarmRecessed = Color(0xFFE9EEEC)
    val LightBorder = Color(0xFFD5DFDD)

    val PrimaryText = Color(0xFF172536)
    val SecondaryText = Color(0xFF526275) // Tuned slightly deeper than #667587 for >= 5.5:1 WCAG AA contrast on Warm White
    val MutedText = Color(0xFF667587)

    val DarkPrimaryText = Color(0xFFEDF3F2)
    val DarkSecondaryText = Color(0xFFA2B5C7)

    /** Reserved strictly for emergency SOS actions and genuinely critical/error states. */
    val EmergencyRed = Color(0xFFD9485F)
    val EmergencyRedDeep = Color(0xFFB52E44)
    val EmergencyRedLightContainer = Color(0xFFFCE8EC)
    val EmergencyRedDarkContainer = Color(0xFF471A24)

    val WarningAmber = Color(0xFFD99A32)
    val WarningAmberTextLight = Color(0xFF7E5207)
    val WarningAmberLightContainer = Color(0xFFFCF3E0)
    val WarningAmberDarkContainer = Color(0xFF3D2E12)

    val SuccessGreen = Color(0xFF15805B)
    val SuccessMintDark = Color(0xFF5ED4A8)
    val SuccessLightContainer = Color(0xFFE3F5EE)
    val SuccessDarkContainer = Color(0xFF10392B)

    val InfoSlate = Color(0xFF2B6CB0)
    val InfoLightDark = Color(0xFF7CC0FA)
    val InfoLightContainer = Color(0xFFE6F1FC)
    val InfoDarkContainer = Color(0xFF16314D)
}

@Immutable
data class SemanticTone(
    val accent: Color,
    val container: Color,
    val onContainer: Color,
    val border: Color,
)

@Immutable
data class AfternetSemanticColors(
    val isDark: Boolean,
    val surfaceCanvas: Color,
    val surfaceRaised: Color,
    val surfaceHigh: Color,
    val surfaceRecessed: Color,
    val surfaceBorder: Color,
    val surfaceTopHighlight: Color,
    val heroStart: Color,
    val heroEnd: Color,
    val heroOnSurface: Color,
    val heroSecondary: Color,
    val heroAccent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val success: SemanticTone,
    val warning: SemanticTone,
    val critical: SemanticTone,
    val info: SemanticTone,
    val disabled: SemanticTone,
    val unavailable: SemanticTone,
    val neutral: SemanticTone,
)

val LightAfternetSemanticColors = AfternetSemanticColors(
    isDark = false,
    surfaceCanvas = AfternetPalette.WarmWhite,
    surfaceRaised = AfternetPalette.PureSurface,
    surfaceHigh = Color(0xFFFAFDFC),
    surfaceRecessed = AfternetPalette.WarmRecessed,
    surfaceBorder = AfternetPalette.LightBorder,
    surfaceTopHighlight = Color(0xFFFFFFFF),
    heroStart = AfternetPalette.DeepNavy,
    heroEnd = Color(0xFF132D42),
    heroOnSurface = AfternetPalette.DarkPrimaryText,
    heroSecondary = Color(0xFFB5C7D8),
    heroAccent = AfternetPalette.SoftMint,
    textPrimary = AfternetPalette.PrimaryText,
    textSecondary = AfternetPalette.SecondaryText,
    success = SemanticTone(
        accent = AfternetPalette.SuccessGreen,
        container = AfternetPalette.SuccessLightContainer,
        onContainer = Color(0xFF0D573D),
        border = Color(0xFFB3E0CE),
    ),
    warning = SemanticTone(
        accent = AfternetPalette.WarningAmber,
        container = AfternetPalette.WarningAmberLightContainer,
        onContainer = AfternetPalette.WarningAmberTextLight,
        border = Color(0xFFEFD49E),
    ),
    critical = SemanticTone(
        accent = AfternetPalette.EmergencyRed,
        container = AfternetPalette.EmergencyRedLightContainer,
        onContainer = Color(0xFF8F1D31),
        border = Color(0xFFF2B8C2),
    ),
    info = SemanticTone(
        accent = AfternetPalette.DeepTeal,
        container = AfternetPalette.SoftMintTintLight,
        onContainer = Color(0xFF055450),
        border = Color(0xFFB1DFD8),
    ),
    disabled = SemanticTone(
        accent = Color(0xFF94A3B3),
        container = Color(0xFFEBEEF0),
        onContainer = Color(0xFF6B7987),
        border = Color(0xFFDCE2E6),
    ),
    unavailable = SemanticTone(
        accent = Color(0xFF667587),
        container = Color(0xFFEAEFF2),
        onContainer = Color(0xFF3E4E60),
        border = Color(0xFFCFD8DF),
    ),
    neutral = SemanticTone(
        accent = Color(0xFF526275),
        container = Color(0xFFEDF1F2),
        onContainer = Color(0xFF28384A),
        border = Color(0xFFD5DFDD),
    ),
)

val DarkAfternetSemanticColors = AfternetSemanticColors(
    isDark = true,
    surfaceCanvas = AfternetPalette.DeepNavy,
    surfaceRaised = AfternetPalette.DeepNavyElevated,
    surfaceHigh = AfternetPalette.DeepNavyHigh,
    surfaceRecessed = AfternetPalette.DeepNavyRecessed,
    surfaceBorder = AfternetPalette.DeepNavyBorder,
    surfaceTopHighlight = AfternetPalette.DeepNavyRim,
    heroStart = Color(0xFF0A1624),
    heroEnd = Color(0xFF133044),
    heroOnSurface = AfternetPalette.DarkPrimaryText,
    heroSecondary = AfternetPalette.DarkSecondaryText,
    heroAccent = AfternetPalette.SoftMint,
    textPrimary = AfternetPalette.DarkPrimaryText,
    textSecondary = AfternetPalette.DarkSecondaryText,
    success = SemanticTone(
        accent = AfternetPalette.SuccessMintDark,
        container = AfternetPalette.SuccessDarkContainer,
        onContainer = Color(0xFF9CEBD0),
        border = Color(0xFF22634B),
    ),
    warning = SemanticTone(
        accent = Color(0xFFF0B856),
        container = AfternetPalette.WarningAmberDarkContainer,
        onContainer = Color(0xFFFBD99A),
        border = Color(0xFF6B4E1B),
    ),
    critical = SemanticTone(
        accent = Color(0xFFF06A7E),
        container = AfternetPalette.EmergencyRedDarkContainer,
        onContainer = Color(0xFFFFC1CA),
        border = Color(0xFF7E2B3B),
    ),
    info = SemanticTone(
        accent = AfternetPalette.SoftMint,
        container = AfternetPalette.SoftMintTintDark,
        onContainer = Color(0xFFAEEDE2),
        border = Color(0xFF1E5D5B),
    ),
    disabled = SemanticTone(
        accent = Color(0xFF5E7185),
        container = Color(0xFF152231),
        onContainer = Color(0xFF7B8FA3),
        border = Color(0xFF223447),
    ),
    unavailable = SemanticTone(
        accent = Color(0xFF8DA0B5),
        container = Color(0xFF172739),
        onContainer = Color(0xFFBAC9D9),
        border = Color(0xFF2B4159),
    ),
    neutral = SemanticTone(
        accent = Color(0xFF95AAC0),
        container = Color(0xFF182C41),
        onContainer = Color(0xFFD2E0EE),
        border = Color(0xFF2A425C),
    ),
)
