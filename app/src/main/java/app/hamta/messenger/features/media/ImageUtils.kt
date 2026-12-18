package app.hamta.messenger.features.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

object ImageUtils {
    /** Longest side of an outgoing photo. 1080 keeps text and faces readable. */
    private const val DEFAULT_MAX_DIM = 1080

    /** JPEG quality we start from before tightening to hit [TARGET_MAX_BYTES]. */
    private const val DEFAULT_QUALITY = 82

    /**
     * Upper bound for one outgoing photo. Every transport (BLE fragments, P2P
     * chunks, Nostr gift wraps) has to carry these bytes, and staying under
     * ~180 KB keeps a photo within a handful of chunks so it reliably arrives.
     */
    private const val TARGET_MAX_BYTES = 180 * 1024

    fun downscaleAndSaveToAppFiles(
        context: Context,
        uri: Uri,
        maxDim: Int = DEFAULT_MAX_DIM,
        quality: Int = DEFAULT_QUALITY
    ): String? {
        var tempFile: File? = null
        try {
            // Copy the picked content to a private temp file first. This makes EXIF
            // reads and repeated decodes reliable across all gallery/document providers
            // (some only allow a single sequential read of their stream).
            val resolver = context.contentResolver
            val temp = File(context.cacheDir, "pick_${System.currentTimeMillis()}.img")
            tempFile = temp
            val copied = try {
                resolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(temp).use { out -> input.copyTo(out) }
                } != null && temp.length() > 0L
            } catch (_: Exception) {
                false
            }
            if (copied) {
                downscalePathAndSaveToAppFiles(context, temp.absolutePath, maxDim, quality)?.let {
                    return it
                }
            }

            // Fallback: decode straight from the provider stream
            val exifRotation = resolver.openInputStream(uri)?.use { getRotationDegreesFromExif(it) } ?: 0
            val original = decodeSampledStream(context, uri, maxDim) ?: return null
            return saveBoundedJpeg(context, original, exifRotation, maxDim, quality)
        } catch (e: OutOfMemoryError) {
            android.util.Log.e("ImageUtils", "Image too large to decode safely", e)
            return null
        } catch (e: Exception) {
            android.util.Log.e("ImageUtils", "Failed to downscale picked image: ${e.message}")
            return null
        } finally {
            runCatching { tempFile?.delete() }
        }
    }

    fun downscalePathAndSaveToAppFiles(
        context: Context,
        path: String,
        maxDim: Int = DEFAULT_MAX_DIM,
        quality: Int = DEFAULT_QUALITY
    ): String? {
        return try {
            val original = decodeSampledFile(path, maxDim) ?: return null
            saveBoundedJpeg(context, original, getRotationDegreesFromExif(path), maxDim, quality)
        } catch (e: OutOfMemoryError) {
            android.util.Log.e("ImageUtils", "Image too large to decode safely", e)
            null
        } catch (e: Exception) {
            android.util.Log.e("ImageUtils", "Failed to downscale image path: ${e.message}")
            null
        }
    }

    fun loadBitmapWithExifOrientation(path: String): Bitmap? {
        return try {
            val base = BitmapFactory.decodeFile(path) ?: return null
            val rotation = getRotationDegreesFromExif(path)
            if (rotation != 0) rotateBitmap(base, rotation) else base
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Orient, scale and compress [source] so the written JPEG stays under
     * [TARGET_MAX_BYTES]. Quality is lowered step by step and, if that is still
     * not enough, the bitmap is scaled down again - so a large or noisy picture
     * is delivered instead of silently failing.
     */
    private fun saveBoundedJpeg(
        context: Context,
        source: Bitmap,
        exifRotation: Int,
        maxDim: Int,
        quality: Int
    ): String? {
        var bitmap = if (exifRotation != 0) rotateBitmap(source, exifRotation) else source
        if (bitmap !== source) runCatching { source.recycle() }

        bitmap = scaleToMaxDim(bitmap, maxDim)
        val dir = File(context.filesDir, "images/outgoing").apply { mkdirs() }
        val outFile = File(dir, "img_${System.currentTimeMillis()}.jpg")

        var currentQuality = quality.coerceIn(40, 95)
        var scaled = bitmap
        try {
            while (true) {
                FileOutputStream(outFile).use { fos ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, currentQuality, fos)
                }
                val size = outFile.length()
                if (size in 1..TARGET_MAX_BYTES.toLong()) return outFile.absolutePath
                when {
                    currentQuality > 45 -> currentQuality -= 12
                    scaled.width > 480 -> {
                        val next = scaleToMaxDim(scaled, (maxOf(scaled.width, scaled.height) * 3) / 4)
                        if (next !== scaled) runCatching { scaled.recycle() }
                        scaled = next
                        currentQuality = (currentQuality + 8).coerceAtMost(82)
                    }
                    else -> {
                        // Already tiny but still over the bound: accept the file
                        // rather than dropping the user's photo.
                        android.util.Log.w(
                            "ImageUtils",
                            "Photo still ${size}B after compression; sending as is"
                        )
                        return outFile.absolutePath
                    }
                }
            }
        } finally {
            if (scaled !== bitmap) runCatching { scaled.recycle() }
            runCatching { bitmap.recycle() }
        }
    }

    private fun scaleToMaxDim(bitmap: Bitmap, maxDim: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / longest.toFloat()
        val w = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val h = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }

    /**
     * Decode a bitmap with inSampleSize so huge images cannot exhaust memory,
     * while keeping enough resolution for the final downscale.
     *
     * Modern 48-108 MP camera photos legitimately exceed any pixel cap;
     * sampling already bounds memory, so only unreadable bounds are rejected
     * instead of silently dropping the user's photo.
     */
    private fun decodeSampledStream(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        val sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDim) ?: return null
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    private fun decodeSampledFile(path: String, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
        if (sample != null) {
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(path, options)?.let { return it }
        }
        // BitmapFactory does not understand every format a gallery can hand us
        // (HEIF/HEIC from recent cameras, some WEBP variants). ImageDecoder does,
        // so it is the fallback rather than an outright failure.
        return decodeWithImageDecoder(path, maxDim)
    }

    private fun decodeWithImageDecoder(path: String, maxDim: Int): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return try {
            val source = ImageDecoder.createSource(File(path))
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = false
                val longest = maxOf(info.size.width, info.size.height)
                if (longest > maxDim * 2) {
                    val ratio = (maxDim * 2).toFloat() / longest.toFloat()
                    decoder.setTargetSize(
                        (info.size.width * ratio).toInt().coerceAtLeast(1),
                        (info.size.height * ratio).toInt().coerceAtLeast(1)
                    )
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("ImageUtils", "ImageDecoder fallback failed: ${e.message}")
            null
        }
    }

    private fun computeInSampleSize(width: Int, height: Int, maxDim: Int): Int? {
        if (width <= 0 || height <= 0) return null
        var sample = 1
        val desired = maxOf(maxDim, 1024)
        val maxSide = maxOf(width, height)
        while (maxSide / (sample * 2) >= desired) {
            sample *= 2
        }
        return sample
    }

    private fun rotateBitmap(src: Bitmap, degrees: Int): Bitmap {
        return try {
            val m = Matrix()
            m.postRotate(degrees.toFloat())
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true).also {
                try { src.recycle() } catch (_: Exception) {}
            }
        } catch (_: Exception) {
            src
        }
    }

    private fun getRotationDegreesFromExif(path: String): Int = try {
        val exif = ExifInterface(path)
        orientationToDegrees(exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL))
    } catch (_: Exception) { 0 }

    private fun getRotationDegreesFromExif(stream: InputStream): Int = try {
        val exif = ExifInterface(stream)
        orientationToDegrees(exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL))
    } catch (_: Exception) { 0 }

    private fun orientationToDegrees(orientation: Int): Int = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90
        ExifInterface.ORIENTATION_ROTATE_180 -> 180
        ExifInterface.ORIENTATION_ROTATE_270 -> 270
        ExifInterface.ORIENTATION_TRANSPOSE -> 90
        ExifInterface.ORIENTATION_TRANSVERSE -> 270
        else -> 0
    }
}
