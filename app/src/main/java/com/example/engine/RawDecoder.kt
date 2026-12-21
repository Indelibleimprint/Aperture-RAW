package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.example.data.model.ExifMetadata
import com.example.data.model.PhotoItem
import com.example.data.model.PhotoSourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Real multi-stage image & camera RAW decoder.
 * - Handles bundled starter photos, standard JPEG/PNG/HEIF/WebP, and DNG/RAW files.
 * - For proprietary RAW files (.cr2, .nef, .arw, .raf, .rw2, .orf, .pef, .srw), first tries
 *   Android's native ImageDecoder/BitmapFactory (which supports DNG & many camera RAWs on modern APIs)
 *   and falls back to extracting the largest embedded JPEG preview stream from the RAW container.
 */
object RawDecoder {

    private val rawExtensions = setOf(
        "dng", "cr2", "cr3", "nef", "nrw", "arw", "srf", "sr2",
        "raf", "rw2", "orf", "pef", "srw", "raw", "tif", "tiff",
    )

    val supportedRawMimeTypes = arrayOf(
        "image/x-adobe-dng",
        "image/x-canon-cr2",
        "image/x-canon-cr3",
        "image/x-nikon-nef",
        "image/x-sony-arw",
        "image/x-fuji-raf",
        "image/x-panasonic-rw2",
        "image/x-olympus-orf",
        "image/x-pentax-pef",
        "image/tiff",
        "image/*",
        "application/octet-stream",
    )

    suspend fun importUriToLibrary(context: Context, uri: Uri): PhotoItem? =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                val (displayName, sizeBytes) = queryFileMeta(context, uri)
                val ext = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                val mime = resolver.getType(uri).orEmpty().lowercase(Locale.ROOT)
                val isRaw = ext in rawExtensions || mime.contains("dng") ||
                    mime.contains("raw") || mime.contains("tiff")

                val safeExt = if (ext.isNotBlank() && ext.length <= 5) ext else if (isRaw) "dng" else "jpg"
                val importDir = File(context.filesDir, "imported").apply { mkdirs() }
                val photoId = "photo_${UUID.randomUUID().toString().take(8)}"
                val localFile = File(importDir, "$photoId.$safeExt")

                resolver.openInputStream(uri)?.use { input ->
                    localFile.outputStream().use { output ->
                        input.copyTo(output, bufferSize = 32 * 1024)
                    }
                } ?: return@runCatching null

                val actualSize = if (sizeBytes > 0L) sizeBytes else localFile.length()
                val exif = extractExif(localFile, ext.uppercase(Locale.ROOT), mime, isRaw, actualSize)
                val decoded = decodeFile(localFile, maxLongEdge = 1280)
                val finalWidth = if (exif.width > 0) exif.width else decoded?.width ?: 0
                val finalHeight = if (exif.height > 0) exif.height else decoded?.height ?: 0
                decoded?.recycle()

                val cleanTitle = displayName
                    .substringBeforeLast('.')
                    .replace('_', ' ')
                    .replace('-', ' ')
                    .ifBlank { if (isRaw) "RAW Capture" else "Imported Photo" }
                    .take(40)

                val formatLabel = when {
                    ext.isNotBlank() -> ext.uppercase(Locale.ROOT)
                    mime.contains("png") -> "PNG"
                    mime.contains("webp") -> "WEBP"
                    mime.contains("heif") || mime.contains("heic") -> "HEIF"
                    else -> "JPG"
                }

