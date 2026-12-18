package app.hamta.messenger.ui.media

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Attachment
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import app.hamta.messenger.R
import app.hamta.messenger.features.file.FileUtils
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import app.hamta.messenger.ui.theme.ClayIconButton
import app.hamta.messenger.ui.theme.FaIcon
import app.hamta.messenger.ui.theme.FaIcons

@Composable
fun FilePickerButton(
    modifier: Modifier = Modifier,
    onFileReady: (String) -> Unit
) {
    val context = LocalContext.current

    // Use SAF - supports all file types
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            // Persist temporary read permission so we can copy
            try { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            val path = FileUtils.copyFileForSending(context, uri)
            if (!path.isNullOrBlank()) onFileReady(path)
        }
    }

    ClayIconButton(
        onClick = {
            // Allow any MIME type; user asked to choose between image or file at higher level UI
            filePicker.launch(arrayOf("*/*"))
        },
        modifier = modifier,
        size = 40.dp,
        shape = CircleShape,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
    ) {
        FaIcon(
            glyph = FaIcons.Paperclip,
            contentDescription = stringResource(R.string.cd_pick_file),
            size = 18.dp,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
        )
    }
}
