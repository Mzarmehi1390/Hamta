package com.roman.zemzeme.ui.theme

import android.app.Activity
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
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
// ACCESSIBILITY - REDUCED MOTION & SYSTEM ANIMATION SCALE
// ============================================================================

/**
 * Composition local that provides whether reduced motion is preferred.
 * When true, animations should be minimized or disabled.
 */
val LocalReducedMotion = staticCompositionLocalOf { false }

/**
 * Composition local that provides whether the app is in dark theme.
 */
val LocalIsDarkTheme = staticCompositionLocalOf { false }

/**
 * Multiplier taken from the Android developer setting "Animator duration
 * scale". Hand-written animations read it so the app moves at the same speed
 * as the rest of the system (0 = animations off).
 */
val LocalMotionScale = staticCompositionLocalOf { 1f }

/**
 * System-matched duration for a hand-written animation.
 * [baseMillis] is the duration at the default 1x scale.
 */
@Composable
fun motionMillis(baseMillis: Int): Int {
    val scaled = (baseMillis * LocalMotionScale.current).toInt()
    return if (scaled < 1) 0 else scaled
}

// ============================================================================
// HAMTA - TELEGRAM PALETTE
// ============================================================================

// Accent - Telegram blue (day) / Telegram violet (night)
val HamtaIndigo = Color(0xFF3390EC)
val HamtaIndigoDark = Color(0xFF2A7BC8)
val HamtaIndigoLight = Color(0xFF8774E1)

// Positive / online - Telegram online green
val HamtaClay = Color(0xFF4CAF50)
val HamtaClayDark = Color(0xFF3F9A45)
val HamtaClayLight = Color(0xFF63C76A)

// Tertiary - secondary blue tone from the Telegram palette
val HamtaSage = Color(0xFF2A7BC8)
val HamtaSageDark = Color(0xFF2069AE)
val HamtaSageLight = Color(0xFF64B5F6)

// Warning / error - Telegram red
val SolarOrange = Color(0xFFF5A623)
val SolarOrangeDark = Color(0xFFD98E0F)
val SignalRed = Color(0xFFDF3F40)
val SignalRedDark = Color(0xFFC93536)
val SignalRedDarkTheme = Color(0xFFFF6B6B)

// Light neutrals - Telegram "Day": pure white pages and cards with a soft
// gray secondary background and very light bevels
val ClayBackgroundLight = Color(0xFFFFFFFF)
val ClaySurfaceLight = Color(0xFFFFFFFF)
val ClaySurfaceVariantLight = Color(0xFFF5F5F5)
val ClayElevatedLight = Color(0xFFF8F8F8)
val ClayBorderLight = Color(0xFFE5E5E5)
val ClayInk = Color(0xFF222222)
val ClayTextSecondaryLight = Color(0xFF8A8A8E)
val ClayTextTertiaryLight = Color(0xFF999999)
val ClayHighlightLight = Color(0xFFFFFFFF)
val ClayShadowLight = Color(0xFFDADADA)

// Dark neutrals - Telegram "Night"
val ClayBackgroundDark = Color(0xFF212121)
val ClaySurfaceDark = Color(0xFF212121)
val ClaySurfaceVariantDark = Color(0xFF2C2C2C)
val ClayElevatedDark = Color(0xFF262626)
val ClayBorderDark = Color(0xFF333333)
val ClayMoonlight = Color(0xFFFFFFFF)
val ClayTextSecondaryDark = Color(0xFFAAAAAA)
val ClayTextTertiaryDark = Color(0xFF8A8A8E)
val ClayHighlightDark = Color(0xFF3A3A3A)
val ClayShadowDark = Color(0xFF000000)

// Message bubbles - Telegram
val SentBubbleDark = Color(0xFF2B5278)
val ReceivedBubbleDark = Color(0xFF212121)
val SentBubbleLight = Color(0xFFEEFFDE)
val ReceivedBubbleLight = Color(0xFFFFFFFF)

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
val SemanticSuccess = HamtaClay
val SemanticLink = Color(0xFF3390EC)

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
    electricCyanVariant = Color(0xFF9B8AEA),
    neonPurple = HamtaSageLight,
    matrixGreen = HamtaSageLight,
    solarOrange = SolarOrange,
    signalRed = SignalRedDarkTheme,
    sentBubble = SentBubbleDark,
    receivedBubble = ReceivedBubbleDark,
    surfaceElevated = ClayElevatedDark,
    borderSubtle = ClayBorderDark,
    textSecondary = ClayTextSecondaryDark,
    textTertiary = ClayTextTertiaryDark,
    glowColor = HamtaIndigoLight.copy(alpha = 0.26f),
    success = Color(0xFF4CAF50),
    link = HamtaIndigoLight,
    contactGreen = Color(0xFF4CAF50),
    clayHighlight = ClayHighlightDark,
    clayShadow = ClayShadowDark
)

