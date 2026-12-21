package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ReadoutMonoStyle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pixel-aesthetic tactile studio slider supporting:
 * - Center-origin bipolar fill (e.g., -100..100 or -4..4 EV)
 * - Custom gradient rail (e.g., Temperature cool→warm, Tint green→magenta, Hue rainbow)
 * - Tap-to-jump and smooth horizontal drag
 * - Double-tap label or track to reset to defaultValue
 */
@Composable
fun StudioSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float> = -100f..100f,
    defaultValue: Float = 0f,
    formatValue: (Float) -> String = { v ->
        val r = kotlin.math.round(v).toInt()
        if (r > 0) "+$r" else "$r"
    },
    onValueChangeFinished: (() -> Unit)? = null,
    trackGradient: List<Color>? = null,
    modifier: Modifier = Modifier,
) {
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-4f)
    val normalized = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val centerNorm = ((defaultValue - valueRange.start) / span).coerceIn(0f, 1f)
    val isModified = abs(value - defaultValue) > span * 0.004f

    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnFinished by rememberUpdatedState(onValueChangeFinished)

    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val inactiveTrack = MaterialTheme.colorScheme.surfaceContainerHighest
    val thumbBg = MaterialTheme.colorScheme.surfaceContainerLowest

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(defaultValue) {
                    detectTapGestures(onDoubleTap = {
                        currentOnValueChange(defaultValue)
                        currentOnFinished?.invoke()
                    })
                }
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (isModified) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (isModified) onSurface else onSurfaceVariant,
            )
            Box(
                modifier = Modifier
                    .background(
                        color = if (isModified) primary.copy(alpha = 0.14f) else Color.Transparent,
                        shape = RoundedCornerShape(6.dp),
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = formatValue(value),
                    style = ReadoutMonoStyle.copy(
                        fontWeight = if (isModified) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (isModified) primary else onSurfaceVariant,
                )
            }
        }

        // Minimum 48.dp touch target container
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(valueRange, defaultValue) {
                    detectTapGestures(
                        onDoubleTap = {
                            currentOnValueChange(defaultValue)
                            currentOnFinished?.invoke()
                        },
                        onTap = { offset ->
                            val pad = 12.dp.toPx()
                            val usable = (trackWidthPx - pad * 2f).coerceAtLeast(1f)
                            val frac = ((offset.x - pad) / usable).coerceIn(0f, 1f)
                            currentOnValueChange(valueRange.start + frac * span)
                            currentOnFinished?.invoke()
                        },
                    )
                }
                .pointerInput(valueRange) {
                    detectHorizontalDragGestures(
                        onDragEnd = { currentOnFinished?.invoke() },
                        onDragCancel = { currentOnFinished?.invoke() },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val pad = 12.dp.toPx()
                            val usable = (trackWidthPx - pad * 2f).coerceAtLeast(1f)
                            val frac = ((change.position.x - pad) / usable).coerceIn(0f, 1f)
                            currentOnValueChange(valueRange.start + frac * span)
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp),
            ) {
                val pad = 12.dp.toPx()
                val usableW = (size.width - pad * 2f).coerceAtLeast(1f)
                val cy = size.height / 2f
                val trackH = if (trackGradient != null) 7.dp.toPx() else 5.dp.toPx()
                val top = cy - trackH / 2f

                // Inactive rail or gradient rail
                if (trackGradient != null) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = trackGradient,
                            startX = pad,
                            endX = pad + usableW,
                        ),
                        topLeft = Offset(pad, top),
                        size = Size(usableW, trackH),
                        cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
                    )
                } else {
                    drawRoundRect(
                        color = inactiveTrack,
                        topLeft = Offset(pad, top),
                        size = Size(usableW, trackH),
                        cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
                    )
                    // Active fill from center/default origin
                    val x0 = pad + centerNorm * usableW
                    val x1 = pad + normalized * usableW
                    val left = min(x0, x1)
                    val w = max(x0, x1) - left
                    if (w > 1f) {
                        drawRoundRect(
                            color = primary,
                            topLeft = Offset(left, top),
                            size = Size(w, trackH),
                            cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
                        )
                    }
                    // Center tick marker
                    if (centerNorm > 0.05f && centerNorm < 0.95f) {
                        drawCircle(
                            color = onSurfaceVariant.copy(alpha = 0.65f),
                            radius = 2.dp.toPx(),
                            center = Offset(x0, cy),
                        )
                    }
                }

                // Pixel-style crisp pill thumb
                val thumbX = pad + normalized * usableW
                val thumbR = 9.dp.toPx()
                drawCircle(
                    color = thumbBg,
                    radius = thumbR,
                    center = Offset(thumbX, cy),
                )
                drawCircle(
                    color = if (isModified || trackGradient != null) primary else onSurface,
                    radius = thumbR - 2.2.dp.toPx(),
                    center = Offset(thumbX, cy),
                )
                drawCircle(
                    color = Color.White,
                    radius = 2.4.dp.toPx(),
                    center = Offset(thumbX, cy),
                )
            }
        }
    }
}
