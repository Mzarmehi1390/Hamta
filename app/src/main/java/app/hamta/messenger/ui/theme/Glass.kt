package app.hamta.messenger.ui.theme

import android.os.Build
import android.view.View
import android.view.ViewParent
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.delay
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Glass-morphism surfaces for Hamta.
 *
 * Hamta has two soft materials that work together:
 *  - Neo-morphism ([claySurface]) for controls and cards that feel pressed out
 *    of the page (buttons, switches, tiles).
 *  - Glass-morphism ([glassSurface]) for floating layers (bottom sheets,
 *    headers, the composer bar and pop-ups) that sit over the page.
 *
 * The frosted look belongs to the card itself: the page behind it is never
 * blurred. Each glass card draws its own translucent tint, soft frost patches,
 * a light sheen on the top-left, an accent glow on the top-right and a
 * bright-to-dark rim stroke instead of a hard border.
 */
@Composable
fun Modifier.glassSurface(
    shape: Shape = RoundedCornerShape(HamtaShapes.CardRadius),
    tint: Color = MaterialTheme.colorScheme.surface,
    alpha: Float? = null,
    glowColor: Color = MaterialTheme.colorScheme.primary,
    borderWidth: Dp = 1.dp
): Modifier {
    val isDark = isAppInDarkTheme()
    val fillAlpha = (alpha ?: if (isDark) 0.86f else 0.90f).coerceIn(0f, 1f)
    val topColor = lerp(tint, Color.White, if (isDark) 0.10f else 0.06f)
        .copy(alpha = (fillAlpha + 0.10f).coerceAtMost(1f))
    val bottomColor = tint.copy(alpha = fillAlpha * 0.84f)
    val sheenColor = Color.White.copy(alpha = if (isDark) 0.10f else 0.34f)
    val rimLight = Color.White.copy(alpha = if (isDark) 0.26f else 0.92f)
    val rimDark = Color.Black.copy(alpha = if (isDark) 0.50f else 0.12f)
    val accent = glowColor.copy(alpha = if (isDark) 0.16f else 0.10f)
    val frostColor = Color.White.copy(alpha = if (isDark) 0.055f else 0.16f)

    return this
        .clip(shape)
        .drawWithCache {
            val radiusPx = if (shape is RoundedCornerShape) {
                shape.topStart.toPx(size, this)
            } else {
                minOf(size.width, size.height) / 2f
            }
            val bw = borderWidth.toPx().coerceAtLeast(1f)
            val corner = CornerRadius(radiusPx, radiusPx)
            val innerCorner = CornerRadius((radiusPx - bw / 2f).coerceAtLeast(0f))

            val fill = Brush.verticalGradient(listOf(topColor, bottomColor))
            val sheen = Brush.linearGradient(
                colors = listOf(sheenColor, Color.Transparent),
                start = Offset.Zero,
                end = Offset(size.width * 0.85f, size.height * 0.65f)
            )
            val accentGlow = Brush.radialGradient(
                colors = listOf(accent, Color.Transparent),
                center = Offset(size.width * 0.92f, 0f),
                radius = size.width * 0.85f
            )
            val rim = Brush.linearGradient(
                colors = listOf(rimLight, Color.Transparent, rimDark),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            )
            // Soft blurred-looking frost patches drawn inside the card itself.
            val frostBottom = Brush.radialGradient(
                colors = listOf(frostColor, Color.Transparent),
                center = Offset(size.width * 0.15f, size.height * 0.95f),
                radius = size.width * 0.8f
            )
            val frostTop = Brush.radialGradient(
                colors = listOf(frostColor.copy(alpha = frostColor.alpha * 0.7f), Color.Transparent),
                center = Offset(size.width * 0.55f, -size.height * 0.15f),
                radius = size.width * 0.7f
            )

            onDrawBehind {
                val w = size.width
                val h = size.height
                if (w <= 0f || h <= 0f) return@onDrawBehind

                drawRoundRect(brush = fill, cornerRadius = corner)
                drawRoundRect(brush = accentGlow, cornerRadius = corner)
                drawRoundRect(brush = frostBottom, cornerRadius = corner)
                drawRoundRect(brush = frostTop, cornerRadius = corner)
                drawRoundRect(brush = sheen, cornerRadius = corner)
                drawRoundRect(
                    brush = rim,
                    topLeft = Offset(bw / 2f, bw / 2f),
                    size = Size((w - bw).coerceAtLeast(1f), (h - bw).coerceAtLeast(1f)),
                    cornerRadius = innerCorner,
                    style = Stroke(width = bw)
                )
            }
        }
}

/**
 * Soft gradient page background with two faint colour spots. Gives the glass
 * layers something to sit on and keeps the white Telegram day theme from
 * looking flat. Content drawn on top is unaffected.
 */
@Composable
fun Modifier.glassBackdrop(): Modifier {
    val isDark = isAppInDarkTheme()
    val base = MaterialTheme.colorScheme.background
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val mid = lerp(base, primary, if (isDark) 0.07f else 0.035f)
    val spotAlpha = if (isDark) 0.18f else 0.11f

    return this.drawWithCache {
        val page = Brush.verticalGradient(
            colors = listOf(base, mid, base),
            startY = 0f,
            endY = size.height
        )
        val topSpot = Brush.radialGradient(
            colors = listOf(primary.copy(alpha = spotAlpha), Color.Transparent),
            center = Offset(size.width * 0.92f, size.height * 0.05f),
            radius = size.width * 0.85f
        )
        val bottomSpot = Brush.radialGradient(
            colors = listOf(secondary.copy(alpha = spotAlpha * 0.65f), Color.Transparent),
            center = Offset(size.width * 0.05f, size.height * 0.72f),
            radius = size.width * 0.95f
        )

        onDrawBehind {
            if (size.width <= 0f || size.height <= 0f) return@onDrawBehind
            drawRect(brush = page)
            drawRect(brush = topSpot)
            drawRect(brush = bottomSpot)
        }
    }
}

/**
 * Real backdrop blur for dialog windows (bottom sheets, modals) on Android 12+.
 * The system blurs the page behind the window, so glass surfaces finally have a
 * true frosted backdrop instead of only a painted tint.
 */
@Composable
fun Modifier.windowBackdropBlur(radius: Int = 44): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return this
    val view = LocalView.current
    LaunchedEffect(view, radius) {
        var window: Window? = null
        var attempts = 0
        while (window == null && attempts < 12) {
            window = findDialogWindow(view)
            if (window == null) {
                delay(16)
                attempts++
            }
        }
        val w = window ?: return@LaunchedEffect
        try {
            w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            w.setBackgroundBlurRadius(radius)
            val attrs = w.attributes
            attrs.blurBehindRadius = radius
            w.attributes = attrs
        } catch (_: Exception) { }
    }
    return this
}

private fun findDialogWindow(view: View): Window? {
    var parent: ViewParent? = view.parent
    while (parent != null) {
        if (parent is DialogWindowProvider) return parent.window
        parent = parent.parent
    }
    return (view.rootView.parent as? DialogWindowProvider)?.window
}

/**
 * Container for a glass panel, the glass counterpart of [ClayCard].
 * The frost is drawn on the panel itself (tint, sheen and rim); the page
 * behind it is never blurred.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(HamtaShapes.CardRadius),
    tint: Color = MaterialTheme.colorScheme.surface,
    alpha: Float? = null,
    contentPadding: Dp = 16.dp,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .glassSurface(shape = shape, tint = tint, alpha = alpha)
            .padding(contentPadding),
        content = content
    )
}