val LightExtendedColors = ExtendedColors(
    electricCyan = HamtaIndigo,
    electricCyanVariant = HamtaIndigoDark,
    neonPurple = HamtaIndigoLight,
    matrixGreen = HamtaSageDark,
    solarOrange = SolarOrange,
    signalRed = SignalRedDark,
    sentBubble = SentBubbleLight,
    receivedBubble = ReceivedBubbleLight,
    surfaceElevated = ClayElevatedLight,
    borderSubtle = ClayBorderLight,
    textSecondary = ClayTextSecondaryLight,
    textTertiary = ClayTextTertiaryLight,
    glowColor = HamtaIndigo.copy(alpha = 0.16f),
    success = HamtaClay,
    link = SemanticLink,
    contactGreen = HamtaClay,
    clayHighlight = ClayHighlightLight,
    clayShadow = ClayShadowLight
)

val LocalExtendedColors = staticCompositionLocalOf { LightExtendedColors }

// ============================================================================
// MATERIAL 3 COLOR SCHEMES
// ============================================================================

private val DarkColorScheme = darkColorScheme(
    primary = HamtaIndigoLight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3B2E63),
    onPrimaryContainer = Color(0xFFE6DEFF),
    secondary = HamtaClay,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF23412A),
    onSecondaryContainer = Color(0xFFD6F5D8),
    tertiary = HamtaSageLight,
    onTertiary = Color(0xFF06283C),
    tertiaryContainer = Color(0xFF1E3A4F),
    onTertiaryContainer = Color(0xFFD3E9FA),
    background = ClayBackgroundDark,
    onBackground = ClayMoonlight,
    surface = ClaySurfaceDark,
    onSurface = ClayMoonlight,
    surfaceVariant = ClaySurfaceVariantDark,
    onSurfaceVariant = ClayTextSecondaryDark,
    outline = Color(0xFF3A3A3A),
    outlineVariant = Color(0xFF2E2E2E),
    error = SignalRedDarkTheme,
    onError = Color(0xFF3D0A08),
    errorContainer = Color(0xFF4A1F1C),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val LightColorScheme = lightColorScheme(
    primary = HamtaIndigo,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3EFFB),
    onPrimaryContainer = Color(0xFF0B3A66),
    secondary = HamtaClay,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE4F5E5),
    onSecondaryContainer = Color(0xFF1B4D1F),
    tertiary = HamtaIndigoLight,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFECE6FA),
    onTertiaryContainer = Color(0xFF3B2E63),
    background = ClayBackgroundLight,
    onBackground = ClayInk,
    surface = ClaySurfaceLight,
    onSurface = ClayInk,
    surfaceVariant = ClaySurfaceVariantLight,
    onSurfaceVariant = ClayTextSecondaryLight,
    outline = Color(0xFFD5D5DA),
    outlineVariant = Color(0xFFEBEBEF),
    error = SignalRed,
    onError = Color.White,
    errorContainer = Color(0xFFFBE3E3),
    onErrorContainer = Color(0xFF6B1B1B)
)

// ============================================================================
// GRADIENT DEFINITIONS
// ============================================================================

object ZemzemeGradients {
    val primaryGlow: Brush
        @Composable get() = Brush.radialGradient(
            colors = listOf(
                MaterialTheme.colorScheme.primary.copy(alpha = 0.24f),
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
        val color = if (isDark) SentBubbleDark else SentBubbleLight
        Brush.verticalGradient(colors = listOf(color, color))
    }
}

// ============================================================================
// SHAPE DEFINITIONS - Windows 11 style: softly rounded, never pills
// ============================================================================

object ZemzemeShapes {
    val MessageBubbleRadius = 16.dp
    val MessageBubbleRadiusSmall = 6.dp
    val CardRadius = 14.dp
    val ButtonRadius = 10.dp
    val InputRadius = 12.dp
    val ChipRadius = 10.dp
    val BottomSheetRadius = 18.dp
    val IconButtonRadius = 12.dp
}

private val HamtaMaterialShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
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
    val High = 7.dp
    val Floating = 11.dp
}

// ============================================================================
// SYSTEM MOTION SETTINGS
// ============================================================================

private data class MotionSettings(
    val scale: Float,
    val reduced: Boolean
)

private fun readMotionSettings(context: Context): MotionSettings {
    return try {
        val accessibility = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val scale = Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ).coerceIn(0f, 2f)
        val accessibilityEnabled = accessibility?.isEnabled == true
        val reduced = scale == 0f || (accessibilityEnabled && accessibility?.isTouchExplorationEnabled == true)
        MotionSettings(scale, reduced)
    } catch (e: Exception) {
        MotionSettings(1f, false)
    }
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

    val view = LocalView.current
    SideEffect {
        (view.context as? Activity)?.window?.let { window ->
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !shouldUseDark
            insetsController.isAppearanceLightNavigationBars = !shouldUseDark

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
                window.isStatusBarContrastEnforced = false
            }
        }
    }

    // Accessibility and motion scale, read once instead of on every frame
    val motion = remember(context) { readMotionSettings(context) }

    CompositionLocalProvider(
        LocalExtendedColors provides extendedColors,
        LocalReducedMotion provides motion.reduced,
        LocalIsDarkTheme provides shouldUseDark,
        LocalMotionScale provides if (motion.reduced) 0f else motion.scale
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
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
