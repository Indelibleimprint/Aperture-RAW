package com.example.data.model

import com.squareup.moshi.JsonClass

enum class PhotoSourceType {
    SAMPLE,
    IMPORTED_URI,
}

@JsonClass(generateAdapter = true)
data class ExifMetadata(
    val formatLabel: String = "JPEG",
    val isRaw: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val fileSizeBytes: Long = 0L,
    val cameraMake: String? = null,
    val cameraModel: String? = null,
    val lensModel: String? = null,
    val focalLength: String? = null,
    val aperture: String? = null,
    val shutterSpeed: String? = null,
    val iso: String? = null,
    val dateTaken: String? = null,
    val whiteBalance: String? = null,
    val colorSpace: String? = null,
    val bitDepthNote: String? = null,
) {
    val megapixelsLabel: String
        get() {
            if (width <= 0 || height <= 0) return "—"
            val mp = (width.toLong() * height.toLong()) / 1_000_000.0
            return if (mp >= 10) "${mp.toInt()} MP" else String.format(java.util.Locale.US, "%.1f MP", mp)
        }

    val exposureSummary: String
        get() {
            val parts = listOfNotNull(focalLength, aperture, shutterSpeed, iso?.let { "ISO $it" })
            return parts.joinToString("  •  ")
        }
}

data class PhotoItem(
    val id: String,
    val title: String,
    val sourceType: PhotoSourceType,
    val drawableName: String? = null,
    val uriString: String? = null,
    val isRaw: Boolean = false,
    val formatLabel: String = "JPG",
    val isStarred: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val addedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val recipe: EditRecipe = EditRecipe(),
    val exif: ExifMetadata = ExifMetadata(),
)

data class PresetDefinition(
    val id: String,
    val name: String,
    val category: String,
    val isCustom: Boolean = false,
    val recipe: EditRecipe,
)

data class HistogramData(
    val red: FloatArray = FloatArray(64),
    val green: FloatArray = FloatArray(64),
    val blue: FloatArray = FloatArray(64),
    val luma: FloatArray = FloatArray(64),
    val hasShadowClip: Boolean = false,
    val hasHighlightClip: Boolean = false,
) {
    override fun equals(other: Any?): Boolean =
        this === other || (other is HistogramData &&
            red.contentEquals(other.red) &&
            green.contentEquals(other.green) &&
            blue.contentEquals(other.blue) &&
            luma.contentEquals(other.luma) &&
            hasShadowClip == other.hasShadowClip &&
            hasHighlightClip == other.hasHighlightClip)

    override fun hashCode(): Int = red.contentHashCode()
}

data class EditHistoryEntry(
    val label: String,
    val recipe: EditRecipe,
    val timestamp: Long = System.currentTimeMillis(),
)

enum class ExportFormat(val label: String, val mimeType: String, val extension: String) {
    JPEG("JPEG", "image/jpeg", "jpg"),
    PNG("PNG", "image/png", "png"),
    WEBP("WebP", "image/webp", "webp"),
}

enum class ExportResolution(val label: String, val maxLongEdge: Int) {
    FULL("Full Res", 0),
    MP_12("4096 px", 4096),
    HD_2K("2048 px", 2048),
    WEB_1K("1080 px", 1080),
}

enum class EditorTab(val label: String) {
    AUTO("Auto"),
    LIGHT("Light"),
    CURVE("Curve"),
    COLOR("Color"),
    EFFECTS("Effects"),
    DETAIL("Detail"),
    OPTICS("Crop"),
    MASK("Mask"),
    PRESETS("Presets"),
}

enum class LibraryFilter(val label: String) {
    ALL("All"),
    RAW("RAW"),
    EDITED("Edited"),
    STARRED("Starred"),
}
