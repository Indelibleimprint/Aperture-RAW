package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.example.data.model.ColorGradingState
import com.example.data.model.ColorWheelValue
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

@Composable
fun ColorGradingPanel(
    grading: ColorGradingState,
    onChange: (ColorGradingState, Boolean, String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var activeWheelIdx by remember { mutableIntStateOf(0) }
    val wheelLabels = listOf("Shadows", "Midtones", "Highlights")
    val activeValue = when (activeWheelIdx) {
        0 -> grading.shadows
        1 -> grading.midtones
        else -> grading.highlights
    }

    fun updateActiveWheel(v: ColorWheelValue, commit: Boolean, label: String? = null) {
        val next = when (activeWheelIdx) {
            0 -> grading.copy(shadows = v)
            1 -> grading.copy(midtones = v)
            else -> grading.copy(highlights = v)
        }
        onChange(next, commit, label)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            wheelLabels.forEachIndexed { idx, label ->
                FilterChip(
                    selected = activeWheelIdx == idx,
                    onClick = { activeWheelIdx = idx },
                    label = { Text(label) },
                    shape = RoundedCornerShape(14.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                )
            }
        }

        ColorWheelPicker(
            value = activeValue,
            onValueChange = { updateActiveWheel(it, false) },
            onFinished = { updateActiveWheel(activeValue, true, "Color Grade ${wheelLabels[activeWheelIdx]}") },
            modifier = Modifier.size(164.dp),
        )

        StudioSlider(
            label = "Luminance",
            value = activeValue.luminance,
            onValueChange = { updateActiveWheel(activeValue.copy(luminance = it), false) },
            onValueChangeFinished = { updateActiveWheel(activeValue, true, "${wheelLabels[activeWheelIdx]} Lum") },
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StudioSlider(
                label = "Blending",
                value = grading.blending,
                valueRange = 0f..100f,
                defaultValue = 50f,
                formatValue = { "${it.toInt()}" },
                onValueChange = { onChange(grading.copy(blending = it), false, null) },
                onValueChangeFinished = { onChange(grading, true, "Grading Blending") },
                modifier = Modifier.weight(1f),
            )
            StudioSlider(
                label = "Balance",
                value = grading.balance,
                onValueChange = { onChange(grading.copy(balance = it), false, null) },
                onValueChangeFinished = { onChange(grading, true, "Grading Balance") },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ColorWheelPicker(
    value: ColorWheelValue,
    onValueChange: (ColorWheelValue) -> Unit,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onFinished)
    val latestValue by rememberUpdatedState(value)
    val ringColor = MaterialTheme.colorScheme.outlineVariant

    val hueSweep = remember {
        Brush.sweepGradient(
            listOf(
                Color.Red,
                Color.Yellow,
                Color.Green,
                Color.Cyan,
                Color.Blue,
                Color.Magenta,
                Color.Red,
            ),
        )
    }

    Canvas(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        latestOnChange(latestValue.copy(hue = 0f, saturation = 0f))
                        latestOnFinished()
                    },
                    onTap = { pos ->
                        val r = size.width / 2f
                        val dx = pos.x - r
                        val dy = pos.y - r
                        val dist = (hypot(dx, dy) / r).coerceIn(0f, 1f)
                        val deg = ((atan2(dy, dx) * 180.0 / PI).toFloat() + 360f) % 360f
                        latestOnChange(latestValue.copy(hue = deg, saturation = dist * 100f))
                        latestOnFinished()
                    },
                )
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = { latestOnFinished() },
                    onDrag = { change, _ ->
                        change.consume()
                        val r = size.width / 2f
                        val dx = change.position.x - r
                        val dy = change.position.y - r
                        val dist = (hypot(dx, dy) / r).coerceIn(0f, 1f)
                        val deg = ((atan2(dy, dx) * 180.0 / PI).toFloat() + 360f) % 360f
                        latestOnChange(latestValue.copy(hue = deg, saturation = dist * 100f))
                    },
                )
            },
    ) {
        val radius = size.minDimension / 2f
        val center = Offset(size.width / 2f, size.height / 2f)

        drawCircle(brush = hueSweep, radius = radius, center = center)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF9EA5B0), Color(0x009EA5B0)),
                center = center,
                radius = radius,
            ),
            radius = radius,
            center = center,
        )
        drawCircle(
            color = ringColor,
            radius = radius,
            center = center,
            style = Stroke(width = 1.5.dp.toPx()),
        )

        // Puck position
        val angleRad = value.hue * (PI / 180.0)
        val distPx = (value.saturation / 100f).coerceIn(0f, 1f) * (radius - 8.dp.toPx())
        val puck = Offset(
            center.x + (cos(angleRad) * distPx).toFloat(),
            center.y + (sin(angleRad) * distPx).toFloat(),
        )
        drawCircle(color = Color.Black.copy(alpha = 0.45f), radius = 10.dp.toPx(), center = puck)
        drawCircle(color = Color.White, radius = 8.dp.toPx(), center = puck, style = Stroke(width = 2.5.dp.toPx()))
    }
}
