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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
 * Screen shown when checking battery optimization status or requesting battery
 * optimization disable.
 */
@Composable
fun BatteryOptimizationScreen(
    modifier: Modifier,
    status: BatteryOptimizationStatus,
    onDisableBatteryOptimization: () -> Unit,
    onRetry: () -> Unit,
    onSkip: () -> Unit,
    isLoading: Boolean = false
) {
    val context = LocalContext.current

    // Initialize preference manager
    LaunchedEffect(Unit) {
        BatteryOptimizationPreferenceManager.init(context)
    }

    OnboardingPage(
        modifier = modifier,
        title = stringResource(R.string.app_name),
        subtitle = when (status) {
            BatteryOptimizationStatus.ENABLED ->
                stringResource(R.string.battery_optimization_detected_title)
            BatteryOptimizationStatus.DISABLED ->
                stringResource(R.string.battery_optimization_disabled_title)
            BatteryOptimizationStatus.NOT_SUPPORTED ->
                stringResource(R.string.battery_optimization_not_required)
        },
        icon = FaIcons.Bolt
    ) {
        when (status) {
            BatteryOptimizationStatus.ENABLED -> BatteryOptimizationEnabledContent(
                onDisableBatteryOptimization = onDisableBatteryOptimization,
                onRetry = onRetry,
                onSkip = onSkip,
                isLoading = isLoading
            )
            BatteryOptimizationStatus.DISABLED -> BatteryOptimizationCheckingContent()
            BatteryOptimizationStatus.NOT_SUPPORTED -> BatteryOptimizationNotSupportedContent(
                onRetry = onRetry
            )
        }
    }
}

@Composable
private fun BatteryOptimizationEnabledContent(
    onDisableBatteryOptimization: () -> Unit,
    onRetry: () -> Unit,
    onSkip: () -> Unit,
    isLoading: Boolean
) {
    val colorScheme = MaterialTheme.colorScheme
    val extended = MaterialTheme.extendedColors
    val context = LocalContext.current

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        OnboardingCard {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FaIcon(
                    glyph = FaIcons.Bolt,
                    contentDescription = stringResource(R.string.cd_battery_optimization),
                    tint = colorScheme.primary,
                    size = 18.dp
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.battery_optimization_enabled_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.battery_optimization_explanation_short),
                        style = MaterialTheme.typography.bodySmall,
                        lineHeight = 18.sp,
                        color = extended.textSecondary
                    )
                }
            }
        }

        OnboardingCard {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FaIcon(
                    glyph = FaIcons.CheckCircle,
                    contentDescription = stringResource(R.string.cd_benefits),
                    tint = extended.success,
                    size = 18.dp
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.benefits_of_disabling),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.battery_benefits_short),
                        style = MaterialTheme.typography.bodySmall,
                        lineHeight = 18.sp,
                        color = extended.textSecondary
                    )
                }
            }
        }

        if (isLoading) {
            OnboardingLoader()
        } else {
            OnboardingPrimaryButton(
                text = stringResource(R.string.disable_battery_optimization),
                icon = FaIcons.Bolt,
                onClick = onDisableBatteryOptimization
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OnboardingSecondaryButton(
                    text = stringResource(R.string.check_again),
                    onClick = onRetry,
                    modifier = Modifier.weight(1f)
                )
                OnboardingSecondaryButton(
                    text = stringResource(R.string.battery_optimization_skip),
                    onClick = {
                        BatteryOptimizationPreferenceManager.setSkipped(context, true)
                        onSkip()
                    },
                    modifier = Modifier.weight(1f),
                    color = extended.textSecondary
                )
            }
        }
    }
}

@Composable
private fun BatteryOptimizationCheckingContent() {
    val extended = MaterialTheme.extendedColors

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        OnboardingBadge(
            glyph = FaIcons.BatteryFull,
            tint = MaterialTheme.colorScheme.primary,
            contentDescription = stringResource(R.string.cd_checking_battery_optimization),
            size = 60.dp
        )
        Text(
            text = stringResource(R.string.battery_optimization_success_message),
            style = MaterialTheme.typography.bodyMedium,
            color = extended.textSecondary,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun BatteryOptimizationNotSupportedContent(
    onRetry: () -> Unit
) {
    val extended = MaterialTheme.extendedColors

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        OnboardingBadge(
            glyph = FaIcons.CheckCircle,
            tint = extended.success,
            contentDescription = stringResource(R.string.cd_not_supported_battery_optimization),
            size = 60.dp
        )
        Text(
            text = stringResource(R.string.battery_optimization_not_supported_message),
            style = MaterialTheme.typography.bodyMedium,
            color = extended.textSecondary,
            textAlign = TextAlign.Center
        )
        OnboardingPrimaryButton(
            text = stringResource(R.string.continue_btn),
            icon = FaIcons.ArrowRight,
            onClick = onRetry
        )
    }
}
