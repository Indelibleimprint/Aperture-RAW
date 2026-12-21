package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.CurveChannel
import com.example.data.model.CurvePoint
import com.example.data.model.HistogramData
import com.example.data.model.ToneCurveState
import com.example.data.presets.BuiltInPresets
import com.example.engine.CurveLutBuilder
import com.example.ui.theme.StudioColors
import kotlin.math.hypot

@Composable
fun ToneCurveEditor(
    curve: ToneCurveState,
    histogram: HistogramData,
    onCurveChange: (ToneCurveState, Boolean, String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedChannel by remember { mutableStateOf(CurveChannel.RGB) }
    var selectedPointIdx by remember { mutableIntStateOf(-1) }

    val activePoints = when (selectedChannel) {
        CurveChannel.RGB -> curve.rgbPoints
        CurveChannel.RED -> curve.redPoints
        CurveChannel.GREEN -> curve.greenPoints
        CurveChannel.BLUE -> curve.bluePoints
        CurveChannel.PARAMETRIC -> curve.rgbPoints
    }

    val curveColor = when (selectedChannel) {
        CurveChannel.RGB, CurveChannel.PARAMETRIC -> MaterialTheme.colorScheme.onSurface
        CurveChannel.RED -> StudioColors.HistogramRed
        CurveChannel.GREEN -> StudioColors.HistogramGreen
        CurveChannel.BLUE -> StudioColors.HistogramBlue
    }

    fun updateChannelPoints(pts: List<CurvePoint>, commit: Boolean, label: String? = null) {
        val next = when (selectedChannel) {
            CurveChannel.RGB, CurveChannel.PARAMETRIC -> curve.copy(rgbPoints = pts)
            CurveChannel.RED -> curve.copy(redPoints = pts)
            CurveChannel.GREEN -> curve.copy(greenPoints = pts)
            CurveChannel.BLUE -> curve.copy(bluePoints = pts)
        }
        onCurveChange(next, commit, label)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Channel selector pills + Reset button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(end = 8.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(CurveChannel.entries) { ch ->
                    val isSelected = selectedChannel == ch
                    val dotColor = when (ch) {
                        CurveChannel.RED -> StudioColors.HistogramRed
                        CurveChannel.GREEN -> StudioColors.HistogramGreen
                        CurveChannel.BLUE -> StudioColors.HistogramBlue
                        else -> MaterialTheme.colorScheme.primary
                    }
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            selectedChannel = ch
                            selectedPointIdx = -1
                        },
                        label = { Text(ch.label) },
                        leadingIcon = if (ch == CurveChannel.RED || ch == CurveChannel.GREEN || ch == CurveChannel.BLUE) {
                            {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(dotColor),
                                )
                            }
                        } else null,
                        shape = RoundedCornerShape(14.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                        modifier = Modifier.testTag("curve_channel_${ch.name.lowercase()}"),
                    )
                }
            }

            IconButton(
                onClick = {
                    if (selectedChannel == CurveChannel.PARAMETRIC) {
                        onCurveChange(
                            curve.copy(
                                parametricHighlights = 0f,
                                parametricLights = 0f,
                                parametricDarks = 0f,
                                parametricShadows = 0f,
                            ),
                            true,
                            "Reset Parametric Curve",
                        )
                    } else {
                        updateChannelPoints(
                            ToneCurveState.defaultLinearPoints(),
                            true,
                            "Reset ${selectedChannel.label} Curve",
                        )
                    }
                    selectedPointIdx = -1
                },
                modifier = Modifier.testTag("reset_curve_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Reset curve channel",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (selectedChannel == CurveChannel.PARAMETRIC) {
            // Parametric Tone Curve sliders
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                StudioSlider(
                    label = "Highlights",
                    value = curve.parametricHighlights,
                    onValueChange = { onCurveChange(curve.copy(parametricHighlights = it), false, null) },
                    onValueChangeFinished = { onCurveChange(curve, true, "Parametric Highlights") },
                )
                StudioSlider(
                    label = "Lights",
                    value = curve.parametricLights,
                    onValueChange = { onCurveChange(curve.copy(parametricLights = it), false, null) },
                    onValueChangeFinished = { onCurveChange(curve, true, "Parametric Lights") },
                )
                StudioSlider(
                    label = "Darks",
                    value = curve.parametricDarks,
                    onValueChange = { onCurveChange(curve.copy(parametricDarks = it), false, null) },
                    onValueChangeFinished = { onCurveChange(curve, true, "Parametric Darks") },
                )
                StudioSlider(
                    label = "Shadows",
                    value = curve.parametricShadows,
                    onValueChange = { onCurveChange(curve.copy(parametricShadows = it), false, null) },
                    onValueChangeFinished = { onCurveChange(curve, true, "Parametric Shadows") },
                )
            }
        } else {
            // Interactive Tone Curve Canvas with Histogram background
            val latestPoints by rememberUpdatedState(activePoints)
            val latestSelected by rememberUpdatedState(selectedPointIdx)
            val lut = remember(activePoints) { CurveLutBuilder.buildLut(activePoints, 128) }
            val gridColor = MaterialTheme.colorScheme.outlineVariant
            val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLowest
            val primaryColor = MaterialTheme.colorScheme.primary
            val curvePath = remember { Path() }

            Surface(
                color = surfaceColor,
                shape = RoundedCornerShape(20.dp),
                tonalElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp),
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Live histogram subtly behind grid
                    HistogramCanvas(
                        histogram = histogram,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp),
                    )

                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp)
                            .pointerInput(selectedChannel) {
                                detectTapGestures(
                                    onTap = { offset ->
                                        val nx = (offset.x / size.width).coerceIn(0f, 1f)
                                        val ny = (1f - offset.y / size.height).coerceIn(0f, 1f)
                                        val pts = latestPoints
                                        val nearIdx = pts.indexOfFirst {
                                            hypot(it.x - nx, it.y - ny) < 0.08f
                                        }
                                        if (nearIdx >= 0) {
                                            selectedPointIdx = nearIdx
                                        } else if (pts.size < 10) {
                                            val inserted = (pts + CurvePoint(nx, ny)).sortedBy { it.x }
                                            selectedPointIdx = inserted.indexOfFirst { it.x == nx && it.y == ny }
                                            updateChannelPoints(inserted, true, "Added ${selectedChannel.label} Point")
                                        }
                                    },
                                    onDoubleTap = { offset ->
                                        val nx = (offset.x / size.width).coerceIn(0f, 1f)
                                        val ny = (1f - offset.y / size.height).coerceIn(0f, 1f)
                                        val pts = latestPoints
                                        val nearIdx = pts.indexOfFirst {
                                            hypot(it.x - nx, it.y - ny) < 0.09f
                                        }
                                        if (nearIdx in 1 until pts.lastIndex) {
                                            val next = pts.toMutableList().apply { removeAt(nearIdx) }
                                            selectedPointIdx = -1
                                            updateChannelPoints(next, true, "Removed ${selectedChannel.label} Point")
                                        }
                                    },
                                )
                            }
                            .pointerInput(selectedChannel) {
                                var draggingIdx = -1
                                detectDragGestures(
                                    onDragStart = { start ->
                                        val nx = (start.x / size.width).coerceIn(0f, 1f)
                                        val ny = (1f - start.y / size.height).coerceIn(0f, 1f)
                                        val pts = latestPoints
                                        var bestIdx = -1
                                        var bestDist = 0.14f
                                        pts.forEachIndexed { idx, pt ->
                                            val d = hypot(pt.x - nx, pt.y - ny)
                                            if (d < bestDist) {
                                                bestDist = d
                                                bestIdx = idx
                                            }
                                        }
                                        if (bestIdx == -1 && pts.size < 10) {
                                            val inserted = (pts + CurvePoint(nx, ny)).sortedBy { it.x }
                                            draggingIdx = inserted.indexOfFirst { it.x == nx && it.y == ny }
                                            selectedPointIdx = draggingIdx
                                            updateChannelPoints(inserted, false)
                                        } else {
                                            draggingIdx = bestIdx
                                            selectedPointIdx = bestIdx
                                        }
                                    },
                                    onDragEnd = {
                                        if (draggingIdx >= 0) {
                                            updateChannelPoints(latestPoints, true, "Adjusted ${selectedChannel.label} Curve")
                                        }
                                        draggingIdx = -1
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val idx = draggingIdx
                                        val pts = latestPoints
                                        if (idx in pts.indices) {
                                            val nx = (change.position.x / size.width).coerceIn(0f, 1f)
                                            val ny = (1f - change.position.y / size.height).coerceIn(0f, 1f)
                                            val minX = if (idx == 0) 0f else pts[idx - 1].x + 0.025f
                                            val maxX = if (idx == pts.lastIndex) 1f else pts[idx + 1].x - 0.025f
                                            val clampedX = if (idx == 0) 0f else if (idx == pts.lastIndex) 1f else nx.coerceIn(minX, maxX)
                                            val next = pts.toMutableList()
                                            next[idx] = CurvePoint(clampedX, ny)
                                            updateChannelPoints(next, false)
                                        }
                                    },
                                )
                            },
                    ) {
                        val w = size.width
                        val h = size.height

                        // 4x4 grid lines
                        for (i in 1..3) {
                            val gx = w * (i / 4f)
                            val gy = h * (i / 4f)
                            drawLine(gridColor, Offset(gx, 0f), Offset(gx, h), strokeWidth = 1.dp.toPx())
                            drawLine(gridColor, Offset(0f, gy), Offset(w, gy), strokeWidth = 1.dp.toPx())
                        }
                        // Dashed diagonal reference
                        drawLine(
                            color = gridColor.copy(alpha = 0.85f),
                            start = Offset(0f, h),
                            end = Offset(w, 0f),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f)),
                        )

                        // Smooth monotone cubic curve
                        curvePath.reset()
                        for (i in lut.indices) {
                            val x = (i / (lut.size - 1f)) * w
                            val y = (1f - lut[i]) * h
                            if (i == 0) curvePath.moveTo(x, y) else curvePath.lineTo(x, y)
                        }
                        drawPath(
                            path = curvePath,
                            color = curveColor,
                            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round),
                        )

                        // Control points
                        activePoints.forEachIndexed { idx, pt ->
                            val cx = pt.x * w
                            val cy = (1f - pt.y) * h
                            val isSel = idx == latestSelected
                            drawCircle(
                                color = surfaceColor,
                                radius = if (isSel) 9.dp.toPx() else 7.dp.toPx(),
                                center = Offset(cx, cy),
                            )
                            drawCircle(
                                color = if (isSel) primaryColor else curveColor,
                                radius = if (isSel) 7.dp.toPx() else 5.dp.toPx(),
                                center = Offset(cx, cy),
                                style = Stroke(width = 2.2.dp.toPx()),
                            )
                        }
                    }
                }
            }

            // Quick Curve Presets + Hint
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    items(BuiltInPresets.curvePresets) { (name, pts) ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                updateChannelPoints(pts, true, "Curve: $name")
                                selectedPointIdx = -1
                            },
                            label = { Text(name) },
                            shape = RoundedCornerShape(12.dp),
                        )
                    }
                }
            }
            Text(
                text = "Tap to add a point • Drag to sculpt • Double-tap point to remove",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
