package com.example.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.util.LruCache
import androidx.core.graphics.createBitmap
import java.io.File
import com.example.data.model.EditRecipe
import com.example.data.model.HistogramData
import com.example.data.model.HslColor
import com.example.data.model.MaskLayer
import com.example.data.model.MaskType
import com.example.data.model.ProfileId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class RenderResult(
    val bitmap: Bitmap,
    val histogram: HistogramData,
)

/**
 * Pure Kotlin non-destructive RAW pixel-processing engine.
 * Applies geometry, white balance, exposure, tone curves (RGB/R/G/B/Parametric),
 * 8-band HSL mixer, 3-way color grading, effects (texture/clarity/dehaze/vignette/grain),
 * detail (sharpen/noise reduction), multi-layer masking, rubylith mask overlays,
 * clipping indicators, and computes real-time RGB + Luminance histograms.
 */
object ImageProcessor {

    private const val HIST_BINS = 64

    // Cache decoded subject mask PNGs keyed by "path:lastModified" so scrubbing never hits disk
    private val subjectMaskCache = object : LruCache<String, FloatArray>(12) {}
    private val subjectMaskDims = mutableMapOf<String, Pair<Int, Int>>()

    fun invalidateSubjectMaskCache(path: String?) {
        if (path.isNullOrBlank()) return
        synchronized(subjectMaskCache) {
            subjectMaskCache.snapshot().keys
                .filter { it.startsWith("$path:") }
                .forEach {
                    subjectMaskCache.remove(it)
                    subjectMaskDims.remove(it)
                }
        }
    }

    // Precomputed sRGB <-> linear LUTs eliminate millions of Math.pow() calls per frame
    private val SRGB_TO_LINEAR = FloatArray(256) { i ->
        (i / 255f).pow(2.2f)
    }
    private const val LIN_LUT_SIZE = 2048
    private val LINEAR_TO_SRGB = FloatArray(LIN_LUT_SIZE + 1) { i ->
        (i.toFloat() / LIN_LUT_SIZE).pow(1f / 2.2f)
    }

    private fun linearToSrgbFast(v: Float): Float {
        if (v <= 0f) return 0f
        if (v >= 1f) return 1f
        return LINEAR_TO_SRGB[(v * LIN_LUT_SIZE).toInt()]
    }

