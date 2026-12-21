package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.data.model.BrushPoint
import com.example.data.model.EditRecipe
import com.example.data.model.EditorTab
import com.example.data.model.HistogramData
import com.example.data.model.MaskLayer
import com.example.data.model.MaskType
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Interactive high-precision photo stage supporting:
 * - Pinch-to-zoom & pan (double-tap to toggle 100% / fit)
 * - Hold-to-compare Original OR draggable split-screen wipe
 * - Interactive Crop & rule-of-thirds handles when Optics/Crop tab is active
 * - Live Brush painting, Radial/Linear gradient draggable handles in Mask mode
 * - Eyedropper WB & Color Range tap sampling
 * - Floating RGB + Luminance histogram overlay with clipping alert LEDs
 */
@Composable
fun InteractivePhotoStage(
    baseBitmap: Bitmap?,
    renderedBitmap: Bitmap?,
    recipe: EditRecipe,
    histogram: HistogramData,
    activeTab: EditorTab,
    activeMask: MaskLayer?,
    showHistogram: Boolean,
    showClipping: Boolean,
    splitCompareActive: Boolean,
    showOriginalHold: Boolean,
    wbEyedropperActive: Boolean,
    colorRangePickerActive: Boolean,
    brushRadius: Float,
    brushIsEraser: Boolean,
    isSegmentingSubject: Boolean = false,
    onToggleClipping: () -> Unit,
    onSampleWb: (Float, Float) -> Unit,
    onSampleColorHue: (Float, Float) -> Unit,
    onBrushStrokeComplete: (List<BrushPoint>) -> Unit,
    onSubjectCircleComplete: (List<BrushPoint>) -> Unit,
    onUpdateMaskGeometry: (MaskLayer, Boolean) -> Unit,
    onUpdateCropRect: (Float, Float, Float, Float, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var splitPosition by remember { mutableFloatStateOf(0.5f) }
    val liveStroke = remember { mutableStateListOf<BrushPoint>() }
    val liveLasso = remember { mutableStateListOf<BrushPoint>() }

    val displayBitmap = if (showOriginalHold) baseBitmap else (renderedBitmap ?: baseBitmap)
    val baseImageBitmap = remember(baseBitmap) { baseBitmap?.asImageBitmap() }
    val renderedImageBitmap = remember(renderedBitmap) { renderedBitmap?.asImageBitmap() }
    val displayImageBitmap = remember(displayBitmap) { displayBitmap?.asImageBitmap() }
    val strokePath = remember { Path() }
    val lassoPath = remember { Path() }
    val savedLassoDash = remember { PathEffect.dashPathEffect(floatArrayOf(14f, 10f)) }
    val isMaskBrushMode = activeTab == EditorTab.MASK && activeMask?.type == MaskType.BRUSH && !colorRangePickerActive
    val isSubjectLassoMode = activeTab == EditorTab.MASK && activeMask?.type == MaskType.SUBJECT && !colorRangePickerActive
    val isMaskHandleMode = activeTab == EditorTab.MASK &&
        (activeMask?.type == MaskType.LINEAR || activeMask?.type == MaskType.RADIAL) &&
        !colorRangePickerActive
    val isCropMode = activeTab == EditorTab.OPTICS
    val isSamplingMode = wbEyedropperActive || colorRangePickerActive

    val disableZoomPan = isMaskBrushMode || isSubjectLassoMode || isMaskHandleMode || isCropMode || splitCompareActive || isSamplingMode
    val latestMask by rememberUpdatedState(activeMask)
    val latestRecipe by rememberUpdatedState(recipe)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        if (displayBitmap == null) {
            CircularProgressIndicator()
            return@Box
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            val density = LocalDensity.current
            val availW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val availH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
            val bmpW = displayBitmap.width.toFloat().coerceAtLeast(1f)
            val bmpH = displayBitmap.height.toFloat().coerceAtLeast(1f)
            val fitScale = min(availW / bmpW, availH / bmpH)
            val drawW = bmpW * fitScale
            val drawH = bmpH * fitScale

            val drawWDp = with(density) { drawW.toDp() }
            val drawHDp = with(density) { drawH.toDp() }

            Box(
                modifier = Modifier
                    .size(width = drawWDp, height = drawHDp)
                    .graphicsLayer {
                        if (!disableZoomPan) {
                            scaleX = zoom
                            scaleY = zoom
                            translationX = panOffset.x
                            translationY = panOffset.y
                        }
                    }
                    .then(
                        if (!disableZoomPan) {
                            Modifier
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onDoubleTap = {
                                            if (zoom > 1.15f) {
                                                zoom = 1f
                                                panOffset = Offset.Zero
                                            } else {
                                                zoom = 2.2f
                                            }
                                        },
                                    )
                                }
                                .pointerInput(Unit) {
                                    detectTransformGestures { _, pan, gestureZoom, _ ->
                                        val nextZoom = (zoom * gestureZoom).coerceIn(1f, 5f)
                                        zoom = nextZoom
                                        if (nextZoom <= 1.02f) {
                                            panOffset = Offset.Zero
                                        } else {
                                            val maxX = drawW * (nextZoom - 1f) * 0.5f
                                            val maxY = drawH * (nextZoom - 1f) * 0.5f
                                            panOffset = Offset(
                                                (panOffset.x + pan.x).coerceIn(-maxX, maxX),
                                                (panOffset.y + pan.y).coerceIn(-maxY, maxY),
                                            )
                                        }
                                    }
                                }
                        } else Modifier,
                    ),
            ) {
                // Main rendered bitmap (or split comparison)
                if (splitCompareActive && baseImageBitmap != null && renderedImageBitmap != null) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectDragGestures { change, _ ->
                                    change.consume()
                                    splitPosition = (change.position.x / size.width).coerceIn(0.05f, 0.95f)
                                }
                            },
                    ) {
                        val intSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
                        val splitX = size.width * splitPosition
                        // Original left
                        clipRect(left = 0f, top = 0f, right = splitX, bottom = size.height) {
                            drawImage(
                                image = baseImageBitmap,
                                dstOffset = IntOffset.Zero,
                                dstSize = intSize,
                            )
                        }
                        // Edited right
                        clipRect(left = splitX, top = 0f, right = size.width, bottom = size.height) {
                            drawImage(
                                image = renderedImageBitmap,
                                dstOffset = IntOffset.Zero,
                                dstSize = intSize,
                            )
                        }
                        // Divider line + handle pill
                        drawLine(
                            color = Color.White,
                            start = Offset(splitX, 0f),
                            end = Offset(splitX, size.height),
                            strokeWidth = 2.dp.toPx(),
                        )
                        drawCircle(
                            color = Color.White,
                            radius = 12.dp.toPx(),
                            center = Offset(splitX, size.height / 2f),
                        )
                        drawCircle(
                            color = Color(0xFF1A1D22),
                            radius = 5.dp.toPx(),
                            center = Offset(splitX, size.height / 2f),
                        )
                    }
                } else if (displayImageBitmap != null) {
                    Image(
                        bitmap = displayImageBitmap,
                        contentDescription = "Photo preview",
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                // Eyedropper / Color Range tap sampling overlay
                if (isSamplingMode) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(wbEyedropperActive, colorRangePickerActive) {
                                detectTapGestures { pos ->
                                    val nx = (pos.x / size.width).coerceIn(0f, 1f)
                                    val ny = (pos.y / size.height).coerceIn(0f, 1f)
                                    if (wbEyedropperActive) onSampleWb(nx, ny)
                                    else if (colorRangePickerActive) onSampleColorHue(nx, ny)
                                }
                            },
                    )
                }

                // Brush Mask painting overlay
                if (isMaskBrushMode) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(brushRadius, brushIsEraser, activeMask?.id) {
                                detectDragGestures(
                                    onDragStart = { start ->
                                        liveStroke.clear()
                                        liveStroke.add(
                                            BrushPoint(
                                                (start.x / size.width).coerceIn(0f, 1f),
                                                (start.y / size.height).coerceIn(0f, 1f),
                                            ),
                                        )
                                    },
                                    onDragEnd = {
                                        if (liveStroke.isNotEmpty()) {
                                            onBrushStrokeComplete(liveStroke.toList())
                                            liveStroke.clear()
                                        }
                                    },
                                    onDragCancel = { liveStroke.clear() },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val nx = (change.position.x / size.width).coerceIn(0f, 1f)
                                        val ny = (change.position.y / size.height).coerceIn(0f, 1f)
                                        val last = liveStroke.lastOrNull()
                                        if (last == null || hypot(nx - last.x, ny - last.y) > 0.012f) {
                                            liveStroke.add(BrushPoint(nx, ny))
                                        }
                                    },
                                )
                            },
                    ) {
                        if (liveStroke.size >= 2) {
                            strokePath.reset()
                            liveStroke.forEachIndexed { idx, pt ->
                                val x = pt.x * size.width
                                val y = pt.y * size.height
                                if (idx == 0) strokePath.moveTo(x, y) else strokePath.lineTo(x, y)
                            }
                            drawPath(
                                path = strokePath,
                                color = if (brushIsEraser) Color.White.copy(alpha = 0.6f)
                                else Color(0x88FF375F),
                                style = Stroke(
                                    width = brushRadius * min(size.width, size.height) * 2f,
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round,
                                ),
                            )
                        }
                    }
                }

                // Pixel Circle-to-Select lasso overlay for Subject Mask
                if (isSubjectLassoMode) {
                    val savedPoly = activeMask?.subjectPolygon.orEmpty()
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(activeMask?.id) {
                                detectDragGestures(
                                    onDragStart = { start ->
                                        liveLasso.clear()
                                        liveLasso.add(
                                            BrushPoint(
                                                (start.x / size.width).coerceIn(0f, 1f),
                                                (start.y / size.height).coerceIn(0f, 1f),
                                            ),
                                        )
                                    },
                                    onDragEnd = {
                                        if (liveLasso.size >= 3) {
                                            onSubjectCircleComplete(liveLasso.toList())
                                        }
                                        liveLasso.clear()
                                    },
                                    onDragCancel = { liveLasso.clear() },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val nx = (change.position.x / size.width).coerceIn(0f, 1f)
                                        val ny = (change.position.y / size.height).coerceIn(0f, 1f)
                                        val last = liveLasso.lastOrNull()
                                        if (last == null || hypot(nx - last.x, ny - last.y) > 0.015f) {
                                            liveLasso.add(BrushPoint(nx, ny))
                                        }
                                    },
                                )
                            },
                    ) {
                        val isDrawing = liveLasso.size >= 2
                        val pts = if (isDrawing) liveLasso else savedPoly
                        if (pts.size >= 2) {
                            lassoPath.reset()
                            pts.forEachIndexed { idx, pt ->
                                val x = pt.x * size.width
                                val y = pt.y * size.height
                                if (idx == 0) lassoPath.moveTo(x, y) else lassoPath.lineTo(x, y)
                            }
                            if (!isDrawing && pts.size >= 3) lassoPath.close()
                            if (isDrawing) {
                                // Glowing Pixel sky-blue outer halo while circling
                                drawPath(
                                    path = lassoPath,
                                    color = Color(0x66A8C7FA),
                                    style = Stroke(
                                        width = 9.dp.toPx(),
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round,
                                    ),
                                )
                                drawPath(
                                    path = lassoPath,
                                    color = Color.White,
                                    style = Stroke(
                                        width = 3.dp.toPx(),
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round,
                                    ),
                                )
                            } else {
                                // Crisp dashed contour around the saved circled subject
                                drawPath(
                                    path = lassoPath,
                                    color = Color(0x88000000),
                                    style = Stroke(
                                        width = 3.2.dp.toPx(),
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round,
                                    ),
                                )
                                drawPath(
                                    path = lassoPath,
                                    color = Color(0xFFEAF2FF),
                                    style = Stroke(
                                        width = 1.8.dp.toPx(),
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round,
                                        pathEffect = savedLassoDash,
                                    ),
                                )
                            }
                        }
                    }
                }

                // Linear / Radial gradient mask draggable handles
                if (isMaskHandleMode && activeMask != null) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(activeMask.id, activeMask.type) {
                                var dragTarget = ""
                                detectDragGestures(
                                    onDragStart = { start ->
                                        val m = latestMask ?: return@detectDragGestures
                                        val nx = start.x / size.width
                                        val ny = start.y / size.height
                                        dragTarget = when (m.type) {
                                            MaskType.LINEAR -> {
                                                val ds = hypot(nx - m.startX, ny - m.startY)
                                                val de = hypot(nx - m.endX, ny - m.endY)
                                                if (ds <= de) "start" else "end"
                                            }
                                            MaskType.RADIAL -> {
                                                val dc = hypot(nx - m.centerX, ny - m.centerY)
                                                if (dc < 0.14f) "center" else "radius"
                                            }
                                            else -> ""
                                        }
                                    },
                                    onDragEnd = {
                                        val m = latestMask ?: return@detectDragGestures
                                        onUpdateMaskGeometry(m, true)
                                        dragTarget = ""
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val m = latestMask ?: return@detectDragGestures
                                        val nx = (change.position.x / size.width).coerceIn(0f, 1f)
                                        val ny = (change.position.y / size.height).coerceIn(0f, 1f)
                                        val updated = when (dragTarget) {
                                            "start" -> m.copy(startX = nx, startY = ny)
                                            "end" -> m.copy(endX = nx, endY = ny)
                                            "center" -> m.copy(centerX = nx, centerY = ny)
                                            "radius" -> m.copy(
                                                radiusX = kotlin.math.abs(nx - m.centerX).coerceIn(0.08f, 0.75f),
                                                radiusY = kotlin.math.abs(ny - m.centerY).coerceIn(0.08f, 0.75f),
                                            )
                                            else -> m
                                        }
                                        onUpdateMaskGeometry(updated, false)
                                    },
                                )
                            },
                    ) {
                        val m = activeMask
                        if (m.type == MaskType.LINEAR) {
                            val p1 = Offset(m.startX * size.width, m.startY * size.height)
                            val p2 = Offset(m.endX * size.width, m.endY * size.height)
                            drawLine(Color.White, p1, p2, strokeWidth = 2.dp.toPx())
                            drawCircle(Color.White, radius = 9.dp.toPx(), center = p1)
                            drawCircle(Color(0xFF0B57D0), radius = 6.dp.toPx(), center = p1)
                            drawCircle(Color.White, radius = 7.dp.toPx(), center = p2, style = Stroke(2.dp.toPx()))
                        } else if (m.type == MaskType.RADIAL) {
                            val c = Offset(m.centerX * size.width, m.centerY * size.height)
                            val rx = m.radiusX * size.width
                            val ry = m.radiusY * size.height
                            drawOval(
                                color = Color.White,
                                topLeft = Offset(c.x - rx, c.y - ry),
                                size = Size(rx * 2f, ry * 2f),
                                style = Stroke(1.8.dp.toPx()),
                            )
                            drawCircle(Color.White, radius = 9.dp.toPx(), center = c)
                            drawCircle(Color(0xFF0B57D0), radius = 6.dp.toPx(), center = c)
                        }
                    }
                }

                // Interactive Crop & Rule-of-Thirds Overlay
                if (isCropMode) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                var corner = ""
                                detectDragGestures(
                                    onDragStart = { start ->
                                        val r = latestRecipe
                                        val nx = start.x / size.width
                                        val ny = start.y / size.height
                                        val dTL = hypot(nx - r.cropLeft, ny - r.cropTop)
                                        val dTR = hypot(nx - r.cropRight, ny - r.cropTop)
                                        val dBL = hypot(nx - r.cropLeft, ny - r.cropBottom)
                                        val dBR = hypot(nx - r.cropRight, ny - r.cropBottom)
                                        val minD = minOf(dTL, dTR, dBL, dBR)
                                        corner = when (minD) {
                                            dTL -> "TL"
                                            dTR -> "TR"
                                            dBL -> "BL"
                                            else -> "BR"
                                        }
                                    },
                                    onDragEnd = {
                                        val r = latestRecipe
                                        onUpdateCropRect(r.cropLeft, r.cropTop, r.cropRight, r.cropBottom, true)
                                        corner = ""
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val r = latestRecipe
                                        val nx = (change.position.x / size.width).coerceIn(0f, 1f)
                                        val ny = (change.position.y / size.height).coerceIn(0f, 1f)
                                        when (corner) {
                                            "TL" -> onUpdateCropRect(
                                                nx.coerceAtMost(r.cropRight - 0.15f),
                                                ny.coerceAtMost(r.cropBottom - 0.15f),
                                                r.cropRight,
                                                r.cropBottom,
                                                false,
                                            )
                                            "TR" -> onUpdateCropRect(
                                                r.cropLeft,
                                                ny.coerceAtMost(r.cropBottom - 0.15f),
                                                nx.coerceAtLeast(r.cropLeft + 0.15f),
                                                r.cropBottom,
                                                false,
                                            )
                                            "BL" -> onUpdateCropRect(
                                                nx.coerceAtMost(r.cropRight - 0.15f),
                                                r.cropTop,
                                                r.cropRight,
                                                ny.coerceAtLeast(r.cropTop + 0.15f),
                                                false,
                                            )
                                            "BR" -> onUpdateCropRect(
                                                r.cropLeft,
                                                r.cropTop,
                                                nx.coerceAtLeast(r.cropLeft + 0.15f),
                                                ny.coerceAtLeast(r.cropTop + 0.15f),
                                                false,
                                            )
                                        }
                                    },
                                )
                            },
                    ) {
                        val l = recipe.cropLeft * size.width
                        val t = recipe.cropTop * size.height
                        val r = recipe.cropRight * size.width
                        val b = recipe.cropBottom * size.height
                        val scrim = Color.Black.copy(alpha = 0.56f)

                        // Outside dark matte
                        drawRect(scrim, Offset.Zero, Size(size.width, t))
                        drawRect(scrim, Offset(0f, b), Size(size.width, size.height - b))
                        drawRect(scrim, Offset(0f, t), Size(l, b - t))
                        drawRect(scrim, Offset(r, t), Size(size.width - r, b - t))

                        // Rule of thirds
                        val cw = r - l
                        val ch = b - t
                        val gridColor = Color.White.copy(alpha = 0.48f)
                        drawLine(gridColor, Offset(l + cw / 3f, t), Offset(l + cw / 3f, b), 1.dp.toPx())
                        drawLine(gridColor, Offset(l + 2f * cw / 3f, t), Offset(l + 2f * cw / 3f, b), 1.dp.toPx())
                        drawLine(gridColor, Offset(l, t + ch / 3f), Offset(r, t + ch / 3f), 1.dp.toPx())
                        drawLine(gridColor, Offset(l, t + 2f * ch / 3f), Offset(r, t + 2f * ch / 3f), 1.dp.toPx())

                        // Border
                        drawRect(
                            color = Color.White,
                            topLeft = Offset(l, t),
                            size = Size(cw, ch),
                            style = Stroke(2.dp.toPx()),
                        )

                        // Bold Pixel corner handles
                        val handleLen = 20.dp.toPx()
                        val hStroke = 4.dp.toPx()
                        listOf(
                            Offset(l, t) to Pair(Offset(handleLen, 0f), Offset(0f, handleLen)),
                            Offset(r, t) to Pair(Offset(-handleLen, 0f), Offset(0f, handleLen)),
                            Offset(l, b) to Pair(Offset(handleLen, 0f), Offset(0f, -handleLen)),
                            Offset(r, b) to Pair(Offset(-handleLen, 0f), Offset(0f, -handleLen)),
                        ).forEach { (origin, dirs) ->
                            drawLine(Color.White, origin, origin + dirs.first, hStroke, StrokeCap.Round)
                            drawLine(Color.White, origin, origin + dirs.second, hStroke, StrokeCap.Round)
                        }
                    }
                }
            }

            // Floating Live Histogram overlay
            if (showHistogram) {
                HistogramOverlay(
                    histogram = histogram,
                    clippingEnabled = showClipping,
                    onToggleClipping = onToggleClipping,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                )
            }

            // Mode indicator pill
            val statusPill = when {
                showOriginalHold -> "Original"
                splitCompareActive -> "Before  |  After"
                wbEyedropperActive -> "Tap a neutral gray area"
                colorRangePickerActive -> "Tap target color"
                isSegmentingSubject -> "Detecting subject & snapping edges…"
                isSubjectLassoMode -> {
                    val label = activeMask?.subjectLabel
                    when {
                        activeMask?.subjectPolygon.isNullOrEmpty() -> "Circle the subject you want to mask"
                        !label.isNullOrBlank() -> "$label selected • draw again to redo"
                        else -> "Edge-snapped • draw again to redo"
                    }
                }
                isMaskBrushMode -> if (brushIsEraser) "Erase brush active" else "Paint mask on photo"
                else -> null
            }
            if (statusPill != null) {
                Surface(
                    color = Color.Black.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (isSegmentingSubject) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = Color.White,
                            )
                        }
                        Text(
                            text = statusPill,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }
}
