package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.example.data.model.BrushPoint
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class SmartSubjectResult(
    val contour: List<BrushPoint>,
    val maskFilePath: String?,
    val label: String?,
    val usedMlKit: Boolean,
)

/**
 * Smart Circle-to-Subject engine:
 * 1. Tries on-device ML Kit Multi-Subject Segmentation to isolate the exact object inside the
 *    user's drawn circle with pixel-accurate confidence masks.
 * 2. Falls back instantly to a pure-Kotlin edge-aware color-model segmenter (GrabCut-inspired)
 *    if ML Kit is unavailable, still downloading its Play Services model, or misses a subtle object.
 * 3. Traces & smooths the outer silhouette contour so the editor outline snaps around subject edges.
 * 4. Saves a compact grayscale alpha PNG to app-private storage (zero Room/JSON bloat).
 * 5. Runs bundled offline ML Kit Image Labeling on a tight padded crop of the isolated subject to
 *    identify what was circled (e.g., "Dog", "Flower", "Car", "Coffee").
 */
object SmartSubjectSegmenter {

    private const val ML_WORK_LONG_EDGE = 720
    private const val MASK_SAVE_LONG_EDGE = 280
    private const val FALLBACK_LONG_EDGE = 144
    private const val ML_TIMEOUT_MS = 6_500L

    private val GENERIC_LABELS = setOf(
        "photo", "image", "snapshot", "photography", "picture", "color", "light",
        "event", "fun", "cool", "beauty", "art", "style",
    )

    private val subjectSegmenter by lazy {
        val resultOpts = SubjectSegmenterOptions.SubjectResultOptions.Builder()
            .enableConfidenceMask()
            .build()
        val opts = SubjectSegmenterOptions.Builder()
            .enableMultipleSubjects(resultOpts)
            .build()
        SubjectSegmentation.getClient(opts)
    }

    private val imageLabeler by lazy {
        val opts = ImageLabelerOptions.Builder()
            .setConfidenceThreshold(0.52f)
            .build()
        ImageLabeling.getClient(opts)
    }

    suspend fun segmentCircledSubject(
        context: Context,
        source: Bitmap,
        lassoPoints: List<BrushPoint>,
        maskId: String,
    ): SmartSubjectResult = withContext(Dispatchers.Default) {
        if (lassoPoints.size < 3) {
            return@withContext SmartSubjectResult(
                contour = lassoPoints,
                maskFilePath = null,
                label = null,
                usedMlKit = false,
            )
        }

        // 1. Primary path: on-device ML Kit Subject Segmentation
        val mlMask = tryMlKitSegmentation(source, lassoPoints)
        val usedMlKit = mlMask != null

        // 2. Fallback path: instant edge-aware color-model segmentation
        val maskGrid = mlMask ?: runEdgeAwareFallback(source, lassoPoints)

        // 3. Keep the mask crisp & trace the outer silhouette contour
        val tracedContour = traceAndSmoothContour(maskGrid)
        val finalContour = if (tracedContour.size >= 6) tracedContour else lassoPoints

        // 4. Persist compact grayscale alpha mask PNG
        val maskPath = saveMaskPng(context, maskGrid, maskId)

        // 5. Identify the circled object on-device using the cropped subject region
        val label = runCatching { identifySubject(source, maskGrid) }.getOrNull()

        SmartSubjectResult(
            contour = finalContour,
            maskFilePath = maskPath,
            label = label,
            usedMlKit = usedMlKit,
        )
    }

    fun deleteMaskFile(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching { File(path).delete() }
    }

    private class MaskGrid(
        val width: Int,
        val height: Int,
        val alpha: FloatArray, // 0..1
    )

