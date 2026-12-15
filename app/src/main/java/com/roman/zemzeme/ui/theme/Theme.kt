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
val LocalIsDarkTheme = staticCompositionLocalOf { true }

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
// HAMTA - SOFT NEO-MORPHIC / WHATSAPP-STYLE PALETTE
// ============================================================================

// Primary: WhatsApp deep green - connectivity and primary actions
val HamtaIndigo = Color(0xFF008069)
val HamtaIndigoDark = Color(0xFF006A57)
val HamtaIndigoLight = Color(0xFF00A884)

// Secondary: fresh WhatsApp accent green
val HamtaClay = Color(0xFF25D366)
val HamtaClayDark = Color(0xFF1DA851)
val HamtaClayLight = Color(0xFF5BE08A)

// Tertiary: link / info blue
val HamtaSage = Color(0xFF027EB5)
val HamtaSageDark = Color(0xFF01608A)
val HamtaSageLight = Color(0xFF53BDEB)

// Warning / error
val SolarOrange = Color(0xFFD89A3C)
val SolarOrangeDark = Color(0xFFB87C24)
val SignalRed = Color(0xFFD9534F)
val SignalRedDark = Color(0xFFB63A37)
val SignalRedDarkTheme = Color(0xFFFF7A70)

// Light neutrals - soft paper (surfaces sit close to the background tone so the
// neomorphic double shadow stays readable)
val ClayBackgroundLight = Color(0xFFF2F1ED)
val ClaySurfaceLight = Color(0xFFF7F6F2)
val ClaySurfaceVariantLight = Color(0xFFE9E8E3)
val ClayElevatedLight = Color(0xFFFBFAF7)
val ClayBorderLight = Color(0xFFDEDCD5)
val ClayInk = Color(0xFF111B21)
val ClayTextSecondaryLight = Color(0xFF5F6B70)
val ClayTextTertiaryLight = Color(0xFF8B969B)
val ClayHighlightLight = Color(0xFFFFFFFF)
val ClayShadowLight = Color(0xFFC9C6BE)

// Dark neutrals - WhatsApp charcoal
val ClayBackgroundDark = Color(0xFF0B141A)
val ClaySurfaceDark = Color(0xFF111B21)
val ClaySurfaceVariantDark = Color(0xFF1C2A32)
val ClayElevatedDark = Color(0xFF16222A)
val ClayBorderDark = Color(0xFF24343D)
val ClayMoonlight = Color(0xFFE9EDEF)
val ClayTextSecondaryDark = Color(0xFF8696A0)
val ClayTextTertiaryDark = Color(0xFF667781)
val ClayHighlightDark = Color(0xFF22313A)
val ClayShadowDark = Color(0xFF000000)

// Message bubbles
val SentBubbleDark = Color(0xFF005C4B)
val ReceivedBubbleDark = Color(0xFF202C33)
val SentBubbleLight = Color(0xFFD9FDD3)
val ReceivedBubbleLight = Color(0xFFFFFDFA)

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
val SemanticSuccess = HamtaIndigo
val SemanticLink = Color(0xFF027EB5)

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
    glowColor = HamtaIndigoLight.copy(alpha = 0.22f),
    success = Color(0xFF25D366),
    link = Color(0xFF53BDEB),
    contactGreen = Color(0xFF25D366),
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
    glowColor = HamtaIndigo.copy(alpha = 0.14f),
    success = Color(0xFF1DA851),
    link = SemanticLink,
    contactGreen = Color(0xFF1DA851),
    clayHighlight = ClayHighlightLight,
    clayShadow = ClayShadowLight
)

val LocalExtendedColors = staticCompositionLocalOf { DarkExtendedColors }

// ============================================================================
// MATERIAL 3 COLOR SCHEMES
// ============================================================================

private val DarkColorScheme = darkColorScheme(
    primary = HamtaIndigoLight,
    onPrimary = Color(0xFF04231D),
    primaryContainer = Color(0xFF0B3D33),
    onPrimaryContainer = Color(0xFFC7F5E7),
    secondary = HamtaClayLight,
    onSecondary = Color(0xFF05301A),
    secondaryContainer = Color(0xFF13402A),
    onSecondaryContainer = Color(0xFFD8F7DF),
    tertiary = HamtaSageLight,
    onTertiary = Color(0xFF04212E),
    tertiaryContainer = Color(0xFF123A4C),
    onTertiaryContainer = Color(0xFFCCEBFA),
    background = ClayBackgroundDark,
    onBackground = ClayMoonlight,
    surface = ClaySurfaceDark,
    onSurface = ClayMoonlight,
    surfaceVariant = ClaySurfaceVariantDark,
    onSurfaceVariant = ClayTextSecondaryDark,
    outline = ClayBorderDark,
    outlineVariant = Color(0xFF1D2A32),
    error = SignalRedDarkTheme,
    onError = Color(0xFF3D0A08),
    errorContainer = Color(0xFF4A1F1C),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val LightColorScheme = lightColorScheme(
    primary = HamtaIndigo,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3F0E9),
    onPrimaryContainer = Color(0xFF06382F),
    secondary = HamtaClayDark,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCF8C6),
    onSecondaryContainer = Color(0xFF14380C),
    tertiary = HamtaSage,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD6EEF9),
    onTertiaryContainer = Color(0xFF05283A),
    background = ClayBackgroundLight,
    onBackground = ClayInk,
    surface = ClaySurfaceLight,
    onSurface = ClayInk,
    surfaceVariant = ClaySurfaceVariantLight,
    onSurfaceVariant = ClayTextSecondaryLight,
    outline = ClayBorderLight,
    outlineVariant = Color(0xFFE4E2DB),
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
        if (isDark) {
            Brush.verticalGradient(colors = listOf(SentBubbleDark, SentBubbleDark))
        } else {
            Brush.verticalGradient(colors = listOf(SentBubbleLight, SentBubbleLight))
        }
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

    // Accessibility: reduced motion preference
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

    // Follow the system "Animator duration scale" so every animation in the app
    // runs at the same speed as the rest of Android.
    val motionScale = remember(context) {
        try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ).coerceIn(0f, 2f)
        } catch (e: Exception) {
            1f
        }
    }

    CompositionLocalProvider(
        LocalExtendedColors provides extendedColors,
        LocalReducedMotion provides reduceMotion,
        LocalIsDarkTheme provides shouldUseDark,
        LocalMotionScale provides if (reduceMotion) 0f else motionScale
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