    fun render(
        source: Bitmap,
        recipe: EditRecipe,
        applyCropGeometry: Boolean = true,
        activeMaskIdForOverlay: String? = null,
        showMaskOverlay: Boolean = false,
        showClippingOverlay: Boolean = false,
        fastInteractive: Boolean = false,
    ): RenderResult {
        val working = if (applyCropGeometry && recipe.hasGeometryChanges) {
            applyGeometry(source, recipe)
        } else {
            source.copy(Bitmap.Config.ARGB_8888, true)
        }

        val w = working.width
        val h = working.height
        val count = w * h
        val pixels = IntArray(count)
        working.getPixels(pixels, 0, w, 0, 0, w, h)

        // Precompute Light + White Balance + Exposure LUTs (zero pow() inside the pixel loop!)
        val profileStrength = (recipe.profileAmount / 100f).coerceIn(0f, 1f)
        val hasProfile = recipe.profile != ProfileId.PIXEL_NEUTRAL && profileStrength > 0f
        val expMul = 2.0.pow(recipe.exposure.toDouble()).toFloat()
        val hasExposure = abs(recipe.exposure) > 0.005f
        val contrastFactor = recipe.contrast / 100f
        val highlightsAdj = recipe.highlights / 100f
        val shadowsAdj = recipe.shadows / 100f
        val whitesAdj = recipe.whites / 100f
        val blacksAdj = recipe.blacks / 100f
        val dehazeAdj = recipe.dehaze / 100f
        val hasTone = contrastFactor != 0f || highlightsAdj != 0f || shadowsAdj != 0f ||
            whitesAdj != 0f || blacksAdj != 0f

        val tempShift = recipe.temperature / 100f
        val tintShift = recipe.tint / 100f
        val rGain = (1f + tempShift * 0.28f + tintShift * 0.09f).coerceAtLeast(0.4f)
        val gGain = (1f - tintShift * 0.16f).coerceAtLeast(0.4f)
        val bGain = (1f - tempShift * 0.28f + tintShift * 0.09f).coerceAtLeast(0.4f)

        val rBaseLut = FloatArray(256)
        val gBaseLut = FloatArray(256)
        val bBaseLut = FloatArray(256)
        if (hasExposure) {
            val invGamma = 1f / 2.2f
            for (i in 0 until 256) {
                val base = i / 255f
                val br = base * rGain
                val bg = base * gGain
                val bb = base * bGain
                rBaseLut[i] = (br.coerceAtLeast(0f).pow(2.2f) * expMul).pow(invGamma)
                gBaseLut[i] = (bg.coerceAtLeast(0f).pow(2.2f) * expMul).pow(invGamma)
                bBaseLut[i] = (bb.coerceAtLeast(0f).pow(2.2f) * expMul).pow(invGamma)
            }
        } else {
            for (i in 0 until 256) {
                val base = i / 255f
                rBaseLut[i] = base * rGain
                gBaseLut[i] = base * gGain
                bBaseLut[i] = base * bGain
            }
        }

        val masterBase = CurveLutBuilder.buildLut(recipe.curve.rgbPoints, 256)
        val masterParam = CurveLutBuilder.applyParametric(masterBase, recipe.curve)
        val redLut = CurveLutBuilder.composeChannelLut(masterParam, CurveLutBuilder.buildLut(recipe.curve.redPoints, 256))
        val greenLut = CurveLutBuilder.composeChannelLut(masterParam, CurveLutBuilder.buildLut(recipe.curve.greenPoints, 256))
        val blueLut = CurveLutBuilder.composeChannelLut(masterParam, CurveLutBuilder.buildLut(recipe.curve.bluePoints, 256))

        // Build HSL adjustment arrays
        val hsl = recipe.normalizedHsl()
        val hasHsl = hsl.any { it.isModified }
        val hslCenters = FloatArray(8) { HslColor.entries[it].centerHue }
        val hslHue = FloatArray(8) { hsl[it].hue * 0.35f } // max +-35°
        val hslSat = FloatArray(8) { hsl[it].saturation / 100f }
        val hslLum = FloatArray(8) { hsl[it].luminance / 100f }

        // Color Grading precomputation
        val cg = recipe.colorGrading
        val hasCg = cg.isModified
        val cgShRgb = wheelToRgbOffset(cg.shadows.hue, cg.shadows.saturation / 100f * 0.28f)
        val cgMidRgb = wheelToRgbOffset(cg.midtones.hue, cg.midtones.saturation / 100f * 0.24f)
        val cgHiRgb = wheelToRgbOffset(cg.highlights.hue, cg.highlights.saturation / 100f * 0.28f)
        val cgShLum = cg.shadows.luminance / 100f * 0.18f
        val cgMidLum = cg.midtones.luminance / 100f * 0.16f
        val cgHiLum = cg.highlights.luminance / 100f * 0.18f
        val cgBlend = 0.20f + (cg.blending / 100f) * 0.55f
        val cgBalance = cg.balance / 100f * 0.22f
        val cgShEnd = 0.55f + cgBlend * 0.2f
        val cgHiStart = 0.45f - cgBlend * 0.2f

        val vibranceAdj = recipe.vibrance / 100f
        val satAdj = recipe.saturation / 100f
        val bwMode = recipe.isBlackAndWhite || recipe.profile == ProfileId.NOIR_BW

        // Prepare active masks + precompute per-mask constants (eliminates pow() and object checks in loop)
        val activeMasks = recipe.masks.filter { it.visible }
        val maskCount = activeMasks.size
        val maskAlphaMaps = if (maskCount > 0) {
            activeMasks.map { mask ->
                if (mask.adjustments.isModified || (showMaskOverlay && mask.id == activeMaskIdForOverlay)) {
                    computeMaskAlpha(mask, pixels, w, h)
                } else null
            }
        } else emptyList()
        val maskHasAdj = BooleanArray(maskCount) { i -> activeMasks[i].adjustments.isModified }
        val maskExpMuls = FloatArray(maskCount) { i ->
            val e = activeMasks[i].adjustments.exposure
            if (e != 0f) 2.0.pow(e.toDouble()).toFloat() else 1f
        }
        val maskRGain = FloatArray(maskCount) { i ->
            val adj = activeMasks[i].adjustments
            (1f + (adj.temperature / 100f) * 0.25f + (adj.tint / 100f) * 0.08f).coerceAtLeast(0.4f)
        }
        val maskGGain = FloatArray(maskCount) { i ->
            (1f - (activeMasks[i].adjustments.tint / 100f) * 0.14f).coerceAtLeast(0.4f)
        }
        val maskBGain = FloatArray(maskCount) { i ->
            val adj = activeMasks[i].adjustments
            (1f - (adj.temperature / 100f) * 0.25f + (adj.tint / 100f) * 0.08f).coerceAtLeast(0.4f)
        }
        val maskContrast = FloatArray(maskCount) { i ->
            val adj = activeMasks[i].adjustments
            (adj.contrast + adj.clarity * 0.45f) / 100f
        }
        val maskHighlights = FloatArray(maskCount) { i -> activeMasks[i].adjustments.highlights / 100f }
        val maskShadows = FloatArray(maskCount) { i -> activeMasks[i].adjustments.shadows / 100f }
        val maskDehaze = FloatArray(maskCount) { i -> activeMasks[i].adjustments.dehaze / 100f * 0.18f }
        val maskSatMul = FloatArray(maskCount) { i -> 1f + activeMasks[i].adjustments.saturation / 100f }
        val maskHasTone = BooleanArray(maskCount) { i ->
            maskContrast[i] != 0f || maskHighlights[i] != 0f || maskShadows[i] != 0f
        }
        val anyMaskAdj = maskHasAdj.any { it }

        val vignetteAmt = (recipe.vignetteAmount + recipe.lensVignette) / 100f
        val vigMid = (recipe.vignetteMidpoint / 100f).coerceIn(0.1f, 0.9f)
        val vigFeather = (recipe.vignetteFeather / 100f).coerceIn(0.15f, 1f)
        val vigEdge0 = vigMid - vigFeather * 0.5f
        val vigEdge1 = vigMid + vigFeather * 0.65f
        val grainAmt = recipe.grainAmount / 100f * 0.14f
        val grainScale = (1f + (recipe.grainSize / 100f) * 2.2f).roundToInt().coerceAtLeast(1)

        // Histogram bins
        val histR = FloatArray(HIST_BINS)
        val histG = FloatArray(HIST_BINS)
        val histB = FloatArray(HIST_BINS)
        val histL = FloatArray(HIST_BINS)
        var shadowClipCount = 0
        var highlightClipCount = 0

        val invW = 1f / (w - 1).coerceAtLeast(1)
        val invH = 1f / (h - 1).coerceAtLeast(1)
        val aspect = w.toFloat() / h.coerceAtLeast(1)
        val vigAspectScale = if (aspect > 1f) aspect * 0.85f else 1f

        val needDetailPass = abs(recipe.texture) > 0.5f || abs(recipe.clarity) > 0.5f ||
            recipe.sharpening > 0.5f || recipe.noiseReduction > 0.5f || recipe.colorNoiseReduction > 0.5f
        val tempHsl = FloatArray(3)
        val tempRgb = FloatArray(3)

        // Per-pixel main pass (zero heap allocations inside!)
        for (y in 0 until h) {
            val ny = y * invH
            val rowOff = y * w
            val dyNorm = (ny - 0.5f) * 2f
            val dyNormSq = dyNorm * dyNorm
            for (x in 0 until w) {
                val idx = rowOff + x
                val c = pixels[idx]

                // 1. White Balance & Exposure via precomputed 256-entry LUTs
                var r = rBaseLut[(c shr 16) and 0xFF]
                var g = gBaseLut[(c shr 8) and 0xFF]
                var b = bBaseLut[c and 0xFF]

                // 2. Dehaze (atmospheric contrast + saturation lift)
                if (dehazeAdj != 0f) {
                    val dark = min(r, min(g, b))
                    val lift = dehazeAdj * 0.22f
                    if (dehazeAdj > 0f) {
                        val inv = 1f / (1f - dark * 0.45f * dehazeAdj).coerceAtLeast(0.45f)
                        r = ((r - lift * 0.55f) * inv)
                        g = ((g - lift * 0.55f) * inv)
                        b = ((b - lift * 0.55f) * inv)
                    } else {
                        val haze = -dehazeAdj * 0.35f
                        r = r * (1f - haze) + haze * 0.88f
                        g = g * (1f - haze) + haze * 0.90f
                        b = b * (1f - haze) + haze * 0.94f
                    }
                }

                // 3. Tone recovery: Shadows / Highlights / Whites / Blacks / Contrast
                if (hasTone) {
                    val lum = (0.2126f * r + 0.7152f * g + 0.0722f * b).coerceIn(0f, 1f)
                    val toneDelta = computeToneDelta(
                        lum,
                        contrastFactor,
                        highlightsAdj,
                        shadowsAdj,
                        whitesAdj,
                        blacksAdj,
                    )
                    r = (r + toneDelta).coerceIn(0f, 1f)
                    g = (g + toneDelta).coerceIn(0f, 1f)
                    b = (b + toneDelta).coerceIn(0f, 1f)
                } else {
                    if (r < 0f) r = 0f else if (r > 1f) r = 1f
                    if (g < 0f) g = 0f else if (g > 1f) g = 1f
                    if (b < 0f) b = 0f else if (b > 1f) b = 1f
                }

                // 4. Profile character grading (zero-allocation inline output)
                if (hasProfile) {
                    applyProfileToneInto(r, g, b, recipe.profile, tempRgb)
                    r += (tempRgb[0] - r) * profileStrength
                    g += (tempRgb[1] - g) * profileStrength
                    b += (tempRgb[2] - b) * profileStrength
                }

                // 5. Tone Curves (Master + Parametric + R/G/B LUTs)
                r = redLut[(r * 255f + 0.5f).toInt().coerceIn(0, 255)]
                g = greenLut[(g * 255f + 0.5f).toInt().coerceIn(0, 255)]
                b = blueLut[(b * 255f + 0.5f).toInt().coerceIn(0, 255)]

                // 6. Apply Local Mask Layers
                if (anyMaskAdj) {
                    for (mIdx in 0 until maskCount) {
                        if (!maskHasAdj[mIdx]) continue
                        val maskMap = maskAlphaMaps[mIdx] ?: continue
                        val alpha = maskMap[idx]
                        if (alpha > 0.004f) {
                            var mr = r * maskRGain[mIdx]
                            var mg = g * maskGGain[mIdx]
                            var mb = b * maskBGain[mIdx]
                            val mExp = maskExpMuls[mIdx]
                            if (mExp != 1f) {
                                mr = linearToSrgbFast(SRGB_TO_LINEAR[(mr * 255f).toInt().coerceIn(0, 255)] * mExp)
                                mg = linearToSrgbFast(SRGB_TO_LINEAR[(mg * 255f).toInt().coerceIn(0, 255)] * mExp)
                                mb = linearToSrgbFast(SRGB_TO_LINEAR[(mb * 255f).toInt().coerceIn(0, 255)] * mExp)
                            }
                            if (maskHasTone[mIdx]) {
                                val mlum = (0.2126f * mr + 0.7152f * mg + 0.0722f * mb).coerceIn(0f, 1f)
                                val mDelta = computeToneDelta(
                                    mlum,
                                    maskContrast[mIdx],
                                    maskHighlights[mIdx],
                                    maskShadows[mIdx],
                                    0f,
                                    0f,
                                )
                                mr = (mr + mDelta).coerceIn(0f, 1f)
                                mg = (mg + mDelta).coerceIn(0f, 1f)
                                mb = (mb + mDelta).coerceIn(0f, 1f)
                            } else {
                                if (mr < 0f) mr = 0f else if (mr > 1f) mr = 1f
                                if (mg < 0f) mg = 0f else if (mg > 1f) mg = 1f
                                if (mb < 0f) mb = 0f else if (mb > 1f) mb = 1f
                            }
                            val md = maskDehaze[mIdx]
                            if (md != 0f) {
                                val scale = 1f + md
                                val bias = 0.5f - md * 0.12f
                                mr = ((mr - 0.5f) * scale + bias).coerceIn(0f, 1f)
                                mg = ((mg - 0.5f) * scale + bias).coerceIn(0f, 1f)
                                mb = ((mb - 0.5f) * scale + bias).coerceIn(0f, 1f)
                            }
                            val ms = maskSatMul[mIdx]
                            if (ms != 1f) {
                                val mL = 0.2126f * mr + 0.7152f * mg + 0.0722f * mb
                                mr = (mL + (mr - mL) * ms).coerceIn(0f, 1f)
                                mg = (mL + (mg - mL) * ms).coerceIn(0f, 1f)
                                mb = (mL + (mb - mL) * ms).coerceIn(0f, 1f)
                            }
                            r += (mr - r) * alpha
                            g += (mg - g) * alpha
                            b += (mb - b) * alpha
                        }
                    }
                }

                // 7. HSL Color Mixer (8 bands, zero allocation)
                if (hasHsl && !bwMode) {
                    rgbToHsl(r, g, b, tempHsl)
                    val hDeg = tempHsl[0]
                    var dH = 0f
                    var dS = 0f
                    var dL = 0f
                    for (bi in 0 until 8) {
                        var dist = abs(hDeg - hslCenters[bi])
                        if (dist > 180f) dist = 360f - dist
                        if (dist < 42f) {
                            val wt = (1f - dist / 42f)
                            val smooth = wt * wt * (3f - 2f * wt)
                            dH += hslHue[bi] * smooth
                            dS += hslSat[bi] * smooth
                            dL += hslLum[bi] * smooth
                        }
                    }
                    if (dH != 0f || dS != 0f || dL != 0f) {
                        val nh = (hDeg + dH + 360f) % 360f
                        val ns = (tempHsl[1] * (1f + dS)).coerceIn(0f, 1f)
                        val nl = (tempHsl[2] + dL * 0.28f * tempHsl[1].coerceAtLeast(0.15f)).coerceIn(0f, 1f)
                        hslToRgbInto(nh, ns, nl, tempRgb)
                        r = tempRgb[0]; g = tempRgb[1]; b = tempRgb[2]
                    }
                }

                // 8. 3-Way Color Grading (Shadows / Midtones / Highlights)
                if (hasCg && !bwMode) {
                    val luma = (0.2126f * r + 0.7152f * g + 0.0722f * b + cgBalance).coerceIn(0f, 1f)
                    val wSh = (1f - smoothStep(0.0f, cgShEnd, luma))
                    val wHi = smoothStep(cgHiStart, 1.0f, luma)
                    val wMid = (1f - wSh * 0.65f - wHi * 0.65f).coerceIn(0f, 1f)
                    r = (r + cgShRgb[0] * wSh + cgMidRgb[0] * wMid + cgHiRgb[0] * wHi +
                        cgShLum * wSh + cgMidLum * wMid + cgHiLum * wHi).coerceIn(0f, 1f)
                    g = (g + cgShRgb[1] * wSh + cgMidRgb[1] * wMid + cgHiRgb[1] * wHi +
                        cgShLum * wSh + cgMidLum * wMid + cgHiLum * wHi).coerceIn(0f, 1f)
                    b = (b + cgShRgb[2] * wSh + cgMidRgb[2] * wMid + cgHiRgb[2] * wHi +
                        cgShLum * wSh + cgMidLum * wMid + cgHiLum * wHi).coerceIn(0f, 1f)
                }

                // 9. Vibrance, Saturation & B&W
                if (bwMode) {
                    val gray = (0.299f * r + 0.587f * g + 0.114f * b).coerceIn(0f, 1f)
                    r = gray; g = gray; b = gray
                } else {
                    if (vibranceAdj != 0f) {
                        val maxC = max(r, max(g, b))
                        val avgC = (r + g + b) * 0.33333334f
                        val amt = ((maxC - avgC) * -2.2f + 1f).coerceIn(0.15f, 1f) * vibranceAdj
                        val gray = 0.2126f * r + 0.7152f * g + 0.0722f * b
                        r = (gray + (r - gray) * (1f + amt)).coerceIn(0f, 1f)
                        g = (gray + (g - gray) * (1f + amt)).coerceIn(0f, 1f)
                        b = (gray + (b - gray) * (1f + amt)).coerceIn(0f, 1f)
                    }
                    if (satAdj != 0f) {
                        val sMul = (1f + satAdj).coerceAtLeast(0f)
                        val gray = 0.2126f * r + 0.7152f * g + 0.0722f * b
                        r = (gray + (r - gray) * sMul).coerceIn(0f, 1f)
                        g = (gray + (g - gray) * sMul).coerceIn(0f, 1f)
                        b = (gray + (b - gray) * sMul).coerceIn(0f, 1f)
                    }
                }

                // 10. Vignette (fast sqrt instead of IEEE hypot)
                if (vignetteAmt != 0f) {
                    val dxNorm = (x * invW - 0.5f) * 2f * vigAspectScale
                    val dist = sqrt(dxNorm * dxNorm + dyNormSq) * 0.70710677f
                    val t = smoothStep(vigEdge0, vigEdge1, dist)
                    val vigMul = (1f + vignetteAmt * t * 0.75f).coerceIn(0.12f, 1.85f)
                    r = (r * vigMul).coerceIn(0f, 1f)
                    g = (g * vigMul).coerceIn(0f, 1f)
                    b = (b * vigMul).coerceIn(0f, 1f)
                }

                // 11. Deterministic Film Grain
                if (grainAmt > 0.001f) {
                    val gx = x / grainScale
                    val gy = y / grainScale
                    val hash = (((gx * 374761393 + gy * 668265263) xor (gx * gy * 1274126177)) and 0xFFFF) / 32767.5f - 1f
                    val lumaMask = 1f - abs(0.2126f * r + 0.7152f * g + 0.0722f * b - 0.5f) * 0.8f
                    val n = hash * grainAmt * lumaMask
                    r = (r + n).coerceIn(0f, 1f)
                    g = (g + n).coerceIn(0f, 1f)
                    b = (b + n).coerceIn(0f, 1f)
                }

                val ri = (r * 255f + 0.5f).toInt().coerceIn(0, 255)
                val gi = (g * 255f + 0.5f).toInt().coerceIn(0, 255)
                val bi = (b * 255f + 0.5f).toInt().coerceIn(0, 255)
                pixels[idx] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
        }

        // 12. Spatial Detail Pass (Texture / Clarity / Sharpening / Noise Reduction)
        if (needDetailPass) {
            applyDetailPass(
                pixels = pixels,
                w = w,
                h = h,
                texture = recipe.texture / 100f,
                clarity = recipe.clarity / 100f,
                sharpening = recipe.sharpening / 100f,
                noiseReduction = recipe.noiseReduction / 100f,
                colorNoiseReduction = recipe.colorNoiseReduction / 100f,
            )
        }

        // 13. Histogram sampling from final adjusted pixels (before visual overlays!)
        val histTargetSamples = if (fastInteractive) 12_000 else 40_000
        val step = max(1, count / histTargetSamples)
        var sampledCount = 0
        for (i in 0 until count step step) {
            val c = pixels[i]
            val ri = (c shr 16) and 0xFF
            val gi = (c shr 8) and 0xFF
            val bi = c and 0xFF
            val li = ((ri * 54 + gi * 183 + bi * 19) shr 8).coerceIn(0, 255)
            histR[ri shr 2] += 1f
            histG[gi shr 2] += 1f
            histB[bi shr 2] += 1f
            histL[li shr 2] += 1f
            if (ri <= 2 && gi <= 2 && bi <= 2) shadowClipCount++
            if (ri >= 253 && gi >= 253 && bi >= 253) highlightClipCount++
            sampledCount++
        }
        val maxBin = max(
            1f,
            max(
                max(histR.maxOrNull() ?: 1f, histG.maxOrNull() ?: 1f),
                max(histB.maxOrNull() ?: 1f, histL.maxOrNull() ?: 1f),
            ),
        )
        for (i in 0 until HIST_BINS) {
            histR[i] /= maxBin
            histG[i] /= maxBin
            histB[i] /= maxBin
            histL[i] /= maxBin
        }

        // 14. Optional Highlight/Shadow Clipping Overlay
        if (showClippingOverlay) {
            for (i in 0 until count) {
                val c = pixels[i]
                val ri = (c shr 16) and 0xFF
                val gi = (c shr 8) and 0xFF
                val bi = c and 0xFF
                if (ri >= 252 && gi >= 252 && bi >= 252) {
                    pixels[i] = 0xFFFF3B30.toInt() // Blown highlights in red
                } else if (ri <= 3 && gi <= 3 && bi <= 3) {
                    pixels[i] = 0xFF2563EB.toInt() // Crushed shadows in blue
                }
            }
        }

        // 15. Optional Red Rubylith Mask Visualization Overlay
        if (showMaskOverlay && activeMaskIdForOverlay != null) {
            val activeIdx = activeMasks.indexOfFirst { it.id == activeMaskIdForOverlay }
            if (activeIdx >= 0) {
                val maskMap = maskAlphaMaps[activeIdx]
                if (maskMap != null) {
                    for (i in 0 until count) {
                        val a = (maskMap[i] * 0.52f).coerceIn(0f, 0.7f)
                        if (a > 0.01f) {
                            val c = pixels[i]
                            val ri = (c shr 16) and 0xFF
                            val gi = (c shr 8) and 0xFF
                            val bi = c and 0xFF
                            val invA = 1f - a
                            val nr = (ri * invA + 255f * a + 0.5f).toInt().coerceIn(0, 255)
                            val ng = (gi * invA + 55f * a + 0.5f).toInt().coerceIn(0, 255)
                            val nb = (bi * invA + 95f * a + 0.5f).toInt().coerceIn(0, 255)
                            pixels[i] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
                        }
                    }
                }
            }
        }

        working.setPixels(pixels, 0, w, 0, 0, w, h)
        return RenderResult(
            bitmap = working,
            histogram = HistogramData(
                red = histR,
                green = histG,
                blue = histB,
                luma = histL,
                hasShadowClip = shadowClipCount > sampledCount * 0.008f,
                hasHighlightClip = highlightClipCount > sampledCount * 0.008f,
            ),
        )
    }

    /**
     * Computes an intelligent Auto Enhance recipe from real luminance percentiles & gray-world WB.
     */
    fun computeAutoEnhance(source: Bitmap, current: EditRecipe): EditRecipe {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val lumaHist = IntArray(256)
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var total = 0
        val step = max(1, pixels.size / 25_000)

        for (i in pixels.indices step step) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val l = ((r * 54 + g * 183 + b * 19) shr 8).coerceIn(0, 255)
            lumaHist[l]++
            sumR += r
            sumG += g
            sumB += b
            total++
        }

        val p2 = percentileFromHist(lumaHist, total, 0.02f) / 255f
        val p50 = percentileFromHist(lumaHist, total, 0.50f) / 255f
        val p98 = percentileFromHist(lumaHist, total, 0.98f) / 255f

        val exposure = ((0.50f - p50) * 1.6f).coerceIn(-0.9f, 1.1f)
        val highlights = if (p98 > 0.88f) -30f else if (p98 < 0.72f) 18f else -10f
        val shadows = if (p2 < 0.08f) 28f else if (p2 > 0.18f) -10f else 18f
        val whites = ((0.96f - p98) * 90f).coerceIn(-18f, 32f)
        val blacks = ((-p2) * 120f).coerceIn(-24f, 12f)
        val contrast = if (p98 - p2 < 0.65f) 24f else 12f

        val avgR = (sumR / total.coerceAtLeast(1)).toFloat()
        val avgG = (sumG / total.coerceAtLeast(1)).toFloat()
        val avgB = (sumB / total.coerceAtLeast(1)).toFloat()
        val temp = (((avgB - avgR) / 255f) * 65f).coerceIn(-24f, 24f)
        val tint = (((avgG - (avgR + avgB) * 0.5f) / 255f) * 45f).coerceIn(-16f, 16f)

        return current.copy(
            exposure = (exposure * 20f).roundToInt() / 20f,
            contrast = contrast.roundToInt().toFloat(),
            highlights = highlights.roundToInt().toFloat(),
            shadows = shadows.roundToInt().toFloat(),
            whites = whites.roundToInt().toFloat(),
            blacks = blacks.roundToInt().toFloat(),
            temperature = temp.roundToInt().toFloat(),
            tint = tint.roundToInt().toFloat(),
            vibrance = 18f,
            clarity = 10f,
            dehaze = 6f,
        )
    }

