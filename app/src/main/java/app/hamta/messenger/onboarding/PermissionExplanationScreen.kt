package app.hamta.messenger.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.hamta.messenger.R
import app.hamta.messenger.ui.theme.FaIcon
import app.hamta.messenger.ui.theme.FaIcons
import app.hamta.messenger.ui.theme.GlassModalEffect
import app.hamta.messenger.ui.theme.NunitoFontFamily
import app.hamta.messenger.ui.theme.extendedColors
import kotlinx.coroutines.delay

/**
 * Permission explanation screen shown during onboarding.
 * Shows a checklist of all permissions with:
 * - Status circles (green check when granted, empty when not)
 * - "Required" / "Recommended" labels
 * - (i) info buttons opening benefit dialogs
 * - Sequential per-category permission granting with live circle updates
 */
@Composable
fun PermissionExplanationScreen(
    modifier: Modifier,
    permissionManager: PermissionManager,
    onRequestPermissionForCategory: (PermissionCategory) -> Unit,
    onOpenSettings: () -> Unit,
    onContinue: () -> Unit
) {
    val extended = MaterialTheme.extendedColors

    var categories by remember { mutableStateOf(permissionManager.getCategorizedPermissions()) }
    var isGranting by remember { mutableStateOf(false) }
    var requestedCategories by remember { mutableStateOf(setOf<PermissionType>()) }
    var showInfoDialogFor by remember { mutableStateOf<PermissionCategory?>(null) }
    var resumeCount by remember { mutableStateOf(0) }
    var hasAttemptedGrant by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                categories = permissionManager.getCategorizedPermissions()
                resumeCount++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // After each system dialog returns, auto-request the next ungranted category
    LaunchedEffect(resumeCount) {
        if (isGranting && resumeCount > 0) {
            delay(500) // Brief pause to show the updated circle
            val next = findNextUngranted(categories, requestedCategories)
            if (next != null) {
                requestedCategories = requestedCategories + next.type
                onRequestPermissionForCategory(next)
            } else {
                isGranting = false
            }
        }
    }

    val allRequiredGranted = categories.filter { it.isRequired }.all { it.isGranted }
    val foregroundLocationGranted = categories.any {
        it.type == PermissionType.PRECISE_LOCATION && it.isGranted
    }

    // Info dialog
    showInfoDialogFor?.let { category ->
        GlassModalEffect()
        AlertDialog(
            onDismissRequest = { showInfoDialogFor = null },
            title = {
                Text(
                    text = stringResource(category.type.nameRes),
                    fontFamily = NunitoFontFamily,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = category.benefitDescription,
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = { showInfoDialogFor = null }) {
                    Text(
                        text = stringResource(R.string.perm_info_dialog_ok),
                        fontFamily = NunitoFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        )
    }

    OnboardingPage(
        modifier = modifier,
        title = stringResource(R.string.app_name),
        subtitle = stringResource(R.string.about_tagline),
        icon = FaIcons.TowerBroadcast,
        scrollable = true,
        footer = {
            OnboardingPrimaryButton(
                text = if (allRequiredGranted)
                    stringResource(R.string.continue_button)
                else
                    stringResource(R.string.grant_permissions),
                icon = if (allRequiredGranted) FaIcons.ArrowRight else FaIcons.Check,
                onClick = {
                    when {
                        allRequiredGranted -> onContinue()
                        hasAttemptedGrant ->
                            // Sequential flow already ran once — dialogs may not show again.
                            // Send the user to app settings where they can grant manually.
                            onOpenSettings()
                        else -> {
                            hasAttemptedGrant = true
                            isGranting = true
                            requestedCategories = emptySet()
                            val first = findNextUngranted(categories, emptySet())
                            if (first != null) {
                                requestedCategories = setOf(first.type)
                                onRequestPermissionForCategory(first)
                            } else {
                                isGranting = false
                            }
                        }
                    }
                }
            )
        }
    ) {
        // Privacy assurance
        OnboardingCard {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    FaIcon(
                        glyph = FaIcons.Shield,
                        contentDescription = stringResource(R.string.cd_privacy_protected),
                        tint = MaterialTheme.colorScheme.primary,
                        size = 16.dp
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.privacy_protected),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.privacy_bullets),
                        style = MaterialTheme.typography.bodySmall,
                        lineHeight = 18.sp,
                        color = extended.textSecondary
                    )
                }
            }
        }

        // Section header
        Text(
            text = stringResource(R.string.permissions_header).uppercase(),
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            ),
            color = extended.textSecondary,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp)
        )

        // Permission categories as checklist rows
        OnboardingCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp)) {
            categories.forEachIndexed { index, category ->
                PermissionChecklistRow(
                    category = category,
                    onInfoClick = { showInfoDialogFor = category },
                    onRowClick = if (!category.isGranted) {
                        {
                            when {
                                // Android refuses a direct background request until
                                // foreground location is already granted.
                                category.type == PermissionType.BACKGROUND_LOCATION &&
                                    !foregroundLocationGranted -> {
                                    categories.firstOrNull {
                                        it.type == PermissionType.PRECISE_LOCATION
                                    }?.let(onRequestPermissionForCategory)
                                }
                                category.type in requestedCategories -> onOpenSettings()
                                else -> {
                                    requestedCategories = requestedCategories + category.type
                                    onRequestPermissionForCategory(category)
                                }
                            }
                        }
                    } else null
                )
                if (index != categories.lastIndex) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(extended.borderSubtle)
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionChecklistRow(
    category: PermissionCategory,
    onInfoClick: () -> Unit,
    onRowClick: (() -> Unit)? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    val extended = MaterialTheme.extendedColors
    val rowClick = onRowClick

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (rowClick != null) Modifier.clickable { rowClick() }
                else Modifier
            )
            .padding(vertical = 10.dp)
    ) {
        // Permission icon
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(colorScheme.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            FaIcon(
                glyph = getPermissionIcon(category.type),
                contentDescription = stringResource(category.type.nameRes),
                tint = colorScheme.primary,
                size = 15.dp
            )
        }
        Spacer(Modifier.width(12.dp))

        // Name, description, and required/recommended label
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = stringResource(category.type.nameRes),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface
                )
                if (!category.isGranted) {
                    Text(
                        text = stringResource(
                            if (category.isRequired) R.string.perm_required_label
                            else R.string.perm_recommended_label
                        ),
                        fontFamily = NunitoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        color = if (category.isRequired) colorScheme.error else extended.textSecondary
                    )
                }
            }
            Text(
                text = category.description,
                style = MaterialTheme.typography.bodySmall,
                color = extended.textSecondary
            )
        }

        // (i) info button
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .clickable(onClick = onInfoClick),
            contentAlignment = Alignment.Center
        ) {
            FaIcon(
                glyph = FaIcons.CircleInfo,
                contentDescription = null,
                tint = extended.textTertiary,
                size = 14.dp
            )
        }
        Spacer(Modifier.width(4.dp))

        // Status circle
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(
                    if (category.isGranted) extended.success else Color.Transparent
                )
                .then(
                    if (category.isGranted) Modifier
                    else Modifier.border(1.5.dp, colorScheme.outline, CircleShape)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (category.isGranted) {
                FaIcon(
                    glyph = FaIcons.Check,
                    contentDescription = null,
                    tint = Color.White,
                    size = 11.dp
                )
            }
        }
    }
}

/**
 * Find the next ungranted permission category that hasn't been requested yet.
 * Skips background location if foreground location isn't granted first.
 */
private fun findNextUngranted(
    categories: List<PermissionCategory>,
    alreadyRequested: Set<PermissionType>
): PermissionCategory? {
    return categories.firstOrNull { category ->
        !category.isGranted &&
        category.type !in alreadyRequested &&
        // Background location can only be requested after foreground location is granted
        (category.type != PermissionType.BACKGROUND_LOCATION ||
            categories.any { it.type == PermissionType.PRECISE_LOCATION && it.isGranted })
    }
}

private fun getPermissionIcon(permissionType: PermissionType): String {
    return when (permissionType) {
        PermissionType.NEARBY_DEVICES -> FaIcons.Bluetooth
        PermissionType.PRECISE_LOCATION -> FaIcons.LocationDot
        PermissionType.BACKGROUND_LOCATION -> FaIcons.LocationDot
        PermissionType.MICROPHONE -> FaIcons.Microphone
        PermissionType.NOTIFICATIONS -> FaIcons.Bell
        PermissionType.BATTERY_OPTIMIZATION -> FaIcons.Bolt
        PermissionType.OTHER -> FaIcons.Gear
    }
}
