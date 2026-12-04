package com.farzan.slicestitch.data

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import kotlin.math.roundToInt

/**
 * Decoding, slicing/stitching and persistence helpers.
 *
 * All heavy work runs on background dispatchers (callers are responsible for that).
 */
object ImageRepository {

    private const val TAG = "SliceStitch/ImageRepo"

    /** Upper bound on decoded pixels (~20 MP ≈ 80 MB ARGB_8888) to avoid OOM on huge photos. */
    private const val MAX_PIXELS = 20_000_000L

    private const val SAVE_DIRECTORY = "SliceStitch"

    /**
     * Decodes [uri] with EXIF rotation applied, downsampling if necessary so the
     * decoded bitmap stays within [MAX_PIXELS].
     */
    fun decodeScaled(context: Context, uri: Uri): Bitmap? {
        Log.d(TAG, "decodeScaled called with uri=$uri scheme=${uri.scheme}")
        val resolver = context.contentResolver

        // For PickVisualMedia URIs (content://), we may need persistable permission
        if (uri.scheme == "content") {
            try {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(uri, flags)
                Log.d(TAG, "takePersistableUriPermission succeeded")
            } catch (e: SecurityException) {
                Log.w(TAG, "takePersistableUriPermission failed (may not be needed): ${e.message}")
            } catch (e: Exception) {
                Log.w(TAG, "takePersistableUriPermission error: ${e.message}")
            }
        }

        // First, try to copy to a temp file to avoid stream/URI issues with PickVisualMedia.
        val tempFile = copyToTempFile(resolver, uri)
        val sourceUri = tempFile?.let { Uri.fromFile(it) } ?: uri
        val closeSource = tempFile != null

        Log.d(TAG, "Using sourceUri=$sourceUri (fromTemp=$closeSource)")

        try {
            return decodeFromUri(resolver, sourceUri)
        } finally {
            if (closeSource) {
                tempFile.delete()
                Log.d(TAG, "Deleted temp file")
            }
        }
    }

    private fun decodeFromUri(resolver: ContentResolver, uri: Uri): Bitmap? {
        Log.d(TAG, "decodeFromUri: reading bounds for $uri")
        // 1) Read bounds only.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsOk = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                Log.d(TAG, "Got input stream for bounds")
                BitmapFactory.decodeStream(stream, null, bounds)
            }
        }.getOrNull()
        if (boundsOk == null || bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            Log.e(TAG, "Failed to read bounds for $uri (boundsOk=$boundsOk, w=${bounds.outWidth}, h=${bounds.outHeight})")
            return null
        }
        Log.d(TAG, "Bounds: ${bounds.outWidth}x${bounds.outHeight}")

        // 2) Compute a sample size that keeps us inside the pixel budget.
        var sampleSize = 1
        var width = bounds.outWidth
        var height = bounds.outHeight
        while (width.toLong() * height.toLong() > MAX_PIXELS) {
            sampleSize *= 2
            width /= 2
            height /= 2
        }
        Log.d(TAG, "Decoding ${bounds.outWidth}x${bounds.outHeight} with sampleSize=$sampleSize")

        // 3) Decode for real.
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                Log.d(TAG, "Got input stream for decode")
                BitmapFactory.decodeStream(stream, null, options)
            }
        }.getOrNull() ?: run {
            Log.e(TAG, "BitmapFactory.decodeStream returned null for $uri")
            return null
        }
        Log.d(TAG, "Decoded bitmap: ${bitmap.width}x${bitmap.height}")

        // 4) Honour EXIF orientation (matters for camera photos picked from files).
        val degrees = readExifRotation(resolver, uri)
        Log.d(TAG, "EXIF rotation: $degrees degrees")
        return if (degrees == 0) bitmap else rotate(bitmap, degrees)
    }

    /** Copies the content at [uri] to a temp file, returns the file or null on failure. */
    private fun copyToTempFile(resolver: ContentResolver, uri: Uri): File? {
        Log.d(TAG, "copyToTempFile: attempting to copy $uri")
        return runCatching {
            val input = resolver.openInputStream(uri) ?: run {
                Log.e(TAG, "openInputStream returned null for $uri")
                return@runCatching null
            }
            val tempFile = File.createTempFile("slicestitch_", ".tmp")
            tempFile.deleteOnExit()
            Log.d(TAG, "Created temp file: ${tempFile.absolutePath}")
            input.use { inputStream ->
                FileOutputStream(tempFile).use { output ->
                    val bytesCopied = inputStream.copyTo(output)
                    Log.d(TAG, "Copied $bytesCopied bytes to temp file")
                }
            }
            tempFile
        }.getOrNull()
    }

    // ... rest of the file unchanged

    /**
     * Removes the full-width horizontal slice [topY]..[bottomY] from [source] and
     * stitches everything above and below it back together.
     *
     * @return the stitched bitmap, or null when the slice is empty (< 1 px tall).
     */
    fun stitch(source: Bitmap, topY: Float, bottomY: Float): Bitmap? {
        val top = topY.roundToInt().coerceIn(0, source.height - 1)
        val bottom = bottomY.roundToInt().coerceIn(top + 1, source.height)
        if (bottom - top < 1) return null

        val keepTop = top
        val keepBottom = source.height - bottom
        val output = Bitmap.createBitmap(source.width, keepTop + keepBottom, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        if (keepTop > 0) {
            canvas.drawBitmap(
                source,
                Rect(0, 0, source.width, keepTop),
                Rect(0, 0, source.width, keepTop),
                null,
            )
        }
        if (keepBottom > 0) {
            canvas.drawBitmap(
                source,
                Rect(0, bottom, source.width, source.height),
                Rect(0, keepTop, source.width, keepTop + keepBottom),
                null,
            )
        }
        return output
    }

    /**
     * Saves [bitmap] as a PNG into `Pictures/SliceStitch` via MediaStore.
     * Returns true on success. Requires no runtime permissions on API 26+.
     */
    fun saveToGallery(context: Context, bitmap: Bitmap, baseName: String): Boolean {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$baseName.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/$SAVE_DIRECTORY")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val uri = runCatching {
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        }.getOrNull() ?: return false

        val ok = runCatching {
            resolver.openOutputStream(uri)?.use { stream ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                    error("PNG compression failed")
                }
            } ?: error("Could not open output stream")
            true
        }.getOrDefault(false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pendingCleared = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            runCatching { resolver.update(uri, pendingCleared, null, null) }
        }
        if (!ok) {
            runCatching { resolver.delete(uri, null, null) }
        }
        return ok
    }

    /** Writes [bitmap] into the cache directory as a PNG for the share sheet. */
    fun writeShareFile(context: Context, bitmap: Bitmap): File? {
        val dir = File(context.cacheDir, "share").apply { if (!exists()) mkdirs() }
        val file = File(dir, "slicestitch_${System.currentTimeMillis()}.png")
        return runCatching {
            FileOutputStream(file).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
            file
        }.getOrNull()
    }

    private fun readExifRotation(resolver: ContentResolver, uri: Uri): Int = runCatching {
        resolver.openInputStream(uri)?.use { stream ->
            when (
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            ) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } ?: 0
    }.getOrDefault(0)

    private fun rotate(bitmap: Bitmap, degrees: Int): Bitmap {
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

}
