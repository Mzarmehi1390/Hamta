package app.hamta.messenger.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.NoEncryption
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Warning as OutlinedWarning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import app.hamta.messenger.ui.theme.NunitoFontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamta.messenger.R
import app.hamta.messenger.ui.theme.FaIcon
import app.hamta.messenger.ui.theme.FaIcons
import app.hamta.messenger.core.ui.component.button.CloseButton
import app.hamta.messenger.core.ui.component.sheet.HamtaBottomSheet
import app.hamta.messenger.ui.theme.ClayButton
import app.hamta.messenger.ui.theme.HamtaElevation
import app.hamta.messenger.ui.theme.claySurface
import app.hamta.messenger.ui.theme.extendedColors
import app.hamta.messenger.ui.theme.isAppInDarkTheme

private data class SecurityStatusInfo(
    val text: String,
    val icon: String,
    val tint: Color
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecurityVerificationSheet(
    isPresented: Boolean,
    onDismiss: () -> Unit,
    viewModel: ChatViewModel,
    modifier: Modifier = Modifier
) {
    if (!isPresented) return

    val peerID by viewModel.selectedPrivateChatPeer.collectAsStateWithLifecycle()
    val verifiedFingerprints by viewModel.verifiedFingerprints.collectAsStateWithLifecycle()
    val peerSessionStates by viewModel.peerSessionStates.collectAsStateWithLifecycle()

    val colorScheme = MaterialTheme.colorScheme
    val isDark = isAppInDarkTheme()
    val accent = colorScheme.tertiary
    val boxColor = if (isDark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.05f)
    val peerHexRegex = remember { Regex("^[0-9a-fA-F]{16}$") }

    HamtaBottomSheet(
        modifier = modifier,
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SecurityVerificationHeader(
                accent = accent,
                onClose = onDismiss
            )

            if (peerID == null) {
                Text(
                    text = stringResource(R.string.fingerprint_no_peer),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = NunitoFontFamily),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                )
            } else {
                val selectedPeerID = peerID!!
                val displayName = viewModel.resolvePeerDisplayNameForFingerprint(selectedPeerID)
                val fingerprint = viewModel.getPeerFingerprintForDisplay(selectedPeerID)
                val isVerified = fingerprint != null && verifiedFingerprints.contains(fingerprint)
                val sessionState = peerSessionStates[selectedPeerID]
                val statusInfo = buildStatusInfo(
                    isVerified = isVerified,
                    sessionState = sessionState,
                    accent = accent
                )

                SecurityStatusCard(
                    displayName = displayName,
                    accent = accent,
                    boxColor = boxColor,
                    statusInfo = statusInfo
                )

                FingerprintBlock(
                    title = stringResource(R.string.fingerprint_their),
                    fingerprint = fingerprint,
                    boxColor = boxColor,
                    accent = accent
                )

                FingerprintBlock(
                    title = stringResource(R.string.fingerprint_yours),
                    fingerprint = viewModel.getMyFingerprint(),
                    boxColor = boxColor,
                    accent = accent
                )

                SecurityVerificationActions(
                    isVerified = isVerified,
                    fingerprint = fingerprint,
                    displayName = displayName,
                    accent = accent,
                    canStartHandshake = fingerprint == null && selectedPeerID.matches(peerHexRegex),
                    onStartHandshake = { viewModel.meshService.initiateNoiseHandshake(selectedPeerID) },
                    onVerify = { fp -> viewModel.verifyFingerprintValue(fp) },
                    onUnverify = { fp -> viewModel.unverifyFingerprintValue(fp) }
                )
            }
        }
    }
}

@Composable
private fun SecurityVerificationHeader(
    accent: Color,
    onClose: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.security_verification_title),
            style = MaterialTheme.typography.titleSmall.copy(
                fontFamily = NunitoFontFamily,
                fontWeight = FontWeight.Bold
            ),
            color = accent
        )
        Spacer(modifier = Modifier.weight(1f))
        CloseButton(onClick = onClose)
    }
}

@Composable
private fun buildStatusInfo(
    isVerified: Boolean,
    sessionState: String?,
    accent: Color
): SecurityStatusInfo {
    val text = when {
        isVerified -> stringResource(R.string.fingerprint_status_verified)
        sessionState == "established" -> stringResource(R.string.fingerprint_status_encrypted)
        sessionState == "handshaking" -> stringResource(R.string.fingerprint_status_handshaking)
        sessionState == "failed" -> stringResource(R.string.fingerprint_status_failed)
        else -> stringResource(R.string.fingerprint_status_uninitialized)
    }
    val icon = when {
        isVerified -> FaIcons.CheckCircle
        sessionState == "handshaking" -> FaIcons.ArrowsRotate
        sessionState == "failed" -> FaIcons.TriangleWarning
        sessionState == "established" -> FaIcons.Lock
        else -> FaIcons.LockOpen
    }
    val tint = when {
        isVerified -> MaterialTheme.colorScheme.tertiary
        sessionState == "failed" -> MaterialTheme.colorScheme.error
        sessionState == "handshaking" -> MaterialTheme.extendedColors.solarOrange
        sessionState == "established" -> MaterialTheme.colorScheme.tertiary
        else -> accent.copy(alpha = 0.6f)
    }
    return SecurityStatusInfo(text, icon, tint)
}