    /**
     * Samples a pixel at normalized coordinates (nx, ny) to compute neutral White Balance Temp & Tint.
     */
    fun sampleWhiteBalance(source: Bitmap, nx: Float, ny: Float): Pair<Float, Float> {
        val cx = (nx.coerceIn(0f, 1f) * (source.width - 1)).roundToInt()
        val cy = (ny.coerceIn(0f, 1f) * (source.height - 1)).roundToInt()
        var r = 0f; var g = 0f; var b = 0f; var n = 0
        for (dy in -2..2) {
            for (dx in -2..2) {
                val px = (cx + dx).coerceIn(0, source.width - 1)
                val py = (cy + dy).coerceIn(0, source.height - 1)
                val c = source.getPixel(px, py)
                r += (c shr 16) and 0xFF
                g += (c shr 8) and 0xFF
                b += c and 0xFF
                n++
            }
        }
        r /= n; g /= n; b /= n
        val avg = ((r + g + b) / 3f).coerceAtLeast(1f)
        val temp = ((b - r) / avg * 90f).coerceIn(-100f, 100f)
        val tint = ((g - (r + b) * 0.5f) / avg * 90f).coerceIn(-100f, 100f)
        return temp.roundToInt().toFloat() to tint.roundToInt().toFloat()
    }

