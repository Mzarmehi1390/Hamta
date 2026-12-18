package app.hamta.messenger.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamta.messenger.R
import app.hamta.messenger.ui.theme.FaIcon
import app.hamta.messenger.ui.theme.FaIcons
import app.hamta.messenger.ui.theme.NunitoFontFamily
import app.hamta.messenger.ui.theme.HamtaElevation
import app.hamta.messenger.ui.theme.HamtaShapes
import app.hamta.messenger.ui.theme.claySurface
import app.hamta.messenger.ui.theme.extendedColors

/**
 * Loading screen shown during app initialization after permissions are granted.
 * Uses the shared onboarding chrome and a single native progress indicator so
 * there is no duplicate rotation animation running on top of it.
 */
@Composable
fun InitializingScreen(modifier: Modifier) {
    val colorScheme = MaterialTheme.colorScheme
    val extended = MaterialTheme.extendedColors

    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .claySurface(
                        shape = RoundedCornerShape(HamtaShapes.CardRadius),
                        color = colorScheme.primary,
                        elevation = HamtaElevation.Low
                    ),
                contentAlignment = Alignment.Center
            ) {
                FaIcon(
                    glyph = FaIcons.TowerBroadcast,
                    contentDescription = null,
                    tint = colorScheme.onPrimary,
                    size = 24.dp
                )
            }

            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = colorScheme.onBackground,
                textAlign = TextAlign.Center
            )

            OnboardingLoader()

            Text(
                text = stringResource(R.string.initializing_mesh_network),
                style = MaterialTheme.typography.bodyLarge,
                color = extended.textSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(4.dp))

            OnboardingCard {
                Text(
                    text = stringResource(R.string.setting_up_bluetooth),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = stringResource(R.string.should_take_seconds),
                    style = MaterialTheme.typography.bodySmall,
                    color = extended.textTertiary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/**
 * Error screen shown if initialization fails.
 */
@Composable
fun InitializationErrorScreen(
    modifier: Modifier,
    errorMessage: String,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extended = MaterialTheme.extendedColors

    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            OnboardingBadge(
                glyph = FaIcons.CircleExclamation,
                tint = colorScheme.error,
                containerColor = colorScheme.errorContainer,
                size = 60.dp,
                contentDescription = stringResource(R.string.cd_error)
            )

            Text(
                text = stringResource(R.string.setup_not_complete),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = colorScheme.onBackground,
                textAlign = TextAlign.Center
            )

            OnboardingCard {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = extended.textSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            OnboardingPrimaryButton(
                text = stringResource(R.string.try_again),
                icon = FaIcons.ArrowsRotate,
                onClick = onRetry
            )
            OnboardingSecondaryButton(
                text = stringResource(R.string.open_settings),
                onClick = onOpenSettings
            )
        }
    }
}
