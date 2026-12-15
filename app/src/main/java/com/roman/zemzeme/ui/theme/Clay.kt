package com.roman.zemzeme.ui.theme


import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Neo-morphic ("soft UI") surfaces for Hamta.
 *
 * A neomorphic tile is not a card floating over the page with a dark shadow
 * underneath it. It is carved out of the page itself with two opposing soft
 * lights on the same base colour: a light bevel on the top-left edge and a dark
 * bevel on the bottom-right edge. That reads as a physical, 3D tile in both
 * light and dark themes, without the muddy "floating card with a shadow" look.
 *
 * The bevels are two gradient strokes inside the shape, so they are cheap,
 * hardware friendly, and never recompute while scrolling.
 */
@Composable
fun Modifier.claySurface(
    shape: Shape = RoundedCornerShape(ZemzemeShapes.CardRadius),
    color: Color = MaterialTheme.colorScheme.surface,
    elevation: Dp = ZemzemeElevation.Low,
    pressed: Boolean = false
): Modifier {
    val extended = MaterialTheme.extendedColors
    val isDark = isAppInDarkTheme()

    val light = if (isDark) Color(0xFF33424C) else extended.clayHighlight
    val dark = if (isDark) Color(0xFF04080B) else extended.clayShadow
    val lightAlpha = if (isDark) 0.55f else 0.95f
    val darkAlpha = if (isDark) 0.65f else 0.5f

    val depth = if (pressed) (elevation.value * 0.4f).dp else elevation

    return this.neumorphic(
        shape = shape,
        color = color,
        depth = depth,
        lightColor = light,
        lightAlpha = lightAlpha,
        darkColor = dark,
        darkAlpha = darkAlpha,
        inset = pressed
    )
}

/**
 * Pressed / carved-in surface: the element looks pushed into the background.
 * Used for text fields and active segments.
 */
@Composable
fun Modifier.clayInset(
    shape: Shape = RoundedCornerShape(ZemzemeShapes.InputRadius),
    color: Color = MaterialTheme.colorScheme.surfaceVariant,
    depth: Dp = ZemzemeElevation.Low
): Modifier {
    val extended = MaterialTheme.extendedColors
    val isDark = isAppInDarkTheme()
    return this.neumorphic(
        shape = shape,
        color = color,
        depth = depth,
        lightColor = if (isDark) Color(0xFF33424C) else extended.clayHighlight,
        lightAlpha = if (isDark) 0.5f else 0.85f,
        darkColor = if (isDark) Color(0xFF04080B) else extended.clayShadow,
        darkAlpha = if (isDark) 0.6f else 0.45f,
        inset = true
    )
}

/** Core drawing shared by [claySurface] and [clayInset]. */
fun Modifier.neumorphic(
    shape: Shape,
    color: Color,
    depth: Dp,
    lightColor: Color,
    lightAlpha: Float,
    darkColor: Color,
    darkAlpha: Float,
    inset: Boolean = false
): Modifier = this
    .clip(shape)
    .drawWithCache {
        val radius = shapeRadiusPx(shape, size, this)
        val offset = depth.toPx().coerceAtLeast(0f)
        val bevel = (offset * 0.7f + 1.2f).coerceAtLeast(1.2f)

        val lightBrush = Brush.linearGradient(
            colors = listOf(lightColor.copy(alpha = lightAlpha), lightColor.copy(alpha = 0f)),
            start = Offset.Zero,
            end = Offset(size.width * 0.8f, size.height * 0.8f)
        )
        val darkBrush = Brush.linearGradient(
            colors = listOf(darkColor.copy(alpha = 0f), darkColor.copy(alpha = darkAlpha)),
            start = Offset(size.width * 0.2f, size.height * 0.2f),
            end = Offset(size.width, size.height)
        )
        val haloBrush = Brush.linearGradient(
            colors = listOf(darkColor.copy(alpha = darkAlpha * 0.3f), darkColor.copy(alpha = 0f)),
            start = Offset(size.width * 0.35f, size.height * 0.35f),
            end = Offset(size.width, size.height)
        )

        onDrawBehind {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@onDrawBehind
            val corner = CornerRadius(radius, radius)

            drawRoundRect(color = color, topLeft = Offset.Zero, size = Size(w, h), cornerRadius = corner)

            if (!inset && offset > 0f) {
                // Faint halo on the shaded side: two thin strokes instead of a
                // blurred shadow, so it stays cheap to draw.
                for (step in 1..2) {
                    val grow = offset * 0.7f * step
                    drawRoundRect(
                        brush = haloBrush,
                        topLeft = Offset(grow * 0.5f, grow * 0.5f),
                        size = Size((w - grow).coerceAtLeast(1f), (h - grow).coerceAtLeast(1f)),
                        cornerRadius = corner,
                        style = Stroke(width = offset * 0.45f)
                    )
                }
            }

            val innerRadius = CornerRadius((radius - bevel / 2f).coerceAtLeast(0f))
            drawRoundRect(
                brush = darkBrush,
                topLeft = Offset(bevel / 2f, bevel / 2f),
                size = Size((w - bevel).coerceAtLeast(1f), (h - bevel).coerceAtLeast(1f)),
                cornerRadius = innerRadius,
                style = Stroke(width = bevel)
            )
            drawRoundRect(
                brush = lightBrush,
                topLeft = Offset(bevel / 2f, bevel / 2f),
                size = Size((w - bevel).coerceAtLeast(1f), (h - bevel).coerceAtLeast(1f)),
                cornerRadius = innerRadius,
                style = Stroke(width = bevel)
            )

            if (inset) {
                // A pressed element gets a tighter second dark bevel so the
                // cavity reads deeper.
                val tight = bevel * 2.1f
                drawRoundRect(
                    brush = darkBrush,
                    topLeft = Offset(tight, tight),
                    size = Size((w - tight * 2f).coerceAtLeast(1f), (h - tight * 2f).coerceAtLeast(1f)),
                    cornerRadius = CornerRadius((radius - tight).coerceAtLeast(0f)),
                    style = Stroke(width = bevel * 0.7f)
                )
            }
        }
    }

private fun shapeRadiusPx(shape: Shape, shapeSize: Size, density: Density): Float =
    if (shape is RoundedCornerShape) {
        shape.topStart.toPx(shapeSize, density)
    } else {
        (minOf(shapeSize.width, shapeSize.height) / 2f)
            .coerceAtMost(ZemzemeShapes.CardRadius.value * density.density)
    }

/**
 * Primary action button with a short, system-scaled press animation.
 */
@Composable
fun ClayButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(ZemzemeShapes.ButtonRadius),
    color: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    elevation: Dp = ZemzemeElevation.Low,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = tween(durationMillis = motionMillis(90)),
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
 * Square neomorphic icon button used for top bar and utility actions.
 */
@Composable
fun ClayIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 44.dp,
    shape: Shape = RoundedCornerShape(ZemzemeShapes.IconButtonRadius),
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = LocalContentColor.current,
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.94f else 1f,
        animationSpec = tween(durationMillis = motionMillis(90)),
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
    elevation: Dp = ZemzemeElevation.Low,
    contentPadding: Dp = 16.dp,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .claySurface(shape = shape, color = color, elevation = elevation)
            .padding(contentPadding),
        content = content
    )
}

/**
 * Plain surface without depth; for large background panels where a bevel would
 * only add noise.
 */
fun Modifier.flatSurface(shape: Shape, color: Color): Modifier =
    this.clip(shape).background(color, shape)
