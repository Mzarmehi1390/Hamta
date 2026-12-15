package com.roman.zemzeme.ui.theme

import android.app.Activity
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

// ============================================================================
// ACCESSIBILITY - REDUCED MOTION SUPPORT
// ============================================================================

/**
 * Composition local that provides whether reduced motion is preferred.
 * Check system accessibility settings and animator duration scale.
 * When true, animations should be minimized or disabled.
 */
val LocalReducedMotion = staticCompositionLocalOf { false }

/**
 * Composition local that provides whether the app is in dark theme.
 */
val LocalIsDarkTheme = staticCompositionLocalOf { true }

// ============================================================================
// HAMTA - MINIMAL CLAYMORPHISM COLOR SYSTEM
// ============================================================================

// Primary: soft indigo - connectivity and primary actions
val HamtaIndigo = Color(0xFF5A6ACF)
val HamtaIndigoDark = Color(0xFF4654B5)
val HamtaIndigoLight = Color(0xFF9DA8FF)

// Secondary: warm clay / terracotta - accents and highlights
val HamtaClay = Color(0xFFD9866B)
val HamtaClayDark = Color(0xFFB86B52)
val HamtaClayLight = Color(0xFFF0AC93)

// Tertiary: deep sage - success and secure states
val HamtaSage = Color(0xFF4E9E8F)
val HamtaSageDark = Color(0xFF377A6E)
val HamtaSageLight = Color(0xFF7FCDBB)

// Warning / error
val SolarOrange = Color(0xFFD89A3C)
val SolarOrangeDark = Color(0xFFB87C24)
val SignalRed = Color(0xFFD9534F)
val SignalRedDark = Color(0xFFB63A37)
val SignalRedDarkTheme = Color(0xFFFF7A70)

// Light neutrals - warm stone
val ClayBackgroundLight = Color(0xFFF3F0EA)
val ClaySurfaceLight = Color(0xFFF8F5F0)
val ClaySurfaceVariantLight = Color(0xFFEAE4DB)
val ClayElevatedLight = Color(0xFFFFFDF9)
val ClayBorderLight = Color(0xFFDDD5C9)
val ClayInk = Color(0xFF24262D)
val ClayTextSecondaryLight = Color(0xFF6B6E7A)
val ClayTextTertiaryLight = Color(0xFF9A9CA6)
val ClayHighlightLight = Color(0xFFFFFFFF)
val ClayShadowLight = Color(0xFFB8AFA1)

// Dark neutrals - soft charcoal
val ClayBackgroundDark = Color(0xFF15171C)
val ClaySurfaceDark = Color(0xFF1D2027)
val ClaySurfaceVariantDark = Color(0xFF262A33)
val ClayElevatedDark = Color(0xFF232730)
val ClayBorderDark = Color(0xFF303541)
val ClayMoonlight = Color(0xFFECE9E4)
val ClayTextSecondaryDark = Color(0xFFA7AAB5)
val ClayTextTertiaryDark = Color(0xFF6F7380)
val ClayHighlightDark = Color(0xFF343A46)
val ClayShadowDark = Color(0xFF000000)

// Message bubbles
val SentBubbleDark = Color(0xFF2A3350)
val ReceivedBubbleDark = Color(0xFF232730)
val SentBubbleLight = Color(0xFFE1E5FB)
val ReceivedBubbleLight = Color(0xFFFBF8F3)

// Backwards-compatible aliases used across existing screens
val ElectricCyan = HamtaIndigo
val ElectricCyanDark = HamtaIndigoDark
val ElectricCyanLight = HamtaIndigoLight
val NeonPurple = HamtaClay
val NeonPurpleDark = HamtaClayDark
val NeonPurpleLight = HamtaClayLight
val MatrixGreen = HamtaSage
val MatrixGreenDark = HamtaSageDark
val MatrixGreenLight = HamtaSageLight
val DeepSpace = ClayBackgroundDark
val SpaceGray = ClaySurfaceDark
val CosmicGray = ClaySurfaceVariantDark
val NebulaMist = ClayBorderDark
val StardustGray = ClayTextSecondaryDark
val MoonlightWhite = ClayMoonlight
val TextTertiary = ClayTextTertiaryDark
val CloudWhite = ClayBackgroundLight
val SilverMist = ClaySurfaceVariantLight
val FogGray = ClayBorderLight
val AsphaltGray = ClayTextSecondaryLight
val InkBlack = ClayInk
val TextTertiaryLight = ClayTextTertiaryLight
val SemanticSuccess = HamtaSage
val SemanticLink = Color(0xFF4666C9)

// ============================================================================
// EXTENDED COLOR PALETTE FOR UI COMPONENTS
// ============================================================================

