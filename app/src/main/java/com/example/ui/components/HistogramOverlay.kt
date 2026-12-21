package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.unit.dp
import com.example.data.model.HistogramData
import com.example.ui.theme.StudioColors

@Composable
fun HistogramOverlay(
    histogram: HistogramData,
    clippingEnabled: Boolean,
    onToggleClipping: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = Color(0x9E0E1014),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .width(138.dp)
            .height(58.dp)
            .clickable(onClick = onToggleClipping),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            HistogramCanvas(
                histogram = histogram,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            )

            // Clipping indicator LEDs (Shadow blue, Highlight red)
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
                    .fillMaxSize(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    color = when {
                        histogram.hasShadowClip -> StudioColors.ClipShadow
                        clippingEnabled -> StudioColors.ClipShadow.copy(alpha = 0.55f)
                        else -> Color.White.copy(alpha = 0.2f)
                    },
                    shape = CircleShape,
                    modifier = Modifier.size(6.dp),
                ) {}
                Surface(
                    color = when {
                        histogram.hasHighlightClip -> StudioColors.ClipHighlight
                        clippingEnabled -> StudioColors.ClipHighlight.copy(alpha = 0.55f)
                        else -> Color.White.copy(alpha = 0.2f)
                    },
                    shape = CircleShape,
                    modifier = Modifier.size(6.dp),
                ) {}
            }
        }
    }
}

@Composable
fun HistogramCanvas(
    histogram: HistogramData,
    modifier: Modifier = Modifier,
) {
    val path = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        fun drawChannel(values: FloatArray, color: Color) {
            if (values.isEmpty()) return
            path.reset()
            path.moveTo(0f, h)
            val stepX = w / (values.size - 1).coerceAtLeast(1)
            for (i in values.indices) {
                val x = i * stepX
                val y = h - values[i].coerceIn(0f, 1f) * h
                path.lineTo(x, y)
            }
            path.lineTo(w, h)
            path.close()
            drawPath(path = path, color = color, style = Fill)
        }

        drawChannel(histogram.red, StudioColors.HistogramRed.copy(alpha = 0.36f))
        drawChannel(histogram.green, StudioColors.HistogramGreen.copy(alpha = 0.34f))
        drawChannel(histogram.blue, StudioColors.HistogramBlue.copy(alpha = 0.38f))
        drawChannel(histogram.luma, StudioColors.HistogramLuma.copy(alpha = 0.28f))
    }
}