    private suspend fun tryMlKitSegmentation(
        source: Bitmap,
        lassoPoints: List<BrushPoint>,
    ): MaskGrid? = withTimeoutOrNull(ML_TIMEOUT_MS) {
        runCatching {
            val workBmp = scaleDown(source, ML_WORK_LONG_EDGE)
            val input = InputImage.fromBitmap(workBmp, 0)
            val result = subjectSegmenter.process(input).awaitTask()
            val subjects = result.subjects
            if (subjects.isEmpty()) {
                if (workBmp !== source) workBmp.recycle()
                return@runCatching null
            }

            // Build normalized lasso polygon for overlap scoring
            val poly = downsample(lassoPoints, 64)
            val w = workBmp.width
            val h = workBmp.height

            // Score each detected ML Kit subject by how strongly it sits inside the user's circle
            data class Scored(val index: Int, val score: Float, val insideFrac: Float, val fillFrac: Float)
            val lassoMinX = poly.minOf { it.x }
            val lassoMaxX = poly.maxOf { it.x }
            val lassoMinY = poly.minOf { it.y }
            val lassoMaxY = poly.maxOf { it.y }
            val lassoBoxArea = ((lassoMaxX - lassoMinX) * (lassoMaxY - lassoMinY)).coerceAtLeast(1e-4f)

            val scored = mutableListOf<Scored>()
            subjects.forEachIndexed { idx, subj ->
                val buf = subj.confidenceMask ?: return@forEachIndexed
                buf.rewind()
                val sw = subj.width
                val sh = subj.height
                val sx = subj.startX
                val sy = subj.startY
                if (sw <= 0 || sh <= 0) return@forEachIndexed

                // Sample roughly ~1200 points per subject for instant scoring
                val step = max(1, sqrt((sw * sh) / 1200f).toInt())
                var subjCount = 0
                var insideCount = 0
                for (y in 0 until sh step step) {
                    val ny = (sy + y).toFloat() / (h - 1).coerceAtLeast(1)
                    if (ny < lassoMinY || ny > lassoMaxY) {
                        for (x in 0 until sw step step) {
                            val conf = buf.get(y * sw + x)
                            if (conf >= 0.45f) subjCount++
                        }
                        continue
                    }
                    for (x in 0 until sw step step) {
                        val conf = buf.get(y * sw + x)
                        if (conf >= 0.45f) {
                            subjCount++
                            val nx = (sx + x).toFloat() / (w - 1).coerceAtLeast(1)
                            if (nx in lassoMinX..lassoMaxX && pointInPolygon(nx, ny, poly)) {
                                insideCount++
                            }
                        }
                    }
                }
                if (subjCount == 0 || insideCount == 0) return@forEachIndexed
                val insideFrac = insideCount.toFloat() / subjCount
                val approxSubjArea = (sw.toFloat() * sh) / (w.toFloat() * h).coerceAtLeast(1f)
                val fillFrac = (insideFrac * approxSubjArea / lassoBoxArea).coerceIn(0f, 1.5f)
                val combined = insideFrac * 0.65f + fillFrac.coerceAtMost(1f) * 0.35f
                if (insideFrac >= 0.14f) {
                    scored.add(Scored(idx, combined, insideFrac, fillFrac))
                }
            }

            if (scored.isEmpty()) {
                if (workBmp !== source) workBmp.recycle()
                return@runCatching null
            }

            // Pick the strongest match, plus any additional subjects clearly circled together
            val best = scored.maxByOrNull { it.score }!!
            val chosen = scored.filter { it.index == best.index || it.insideFrac >= 0.45f }

            // Downsample merged confidence mask to MASK_SAVE_LONG_EDGE
            val longEdge = max(w, h)
            val gridScale = (MASK_SAVE_LONG_EDGE.toFloat() / longEdge).coerceAtMost(1f)
            val gw = (w * gridScale).roundToInt().coerceAtLeast(16)
            val gh = (h * gridScale).roundToInt().coerceAtLeast(16)
            val merged = FloatArray(gw * gh)

            for (item in chosen) {
                val subj = subjects[item.index]
                val buf = subj.confidenceMask ?: continue
                buf.rewind()
                val sw = subj.width
                val sh = subj.height
                val sx = subj.startX
                val sy = subj.startY
                for (gy in 0 until gh) {
                    val py = (gy.toFloat() / (gh - 1).coerceAtLeast(1) * (h - 1)).roundToInt()
                    val ly = py - sy
                    if (ly !in 0 until sh) continue
                    val rowOff = gy * gw
                    for (gx in 0 until gw) {
                        val px = (gx.toFloat() / (gw - 1).coerceAtLeast(1) * (w - 1)).roundToInt()
                        val lx = px - sx
                        if (lx !in 0 until sw) continue
                        val c = buf.get(ly * sw + lx).coerceIn(0f, 1f)
                        if (c > merged[rowOff + gx]) merged[rowOff + gx] = c
                    }
                }
            }

            if (workBmp !== source) workBmp.recycle()
            val fgPixels = merged.count { it >= 0.5f }
            if (fgPixels < 16) null else MaskGrid(gw, gh, merged)
        }.getOrNull()
    }

