package app.hamta.messenger.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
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
 * Glass is drawn without real blur so it stays cheap on every device: a
 * translucent vertical tint, a light sheen on the top-left, a soft accent glow
 * on the top-right and a bright-to-dark rim stroke instead of a hard border.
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
    val fillAlpha = (alpha ?: if (isDark) 0.74f else 0.80f).coerceIn(0f, 1f)
    val topColor = lerp(tint, Color.White, if (isDark) 0.10f else 0.06f)
        .copy(alpha = (fillAlpha + 0.10f).coerceAtMost(1f))
    val bottomColor = tint.copy(alpha = fillAlpha * 0.84f)
    val sheenColor = Color.White.copy(alpha = if (isDark) 0.10f else 0.34f)
    val rimLight = Color.White.copy(alpha = if (isDark) 0.26f else 0.92f)
    val rimDark = Color.Black.copy(alpha = if (isDark) 0.50f else 0.12f)
    val accent = glowColor.copy(alpha = if (isDark) 0.16f else 0.10f)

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

            onDrawBehind {
                val w = size.width
                val h = size.height
                if (w <= 0f || h <= 0f) return@onDrawBehind

                drawRoundRect(brush = fill, cornerRadius = corner)
                drawRoundRect(brush = accentGlow, cornerRadius = corner)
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
 * Tracks how many glass modals (bottom sheets, dialogs) are currently open.
 * While at least one is open, the page behind them is blurred so its text
 * cannot be read through the translucent glass.
 */
object GlassModalBackdrop {
    private val openCount = mutableIntStateOf(0)
    val isOpen: Boolean get() = openCount.intValue > 0

    fun onOpen() {
        openCount.intValue = openCount.intValue + 1
    }

    fun onClose() {
        openCount.intValue = (openCount.intValue - 1).coerceAtLeast(0)
    }
}

/**
 * Apply to the app's root content. Blurs that content (not the modal, which
 * lives in its own window) whenever a modal is open. Real blur needs Android
 * 12+; older versions keep the plain scrim.
 */
@Composable
fun Modifier.glassModalBlur(radius: Dp = 28.dp): Modifier {
    val blurBehind = GlassModalBackdrop.isOpen
    return if (blurBehind) {
        this.blur(radius, edgeTreatment = BlurredEdgeTreatment.Rectangle)
    } else {
        this
    }
}

/**
 * Call once inside every modal surface or dialog. It raises the modal counter
 * while the modal is composed so [glassModalBlur] hides the page behind it.
 */
@Composable
fun GlassModalEffect() {
    DisposableEffect(Unit) {
        GlassModalBackdrop.onOpen()
        onDispose { GlassModalBackdrop.onClose() }
    }
}

/**
 * Container for a glass panel, the glass counterpart of [ClayCard].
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