@Composable
private fun SecurityStatusCard(
    displayName: String,
    accent: Color,
    boxColor: Color,
    statusInfo: SecurityStatusInfo
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .claySurface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                elevation = HamtaElevation.Low
            )
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FaIcon(
            glyph = statusInfo.icon,
            contentDescription = null,
            tint = statusInfo.tint,
            size = 20.dp
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(
                text = displayName,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = NunitoFontFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = accent
            )
            Text(
                text = statusInfo.text,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = NunitoFontFamily
                ),
                color = accent.copy(alpha = 0.8f)
            )
        }
    }
}

@Composable
private fun SecurityVerificationActions(
    isVerified: Boolean,
    fingerprint: String?,
    displayName: String,
    accent: Color,
    canStartHandshake: Boolean,
    onStartHandshake: () -> Unit,
    onVerify: (String) -> Unit,
    onUnverify: (String) -> Unit
) {
    if (canStartHandshake) {
        ClayButton(
            onClick = onStartHandshake,
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.tertiary,
            contentColor = MaterialTheme.colorScheme.onTertiary
        ) {
            Text(
                text = stringResource(R.string.fingerprint_start_handshake),
                fontFamily = NunitoFontFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }

    if (isVerified) {
        VerificationStatusRow(
            icon = FaIcons.CheckCircle,
            iconTint = MaterialTheme.colorScheme.tertiary,
            text = stringResource(R.string.fingerprint_verified_label),
            textTint = MaterialTheme.colorScheme.tertiary
        )
        Text(
            text = stringResource(R.string.fingerprint_verified_message),
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = NunitoFontFamily
            ),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center
        )
        ClayButton(
            onClick = { fingerprint?.let(onUnverify) },
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError
        ) {
            Text(
                text = stringResource(R.string.verify_remove),
                fontFamily = NunitoFontFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    } else {
        val warning = MaterialTheme.extendedColors.solarOrange
        VerificationStatusRow(
            icon = FaIcons.TriangleWarning,
            iconTint = warning,
            text = stringResource(R.string.fingerprint_not_verified_label),
            textTint = warning
        )
        Text(
            text = stringResource(R.string.fingerprint_not_verified_message_fmt, displayName),
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = NunitoFontFamily
            ),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center
        )
        if (fingerprint != null) {
            ClayButton(
                onClick = { onVerify(fingerprint) },
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.tertiary,
                contentColor = MaterialTheme.colorScheme.onTertiary
            ) {
                Text(
                    text = stringResource(R.string.fingerprint_mark_verified),
                    fontFamily = NunitoFontFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun VerificationStatusRow(
    icon: String,
    iconTint: Color,
    text: String,
    textTint: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        FaIcon(
            glyph = icon,
            contentDescription = null,
            tint = iconTint,
            size = 16.dp
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontFamily = NunitoFontFamily,
                fontWeight = FontWeight.Bold
            ),
            color = textTint
        )
    }
}

@Composable
private fun FingerprintBlock(
    title: String,
    fingerprint: String?,
    boxColor: Color,
    accent: Color
) {
    val clipboardManager = LocalClipboardManager.current
    var showMenu by remember(fingerprint) { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = NunitoFontFamily,
                fontWeight = FontWeight.Bold
            ),
            color = accent.copy(alpha = 0.8f)
        )
        if (fingerprint != null) {
            Column {
                Text(
                    text = formatFingerprint(fingerprint),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = NunitoFontFamily,
                        fontSize = 14.sp
                    ),
                    color = accent,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = {},
                            onLongClick = { showMenu = true }
                        )
                        .background(boxColor, shape = MaterialTheme.shapes.small)
                        .padding(16.dp),
                )
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(text = stringResource(R.string.fingerprint_copy)) },
                        onClick = {
                            clipboardManager.setText(AnnotatedString(fingerprint))
                            showMenu = false
                        }
                    )
                }
            }
        } else {
            Text(
                text = stringResource(R.string.fingerprint_pending),
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = NunitoFontFamily),
                color = MaterialTheme.extendedColors.solarOrange,
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

private fun formatFingerprint(fingerprint: String): String {
    val upper = fingerprint.uppercase()
    val sb = StringBuilder()
    upper.forEachIndexed { index, c ->
        if (index > 0 && index % 4 == 0) {
            if (index % 16 == 0) sb.append('\n') else sb.append(' ')
        }
        sb.append(c)
    }
    return sb.toString()
}