data class ExtendedColors(
    val electricCyan: Color,
    val electricCyanVariant: Color,
    val neonPurple: Color,
    val matrixGreen: Color,
    val solarOrange: Color,
    val signalRed: Color,
    val sentBubble: Color,
    val receivedBubble: Color,
    val surfaceElevated: Color,
    val borderSubtle: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val glowColor: Color,
    val success: Color,
    val link: Color,
    val contactGreen: Color,
    val clayHighlight: Color,
    val clayShadow: Color
)

val DarkExtendedColors = ExtendedColors(
    electricCyan = HamtaIndigoLight,
    electricCyanVariant = HamtaIndigo,
    neonPurple = HamtaClayLight,
    matrixGreen = HamtaSageLight,
    solarOrange = Color(0xFFF2BB6B),
    signalRed = SignalRedDarkTheme,
    sentBubble = SentBubbleDark,
    receivedBubble = ReceivedBubbleDark,
    surfaceElevated = ClayElevatedDark,
    borderSubtle = ClayBorderDark,
    textSecondary = ClayTextSecondaryDark,
    textTertiary = ClayTextTertiaryDark,
    glowColor = HamtaIndigoLight.copy(alpha = 0.25f),
    success = HamtaSageLight,
    link = Color(0xFF8FA7FF),
    contactGreen = Color(0xFF7BD0A8),
    clayHighlight = ClayHighlightDark,
    clayShadow = ClayShadowDark
)

val LightExtendedColors = ExtendedColors(
    electricCyan = HamtaIndigo,
    electricCyanVariant = HamtaIndigoDark,
    neonPurple = HamtaClayDark,
    matrixGreen = HamtaSageDark,
    solarOrange = SolarOrangeDark,
    signalRed = SignalRedDark,
    sentBubble = SentBubbleLight,
    receivedBubble = ReceivedBubbleLight,
    surfaceElevated = ClayElevatedLight,
    borderSubtle = ClayBorderLight,
    textSecondary = ClayTextSecondaryLight,
    textTertiary = ClayTextTertiaryLight,
    glowColor = HamtaIndigo.copy(alpha = 0.16f),
    success = HamtaSageDark,
    link = SemanticLink,
    contactGreen = Color(0xFF2F8F6B),
    clayHighlight = ClayHighlightLight,
    clayShadow = ClayShadowLight
)

val LocalExtendedColors = staticCompositionLocalOf { DarkExtendedColors }

// ============================================================================
// MATERIAL 3 COLOR SCHEMES
// ============================================================================

private val DarkColorScheme = darkColorScheme(
    primary = HamtaIndigoLight,
    onPrimary = Color(0xFF141A3A),
    primaryContainer = Color(0xFF2C355E),
    onPrimaryContainer = Color(0xFFDDE2FF),
    secondary = HamtaClayLight,
    onSecondary = Color(0xFF3A1C12),
    secondaryContainer = Color(0xFF4A2E24),
    onSecondaryContainer = Color(0xFFFFDBCC),
    tertiary = HamtaSageLight,
    onTertiary = Color(0xFF0F2E28),
    tertiaryContainer = Color(0xFF21443D),
    onTertiaryContainer = Color(0xFFCFF5EA),
    background = ClayBackgroundDark,
    onBackground = ClayMoonlight,
    surface = ClaySurfaceDark,
    onSurface = ClayMoonlight,
    surfaceVariant = ClaySurfaceVariantDark,
    onSurfaceVariant = ClayTextSecondaryDark,
    outline = ClayBorderDark,
    outlineVariant = Color(0xFF3A4050),
    error = SignalRedDarkTheme,
    onError = Color(0xFF3D0A08),
    errorContainer = Color(0xFF4A1F1C),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val LightColorScheme = lightColorScheme(
    primary = HamtaIndigo,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE2FB),
    onPrimaryContainer = Color(0xFF1A2255),
    secondary = HamtaClayDark,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF6DDD2),
    onSecondaryContainer = Color(0xFF3B1D13),
    tertiary = HamtaSageDark,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD2EBE4),
    onTertiaryContainer = Color(0xFF102F29),
    background = ClayBackgroundLight,
    onBackground = ClayInk,
    surface = ClaySurfaceLight,
    onSurface = ClayInk,
    surfaceVariant = ClaySurfaceVariantLight,
    onSurfaceVariant = ClayTextSecondaryLight,
    outline = ClayBorderLight,
    outlineVariant = Color(0xFFCFC6B8),
    error = SignalRedDark,
    onError = Color.White,
    errorContainer = Color(0xFFF8DAD8),
    onErrorContainer = Color(0xFF4A1210)
)

// ============================================================================
// GRADIENT DEFINITIONS
// ============================================================================

