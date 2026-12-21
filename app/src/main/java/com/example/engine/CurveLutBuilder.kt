package com.example.engine

import com.example.data.model.CurvePoint
import com.example.data.model.ToneCurveState
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Builds smooth 256-entry Lookup Tables using Fritsch-Carlson monotone cubic Hermite interpolation
 * so tone curves never overshoot, ring, or invert local gradients.
 */
object CurveLutBuilder {

    fun buildLut(points: List<CurvePoint>, size: Int = 256): FloatArray {
        val sorted = sanitizePoints(points)
        val n = sorted.size
        val lut = FloatArray(size)

        if (n < 2) {
            for (i in 0 until size) lut[i] = i / (size - 1f)
            return lut
        }
        if (n == 2) {
            val p0 = sorted[0]
            val p1 = sorted[1]
            val dx = (p1.x - p0.x).coerceAtLeast(1e-5f)
            for (i in 0 until size) {
                val x = i / (size - 1f)
                val y = when {
                    x <= p0.x -> p0.y
                    x >= p1.x -> p1.y
                    else -> p0.y + (x - p0.x) / dx * (p1.y - p0.y)
                }
                lut[i] = y.coerceIn(0f, 1f)
            }
            return lut
        }

        val dx = FloatArray(n - 1)
        val dy = FloatArray(n - 1)
        val slopes = FloatArray(n - 1)
        for (i in 0 until n - 1) {
            dx[i] = (sorted[i + 1].x - sorted[i].x).coerceAtLeast(1e-5f)
            dy[i] = sorted[i + 1].y - sorted[i].y
            slopes[i] = dy[i] / dx[i]
        }

        val tangents = FloatArray(n)
        tangents[0] = slopes[0]
        tangents[n - 1] = slopes[n - 2]
        for (i in 1 until n - 1) {
            if (slopes[i - 1] * slopes[i] <= 0f) {
                tangents[i] = 0f
            } else {
                tangents[i] = (slopes[i - 1] + slopes[i]) * 0.5f
            }
        }

        // Fritsch-Carlson monotonicity constraints
        for (i in 0 until n - 1) {
            if (abs(slopes[i]) < 1e-6f) {
                tangents[i] = 0f
                tangents[i + 1] = 0f
            } else {
                val a = tangents[i] / slopes[i]
                val b = tangents[i + 1] / slopes[i]
                val s = hypot(a, b)
                if (s > 3f) {
                    val t = 3f / s
                    tangents[i] = t * a * slopes[i]
                    tangents[i + 1] = t * b * slopes[i]
                }
            }
        }

        var seg = 0
        for (i in 0 until size) {
            val x = i / (size - 1f)
            val y = when {
                x <= sorted[0].x -> sorted[0].y
                x >= sorted[n - 1].x -> sorted[n - 1].y
                else -> {
                    while (seg < n - 2 && x > sorted[seg + 1].x) seg++
                    val h = dx[seg]
                    val t = ((x - sorted[seg].x) / h).coerceIn(0f, 1f)
                    val t2 = t * t
                    val t3 = t2 * t
                    val h00 = 2f * t3 - 3f * t2 + 1f
                    val h10 = t3 - 2f * t2 + t
                    val h01 = -2f * t3 + 3f * t2
                    val h11 = t3 - t2
                    h00 * sorted[seg].y + h10 * h * tangents[seg] +
                        h01 * sorted[seg + 1].y + h11 * h * tangents[seg + 1]
                }
            }
            lut[i] = y.coerceIn(0f, 1f)
        }
        return lut
    }

    /**
     * Combines parametric curve sliders (shadows, darks, lights, highlights) on top of a base LUT.
     */
    fun applyParametric(baseLut: FloatArray, curve: ToneCurveState): FloatArray {
        val sh = curve.parametricShadows / 100f
        val dk = curve.parametricDarks / 100f
        val lt = curve.parametricLights / 100f
        val hi = curve.parametricHighlights / 100f
        if (sh == 0f && dk == 0f && lt == 0f && hi == 0f) return baseLut

        val out = FloatArray(baseLut.size)
        for (i in baseLut.indices) {
            val x = baseLut[i]
            val wShadow = gaussian(x, 0.14f, 0.16f)
            val wDark = gaussian(x, 0.36f, 0.18f)
            val wLight = gaussian(x, 0.64f, 0.18f)
            val wHighlight = gaussian(x, 0.86f, 0.16f)
            val delta = sh * 0.22f * wShadow +
                dk * 0.20f * wDark +
                lt * 0.20f * wLight +
                hi * 0.22f * wHighlight
            out[i] = (x + delta).coerceIn(0f, 1f)
        }
        return out
    }

    /**
     * Samples a composed curve LUT (channel curve composed after RGB master curve).
     */
    fun composeChannelLut(masterLut: FloatArray, channelLut: FloatArray): FloatArray {
        val out = FloatArray(masterLut.size)
        val maxIdx = (channelLut.size - 1).toFloat()
        for (i in masterLut.indices) {
            val v = masterLut[i].coerceIn(0f, 1f) * maxIdx
            val lo = v.toInt().coerceIn(0, channelLut.size - 1)
            val hi = (lo + 1).coerceIn(0, channelLut.size - 1)
            val f = v - lo
            out[i] = (channelLut[lo] * (1f - f) + channelLut[hi] * f).coerceIn(0f, 1f)
        }
        return out
    }

    fun evaluateCurve(points: List<CurvePoint>, x: Float): Float {
        val lut = buildLut(points, 128)
        val idx = (x.coerceIn(0f, 1f) * 127f).toInt().coerceIn(0, 127)
        return lut[idx]
    }

    private fun sanitizePoints(points: List<CurvePoint>): List<CurvePoint> {
        if (points.isEmpty()) return ToneCurveState.defaultLinearPoints()
        return points
            .map { CurvePoint(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) }
            .sortedBy { it.x }
            .fold(mutableListOf()) { acc, pt ->
                if (acc.isEmpty() || pt.x - acc.last().x >= 0.01f) {
                    acc.add(pt)
                } else {
                    acc[acc.lastIndex] = pt
                }
                acc
            }
    }

    private fun gaussian(x: Float, center: Float, width: Float): Float {
        val d = (x - center) / width
        return kotlin.math.exp(-d * d * 0.5f)
    }
}
