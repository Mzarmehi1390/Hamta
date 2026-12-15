package com.roman.zemzeme.features.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

object ImageUtils {
    fun downscaleAndSaveToAppFiles(context: Context, uri: Uri, maxDim: Int = 512, quality: Int = 85): String? {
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
            val oriented = if (exifRotation != 0) rotateBitmap(original, exifRotation) else original
            val w = oriented.width
            val h = oriented.height
            val scale = (maxOf(w, h).toFloat() / maxDim.toFloat()).coerceAtLeast(1f)
            val newW = (w / scale).toInt().coerceAtLeast(1)
            val newH = (h / scale).toInt().coerceAtLeast(1)
            val scaled = if (scale > 1f) Bitmap.createScaledBitmap(oriented, newW, newH, true) else oriented
            val dir = File(context.filesDir, "images/outgoing").apply { mkdirs() }
            val outFile = File(dir, "img_${System.currentTimeMillis()}.jpg")
            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, fos)
            }
            try { if (oriented !== original) original.recycle() } catch (_: Exception) {}
            try { if (scaled !== oriented) oriented.recycle() } catch (_: Exception) {}
            return outFile.absolutePath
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

    fun downscalePathAndSaveToAppFiles(context: Context, path: String, maxDim: Int = 512, quality: Int = 85): String? {
        return try {
            val original = decodeSampledFile(path, maxDim) ?: return null
            val exifRotation = getRotationDegreesFromExif(path)
            val oriented = if (exifRotation != 0) rotateBitmap(original, exifRotation) else original

            val w = oriented.width
            val h = oriented.height
            val scale = (maxOf(w, h).toFloat() / maxDim.toFloat()).coerceAtLeast(1f)
            val newW = (w / scale).toInt().coerceAtLeast(1)
            val newH = (h / scale).toInt().coerceAtLeast(1)
            val scaled = if (scale > 1f) Bitmap.createScaledBitmap(oriented, newW, newH, true) else oriented
            val dir = File(context.filesDir, "images/outgoing").apply { mkdirs() }
            val outFile = File(dir, "img_${System.currentTimeMillis()}.jpg")
            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, fos)
            }
            try { if (oriented !== original) original.recycle() } catch (_: Exception) {}
            try { if (scaled !== oriented) oriented.recycle() } catch (_: Exception) {}
            outFile.absolutePath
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
     * Decode a bitmap with inSampleSize so huge images cannot exhaust memory,
     * while keeping enough resolution for the final downscale.
     *
     * Modern 48–108 MP camera photos legitimately exceed the old pixel cap;
     * sampling already bounds memory, so only reject unreadable bounds instead
     * of silently dropping the user's photo.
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
        val sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDim) ?: return null
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(path, options)
    }

    private fun computeInSampleSize(width: Int, height: Int, maxDim: Int): Int? {
        if (width <= 0 || height <= 0) return null
        var sample = 1
        val desired = maxOf(maxDim * 2, 1024)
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