    /**
     * Samples the hue (0..360) at normalized coordinates (nx, ny) for Color Range masking.
     */
    fun sampleHue(source: Bitmap, nx: Float, ny: Float): Float {
        val cx = (nx.coerceIn(0f, 1f) * (source.width - 1)).roundToInt()
        val cy = (ny.coerceIn(0f, 1f) * (source.height - 1)).roundToInt()
        val c = source.getPixel(cx, cy)
        val hsl = FloatArray(3)
        rgbToHsl(
            ((c shr 16) and 0xFF) / 255f,
            ((c shr 8) and 0xFF) / 255f,
            (c and 0xFF) / 255f,
            hsl,
        )
        return hsl[0]
    }

    private fun computeToneDelta(
        lum: Float,
        contrast: Float,
        highlights: Float,
        shadows: Float,
        whites: Float,
        blacks: Float,
    ): Float {
        var delta = 0f
        if (contrast != 0f) {
            delta += (lum - 0.5f) * contrast * 0.48f
        }
        if (shadows != 0f) {
            val wSh = (1f - lum) * (1f - lum)
            delta += shadows * 0.34f * wSh
        }
        if (highlights != 0f) {
            val wHi = lum * lum
            delta += highlights * 0.34f * wHi
        }
        if (whites != 0f) {
            val wWh = smoothStep(0.55f, 1.0f, lum)
            delta += whites * 0.24f * wWh
        }
        if (blacks != 0f) {
            val wBl = 1f - smoothStep(0.0f, 0.45f, lum)
            delta += blacks * 0.24f * wBl
        }
        return delta
    }

