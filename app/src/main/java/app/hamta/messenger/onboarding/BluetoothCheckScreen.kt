package app.hamta.messenger.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import app.hamta.messenger.ui.theme.FaIcons
import app.hamta.messenger.ui.theme.NunitoFontFamily
import app.hamta.messenger.ui.theme.extendedColors

/**
 * Screen shown when checking Bluetooth status or requesting Bluetooth enable.
 */
@Composable
fun BluetoothCheckScreen(
    modifier: Modifier,
    status: BluetoothStatus,
    onEnableBluetooth: () -> Unit,
    onRetry: () -> Unit,
    onSkip: (() -> Unit)? = null,
    isLoading: Boolean = false
) {
    val colorScheme = MaterialTheme.colorScheme

    OnboardingPage(
        modifier = modifier,
        title = stringResource(R.string.app_name),
        subtitle = stringResource(R.string.bluetooth_required),
        icon = FaIcons.Bluetooth
    ) {
        when (status) {
            BluetoothStatus.DISABLED -> BluetoothDisabledContent(
                onEnableBluetooth = onEnableBluetooth,
                onSkip = onSkip,
                isLoading = isLoading
            )
            BluetoothStatus.NOT_SUPPORTED -> BluetoothNotSupportedContent()
            BluetoothStatus.ENABLED -> BluetoothCheckingContent()
        }
    }
}

@Composable
private fun BluetoothDisabledContent(
    onEnableBluetooth: () -> Unit,
    onSkip: (() -> Unit)?,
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
            Text(
                text = stringResource(R.string.bluetooth_needs_for),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.bluetooth_needs_bullets),
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 18.sp,
                color = extended.textSecondary
            )
        }

        if (isLoading) {
            OnboardingLoader()
        } else {
            OnboardingPrimaryButton(
                text = stringResource(R.string.enable_bluetooth),
                icon = FaIcons.Bluetooth,
                onClick = onEnableBluetooth
            )
            if (onSkip != null) {
                OnboardingSecondaryButton(
                    text = stringResource(R.string.bluetooth_continue_without),
                    onClick = onSkip
                )
            }
        }
    }
}

@Composable
private fun BluetoothNotSupportedContent() {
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
            text = stringResource(R.string.bluetooth_not_supported),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        OnboardingCard {
            Text(
                text = stringResource(R.string.bluetooth_unsupported_explanation),
                style = MaterialTheme.typography.bodyMedium,
                color = extended.textSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun BluetoothCheckingContent() {
    val extended = MaterialTheme.extendedColors

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        OnboardingLoader()
        Text(
            text = stringResource(R.string.checking_bluetooth_status),
            style = MaterialTheme.typography.bodyLarge,
            color = extended.textSecondary,
            textAlign = TextAlign.Center
        )
    }
}