    /**
     * Pure-Kotlin GrabCut-inspired foreground/background color-model + bilateral edge-aware
     * segmenter. Always works offline, immediately, and snaps tightly to real object edges.
     */
    private fun runEdgeAwareFallback(
        source: Bitmap,
        lassoPoints: List<BrushPoint>,
    ): MaskGrid {
        val work = scaleDown(source, FALLBACK_LONG_EDGE)
        val w = work.width
        val h = work.height
        val n = w * h
        val pixels = IntArray(n)
        work.getPixels(pixels, 0, w, 0, 0, w, h)
        if (work !== source) work.recycle()

        val poly = downsample(lassoPoints, 56)
        val invW = 1f / (w - 1).coerceAtLeast(1)
        val invH = 1f / (h - 1).coerceAtLeast(1)

        val lMinX = poly.minOf { it.x }
        val lMaxX = poly.maxOf { it.x }
        val lMinY = poly.minOf { it.y }
        val lMaxY = poly.maxOf { it.y }
        val lCx = (lMinX + lMaxX) * 0.5f
        val lCy = (lMinY + lMaxY) * 0.5f
        val lRx = ((lMaxX - lMinX) * 0.5f).coerceAtLeast(0.05f)
        val lRy = ((lMaxY - lMinY) * 0.5f).coerceAtLeast(0.05f)

        val insideLasso = BooleanArray(n)
        val distCenter = FloatArray(n)
        for (y in 0 until h) {
            val ny = y * invH
            val dy = (ny - lCy) / lRy
            val row = y * w
            for (x in 0 until w) {
                val nx = x * invW
                val dx = (nx - lCx) / lRx
                val idx = row + x
                distCenter[idx] = sqrt(dx * dx + dy * dy)
                if (nx in lMinX..lMaxX && ny in lMinY..lMaxY) {
                    insideLasso[idx] = pointInPolygon(nx, ny, poly)
                }
            }
        }

        // 8x8x8 quantized RGB color models for foreground (inside lasso) & background (outside ring)
        val bins = 8
        val histSize = bins * bins * bins
        val fgHist = FloatArray(histSize) { 0.5f }
        val bgHist = FloatArray(histSize) { 0.5f }
        var fgTotal = histSize * 0.5f
        var bgTotal = histSize * 0.5f

        val padBox = 0.25f
        val ringMinX = (lMinX - padBox).coerceIn(0f, 1f)
        val ringMaxX = (lMaxX + padBox).coerceIn(0f, 1f)
        val ringMinY = (lMinY - padBox).coerceIn(0f, 1f)
        val ringMaxY = (lMaxY + padBox).coerceIn(0f, 1f)

        val colorBin = IntArray(n)
        val lumArr = FloatArray(n)
        for (y in 0 until h) {
            val ny = y * invH
            val row = y * w
            for (x in 0 until w) {
                val nx = x * invW
                val idx = row + x
                val c = pixels[idx]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val bin = ((r shr 5) shl 6) or ((g shr 5) shl 3) or (b shr 5)
                colorBin[idx] = bin
                lumArr[idx] = (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f

                if (insideLasso[idx]) {
                    // Weight core pixels more strongly as pure foreground
                    val wt = if (distCenter[idx] < 0.72f) 1.4f else 0.7f
                    fgHist[bin] += wt
                    fgTotal += wt
                } else if (nx in ringMinX..ringMaxX && ny in ringMinY..ringMaxY) {
                    bgHist[bin] += 1f
                    bgTotal += 1f
                }
            }
        }

        // Initial foreground probability combining color likelihood ratio & lasso spatial prior
        var prob = FloatArray(n)
        var nextProb = FloatArray(n)
        for (i in 0 until n) {
            val bin = colorBin[i]
            val pFg = fgHist[bin] / fgTotal
            val pBg = bgHist[bin] / bgTotal
            val colorRatio = pFg / (pFg + pBg)
            val spatial = when {
                insideLasso[i] && distCenter[i] < 0.65f -> 0.76f
                insideLasso[i] -> 0.56f
                distCenter[i] < 1.22f -> 0.24f
                else -> 0.05f
            }
            // Gently boost likelihood when color strongly disagrees with background
            val combined = colorRatio * 0.60f + spatial * 0.40f
            prob[i] = if (insideLasso[i] || distCenter[i] < 1.25f) combined.coerceIn(0f, 1f) else 0f
        }

        // 3 edge-aware bilateral smoothing passes so probabilities hug true object boundaries
        val colorSigmaSq = 2f * (38f * 38f)
        for (iter in 0 until 3) {
            for (y in 1 until h - 1) {
                val row = y * w
                for (x in 1 until w - 1) {
                    val idx = row + x
                    if (!insideLasso[idx] && distCenter[idx] >= 1.25f) {
                        nextProb[idx] = 0f
                        continue
                    }
                    val c0 = pixels[idx]
                    val r0 = (c0 shr 16) and 0xFF
                    val g0 = (c0 shr 8) and 0xFF
                    val b0 = c0 and 0xFF

                    var sum = prob[idx] * 2.0f
                    var wSum = 2.0f
                    val offsets = intArrayOf(-1, 1, -w, w, -w - 1, -w + 1, w - 1, w + 1)
                    for (off in offsets) {
                        val ni = idx + off
                        val cn = pixels[ni]
                        val dr = ((cn shr 16) and 0xFF) - r0
                        val dg = ((cn shr 8) and 0xFF) - g0
                        val db = (cn and 0xFF) - b0
                        val dSq = (dr * dr + dg * dg + db * db).toFloat()
                        val wt = exp(-dSq / colorSigmaSq)
                        sum += prob[ni] * wt
                        wSum += wt
                    }
                    val blurred = sum / wSum
                    // Soft contrast push to converge cleanly on boundaries
                    val sharpened = if (iter == 2) {
                        smoothStep(0.36f, 0.64f, blurred)
                    } else blurred
                    nextProb[idx] = sharpened
                }
            }
            val tmp = prob
            prob = nextProb
            nextProb = tmp
        }

        // Keep only the dominant connected component anchored near the center of the user's circle
        val cleaned = keepAnchorComponent(prob, insideLasso, w, h, lCx, lCy)
        return MaskGrid(w, h, cleaned)
    }

    private fun keepAnchorComponent(
        prob: FloatArray,
        insideLasso: BooleanArray,
        w: Int,
        h: Int,
        lCx: Float,
        lCy: Float,
    ): FloatArray {
        val n = w * h
        val visited = BooleanArray(n)
        var bestSeed = -1
        var bestScore = -1f
        val invW = 1f / (w - 1).coerceAtLeast(1)
        val invH = 1f / (h - 1).coerceAtLeast(1)

        for (y in 0 until h) {
            val ny = y * invH
            val row = y * w
            for (x in 0 until w) {
                val idx = row + x
                if (insideLasso[idx] && prob[idx] >= 0.48f) {
                    val nx = x * invW
                    val d = hypot2(nx - lCx, ny - lCy)
                    val score = prob[idx] - d * 0.4f
                    if (score > bestScore) {
                        bestScore = score
                        bestSeed = idx
                    }
                }
            }
        }
        if (bestSeed < 0) {
            // Fall back to the raw lasso mask if foreground couldn't separate
            return FloatArray(n) { i -> if (insideLasso[i]) 1f else 0f }
        }

        val queue = IntArray(n)
        var head = 0
        var tail = 0
        queue[tail++] = bestSeed
        visited[bestSeed] = true
        val out = FloatArray(n)

        while (head < tail) {
            val idx = queue[head++]
            out[idx] = prob[idx].coerceIn(0f, 1f)
            val x = idx % w
            val y = idx / w
            if (x > 0 && !visited[idx - 1] && prob[idx - 1] >= 0.40f) {
                visited[idx - 1] = true; queue[tail++] = idx - 1
            }
            if (x < w - 1 && !visited[idx + 1] && prob[idx + 1] >= 0.40f) {
                visited[idx + 1] = true; queue[tail++] = idx + 1
            }
            if (y > 0 && !visited[idx - w] && prob[idx - w] >= 0.40f) {
                visited[idx - w] = true; queue[tail++] = idx - w
            }
            if (y < h - 1 && !visited[idx + w] && prob[idx + w] >= 0.40f) {
                visited[idx + w] = true; queue[tail++] = idx + w
            }
        }

        // If the connected region collapsed to tiny speckle, keep the full probability mask inside lasso
        if (tail < 12) {
            return FloatArray(n) { i -> if (insideLasso[i]) prob[i].coerceAtLeast(0.85f) else 0f }
        }
        return out
    }

    /**
     * Traces the outer silhouette boundary of the binary mask using Moore-Neighbor tracing,
     * then resamples and applies one Chaikin smoothing pass for a crisp Pixel-style outline.
     */
    private fun traceAndSmoothContour(grid: MaskGrid): List<BrushPoint> {
        val w = grid.width
        val h = grid.height
        val bin = BooleanArray(w * h) { i -> grid.alpha[i] >= 0.5f }

        // Find topmost-leftmost foreground pixel
        var startX = -1
        var startY = -1
        outer@ for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if (bin[row + x]) {
                    startX = x
                    startY = y
                    break@outer
                }
            }
        }
        if (startX < 0) return emptyList()