object ZemzemeGradients {
    val primaryGlow: Brush
        @Composable get() = Brush.radialGradient(
            colors = listOf(
                MaterialTheme.colorScheme.primary.copy(alpha = 0.30f),
                MaterialTheme.colorScheme.primary.copy(alpha = 0f)
            )
        )

    val accentGradient: Brush
        @Composable get() = Brush.horizontalGradient(
            colors = listOf(
                MaterialTheme.colorScheme.primary,
                MaterialTheme.colorScheme.secondary
            )
        )

    val sentMessageGradient: (Boolean) -> Brush = { isDark ->
        if (isDark) {
            Brush.verticalGradient(
                colors = listOf(ClayElevatedDark, SentBubbleDark)
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(Color(0xFFEDF0FD), SentBubbleLight)
            )
        }
    }
}

// ============================================================================
// SHAPE DEFINITIONS
// ============================================================================

object ZemzemeShapes {
    val MessageBubbleRadius = 22.dp
    val MessageBubbleRadiusSmall = 10.dp
    val CardRadius = 22.dp
    val ButtonRadius = 16.dp
    val InputRadius = 26.dp
    val ChipRadius = 18.dp
    val BottomSheetRadius = 30.dp
}

private val HamtaMaterialShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(ZemzemeShapes.ButtonRadius),
    large = RoundedCornerShape(ZemzemeShapes.CardRadius),
    extraLarge = RoundedCornerShape(ZemzemeShapes.BottomSheetRadius)
)

// ============================================================================
// ELEVATION & EFFECTS
// ============================================================================

object ZemzemeElevation {
    val None = 0.dp
    val Low = 2.dp
    val Medium = 4.dp
    val High = 8.dp
    val Floating = 14.dp
}

// ============================================================================
// MAIN THEME COMPOSABLE
// ============================================================================

@Composable
fun ZemzemeTheme(
    darkTheme: Boolean? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current

    // App-level override from ThemePreferenceManager
    val themePref by ThemePreferenceManager.themeFlow.collectAsState(initial = ThemePreference.System)

    val shouldUseDark = when (darkTheme) {
        true -> true
        false -> false
        null -> when (themePref) {
            ThemePreference.Dark -> true
            ThemePreference.Light -> false
            ThemePreference.System -> isSystemInDarkTheme()
        }
    }

    val colorScheme = if (shouldUseDark) DarkColorScheme else LightColorScheme
    val extendedColors = if (shouldUseDark) DarkExtendedColors else LightExtendedColors

    // Animate color transitions for smooth theme switching (300ms ease)
    val animatedColorScheme = colorScheme.copy(
        primary = animateColorAsState(colorScheme.primary, tween(300), label = "primary").value,
        background = animateColorAsState(colorScheme.background, tween(300), label = "background").value,
        surface = animateColorAsState(colorScheme.surface, tween(300), label = "surface").value,
        surfaceVariant = animateColorAsState(colorScheme.surfaceVariant, tween(300), label = "surfaceVariant").value,
        onSurface = animateColorAsState(colorScheme.onSurface, tween(300), label = "onSurface").value
    )

    val view = LocalView.current
    SideEffect {
        (view.context as? Activity)?.window?.let { window ->
            // Use WindowInsetsController for light/dark appearance
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !shouldUseDark
            insetsController.isAppearanceLightNavigationBars = !shouldUseDark

            // Disable navigation bar contrast enforcement
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }
        }
    }

    // Accessibility: Check for reduced motion preference
    val reduceMotion = remember(context) {
        try {
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            val accessibilityEnabled = am?.isEnabled == true
            val animatorDurationScale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
            animatorDurationScale == 0f || (accessibilityEnabled && (am?.isTouchExplorationEnabled == true))
        } catch (e: Exception) {
            false
        }
    }

    CompositionLocalProvider(
        LocalExtendedColors provides extendedColors,
        LocalReducedMotion provides reduceMotion,
        LocalIsDarkTheme provides shouldUseDark
    ) {
        MaterialTheme(
            colorScheme = animatedColorScheme,
            typography = Typography,
            shapes = HamtaMaterialShapes,
            content = content
        )
    }
}

// ============================================================================
// THEME EXTENSIONS
// ============================================================================

/**
 * Access extended colors from anywhere in the composition
 */
val MaterialTheme.extendedColors: ExtendedColors
    @Composable get() = LocalExtendedColors.current

/**
 * Check if currently in dark theme
 */
@Composable
fun isAppInDarkTheme(): Boolean = LocalIsDarkTheme.current

/**
 * Check if reduced motion is preferred by the user.
 * Use this to disable or reduce animations for accessibility.
 */
@Composable
fun isReducedMotionEnabled(): Boolean = LocalReducedMotion.current