    private fun applyProfileToneInto(r: Float, g: Float, b: Float, profile: ProfileId, out: FloatArray) {
        when (profile) {
            ProfileId.RAW_FLAT -> {
                out[0] = 0.5f + (r - 0.5f) * 0.85f
                out[1] = 0.5f + (g - 0.5f) * 0.85f
                out[2] = 0.5f + (b - 0.5f) * 0.85f
            }
            ProfileId.VIVID -> {
                val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val s = 1.24f
                out[0] = (l + (r - l) * s).coerceIn(0f, 1f)
                out[1] = (l + (g - l) * s).coerceIn(0f, 1f)
                out[2] = (l + (b - l) * s).coerceIn(0f, 1f)
            }
            ProfileId.PORTRA -> {
                out[0] = (r * 1.04f + 0.025f).coerceIn(0f, 1f)
                out[1] = (g * 1.01f + 0.015f).coerceIn(0f, 1f)
                out[2] = (b * 0.96f + 0.03f).coerceIn(0f, 1f)
            }
            ProfileId.CINESTILL -> {
                out[0] = (r * 1.05f - 0.01f).coerceIn(0f, 1f)
                out[1] = (g * 0.99f + 0.01f).coerceIn(0f, 1f)
                out[2] = (b * 1.07f + 0.02f).coerceIn(0f, 1f)
            }
            ProfileId.KODACHROME -> {
                out[0] = (r * 1.09f - 0.01f).coerceIn(0f, 1f)
                out[1] = (g * 1.02f - 0.01f).coerceIn(0f, 1f)
                out[2] = (b * 0.92f).coerceIn(0f, 1f)
            }
            ProfileId.GOLDEN_HOUR -> {
                out[0] = (r * 1.09f + 0.02f).coerceIn(0f, 1f)
                out[1] = (g * 1.02f + 0.01f).coerceIn(0f, 1f)
                out[2] = (b * 0.87f).coerceIn(0f, 1f)
            }
            ProfileId.MATTE_EDITORIAL -> {
                out[0] = (0.06f + r * 0.88f).coerceIn(0f, 1f)
                out[1] = (0.06f + g * 0.88f).coerceIn(0f, 1f)
                out[2] = (0.07f + b * 0.87f).coerceIn(0f, 1f)
            }
            else -> {
                out[0] = r
                out[1] = g
                out[2] = b
            }
        }
    }

