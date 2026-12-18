package app.hamta.messenger.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import app.hamta.messenger.ui.theme.extendedColors

/**
 * Screen shown when checking location services status or requesting location
 * services enable.
 */
@Composable
fun LocationCheckScreen(
    modifier: Modifier,
    status: LocationStatus,
    onEnableLocation: () -> Unit,
    onRetry: () -> Unit,
    isLoading: Boolean = false
) {
    OnboardingPage(
        modifier = modifier,
        title = stringResource(R.string.app_name),
        subtitle = stringResource(R.string.location_services_required),
        icon = FaIcons.LocationDot
    ) {
        when (status) {
            LocationStatus.DISABLED -> LocationDisabledContent(
                onEnableLocation = onEnableLocation,
                onRetry = onRetry,
                isLoading = isLoading
            )
            LocationStatus.NOT_AVAILABLE -> LocationNotAvailableContent()
            LocationStatus.ENABLED -> LocationCheckingContent()
        }
    }
}

@Composable
private fun LocationDisabledContent(
    onEnableLocation: () -> Unit,
    onRetry: () -> Unit,
    isLoading: Boolean
) {
    val colorScheme = MaterialTheme.colorScheme
    val extended = MaterialTheme.extendedColors

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        OnboardingCard {
            // Privacy assurance
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FaIcon(
                    glyph = FaIcons.Shield,
                    contentDescription = stringResource(R.string.cd_privacy),
                    tint = colorScheme.primary,
                    size = 16.dp
                )
                Text(
                    text = stringResource(R.string.privacy_first),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface
                )
            }
            Text(
                text = stringResource(R.string.location_explanation),
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 18.sp,
                color = extended.textSecondary
            )
            Text(
                text = stringResource(R.string.location_needs_for),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.location_needs_bullets),
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 18.sp,
                color = extended.textSecondary
            )
        }

        if (isLoading) {
            OnboardingLoader()
        } else {
            OnboardingPrimaryButton(
                text = stringResource(R.string.open_location_settings),
                icon = FaIcons.LocationDot,
                onClick = onEnableLocation
            )
            OnboardingSecondaryButton(
                text = stringResource(R.string.check_again),
                onClick = onRetry
            )
        }
    }
}

@Composable
private fun LocationNotAvailableContent() {
    val colorScheme = MaterialTheme.colorScheme
    val extended = MaterialTheme.extendedColors

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        OnboardingBadge(
            glyph = FaIcons.CircleExclamation,
            tint = colorScheme.error,
            containerColor = colorScheme.errorContainer,
            size = 60.dp,
            contentDescription = stringResource(R.string.cd_error)
        )
        Text(
            text = stringResource(R.string.location_services_unavailable),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        OnboardingCard {
            Text(
                text = stringResource(R.string.location_unavailable_explanation),
                style = MaterialTheme.typography.bodyMedium,
                color = extended.textSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun LocationCheckingContent() {
    val extended = MaterialTheme.extendedColors

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        OnboardingLoader()
        Text(
            text = stringResource(R.string.checking_location_services),
            style = MaterialTheme.typography.bodyLarge,
            color = extended.textSecondary,
            textAlign = TextAlign.Center
        )
    }
}
