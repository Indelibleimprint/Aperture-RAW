package com.example.data.model

import com.squareup.moshi.JsonClass
import java.util.UUID

@JsonClass(generateAdapter = true)
data class CurvePoint(
    val x: Float,
    val y: Float,
)

@JsonClass(generateAdapter = true)
data class ToneCurveState(
    val rgbPoints: List<CurvePoint> = defaultLinearPoints(),
    val redPoints: List<CurvePoint> = defaultLinearPoints(),
    val greenPoints: List<CurvePoint> = defaultLinearPoints(),
    val bluePoints: List<CurvePoint> = defaultLinearPoints(),
    val parametricHighlights: Float = 0f, // -100..100
    val parametricLights: Float = 0f,     // -100..100
    val parametricDarks: Float = 0f,      // -100..100
    val parametricShadows: Float = 0f,    // -100..100
) {
    val isModified: Boolean
        get() = !isLinear(rgbPoints) || !isLinear(redPoints) ||
            !isLinear(greenPoints) || !isLinear(bluePoints) ||
            parametricHighlights != 0f || parametricLights != 0f ||
            parametricDarks != 0f || parametricShadows != 0f

    companion object {
        fun defaultLinearPoints(): List<CurvePoint> = listOf(
            CurvePoint(0f, 0f),
            CurvePoint(1f, 1f),
        )

        fun isLinear(pts: List<CurvePoint>): Boolean {
            if (pts.size != 2) return false
            return kotlin.math.abs(pts[0].x) < 0.005f &&
                kotlin.math.abs(pts[0].y) < 0.005f &&
                kotlin.math.abs(pts[1].x - 1f) < 0.005f &&
                kotlin.math.abs(pts[1].y - 1f) < 0.005f
        }
    }
}

enum class CurveChannel(val label: String) {
    RGB("RGB"),
    RED("R"),
    GREEN("G"),
    BLUE("B"),
    PARAMETRIC("Param"),
}

enum class HslColor(val label: String, val centerHue: Float) {
    RED("Red", 0f),
    ORANGE("Orange", 30f),
    YELLOW("Yellow", 58f),
    GREEN("Green", 120f),
    AQUA("Aqua", 180f),
    BLUE("Blue", 225f),
    PURPLE("Purple", 275f),
    MAGENTA("Magenta", 325f),
}

@JsonClass(generateAdapter = true)
data class HslAdjustment(
    val hue: Float = 0f,        // -100..100
    val saturation: Float = 0f, // -100..100
    val luminance: Float = 0f,  // -100..100
) {
    val isModified: Boolean
        get() = hue != 0f || saturation != 0f || luminance != 0f
}

@JsonClass(generateAdapter = true)
data class ColorWheelValue(
    val hue: Float = 0f,        // 0..360
    val saturation: Float = 0f, // 0..100
    val luminance: Float = 0f,  // -100..100
) {
    val isModified: Boolean
        get() = saturation > 0.5f || kotlin.math.abs(luminance) > 0.5f
}

@JsonClass(generateAdapter = true)
data class ColorGradingState(
    val shadows: ColorWheelValue = ColorWheelValue(),
    val midtones: ColorWheelValue = ColorWheelValue(),
    val highlights: ColorWheelValue = ColorWheelValue(),
    val blending: Float = 50f, // 0..100
    val balance: Float = 0f,   // -100..100
) {
    val isModified: Boolean
        get() = shadows.isModified || midtones.isModified || highlights.isModified
}

enum class MaskType(val label: String) {
    LINEAR("Linear"),
    RADIAL("Radial"),
    BRUSH("Brush"),
    LUMINANCE_RANGE("Luminance"),
    COLOR_RANGE("Color"),
    SKY("Sky"),
    SUBJECT("Subject"),
}

@JsonClass(generateAdapter = true)
data class BrushPoint(
    val x: Float, // normalized 0..1
    val y: Float, // normalized 0..1
)