    private fun computeMaskAlpha(mask: MaskLayer, pixels: IntArray, w: Int, h: Int): FloatArray {
        val alpha = FloatArray(w * h)
        val invW = 1f / (w - 1).coerceAtLeast(1)
        val invH = 1f / (h - 1).coerceAtLeast(1)
        val hsl = FloatArray(3)

        when (mask.type) {
            MaskType.LINEAR -> {
                val vx = mask.endX - mask.startX
                val vy = mask.endY - mask.startY
                val lenSq = (vx * vx + vy * vy).coerceAtLeast(1e-5f)
                for (y in 0 until h) {
                    val ny = y * invH
                    val row = y * w
                    for (x in 0 until w) {
                        val nx = x * invW
                        val proj = ((nx - mask.startX) * vx + (ny - mask.startY) * vy) / lenSq
                        val t = (1f - proj).coerceIn(0f, 1f)
                        alpha[row + x] = t * t * (3f - 2f * t)
                    }
                }
            }
            MaskType.RADIAL -> {
                val rx = mask.radiusX.coerceAtLeast(0.03f)
                val ry = mask.radiusY.coerceAtLeast(0.03f)
                val inner = (1f - mask.feather.coerceIn(0.05f, 0.98f)).coerceIn(0f, 0.95f)
                for (y in 0 until h) {
                    val dy = (y * invH - mask.centerY) / ry
                    val dySq = dy * dy
                    val row = y * w
                    for (x in 0 until w) {
                        val dx = (x * invW - mask.centerX) / rx
                        val d = sqrt(dx * dx + dySq)
                        alpha[row + x] = 1f - smoothStep(inner, 1f, d)
                    }
                }
            }
            MaskType.BRUSH -> {
                val minDim = min(w, h).toFloat()
                for (stroke in mask.strokes) {
                    val rPx = (stroke.radius * minDim).coerceAtLeast(6f)
                    val innerR = rPx * (1f - stroke.feather.coerceIn(0.1f, 0.98f))
                    val flow = stroke.flow.coerceIn(0.05f, 1f)
                    val rSq = rPx * rPx
                    for (pt in stroke.points) {
                        val cx = pt.x * w
                        val cy = pt.y * h
                        val minX = (cx - rPx).toInt().coerceIn(0, w - 1)
                        val maxX = (cx + rPx).toInt().coerceIn(0, w - 1)
                        val minY = (cy - rPx).toInt().coerceIn(0, h - 1)
                        val maxY = (cy + rPx).toInt().coerceIn(0, h - 1)
                        for (py in minY..maxY) {
                            val dy = py - cy
                            val dySq = dy * dy
                            val row = py * w
                            for (px in minX..maxX) {
                                val dx = px - cx
                                val dSq = dx * dx + dySq
                                if (dSq < rSq) {
                                    val d = sqrt(dSq)
                                    val dab = (1f - smoothStep(innerR, rPx, d)) * flow
                                    val cur = alpha[row + px]
                                    alpha[row + px] = if (stroke.isEraser) {
                                        (cur * (1f - dab)).coerceIn(0f, 1f)
                                    } else {
                                        max(cur, dab)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            MaskType.LUMINANCE_RANGE -> {
                val lo = min(mask.lumMin, mask.lumMax)
                val hi = max(mask.lumMin, mask.lumMax)
                val feather = (mask.lumSmoothness * 0.35f).coerceAtLeast(0.02f)
                for (i in alpha.indices) {
                    val c = pixels[i]
                    val lum = (0.2126f * ((c shr 16) and 0xFF) +
                        0.7152f * ((c shr 8) and 0xFF) +
                        0.0722f * (c and 0xFF)) / 255f
                    val inLow = smoothStep(lo - feather, lo + feather, lum)
                    val inHigh = 1f - smoothStep(hi - feather, hi + feather, lum)
                    alpha[i] = (inLow * inHigh).coerceIn(0f, 1f)
                }
            }
            MaskType.COLOR_RANGE -> {
                val range = (22f + mask.colorFuzziness * 75f)
                for (i in alpha.indices) {
                    val c = pixels[i]
                    rgbToHsl(
                        ((c shr 16) and 0xFF) / 255f,
                        ((c shr 8) and 0xFF) / 255f,
                        (c and 0xFF) / 255f,
                        hsl,
                    )
                    var dist = abs(hsl[0] - mask.targetHue)
                    if (dist > 180f) dist = 360f - dist
                    val satGate = smoothStep(0.06f, 0.22f, hsl[1])
                    alpha[i] = ((1f - smoothStep(range * 0.35f, range, dist)) * satGate).coerceIn(0f, 1f)
                }
            }
            MaskType.SKY -> {
                // Smart sky heuristic: favors upper frame, bright/low-sat or blue-cyan-lavender twilight sky
                for (y in 0 until h) {
                    val ny = y * invH
                    val verticalGate = 1f - smoothStep(0.32f, 0.72f, ny)
                    val row = y * w
                    for (x in 0 until w) {
                        val c = pixels[row + x]
                        val r = ((c shr 16) and 0xFF) / 255f
                        val g = ((c shr 8) and 0xFF) / 255f
                        val b = (c and 0xFF) / 255f
                        val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
                        val blueScore = smoothStep(-0.08f, 0.16f, b - g * 0.45f - r * 0.40f)
                        val brightnessScore = smoothStep(0.28f, 0.74f, lum)
                        alpha[row + x] = (verticalGate * max(blueScore, brightnessScore * 0.92f)).coerceIn(0f, 1f)
                    }
                }
            }
            MaskType.SUBJECT -> {
                val smartMaskApplied = applySavedSubjectMask(mask, alpha, w, h)
                val poly = mask.subjectPolygon
                if (smartMaskApplied) {
                    // Already populated pixel-accurate subject alpha with separable edge feathering
                } else if (poly.size >= 3) {
                    // Downsample very dense hand-drawn loops for blazing fast real-time scrubbing
                    val pts = downsamplePolygon(poly, maxPoints = 48)
                    val n = pts.size
                    val pxX = FloatArray(n) { pts[it].x }
                    val pxY = FloatArray(n) { pts[it].y }
                    val minPxX = pxX.minOrNull() ?: 0f
                    val maxPxX = pxX.maxOrNull() ?: 1f
                    val minPxY = pxY.minOrNull() ?: 0f
                    val maxPxY = pxY.maxOrNull() ?: 1f

                    // Precompute edge vectors & reciprocals once instead of per pixel
                    val segDx = FloatArray(n)
                    val segDy = FloatArray(n)
                    val segInvLenSq = FloatArray(n)
                    val edgeSlope = FloatArray(n)
                    val prevIdx = IntArray(n)
                    run {
                        var j = n - 1
                        for (i in 0 until n) {
                            prevIdx[i] = j
                            val ex = pxX[j] - pxX[i]
                            val ey = pxY[j] - pxY[i]
                            segDx[i] = ex
                            segDy[i] = ey
                            val lenSq = ex * ex + ey * ey
                            segInvLenSq[i] = if (lenSq < 1e-8f) 0f else 1f / lenSq
                            edgeSlope[i] = ex / if (abs(ey) < 1e-6f) 1e-6f else ey
                            j = i
                        }
                    }

                    val feather = (0.010f + mask.subjectFeather.coerceIn(0f, 1f) * 0.11f)
                    val boundMinX = ((minPxX - feather) * w).toInt().coerceIn(0, w - 1)
                    val boundMaxX = ((maxPxX + feather) * w).toInt().coerceIn(0, w - 1)
                    val boundMinY = ((minPxY - feather) * h).toInt().coerceIn(0, h - 1)
                    val boundMaxY = ((maxPxY + feather) * h).toInt().coerceIn(0, h - 1)
                    val featherSq = feather * feather
                    val invTwoFeather = 1f / (2f * feather).coerceAtLeast(1e-5f)

                    for (y in boundMinY..boundMaxY) {
                        val ny = y * invH
                        val row = y * w
                        for (x in boundMinX..boundMaxX) {
                            val nx = x * invW
                            // Even-odd ray-casting test + minimum distance to polygon edges
                            var inside = false
                            var minDistSq = Float.MAX_VALUE
                            for (i in 0 until n) {
                                val xi = pxX[i]
                                val yi = pxY[i]
                                val yj = pxY[prevIdx[i]]
                                if (((yi > ny) != (yj > ny)) && (nx < edgeSlope[i] * (ny - yi) + xi)) {
                                    inside = !inside
                                }
                                val invLenSq = segInvLenSq[i]
                                val dSq = if (invLenSq == 0f) {
                                    val ex = nx - xi
                                    val ey = ny - yi
                                    ex * ex + ey * ey
                                } else {
                                    val sdx = segDx[i]
                                    val sdy = segDy[i]
                                    val t = (((nx - xi) * sdx + (ny - yi) * sdy) * invLenSq).coerceIn(0f, 1f)
                                    val ex = nx - (xi + t * sdx)
                                    val ey = ny - (yi + t * sdy)
                                    ex * ex + ey * ey
                                }
                                if (dSq < minDistSq) minDistSq = dSq
                            }
                            alpha[row + x] = if (inside) {
                                if (minDistSq >= featherSq) 1f
                                else {
                                    val t = ((sqrt(minDistSq) + feather) * invTwoFeather).coerceIn(0f, 1f)
                                    t * t * (3f - 2f * t)
                                }
                            } else {
                                if (minDistSq >= featherSq) 0f
                                else {
                                    val t = ((feather - sqrt(minDistSq)) * invTwoFeather).coerceIn(0f, 1f)
                                    t * t * (3f - 2f * t)
                                }
                            }
                        }
                    }
                } else {
                    // Subtle center-weighted fallback before user circles a subject
                    for (y in 0 until h) {
                        val ny = y * invH
                        val dy = (ny - 0.50f) / 0.42f
                        val row = y * w
                        for (x in 0 until w) {
                            val nx = x * invW
                            val dx = (nx - 0.50f) / 0.34f
                            val radial = 1f - smoothStep(0.25f, 1.05f, sqrt(dx * dx + dy * dy))
                            val c = pixels[row + x]
                            val r = ((c shr 16) and 0xFF) / 255f
                            val g = ((c shr 8) and 0xFF) / 255f
                            val b = (c and 0xFF) / 255f
                            val sat = (max(r, max(g, b)) - min(r, min(g, b)))
                            val warmth = (r - b).coerceIn(0f, 0.4f) * 0.8f
                            alpha[row + x] = (radial * (0.72f + sat * 0.35f + warmth)).coerceIn(0f, 1f)
                        }
                    }
                }
            }
        }

        if (mask.inverted) {
            for (i in alpha.indices) alpha[i] = 1f - alpha[i]
        }
        return alpha
    }

    private fun applySavedSubjectMask(mask: MaskLayer, outAlpha: FloatArray, w: Int, h: Int): Boolean {
        val path = mask.subjectMaskPath ?: return false
        val file = File(path)
        if (!file.exists()) return false
        val key = "$path:${file.lastModified()}"

        var srcAlpha: FloatArray?
        var dims: Pair<Int, Int>?
        synchronized(subjectMaskCache) {
            srcAlpha = subjectMaskCache.get(key)
            dims = subjectMaskDims[key]
        }

        if (srcAlpha == null || dims == null) {
            val bmp = runCatching { BitmapFactory.decodeFile(path) }.getOrNull() ?: return false
            val sw = bmp.width
            val sh = bmp.height
            val px = IntArray(sw * sh)
            bmp.getPixels(px, 0, sw, 0, 0, sw, sh)
            bmp.recycle()
            val loaded = FloatArray(sw * sh) { i -> ((px[i] shr 16) and 0xFF) / 255f }
            synchronized(subjectMaskCache) {
                subjectMaskCache.put(key, loaded)
                subjectMaskDims[key] = sw to sh
            }
            srcAlpha = loaded
            dims = sw to sh
        }

        val data = srcAlpha ?: return false
        val (sw, sh) = dims ?: return false
        if (sw < 2 || sh < 2) return false

        // Bilinear sample from compact saved mask to current render resolution
        val scaleX = (sw - 1).toFloat() / (w - 1).coerceAtLeast(1)
        val scaleY = (sh - 1).toFloat() / (h - 1).coerceAtLeast(1)
        for (y in 0 until h) {
            val fy = y * scaleY
            val y0 = fy.toInt().coerceIn(0, sh - 1)
            val y1 = (y0 + 1).coerceAtMost(sh - 1)
            val wy = fy - y0
            val wy0 = 1f - wy
            val r0 = y0 * sw
            val r1 = y1 * sw
            val dstRow = y * w
            for (x in 0 until w) {
                val fx = x * scaleX
                val x0 = fx.toInt().coerceIn(0, sw - 1)
                val x1 = (x0 + 1).coerceAtMost(sw - 1)
                val wx = fx - x0
                val top = data[r0 + x0] * (1f - wx) + data[r0 + x1] * wx
                val bot = data[r1 + x0] * (1f - wx) + data[r1 + x1] * wx
                outAlpha[dstRow + x] = top * wy0 + bot * wy
            }
        }

        // Fast O(w*h) separable box blur feathering controlled by mask.subjectFeather
        val featherAmt = mask.subjectFeather.coerceIn(0f, 1f)
        val radius = ((min(w, h) * 0.045f) * featherAmt).roundToInt()
        if (radius >= 1) {
            val temp = FloatArray(w * h)
            val win = (radius * 2 + 1).toFloat()
            val invWin = 1f / win
            // Horizontal pass
            for (y in 0 until h) {
                val row = y * w
                var sum = outAlpha[row] * (radius + 1)
                for (i in 1..radius) sum += outAlpha[row + i.coerceAtMost(w - 1)]
                for (x in 0 until w) {
                    temp[row + x] = sum * invWin
                    val addIdx = (x + radius + 1).coerceAtMost(w - 1)
                    val remIdx = (x - radius).coerceAtLeast(0)
                    sum += outAlpha[row + addIdx] - outAlpha[row + remIdx]
                }
            }
            // Vertical pass
            for (x in 0 until w) {
                var sum = temp[x] * (radius + 1)
                for (i in 1..radius) sum += temp[i.coerceAtMost(h - 1) * w + x]
                for (y in 0 until h) {
                    outAlpha[y * w + x] = (sum * invWin).coerceIn(0f, 1f)
                    val addY = (y + radius + 1).coerceAtMost(h - 1)
                    val remY = (y - radius).coerceAtLeast(0)
                    sum += temp[addY * w + x] - temp[remY * w + x]
                }
            }
        }
        return true
    }

    private fun downsamplePolygon(
        points: List<com.example.data.model.BrushPoint>,
        maxPoints: Int,
    ): List<com.example.data.model.BrushPoint> {
        if (points.size <= maxPoints) return points
        val out = ArrayList<com.example.data.model.BrushPoint>(maxPoints)
        val step = (points.size - 1).toFloat() / maxPoints
        for (i in 0 until maxPoints) {
            out.add(points[(i * step).roundToInt().coerceIn(0, points.lastIndex)])
        }
        return out
    }

    private fun applyDetailPass(
        pixels: IntArray,
        w: Int,
        h: Int,
        texture: Float,
        clarity: Float,
        sharpening: Float,
        noiseReduction: Float,
        colorNoiseReduction: Float,
    ) {
        val src = pixels.copyOf()
        val unsharpAmount = texture * 0.42f + clarity * 0.38f + sharpening * 0.65f
        val nrMix = (noiseReduction * 0.65f).coerceIn(0f, 0.8f)
        val cnrMix = (colorNoiseReduction * 0.72f).coerceIn(0f, 0.85f)
        val step = if (abs(clarity) > abs(sharpening)) 2 else 1

        val cnrKeep = 1f - cnrMix
        val doNr = nrMix > 0.01f
        val doCnr = cnrMix > 0.01f
        val doUnsharp = abs(unsharpAmount) > 0.01f
        val rowStep = step * w

        for (y in step until h - step) {
            val row = y * w
            for (x in step until w - step) {
                val idx = row + x
                val c = src[idx]
                var nr = ((c shr 16) and 0xFF).toFloat()
                var ng = ((c shr 8) and 0xFF).toFloat()
                var nb = (c and 0xFF).toFloat()

                val n1 = src[idx - step]
                val n2 = src[idx + step]
                val n3 = src[idx - rowStep]
                val n4 = src[idx + rowStep]

                val br = (((n1 shr 16) and 0xFF) + ((n2 shr 16) and 0xFF) + ((n3 shr 16) and 0xFF) + ((n4 shr 16) and 0xFF)) * 0.25f
                val bg = (((n1 shr 8) and 0xFF) + ((n2 shr 8) and 0xFF) + ((n3 shr 8) and 0xFF) + ((n4 shr 8) and 0xFF)) * 0.25f
                val bb = ((n1 and 0xFF) + (n2 and 0xFF) + (n3 and 0xFF) + (n4 and 0xFF)) * 0.25f

                if (doNr) {
                    val diff = abs(nr - br) + abs(ng - bg) + abs(nb - bb)
                    val edgeGuard = (1f - smoothStep(18f, 95f, diff)) * nrMix
                    nr += (br - nr) * edgeGuard
                    ng += (bg - ng) * edgeGuard
                    nb += (bb - nb) * edgeGuard
                }

                if (doCnr) {
                    val cLuma = 0.2126f * nr + 0.7152f * ng + 0.0722f * nb
                    val bLuma = 0.2126f * br + 0.7152f * bg + 0.0722f * bb
                    nr = cLuma + (nr - cLuma) * cnrKeep + (br - bLuma) * cnrMix
                    ng = cLuma + (ng - cLuma) * cnrKeep + (bg - bLuma) * cnrMix
                    nb = cLuma + (nb - cLuma) * cnrKeep + (bb - bLuma) * cnrMix
                }

                if (doUnsharp) {
                    val cLuma = 0.2126f * nr + 0.7152f * ng + 0.0722f * nb
                    val bLuma = 0.2126f * br + 0.7152f * bg + 0.0722f * bb
                    val detailBoost = (cLuma - bLuma) * unsharpAmount
                    nr += detailBoost
                    ng += detailBoost
                    nb += detailBoost
                }

                val ri = (nr + 0.5f).toInt().coerceIn(0, 255)
                val gi = (ng + 0.5f).toInt().coerceIn(0, 255)
                val bi = (nb + 0.5f).toInt().coerceIn(0, 255)
                pixels[idx] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
        }
    }

    private fun applyGeometry(source: Bitmap, recipe: EditRecipe): Bitmap {
        var bmp = source

        // 1. Rotate 90° steps & flip
        if (recipe.rotationDegrees != 0 || recipe.flipHorizontal || recipe.flipVertical) {
            val matrix = Matrix().apply {
                if (recipe.flipHorizontal || recipe.flipVertical) {
                    postScale(if (recipe.flipHorizontal) -1f else 1f, if (recipe.flipVertical) -1f else 1f)
                }
                if (recipe.rotationDegrees != 0) {
                    postRotate(recipe.rotationDegrees.toFloat())
                }
            }
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
        }

        // 2. Crop normalized rect
        val l = recipe.cropLeft.coerceIn(0f, 0.92f)
        val t = recipe.cropTop.coerceIn(0f, 0.92f)
        val r = recipe.cropRight.coerceIn(l + 0.08f, 1f)
        val b = recipe.cropBottom.coerceIn(t + 0.08f, 1f)
        if (l > 0.001f || t > 0.001f || r < 0.999f || b < 0.999f) {
            val x = (l * bmp.width).roundToInt().coerceIn(0, bmp.width - 1)
            val y = (t * bmp.height).roundToInt().coerceIn(0, bmp.height - 1)
            val cw = ((r - l) * bmp.width).roundToInt().coerceIn(1, bmp.width - x)
            val ch = ((b - t) * bmp.height).roundToInt().coerceIn(1, bmp.height - y)
            val cropped = Bitmap.createBitmap(bmp, x, y, cw, ch)
            if (cropped !== bmp && bmp !== source) bmp.recycle()
            bmp = cropped
        }

        // 3. Straighten angle (zoom slightly to avoid empty corners)
        if (abs(recipe.straightenAngle) > 0.05f) {
            val w = bmp.width.toFloat()
            val h = bmp.height.toFloat()
            val rad = abs(recipe.straightenAngle) * (PI / 180.0)
            val zoom = (cos(rad) + max(w / h, h / w) * sin(rad)).toFloat().coerceIn(1f, 2.2f)
            val out = createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val m = Matrix().apply {
                postTranslate(-w / 2f, -h / 2f)
                postScale(zoom, zoom)
                postRotate(recipe.straightenAngle)
                postTranslate(w / 2f, h / 2f)
            }
            canvas.drawBitmap(bmp, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            if (bmp !== source) bmp.recycle()
            bmp = out
        }

        // 4. Perspective Horizontal/Vertical trapezoid keystone correction
        if (abs(recipe.perspectiveH) > 0.5f || abs(recipe.perspectiveV) > 0.5f) {
            val w = bmp.width.toFloat()
            val h = bmp.height.toFloat()
            val px = recipe.perspectiveV / 100f * w * 0.14f
            val py = recipe.perspectiveH / 100f * h * 0.14f
            val srcPts = floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h)
            val dstPts = floatArrayOf(
                px.coerceAtLeast(0f), py.coerceAtLeast(0f),
                w - (-px).coerceAtLeast(0f), (-py).coerceAtLeast(0f),
                w - px.coerceAtLeast(0f), h - (-py).coerceAtLeast(0f),
                (-px).coerceAtLeast(0f), h - py.coerceAtLeast(0f),
            )
            val m = Matrix().apply { setPolyToPoly(dstPts, 0, srcPts, 0, 4) }
            val out = createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val path = Path().apply { addRect(0f, 0f, w, h, Path.Direction.CW) }
            canvas.clipPath(path)
            canvas.drawBitmap(bmp, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            if (bmp !== source) bmp.recycle()
            bmp = out
        }

        return if (bmp.isMutable) bmp else bmp.copy(Bitmap.Config.ARGB_8888, true).also {
            if (bmp !== source) bmp.recycle()
        }
    }

    private fun rgbToHsl(r: Float, g: Float, b: Float, out: FloatArray) {
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val delta = mx - mn
        val l = (mx + mn) * 0.5f
        val s = if (delta < 1e-5f) 0f else delta / (1f - abs(2f * l - 1f)).coerceAtLeast(1e-5f)
        val h = when {
            delta < 1e-5f -> 0f
            mx == r -> 60f * (((g - b) / delta) % 6f)
            mx == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        out[0] = (h + 360f) % 360f
        out[1] = s.coerceIn(0f, 1f)
        out[2] = l.coerceIn(0f, 1f)
    }

    private fun hslToRgbInto(h: Float, s: Float, l: Float, out: FloatArray) {
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - c * 0.5f
        val rp: Float
        val gp: Float
        val bp: Float
        when {
            h < 60f -> { rp = c; gp = x; bp = 0f }
            h < 120f -> { rp = x; gp = c; bp = 0f }
            h < 180f -> { rp = 0f; gp = c; bp = x }
            h < 240f -> { rp = 0f; gp = x; bp = c }
            h < 300f -> { rp = x; gp = 0f; bp = c }
            else -> { rp = c; gp = 0f; bp = x }
        }
        out[0] = (rp + m).coerceIn(0f, 1f)
        out[1] = (gp + m).coerceIn(0f, 1f)
        out[2] = (bp + m).coerceIn(0f, 1f)
    }

    private fun wheelToRgbOffset(hueDeg: Float, strength: Float): FloatArray {
        if (strength <= 0.001f) return floatArrayOf(0f, 0f, 0f)
        val rgb = FloatArray(3)
        hslToRgbInto(((hueDeg % 360f) + 360f) % 360f, 1f, 0.5f, rgb)
        val avg = (rgb[0] + rgb[1] + rgb[2]) / 3f
        return floatArrayOf(
            (rgb[0] - avg) * strength,
            (rgb[1] - avg) * strength,
            (rgb[2] - avg) * strength,
        )
    }

    private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
        val span = (edge1 - edge0).coerceAtLeast(1e-5f)
        val t = ((x - edge0) / span).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun percentileFromHist(hist: IntArray, total: Int, p: Float): Int {
        val target = (total * p).toInt()
        var acc = 0
        for (i in hist.indices) {
            acc += hist[i]
            if (acc >= target) return i
        }
        return 255
    }
}