                PhotoItem(
                    id = photoId,
                    title = cleanTitle,
                    sourceType = PhotoSourceType.IMPORTED_URI,
                    uriString = localFile.absolutePath,
                    isRaw = isRaw,
                    formatLabel = formatLabel,
                    width = finalWidth,
                    height = finalHeight,
                    addedAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                    exif = exif.copy(width = finalWidth, height = finalHeight, formatLabel = formatLabel),
                )
            }.getOrNull()
        }

    suspend fun loadBitmap(
        context: Context,
        photo: PhotoItem,
        maxLongEdge: Int,
    ): Bitmap? = withContext(Dispatchers.IO) {
        when (photo.sourceType) {
            PhotoSourceType.SAMPLE -> {
                val resName = photo.drawableName ?: return@withContext null
                val resId = context.resources.getIdentifier(resName, "drawable", context.packageName)
                if (resId == 0) return@withContext null
                decodeResource(context, resId, maxLongEdge)
            }
            PhotoSourceType.IMPORTED_URI -> {
                val path = photo.uriString ?: return@withContext null
                val file = File(path)
                if (file.exists()) {
                    decodeFile(file, maxLongEdge)
                } else {
                    null
                }
            }
        }
    }

    suspend fun resolveSampleDimensions(context: Context, photo: PhotoItem): Pair<Int, Int> =
        withContext(Dispatchers.IO) {
            val resName = photo.drawableName ?: return@withContext 0 to 0
            val resId = context.resources.getIdentifier(resName, "drawable", context.packageName)
            if (resId == 0) return@withContext 0 to 0
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(context.resources, resId, opts)
            opts.outWidth to opts.outHeight
        }

    private fun decodeResource(context: Context, resId: Int, maxLongEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(context.resources, resId, bounds)
        val sample = if (maxLongEdge > 0) calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxLongEdge) else 1
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = false
        }
        val bmp = BitmapFactory.decodeResource(context.resources, resId, opts) ?: return null
        return scaleDownIfNeeded(bmp, maxLongEdge)
    }

    private fun decodeFile(file: File, maxLongEdge: Int): Bitmap? {
        // 1. Try modern ImageDecoder (supports DNG and camera RAW natively on API 28+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val decoded = runCatching {
                val source = ImageDecoder.createSource(file)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    if (maxLongEdge > 0) {
                        val w = info.size.width
                        val h = info.size.height
                        val longEdge = max(w, h)
                        if (longEdge > maxLongEdge) {
                            val ratio = maxLongEdge.toFloat() / longEdge
                            decoder.setTargetSize(
                                (w * ratio).roundToInt().coerceAtLeast(1),
                                (h * ratio).roundToInt().coerceAtLeast(1),
                            )
                        }
                    }
                }
            }.getOrNull()
            if (decoded != null) {
                return if (decoded.config != Bitmap.Config.ARGB_8888) {
                    decoded.copy(Bitmap.Config.ARGB_8888, false).also { decoded.recycle() }
                } else {
                    decoded
                }
            }
        }

        // 2. Fallback to BitmapFactory with EXIF rotation
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            val sample = if (maxLongEdge > 0) {
                calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxLongEdge)
            } else 1
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bmp = BitmapFactory.decodeFile(file.absolutePath, opts)
            if (bmp != null) {
                return applyExifOrientation(file, scaleDownIfNeeded(bmp, maxLongEdge))
            }
        }

        // 3. Fallback for proprietary RAW containers (.CR2, .NEF, .ARW, .RAF, .RW2, .ORF):
        // Extract the largest embedded JPEG preview stream inside the container.
        return extractEmbeddedJpegPreview(file, maxLongEdge)?.let { preview ->
            applyExifOrientation(file, preview)
        }
    }

    private fun extractEmbeddedJpegPreview(file: File, maxLongEdge: Int): Bitmap? = runCatching {
        if (file.length() > 80L * 1024L * 1024L) return@runCatching null // Guard against huge files
        val bytes = file.readBytes()
        var bestBmp: Bitmap? = null
        var bestArea = 0
        var i = 0
        val limit = bytes.size - 4
        while (i < limit) {
            if (bytes[i] == 0xFF.toByte() && bytes[i + 1] == 0xD8.toByte() && bytes[i + 2] == 0xFF.toByte()) {
                var end = i + 3
                while (end < bytes.size - 1) {
                    if (bytes[end] == 0xFF.toByte() && bytes[end + 1] == 0xD9.toByte()) {
                        val len = end + 2 - i
                        if (len > 32 * 1024) { // Skip tiny EXIF thumbnails
                            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeByteArray(bytes, i, len, bounds)
                            val area = bounds.outWidth * bounds.outHeight
                            if (area > bestArea && bounds.outWidth >= 320) {
                                val sample = if (maxLongEdge > 0) {
                                    calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxLongEdge)
                                } else 1
                                val opts = BitmapFactory.Options().apply {
                                    inSampleSize = sample
                                    inPreferredConfig = Bitmap.Config.ARGB_8888
                                }
                                val candidate = BitmapFactory.decodeByteArray(bytes, i, len, opts)
                                if (candidate != null) {
                                    bestBmp?.recycle()
                                    bestBmp = candidate
                                    bestArea = area
                                }
                            }
                        }
                        break
                    }
                    end++
                }
                i = end
            }
            i++
        }
        bestBmp?.let { scaleDownIfNeeded(it, maxLongEdge) }
    }.getOrNull()

    private fun extractExif(
        file: File,
        extUpper: String,
        mime: String,
        isRaw: Boolean,
        sizeBytes: Long,
    ): ExifMetadata {
        val exif = runCatching { FileInputStream(file).use { ExifInterface(it) } }.getOrNull()
        val make = exif?.getAttribute(ExifInterface.TAG_MAKE)?.trim()?.takeIf { it.isNotBlank() }
        val model = exif?.getAttribute(ExifInterface.TAG_MODEL)?.trim()?.takeIf { it.isNotBlank() }
        val lens = exif?.getAttribute(ExifInterface.TAG_LENS_MODEL)?.trim()?.takeIf { it.isNotBlank() }
        val iso = exif?.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.trim()
            ?: exif?.getAttribute(ExifInterface.TAG_ISO_SPEED)?.trim()
        val aperture = exif?.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0)
            ?.takeIf { it > 0.0 }
            ?.let { String.format(Locale.US, "ƒ/%.1f", it) }
        val shutter = exif?.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0)
            ?.takeIf { it > 0.0 }
            ?.let { sec ->
                if (sec < 1.0) "1/${(1.0 / sec).roundToInt()}s" else String.format(Locale.US, "%.1fs", sec)
            }
        val focal = exif?.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0)
            ?.takeIf { it > 0.0 }
            ?.let { "${it.roundToInt()}mm" }
        val date = exif?.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
            ?: exif?.getAttribute(ExifInterface.TAG_DATETIME)
        val w = exif?.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0) ?: 0
        val h = exif?.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0) ?: 0
        val wb = when (exif?.getAttributeInt(ExifInterface.TAG_WHITE_BALANCE, -1)) {
            ExifInterface.WHITE_BALANCE_AUTO.toInt() -> "Auto"
            ExifInterface.WHITE_BALANCE_MANUAL.toInt() -> "Manual"
            else -> null
        }
        val bps = exif?.getAttribute(ExifInterface.TAG_BITS_PER_SAMPLE)
        val bitNote = when {
            isRaw && !bps.isNullOrBlank() -> "RAW sensor data ($bps-bit)"
            isRaw -> "RAW / DNG negative (${extUpper.ifBlank { "RAW" }})"
            mime.isNotBlank() -> mime
            else -> "Standard raster image"
        }

        return ExifMetadata(
            formatLabel = extUpper.ifBlank { "IMG" },
            isRaw = isRaw,
            width = w,
            height = h,
            fileSizeBytes = sizeBytes,
            cameraMake = make,
            cameraModel = model,
            lensModel = lens,
            focalLength = focal,
            aperture = aperture,
            shutterSpeed = shutter,
            iso = iso,
            dateTaken = date,
            whiteBalance = wb,
            colorSpace = if (isRaw) "Linear / ProPhoto" else "sRGB",
            bitDepthNote = bitNote,
        )
    }

    private fun applyExifOrientation(file: File, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxLongEdge: Int): Bitmap {
        if (maxLongEdge <= 0) return bitmap
        val longEdge = max(bitmap.width, bitmap.height)
        if (longEdge <= maxLongEdge) return bitmap
        val scale = maxLongEdge.toFloat() / longEdge
        val targetW = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val targetH = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxLongEdge: Int): Int {
        val longEdge = max(width, height)
        var inSampleSize = 1
        while (longEdge / (inSampleSize * 2) >= maxLongEdge) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    private fun queryFileMeta(context: Context, uri: Uri): Pair<String, Long> {
        var name = "Photo"
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                    if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                }
            }
        }
        return name to size
    }
}