        // Clockwise Moore neighborhood offsets starting from West
        val dx = intArrayOf(-1, -1, 0, 1, 1, 1, 0, -1)
        val dy = intArrayOf(0, -1, -1, -1, 0, 1, 1, 1)

        val contour = ArrayList<BrushPoint>(256)
        var cx = startX
        var cy = startY
        var backDir = 0 // West of start pixel is guaranteed empty
        val maxSteps = w * h * 2
        val invW = 1f / (w - 1).coerceAtLeast(1)
        val invH = 1f / (h - 1).coerceAtLeast(1)

        for (step in 0 until maxSteps) {
            contour.add(BrushPoint(cx * invW, cy * invH))
            var found = false
            var nextDir = backDir
            for (i in 0 until 8) {
                val dir = (backDir + 1 + i) and 7
                val nx = cx + dx[dir]
                val ny = cy + dy[dir]
                if (nx in 0 until w && ny in 0 until h && bin[ny * w + nx]) {
                    nextDir = dir
                    cx = nx
                    cy = ny
                    backDir = (nextDir + 4) and 7
                    found = true
                    break
                }
            }
            if (!found) break
            if (cx == startX && cy == startY && step > 4) break
        }

        if (contour.size < 8) return contour
        val simplified = downsample(contour, 68)
        return chaikinSmoothClosed(simplified)
    }

    private fun chaikinSmoothClosed(points: List<BrushPoint>): List<BrushPoint> {
        if (points.size < 4) return points
        val out = ArrayList<BrushPoint>(points.size * 2)
        val n = points.size
        for (i in 0 until n) {
            val p0 = points[i]
            val p1 = points[(i + 1) % n]
            out.add(BrushPoint(p0.x * 0.75f + p1.x * 0.25f, p0.y * 0.75f + p1.y * 0.25f))
            out.add(BrushPoint(p0.x * 0.25f + p1.x * 0.75f, p0.y * 0.25f + p1.y * 0.75f))
        }
        return downsample(out, 110)
    }

    private fun saveMaskPng(context: Context, grid: MaskGrid, maskId: String): String? = runCatching {
        val dir = File(context.filesDir, "masks").apply { mkdirs() }
        val file = File(dir, "subject_${maskId.replace(Regex("[^A-Za-z0-9_-]"), "_")}.png")
        val pixels = IntArray(grid.width * grid.height) { i ->
            val v = (grid.alpha[i].coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
            Color.argb(255, v, v, v)
        }
        val bmp = Bitmap.createBitmap(pixels, grid.width, grid.height, Bitmap.Config.ARGB_8888)
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()
        file.absolutePath
    }.getOrNull()

    /**
     * Identifies the circled object on-device by cropping tightly around the mask bounding box
     * and dimming background pixels so the labeler focuses on the subject.
     */
    private suspend fun identifySubject(source: Bitmap, grid: MaskGrid): String? {
        var minX = grid.width
        var maxX = -1
        var minY = grid.height
        var maxY = -1
        for (y in 0 until grid.height) {
            val row = y * grid.width
            for (x in 0 until grid.width) {
                if (grid.alpha[row + x] >= 0.45f) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX <= minX || maxY <= minY) return null

        val sw = source.width
        val sh = source.height
        val padX = ((maxX - minX) * 0.14f).roundToInt()
        val padY = ((maxY - minY) * 0.14f).roundToInt()
        val bx0 = (((minX - padX).toFloat() / grid.width) * sw).roundToInt().coerceIn(0, sw - 2)
        val by0 = (((minY - padY).toFloat() / grid.height) * sh).roundToInt().coerceIn(0, sh - 2)
        val bx1 = (((maxX + padX).toFloat() / grid.width) * sw).roundToInt().coerceIn(bx0 + 2, sw)
        val by1 = (((maxY + padY).toFloat() / grid.height) * sh).roundToInt().coerceIn(by0 + 2, sh)

        val crop = Bitmap.createBitmap(source, bx0, by0, bx1 - bx0, by1 - by0)
        val work = scaleDown(crop, 384)
        if (work !== crop) crop.recycle()

        val labels = withTimeoutOrNull(3_000L) {
            runCatching {
                imageLabeler.process(InputImage.fromBitmap(work, 0)).awaitTask()
            }.getOrNull()
        }
        work.recycle()

        if (labels.isNullOrEmpty()) return null
        val sorted = labels.sortedByDescending { it.confidence }
        val specific = sorted.firstOrNull { it.text.lowercase() !in GENERIC_LABELS }
        return (specific ?: sorted.firstOrNull())?.text
    }

    private fun pointInPolygon(x: Float, y: Float, poly: List<BrushPoint>): Boolean {
        var inside = false
        var j = poly.lastIndex
        for (i in poly.indices) {
            val xi = poly[i].x
            val yi = poly[i].y
            val xj = poly[j].x
            val yj = poly[j].y
            val dy = yj - yi
            if (((yi > y) != (yj > y)) &&
                (x < (xj - xi) * (y - yi) / (if (abs(dy) < 1e-6f) 1e-6f else dy) + xi)
            ) {
                inside = !inside
            }
            j = i
        }
        return inside
    }

    private fun downsample(points: List<BrushPoint>, maxPoints: Int): List<BrushPoint> {
        if (points.size <= maxPoints) return points
        val out = ArrayList<BrushPoint>(maxPoints)
        val step = (points.size - 1).toFloat() / maxPoints
        for (i in 0 until maxPoints) {
            out.add(points[(i * step).roundToInt().coerceIn(0, points.lastIndex)])
        }
        return out
    }

    private fun scaleDown(src: Bitmap, maxLongEdge: Int): Bitmap {
        val longEdge = max(src.width, src.height)
        if (longEdge <= maxLongEdge) return src
        val scale = maxLongEdge.toFloat() / longEdge
        return Bitmap.createScaledBitmap(
            src,
            (src.width * scale).roundToInt().coerceAtLeast(16),
            (src.height * scale).roundToInt().coerceAtLeast(16),
            true,
        )
    }

    private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0).coerceAtLeast(1e-5f)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun hypot2(dx: Float, dy: Float): Float = sqrt(dx * dx + dy * dy)

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { err ->
            if (cont.isActive) cont.resumeWithException(err)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.cancel()
        }
    }
}
