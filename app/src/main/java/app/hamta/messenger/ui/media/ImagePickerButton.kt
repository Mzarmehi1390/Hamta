package app.hamta.messenger.ui.media

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import app.hamta.messenger.features.media.ImageUtils
import app.hamta.messenger.ui.theme.ClayIconButton
import app.hamta.messenger.ui.theme.FaIcon
import app.hamta.messenger.ui.theme.FaIcons
import app.hamta.messenger.ui.theme.GlassModalEffect
import java.io.File
import java.util.concurrent.Executors

// Process-level worker so picking/compressing an image completes even if the screen
// (or its composition scope) is torn down while the system picker is open.
private val imageProcessingExecutor = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "hamta-image-pick").apply { isDaemon = true }
}
private val imageMainHandler = Handler(Looper.getMainLooper())

@Composable
fun ImagePickerButton(
    modifier: Modifier = Modifier,
    onImageReady: (String) -> Unit
) {
    val context = LocalContext.current
    var capturedImagePath by remember { mutableStateOf<String?>(null) }
    var showChooser by remember { mutableStateOf(false) }
    val failureMessage = stringResource(app.hamta.messenger.R.string.image_unavailable)

    fun dispatchPickedFile(path: String, originalPathToDelete: String? = null) {
        val appContext = context.applicationContext
        imageProcessingExecutor.execute {
            val outPath = ImageUtils.downscalePathAndSaveToAppFiles(appContext, path)
                ?: ImageUtils.downscalePathAndSaveToAppFiles(context, path)
            originalPathToDelete?.let { runCatching { File(it).delete() } }
            imageMainHandler.post {
                if (!outPath.isNullOrBlank()) {
                    try {
                        onImageReady(outPath)
                    } catch (e: Exception) {
                        android.util.Log.e("ImagePickerButton", "Failed to hand off picked image", e)
                    }
                } else {
                    Toast.makeText(appContext, failureMessage, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun prepareAndSend(uri: Uri) {
        val appContext = context.applicationContext
        imageProcessingExecutor.execute {
            // Try the application context first; fall back to the Activity context if the
            // gallery only granted the URI to it.
            val outPath = ImageUtils.downscaleAndSaveToAppFiles(appContext, uri)
                ?: ImageUtils.downscaleAndSaveToAppFiles(context, uri)
            imageMainHandler.post {
                if (!outPath.isNullOrBlank()) {
                    try {
                        onImageReady(outPath)
                    } catch (e: Exception) {
                        android.util.Log.e("ImagePickerButton", "Failed to hand off picked image", e)
                    }
                } else {
                    Toast.makeText(appContext, failureMessage, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            prepareAndSend(uri)
        }
    }
    
    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val path = capturedImagePath
        if (success && !path.isNullOrBlank()) {
            dispatchPickedFile(path, originalPathToDelete = path)
        } else {
            // Cleanup on cancel/failure
            path?.let { runCatching { File(it).delete() } }
        }
        capturedImagePath = null
    }

    fun startCameraCapture() {
        try {
            val dir = File(context.filesDir, "images/outgoing").apply { mkdirs() }
            val file = File(dir, "camera_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(
                context,
                context.packageName + ".fileprovider",
                file
            )
            capturedImagePath = file.absolutePath
            takePictureLauncher.launch(uri)
        } catch (e: Exception) {
            android.util.Log.e("ImagePickerButton", "Camera capture failed", e)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            startCameraCapture()
        }
    }

    if (showChooser) {
        GlassModalEffect()
        AlertDialog(
            onDismissRequest = { showChooser = false },
            title = { Text(stringResource(app.hamta.messenger.R.string.pick_image)) },
            text = null,
            confirmButton = {
                TextButton(onClick = {
                    showChooser = false
                    imagePicker.launch("image/*")
                }) { Text(stringResource(app.hamta.messenger.R.string.action_gallery)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showChooser = false
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                        startCameraCapture()
                    } else {
                        permissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                }) { Text(stringResource(app.hamta.messenger.R.string.action_camera)) }
            }
        )
    }

    ClayIconButton(
        onClick = { showChooser = true },
        modifier = modifier,
        size = 40.dp,
        shape = CircleShape,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
    ) {
        FaIcon(
            glyph = FaIcons.Camera,
            contentDescription = stringResource(app.hamta.messenger.R.string.pick_image),
            size = 18.dp,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
        )
    }
}
