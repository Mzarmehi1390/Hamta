package com.roman.zemzeme.onboarding

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roman.zemzeme.ui.theme.ClayButton
import com.roman.zemzeme.ui.theme.FaIcon
import com.roman.zemzeme.ui.theme.FaIcons
import com.roman.zemzeme.ui.theme.NunitoFontFamily
import com.roman.zemzeme.ui.theme.ZemzemeElevation
import com.roman.zemzeme.ui.theme.ZemzemeShapes
import com.roman.zemzeme.ui.theme.claySurface
import com.roman.zemzeme.ui.theme.extendedColors

/**
 * Shared chrome for every onboarding page (permissions, Bluetooth, location,
 * initializing) so the first-run flow looks and behaves like the rest of Hamta:
 * the same neo-morphic surfaces, the same Telegram palette and one header
 * layout with the app badge, title and subtitle.
 */
@Composable
fun OnboardingPage(
    modifier: Modifier = Modifier,
    title: String,
    subtitle: String? = null,
    icon: String = FaIcons.TowerBroadcast,
    scrollable: Boolean = false,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val extended = MaterialTheme.extendedColors

    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .claySurface(
                            shape = RoundedCornerShape(ZemzemeShapes.IconButtonRadius),
                            color = colors.primary,
                            elevation = ZemzemeElevation.Low
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    FaIcon(
                        glyph = icon,
                        contentDescription = null,
                        tint = colors.onPrimary,
                        size = 19.dp
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        fontFamily = NunitoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 24.sp,
                        color = colors.onBackground,
                        maxLines = 1
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            fontFamily = NunitoFontFamily,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = extended.textSecondary
                        )
                    }
                }
            }

            if (scrollable) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    content = content
                )
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    content = content
                )
            }

            if (footer != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = footer
                )
            }
        }
    }
}

/**
 * Raised neo-morphic primary action, shared by every onboarding screen.
 */
@Composable
fun OnboardingPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: String? = null
) {
    val colors = MaterialTheme.colorScheme
    ClayButton(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        shape = RoundedCornerShape(ZemzemeShapes.ButtonRadius),
        contentPadding = PaddingValues(vertical = 15.dp)
    ) {
        if (icon != null) {
            FaIcon(
                glyph = icon,
                contentDescription = null,
                tint = colors.onPrimary.copy(alpha = if (enabled) 1f else 0.7f),
                size = 15.dp
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            fontFamily = NunitoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp
        )
    }
}

/**
 * Quiet secondary action in the same neo-morphic style.
 */
@Composable
fun OnboardingSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color? = null
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .claySurface(
                shape = RoundedCornerShape(ZemzemeShapes.ButtonRadius),
                color = colors.surface,
                elevation = if (enabled) ZemzemeElevation.Low else ZemzemeElevation.None
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 15.dp, horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            fontFamily = NunitoFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            color = color ?: colors.primary.copy(alpha = if (enabled) 1f else 0.5f)
        )
    }
}

/**
 * Neo-morphic card used by onboarding pages for grouped content.
 */
@Composable
fun OnboardingCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .claySurface(
                shape = RoundedCornerShape(ZemzemeShapes.CardRadius),
                color = colors.surface,
                elevation = ZemzemeElevation.Low
            )
            .padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content
    )
}

/**
 * Round neo-morphic icon badge for onboarding headers and status illustrations.
 */
@Composable
fun OnboardingBadge(
    glyph: String,
    tint: Color,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    size: Dp = 60.dp,
    contentDescription: String? = null
) {
    Box(
        modifier = modifier
            .size(size)
            .claySurface(
                shape = CircleShape,
                color = containerColor,
                elevation = ZemzemeElevation.Low
            ),
        contentAlignment = Alignment.Center
    ) {
        FaIcon(
            glyph = glyph,
            contentDescription = contentDescription,
            tint = tint,
            size = size * 0.44f
        )
    }
}

/**
 * Indeterminate loader. Material's indicator already animates itself, so no
 * extra rotation animation is layered on top.
 */
@Composable
fun OnboardingLoader(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = modifier.size(46.dp),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            color = colors.primary,
            trackColor = colors.surfaceVariant,
            strokeWidth = 3.dp
        )
    }
}
