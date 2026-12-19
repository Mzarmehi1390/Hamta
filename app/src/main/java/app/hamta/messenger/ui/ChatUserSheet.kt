package app.hamta.messenger.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import app.hamta.messenger.R
import app.hamta.messenger.core.ui.component.sheet.HamtaBottomSheet
import app.hamta.messenger.model.HamtaMessage
import app.hamta.messenger.model.HamtaMessageType
import app.hamta.messenger.ui.theme.BASE_FONT_SIZE
import app.hamta.messenger.ui.theme.HamtaElevation
import app.hamta.messenger.ui.theme.HamtaShapes
import app.hamta.messenger.ui.theme.NunitoFontFamily
import app.hamta.messenger.ui.theme.claySurface

/**
 * User Action Sheet for selecting actions on a specific user (copy message, block).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatUserSheet(
    isPresented: Boolean,
    onDismiss: () -> Unit,
    targetNickname: String,
    selectedMessage: HamtaMessage? = null,
    viewModel: ChatViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val isDark = colorScheme.background.red + colorScheme.background.green + colorScheme.background.blue < 1.5f
    val standardRed = Color(0xFFFF3B30)
    val standardGrey = if (isDark) Color(0xFFB8B8BD) else Color(0xFF55555A)

    if (isPresented) {
        HamtaBottomSheet(
            onDismissRequest = onDismiss,
            modifier = modifier
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.at_nickname, targetNickname),
                    fontSize = 18.sp,
                    fontFamily = NunitoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = colorScheme.onSurface
                )

                Text(
                    text = if (selectedMessage != null) stringResource(R.string.choose_action_message_or_user) else stringResource(R.string.choose_action_user),
                    fontSize = 12.sp,
                    fontFamily = NunitoFontFamily,
                    color = colorScheme.onSurface.copy(alpha = 0.7f)
                )

                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val message = selectedMessage
                    val isMedia = message != null && (
                        message.type == HamtaMessageType.Image ||
                            message.type == HamtaMessageType.Audio ||
                            message.type == HamtaMessageType.File
                        )
                    // Copy message text: always available for text messages.
                    if (message != null && !isMedia && message.content.isNotBlank()) {
                        item {
                            UserActionRow(
                                title = stringResource(R.string.action_copy_message_title),
                                subtitle = stringResource(R.string.action_copy_message_subtitle),
                                titleColor = standardGrey,
                                containerColor = colorScheme.primary.copy(alpha = if (isDark) 0.16f else 0.10f),
                                onClick = {
                                    val copied = copyToClipboard(context, message.content)
                                    val msg = context.getString(
                                        if (copied) R.string.copied_to_clipboard else R.string.action_copy_message_title
                                    )
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    onDismiss()
                                }
                            )
                        }
                    }

                    // Only show user actions for other users' messages or when no message is selected
                    if (selectedMessage?.sender != viewModel.nickname.value) {
                        item {
                            UserActionRow(
                                title = stringResource(R.string.action_block_title, targetNickname),
                                subtitle = stringResource(R.string.action_block_subtitle),
                                titleColor = standardRed,
                                containerColor = standardRed.copy(alpha = if (isDark) 0.16f else 0.08f),
                                onClick = {
                                    val selectedLocationChannel = viewModel.selectedLocationChannel.value
                                    if (selectedLocationChannel is app.hamta.messenger.geohash.ChannelID.Location) {
                                        viewModel.blockUserInGeohash(targetNickname)
                                    } else {
                                        viewModel.sendMessage("/block $targetNickname")
                                    }
                                    onDismiss()
                                }
                            )
                        }
                    }
                }

                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(HamtaShapes.ButtonRadius),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorScheme.secondary.copy(alpha = 0.12f),
                        contentColor = colorScheme.onSurface
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.cancel_lower),
                        fontSize = BASE_FONT_SIZE.sp,
                        fontFamily = NunitoFontFamily
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

private fun copyToClipboard(context: Context, text: String): Boolean {
    return try {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("Hamta message", text))
        true
    } catch (_: Exception) {
        false
    }
}

@Composable
private fun UserActionRow(
    title: String,
    subtitle: String,
    titleColor: Color,
    containerColor: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = Color.Transparent,
        shape = RoundedCornerShape(HamtaShapes.CardRadius),
        modifier = Modifier
            .fillMaxWidth()
            .claySurface(
                shape = RoundedCornerShape(HamtaShapes.CardRadius),
                color = containerColor,
                elevation = HamtaElevation.Low
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                fontSize = BASE_FONT_SIZE.sp,
                fontFamily = NunitoFontFamily,
                fontWeight = FontWeight.Medium,
                color = titleColor
            )

            Text(
                text = subtitle,
                fontSize = 12.sp,
                fontFamily = NunitoFontFamily,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
        }
    }
}
