package app.hamta.messenger.ui.media

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hamta.messenger.R
import app.hamta.messenger.ui.theme.FaIcon
import app.hamta.messenger.ui.theme.FaIcons
import app.hamta.messenger.ui.theme.NunitoFontFamily
import app.hamta.messenger.ui.theme.isReducedMotionEnabled
import app.hamta.messenger.ui.theme.motionMillis
import kotlinx.coroutines.delay

/**
 * File sending animation with a smooth filename reveal and progress bar.
 * Durations follow the Android animator scale.
 */
@Composable
fun FileSendingAnimation(
    modifier: Modifier = Modifier,
    fileName: String,
    progress: Float = 0f
) {
    val reduced = isReducedMotionEnabled()
    val textColor = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.primary

    var revealedChars by remember(fileName) { mutableFloatStateOf(if (reduced) fileName.length.toFloat() else 0f) }
    var showCursor by remember { mutableStateOf(true) }

    val animatedChars by animateFloatAsState(
        targetValue = revealedChars,
        animationSpec = tween(
            durationMillis = motionMillis(260),
            easing = LinearEasing
        ),
        label = "fileNameReveal"
    )
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = motionMillis(180), easing = LinearEasing),
        label = "fileProgress"
    )

    LaunchedEffect(reduced) {
        if (!reduced) {
            while (true) {
                delay(500)
                showCursor = !showCursor
            }
        }
    }

    LaunchedEffect(fileName) {
        revealedChars = fileName.length.toFloat()
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        FaIcon(
            glyph = FaIcons.FileLines,
            contentDescription = stringResource(R.string.cd_file),
            tint = accent,
            size = 28.dp
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                val shownChars = if (reduced) fileName.length else animatedChars.toInt().coerceIn(0, fileName.length)
                Text(
                    text = fileName.substring(0, shownChars),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = NunitoFontFamily,
                        color = textColor
                    ),
                    modifier = Modifier.padding(end = 2.dp)
                )
                if (!reduced && animatedChars < fileName.length && showCursor) {
                    Text(
                        text = stringResource(R.string.underscore),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = NunitoFontFamily,
                            color = textColor
                        )
                    )
                }
            }

            FileProgressBars(
                progress = if (reduced) progress.coerceIn(0f, 1f) else animatedProgress,
                accent = accent,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
            )
        }
    }
}

@Composable
private fun FileProgressBars(
    progress: Float,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val bars = 12
    val filledBars = (progress * bars).toInt()
    val emptyColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        repeat(bars) { index ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (index < filledBars) accent else emptyColor)
            )
        }
        Text(
            text = "${(progress * 100).toInt()}%",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = NunitoFontFamily),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
            modifier = Modifier.padding(start = 6.dp)
        )
    }
}
