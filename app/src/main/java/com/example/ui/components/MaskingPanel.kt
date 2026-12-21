package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Colorize
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Gradient
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.Tonality
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.MaskAdjustments
import com.example.data.model.MaskLayer
import com.example.data.model.MaskType
import com.example.ui.theme.StudioColors
import java.util.Locale

@Composable
fun MaskingPanel(
    masks: List<MaskLayer>,
    activeMaskId: String?,
    showOverlay: Boolean,
    brushRadius: Float,
    brushFeather: Float,
    brushFlow: Float,
    brushIsEraser: Boolean,
    colorPickerActive: Boolean,
    onAddMask: (MaskType) -> Unit,
    onSelectMask: (String) -> Unit,
    onToggleOverlay: () -> Unit,
    onUpdateMask: (String, Boolean, String?, (MaskLayer) -> MaskLayer) -> Unit,
    onDeleteMask: (String) -> Unit,
    onDuplicateMask: (String) -> Unit,
    onClearSubjectCircle: (String) -> Unit,
    onBrushChange: (Float?, Float?, Float?, Boolean?) -> Unit,
    onToggleColorPicker: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeMask = masks.firstOrNull { it.id == activeMaskId }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Add new mask strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Add Mask",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "Overlay",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Switch(
                    checked = showOverlay,
                    onCheckedChange = { onToggleOverlay() },
                    modifier = Modifier.testTag("mask_overlay_switch"),
                )
            }
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 8.dp),
        ) {
            items(MaskType.entries) { type ->
                AssistChip(
                    onClick = { onAddMask(type) },
                    label = { Text(type.label) },
                    leadingIcon = {
                        Icon(
                            imageVector = maskIcon(type),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.testTag("add_mask_${type.name.lowercase()}"),
                )
            }
        }

        if (masks.isEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Layers,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Choose a mask type above to apply local Exposure, Color, Clarity, or Dehaze adjustments.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            // Active layer switcher chips
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(masks, key = { it.id }) { mask ->
                    FilterChip(
                        selected = mask.id == activeMaskId,
                        onClick = { onSelectMask(mask.id) },
                        label = {
                            Text(if (mask.inverted) "${mask.name} (Inv)" else mask.name)
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = maskIcon(mask.type),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    )
                }
            }

            if (activeMask != null) {
                // Layer action bar
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = activeMask.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                        Row {
                            IconButton(
                                onClick = {
                                    onUpdateMask(activeMask.id, true, "Toggled mask visibility") {
                                        it.copy(visible = !it.visible)
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = if (activeMask.visible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                                    contentDescription = "Toggle visibility",
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            IconButton(
                                onClick = {
                                    onUpdateMask(activeMask.id, true, "Inverted mask") {
                                        it.copy(inverted = !it.inverted)
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Flip,
                                    contentDescription = "Invert mask",
                                    tint = if (activeMask.inverted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            IconButton(onClick = { onDuplicateMask(activeMask.id) }) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentCopy,
                                    contentDescription = "Duplicate mask",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(onClick = { onDeleteMask(activeMask.id) }) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Delete mask",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }

                // Mask-type specific controls
                when (activeMask.type) {
                    MaskType.BRUSH -> {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilterChip(
                                selected = !brushIsEraser,
                                onClick = { onBrushChange(null, null, null, false) },
                                label = { Text("Paint") },
                                leadingIcon = { Icon(Icons.Rounded.Add, null, Modifier.size(16.dp)) },
                            )
                            FilterChip(
                                selected = brushIsEraser,
                                onClick = { onBrushChange(null, null, null, true) },
                                label = { Text("Erase") },
                            )
                            Text(
                                text = "Paint directly on the photo above",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        StudioSlider(
                            label = "Brush Size",
                            value = brushRadius * 100f,
                            valueRange = 2f..28f,
                            defaultValue = 9f,
                            formatValue = { "${it.toInt()}" },
                            onValueChange = { onBrushChange(it / 100f, null, null, null) },
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            StudioSlider(
                                label = "Feather",
                                value = brushFeather * 100f,
                                valueRange = 10f..98f,
                                defaultValue = 55f,
                                formatValue = { "${it.toInt()}" },
                                onValueChange = { onBrushChange(null, it / 100f, null, null) },
                                modifier = Modifier.weight(1f),
                            )
                            StudioSlider(
                                label = "Flow",
                                value = brushFlow * 100f,
                                valueRange = 10f..100f,
                                defaultValue = 80f,
                                formatValue = { "${it.toInt()}" },
                                onValueChange = { onBrushChange(null, null, it / 100f, null) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    MaskType.RADIAL -> {
                        StudioSlider(
                            label = "Feather",
                            value = activeMask.feather * 100f,
                            valueRange = 5f..95f,
                            defaultValue = 55f,
                            formatValue = { "${it.toInt()}" },
                            onValueChange = { v ->
                                onUpdateMask(activeMask.id, false, null) { it.copy(feather = v / 100f) }
                            },
                            onValueChangeFinished = {
                                onUpdateMask(activeMask.id, true, "Radial feather") { it }
                            },
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            StudioSlider(
                                label = "Width",
                                value = activeMask.radiusX * 100f,
                                valueRange = 8f..75f,
                                defaultValue = 34f,
                                formatValue = { "${it.toInt()}" },
                                onValueChange = { v ->
                                    onUpdateMask(activeMask.id, false, null) { it.copy(radiusX = v / 100f) }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            StudioSlider(
                                label = "Height",
                                value = activeMask.radiusY * 100f,
                                valueRange = 8f..75f,
                                defaultValue = 30f,
                                formatValue = { "${it.toInt()}" },
                                onValueChange = { v ->
                                    onUpdateMask(activeMask.id, false, null) { it.copy(radiusY = v / 100f) }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    MaskType.LUMINANCE_RANGE -> {
                        StudioSlider(
                            label = "Min Luminance",
                            value = activeMask.lumMin * 100f,
                            valueRange = 0f..95f,
                            defaultValue = 45f,
                            formatValue = { "${it.toInt()}%" },
                            onValueChange = { v ->
                                onUpdateMask(activeMask.id, false, null) { it.copy(lumMin = v / 100f) }
                            },
                        )
                        StudioSlider(
                            label = "Max Luminance",
                            value = activeMask.lumMax * 100f,
                            valueRange = 5f..100f,
                            defaultValue = 95f,
                            formatValue = { "${it.toInt()}%" },
                            onValueChange = { v ->
                                onUpdateMask(activeMask.id, false, null) { it.copy(lumMax = v / 100f) }
                            },
                        )
                    }

                    MaskType.COLOR_RANGE -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = colorPickerActive,
                                onClick = onToggleColorPicker,
                                label = { Text(if (colorPickerActive) "Tap photo color…" else "Sample Color") },
                                leadingIcon = {
                                    Icon(Icons.Outlined.Colorize, null, Modifier.size(16.dp))
                                },
                            )
                        }
                        StudioSlider(
                            label = "Target Hue",
                            value = activeMask.targetHue,
                            valueRange = 0f..360f,
                            defaultValue = 210f,
                            formatValue = { "${it.toInt()}°" },
                            trackGradient = StudioColors.HslColors + StudioColors.HslColors.first(),
                            onValueChange = { v ->
                                onUpdateMask(activeMask.id, false, null) { it.copy(targetHue = v) }
                            },
                        )
                        StudioSlider(
                            label = "Color Range",
                            value = activeMask.colorFuzziness * 100f,
                            valueRange = 5f..100f,
                            defaultValue = 35f,
                            formatValue = { "${it.toInt()}" },
                            onValueChange = { v ->
                                onUpdateMask(activeMask.id, false, null) { it.copy(colorFuzziness = v / 100f) }
                            },
                        )
                    }

                    MaskType.SUBJECT -> {
                        val hasCircle = activeMask.subjectPolygon.size >= 3 || !activeMask.subjectMaskPath.isNullOrBlank()
                        val subjectLabel = activeMask.subjectLabel
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = when {
                                        !subjectLabel.isNullOrBlank() -> "Detected: $subjectLabel"
                                        hasCircle -> "Subject edge-snapped"
                                        else -> "Circle the subject on the photo above"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (!subjectLabel.isNullOrBlank()) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                                if (hasCircle) {
                                    Text(
                                        text = "Draw a new circle anytime to re-select",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (hasCircle) {
                                AssistChip(
                                    onClick = { onClearSubjectCircle(activeMask.id) },
                                    label = { Text("Clear") },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag("clear_subject_circle_button"),
                                )
                            }
                        }
                        StudioSlider(
                            label = "Edge Feather",
                            value = activeMask.subjectFeather * 100f,
                            valueRange = 0f..100f,
                            defaultValue = 25f,
                            formatValue = { "${it.toInt()}" },
                            onValueChange = { v ->
                                onUpdateMask(activeMask.id, false, null) { it.copy(subjectFeather = v / 100f) }
                            },
                            onValueChangeFinished = {
                                onUpdateMask(activeMask.id, true, "Subject edge feather") { it }
                            },
                        )
                    }

                    else -> Unit
                }

                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Local Adjustments",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )

                val adj = activeMask.adjustments
                fun updateAdj(transform: (MaskAdjustments) -> MaskAdjustments) {
                    onUpdateMask(activeMask.id, false, null) { it.copy(adjustments = transform(it.adjustments)) }
                }
                fun commitAdj(label: String) {
                    onUpdateMask(activeMask.id, true, label) { it }
                }

                StudioSlider(
                    label = "Exposure",
                    value = adj.exposure,
                    valueRange = -4f..4f,
                    defaultValue = 0f,
                    formatValue = { String.format(Locale.US, "%+.2f EV", it) },
                    onValueChange = { v -> updateAdj { it.copy(exposure = v) } },
                    onValueChangeFinished = { commitAdj("Mask Exposure") },
                )
                StudioSlider(
                    label = "Contrast",
                    value = adj.contrast,
                    onValueChange = { v -> updateAdj { it.copy(contrast = v) } },
                    onValueChangeFinished = { commitAdj("Mask Contrast") },
                )
                StudioSlider(
                    label = "Highlights",
                    value = adj.highlights,
                    onValueChange = { v -> updateAdj { it.copy(highlights = v) } },
                    onValueChangeFinished = { commitAdj("Mask Highlights") },
                )
                StudioSlider(
                    label = "Shadows",
                    value = adj.shadows,
                    onValueChange = { v -> updateAdj { it.copy(shadows = v) } },
                    onValueChangeFinished = { commitAdj("Mask Shadows") },
                )
                StudioSlider(
                    label = "Temp",
                    value = adj.temperature,
                    trackGradient = listOf(StudioColors.TempCool, Color(0xFFD8DCE2), StudioColors.TempWarm),
                    onValueChange = { v -> updateAdj { it.copy(temperature = v) } },
                    onValueChangeFinished = { commitAdj("Mask Temp") },
                )
                StudioSlider(
                    label = "Saturation",
                    value = adj.saturation,
                    onValueChange = { v -> updateAdj { it.copy(saturation = v) } },
                    onValueChangeFinished = { commitAdj("Mask Saturation") },
                )
                StudioSlider(
                    label = "Clarity",
                    value = adj.clarity,
                    onValueChange = { v -> updateAdj { it.copy(clarity = v) } },
                    onValueChangeFinished = { commitAdj("Mask Clarity") },
                )
                StudioSlider(
                    label = "Dehaze",
                    value = adj.dehaze,
                    onValueChange = { v -> updateAdj { it.copy(dehaze = v) } },
                    onValueChangeFinished = { commitAdj("Mask Dehaze") },
                )
            }
        }
    }
}

private fun maskIcon(type: MaskType) = when (type) {
    MaskType.LINEAR -> Icons.Outlined.Gradient
    MaskType.RADIAL -> Icons.Outlined.RadioButtonChecked
    MaskType.BRUSH -> Icons.Outlined.Brush
    MaskType.LUMINANCE_RANGE -> Icons.Outlined.Tonality
    MaskType.COLOR_RANGE -> Icons.Outlined.Colorize
    MaskType.SKY -> Icons.Outlined.AutoAwesome
    MaskType.SUBJECT -> Icons.Outlined.PersonOutline
}
