package com.roman.zemzeme.ui.theme

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Minimal Claymorphism surface treatments for Hamta.
 *
 * A clay surface has three ingredients:
 *  - a soft, low-contrast outer shadow giving depth,
 *  - a vertical gradient from a lighter top edge to the base color,
 *  - a thin highlight border on the top edge.
 */
@Composable
fun Modifier.claySurface(
    shape: Shape = RoundedCornerShape(ZemzemeShapes.CardRadius),
    color: Color = MaterialTheme.colorScheme.surface,
    elevation: Dp = ZemzemeElevation.Medium,
    pressed: Boolean = false
): Modifier {
    val extended = MaterialTheme.extendedColors
    val isDark = isAppInDarkTheme()
    val shadowColor = if (isDark) Color.Black.copy(alpha = 0.55f) else extended.clayShadow.copy(alpha = 0.45f)
    val topHighlight = extended.clayHighlight.copy(alpha = if (isDark) 0.10f else 0.75f)
    val bottomShade = if (isDark) Color.Black.copy(alpha = 0.16f) else extended.clayShadow.copy(alpha = 0.10f)
    val shapeEff = shape

    return this
        .shadow(
            elevation = if (pressed) elevation / 2 else elevation,
            shape = shapeEff,
            clip = false,
            ambientColor = shadowColor,
            spotColor = shadowColor
        )
        .clip(shapeEff)
        .background(
            Brush.verticalGradient(
                colors = listOf(
                    if (pressed) color else lerpColor(color, topHighlight, 0.35f),
                    color,
                    if (pressed) color else lerpColor(color, bottomShade, 0.25f)
                )
            ),
            shapeEff
        )
        .border(
            BorderStroke(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        extended.clayHighlight.copy(alpha = if (isDark) 0.22f else 0.9f),
                        extended.borderSubtle.copy(alpha = if (isDark) 0.55f else 0.6f)
                    )
                )
            ),
            shape = shapeEff
        )
}

/**
 * Primary clay action button with a subtle press-in animation for tactile feedback.
 */
@Composable
fun ClayButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(ZemzemeShapes.ButtonRadius),
    color: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    elevation: Dp = ZemzemeElevation.Medium,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "clayButtonScale"
    )
    val baseColor = if (enabled) color else color.copy(alpha = 0.38f)

    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Row(
            modifier = modifier
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .claySurface(
                    shape = shape,
                    color = baseColor,
                    elevation = if (enabled) elevation else ZemzemeElevation.None,
                    pressed = pressed
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    onClick = onClick
                )
                .padding(contentPadding),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

/**
 * Square/circular clay icon button used for top bar and utility actions.
 */
@Composable
fun ClayIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 44.dp,
    shape: Shape = RoundedCornerShape(ZemzemeShapes.ButtonRadius),
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = LocalContentColor.current,
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.94f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "clayIconButtonScale"
    )

    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Box(
            modifier = modifier
                .size(size)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .claySurface(
                    shape = shape,
                    color = if (enabled) containerColor else containerColor.copy(alpha = 0.45f),
                    elevation = if (enabled) ZemzemeElevation.Low else ZemzemeElevation.None,
                    pressed = pressed
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    onClick = onClick
                ),
            contentAlignment = Alignment.Center,
            content = { content() }
        )
    }
}

@Composable
fun ClayCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(ZemzemeShapes.CardRadius),
    color: Color = MaterialTheme.colorScheme.surface,
    elevation: Dp = ZemzemeElevation.Medium,
    contentPadding: Dp = 16.dp,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier.claySurface(shape = shape, color = color, elevation = elevation).padding(contentPadding),
        content = content
    )
}

private fun lerpColor(base: Color, overlay: Color, fraction: Float): Color {
    val t = fraction.coerceIn(0f, 1f)
    return Color(
        red = base.red + (overlay.red - base.red) * t,
        green = base.green + (overlay.green - base.green) * t,
        blue = base.blue + (overlay.blue - base.blue) * t,
        alpha = base.alpha + (overlay.alpha - base.alpha) * t
    )
}