@JsonClass(generateAdapter = true)
data class BrushStroke(
    val points: List<BrushPoint> = emptyList(),
    val radius: Float = 0.08f,  // normalized relative to min(w,h)
    val feather: Float = 0.55f, // 0..1
    val flow: Float = 0.75f,    // 0..1
    val isEraser: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class MaskAdjustments(
    val exposure: Float = 0f,    // -4..4
    val contrast: Float = 0f,    // -100..100
    val highlights: Float = 0f,  // -100..100
    val shadows: Float = 0f,     // -100..100
    val temperature: Float = 0f, // -100..100
    val tint: Float = 0f,        // -100..100
    val saturation: Float = 0f,  // -100..100
    val clarity: Float = 0f,     // -100..100
    val dehaze: Float = 0f,      // -100..100
    val sharpness: Float = 0f,   // 0..100
) {
    val isModified: Boolean
        get() = exposure != 0f || contrast != 0f || highlights != 0f || shadows != 0f ||
            temperature != 0f || tint != 0f || saturation != 0f ||
            clarity != 0f || dehaze != 0f || sharpness != 0f
}

@JsonClass(generateAdapter = true)
data class MaskLayer(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Mask",
    val type: MaskType = MaskType.RADIAL,
    val visible: Boolean = true,
    val inverted: Boolean = false,
    // Linear gradient (normalized 0..1)
    val startX: Float = 0.5f,
    val startY: Float = 0.18f,
    val endX: Float = 0.5f,
    val endY: Float = 0.58f,
    // Radial gradient (normalized 0..1)
    val centerX: Float = 0.5f,
    val centerY: Float = 0.45f,
    val radiusX: Float = 0.34f,
    val radiusY: Float = 0.30f,
    val feather: Float = 0.55f,
    // Brush strokes
    val strokes: List<BrushStroke> = emptyList(),
    // Luminance range (0..1)
    val lumMin: Float = 0.45f,
    val lumMax: Float = 0.95f,
    val lumSmoothness: Float = 0.25f,
    // Color range
    val targetHue: Float = 210f, // 0..360
    val colorFuzziness: Float = 0.35f,
    // Subject circle-to-select lasso polygon (normalized 0..1) + smart mask metadata
    val subjectPolygon: List<BrushPoint> = emptyList(),
    val subjectFeather: Float = 0.25f,
    val subjectMaskPath: String? = null,
    val subjectLabel: String? = null,
    // Local adjustments
    val adjustments: MaskAdjustments = MaskAdjustments(),
)

enum class AspectRatioOption(val label: String, val ratio: Float?) {
    ORIGINAL("Original", null),
    FREE("Free", null),
    R_1_1("1:1", 1f),
    R_4_5("4:5", 4f / 5f),
    R_3_4("3:4", 3f / 4f),
    R_4_3("4:3", 4f / 3f),
    R_3_2("3:2", 3f / 2f),
    R_16_9("16:9", 16f / 9f),
    R_9_16("9:16", 9f / 16f),
}

enum class ProfileId(val label: String, val shortTag: String) {
    PIXEL_NEUTRAL("Pixel Neutral", "PX"),
    RAW_FLAT("RAW Flat", "RAW"),
    VIVID("Vivid", "VIV"),
    PORTRA("Portra Film", "PF"),
    CINESTILL("Cinestill 800", "CS"),
    KODACHROME("Kodachrome", "KC"),
    GOLDEN_HOUR("Golden Hour", "GH"),
    MATTE_EDITORIAL("Matte", "MT"),
    NOIR_BW("Noir B&W", "BW"),
}

@JsonClass(generateAdapter = true)
data class EditRecipe(
    // Profile
    val profile: ProfileId = ProfileId.PIXEL_NEUTRAL,
    val profileAmount: Float = 100f, // 0..200

    // Light
    val exposure: Float = 0f,    // -4.0 .. +4.0 EV
    val contrast: Float = 0f,    // -100 .. 100
    val highlights: Float = 0f,  // -100 .. 100
    val shadows: Float = 0f,     // -100 .. 100
    val whites: Float = 0f,      // -100 .. 100
    val blacks: Float = 0f,      // -100 .. 100

    // White Balance & Color
    val temperature: Float = 0f, // -100 .. 100
    val tint: Float = 0f,        // -100 .. 100
    val vibrance: Float = 0f,    // -100 .. 100
    val saturation: Float = 0f,  // -100 .. 100
    val isBlackAndWhite: Boolean = false,

    // Tone Curve
    val curve: ToneCurveState = ToneCurveState(),

    // HSL (8 bands matching HslColor.entries order)
    val hsl: List<HslAdjustment> = List(8) { HslAdjustment() },

    // 3-way Color Grading
    val colorGrading: ColorGradingState = ColorGradingState(),

    // Effects
    val texture: Float = 0f,          // -100 .. 100
    val clarity: Float = 0f,          // -100 .. 100
    val dehaze: Float = 0f,           // -100 .. 100
    val vignetteAmount: Float = 0f,   // -100 .. 100
    val vignetteMidpoint: Float = 50f,// 0 .. 100
    val vignetteFeather: Float = 55f, // 0 .. 100
    val grainAmount: Float = 0f,      // 0 .. 100
    val grainSize: Float = 25f,       // 0 .. 100

    // Detail
    val sharpening: Float = 0f,          // 0 .. 150
    val noiseReduction: Float = 0f,      // 0 .. 100
    val colorNoiseReduction: Float = 0f, // 0 .. 100

    // Optics & Geometry
    val rotationDegrees: Int = 0,     // 0, 90, 180, 270
    val straightenAngle: Float = 0f,  // -45 .. 45
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val cropLeft: Float = 0f,
    val cropTop: Float = 0f,
    val cropRight: Float = 1f,
    val cropBottom: Float = 1f,
    val aspectRatio: AspectRatioOption = AspectRatioOption.ORIGINAL,
    val perspectiveH: Float = 0f,     // -100 .. 100
    val perspectiveV: Float = 0f,     // -100 .. 100
    val lensVignette: Float = 0f,     // -100 .. 100

    // Multi-layer Masks
    val masks: List<MaskLayer> = emptyList(),
) {
    val hasEdits: Boolean
        get() = profile != ProfileId.PIXEL_NEUTRAL ||
            exposure != 0f || contrast != 0f || highlights != 0f || shadows != 0f ||
            whites != 0f || blacks != 0f || temperature != 0f || tint != 0f ||
            vibrance != 0f || saturation != 0f || isBlackAndWhite ||
            curve.isModified || hsl.any { it.isModified } || colorGrading.isModified ||
            texture != 0f || clarity != 0f || dehaze != 0f ||
            vignetteAmount != 0f || grainAmount != 0f ||
            sharpening != 0f || noiseReduction != 0f || colorNoiseReduction != 0f ||
            rotationDegrees != 0 || straightenAngle != 0f || flipHorizontal || flipVertical ||
            cropLeft > 0.001f || cropTop > 0.001f || cropRight < 0.999f || cropBottom < 0.999f ||
            perspectiveH != 0f || perspectiveV != 0f || lensVignette != 0f ||
            masks.any { it.visible && it.adjustments.isModified }

    val hasGeometryChanges: Boolean
        get() = rotationDegrees != 0 || straightenAngle != 0f || flipHorizontal || flipVertical ||
            cropLeft > 0.001f || cropTop > 0.001f || cropRight < 0.999f || cropBottom < 0.999f ||
            perspectiveH != 0f || perspectiveV != 0f

    fun normalizedHsl(): List<HslAdjustment> =
        if (hsl.size == 8) hsl else List(8) { idx -> hsl.getOrNull(idx) ?: HslAdjustment() }
}
