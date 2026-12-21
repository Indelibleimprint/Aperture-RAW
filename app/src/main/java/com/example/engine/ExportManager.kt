package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.data.model.EditRecipe
import com.example.data.model.ExportFormat
import com.example.data.model.ExportResolution
import com.example.data.model.PhotoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object ExportManager {

    suspend fun saveToGallery(
        context: Context,
        photo: PhotoItem,
        recipe: EditRecipe,
        format: ExportFormat,
        resolution: ExportResolution,
        quality: Int,
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val source = RawDecoder.loadBitmap(context, photo, resolution.maxLongEdge)
                ?: error("Could not decode original image for export.")
            val rendered = ImageProcessor.render(
                source = source,
                recipe = recipe,
                applyCropGeometry = true,
            ).bitmap
            if (source !== rendered) source.recycle()

            val fileName = "${photo.title.replace(Regex("[^a-zA-Z0-9_-]"), "_")}_${System.currentTimeMillis()}.${format.extension}"
            val compressFormat = format.toCompressFormat()

            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Aperture RAW")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Unable to create MediaStore entry.")

            resolver.openOutputStream(uri)?.use { stream ->
                rendered.compress(compressFormat, quality.coerceIn(50, 100), stream)
            } ?: error("Failed to open output stream.")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            rendered.recycle()
            uri
        }
    }

    suspend fun shareRendered(
        context: Context,
        photo: PhotoItem,
        recipe: EditRecipe,
        format: ExportFormat,
        resolution: ExportResolution,
        quality: Int,
    ): Result<Intent> = withContext(Dispatchers.IO) {
        runCatching {
            val source = RawDecoder.loadBitmap(context, photo, resolution.maxLongEdge.ifZero(2048))
                ?: error("Could not decode original image for sharing.")
            val rendered = ImageProcessor.render(
                source = source,
                recipe = recipe,
                applyCropGeometry = true,
            ).bitmap
            if (source !== rendered) source.recycle()

            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(exportDir, "aperture_share_${System.currentTimeMillis()}.${format.extension}")
            FileOutputStream(file).use { stream ->
                rendered.compress(format.toCompressFormat(), quality.coerceIn(50, 100), stream)
            }
            rendered.recycle()

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
            Intent(Intent.ACTION_SEND).apply {
                type = format.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    private fun ExportFormat.toCompressFormat(): Bitmap.CompressFormat = when (this) {
        ExportFormat.JPEG -> Bitmap.CompressFormat.JPEG
        ExportFormat.PNG -> Bitmap.CompressFormat.PNG
        ExportFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
    }

    private fun Int.ifZero(fallback: Int): Int = if (this == 0) fallback else this
}
