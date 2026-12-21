package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.Colorize
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Details
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.RotateLeft
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.UserPreferences
import com.example.data.model.AspectRatioOption
import com.example.data.model.EditRecipe
import com.example.data.model.EditorTab
import com.example.data.model.HslAdjustment
import com.example.data.model.HslColor
import com.example.data.model.PresetDefinition
import com.example.data.model.ProfileId
import com.example.data.presets.BuiltInPresets
import com.example.ui.ApertureViewModel
import com.example.ui.EditorUiState
import com.example.ui.components.ColorGradingPanel
import com.example.ui.components.ExifInfoSheet
import com.example.ui.components.ExportSheet
import com.example.ui.components.HistorySheet
import com.example.ui.components.InteractivePhotoStage
import com.example.ui.components.MaskingPanel
import com.example.ui.components.SavePresetDialog
import com.example.ui.components.StudioSlider
import com.example.ui.components.ToneCurveEditor
import com.example.ui.theme.StudioColors
import java.util.Locale

@Composable
fun EditorScreen(
    state: EditorUiState,
    preferences: UserPreferences,
    customPresets: List<PresetDefinition>,
    viewModel: ApertureViewModel,
    modifier: Modifier = Modifier,
) {
    BackHandler { viewModel.closeEditor() }

    val context = LocalContext.current
    val photo = state.photo ?: return

    var showExportSheet by remember { mutableStateOf(false) }
    var showInfoSheet by remember { mutableStateOf(false) }
    var showHistorySheet by remember { mutableStateOf(false) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var moreMenuExpanded by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Pixel-style top editor toolbar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { viewModel.closeEditor() },
                            modifier = Modifier.testTag("editor_back_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back to library",
                            )
                        }
                        IconButton(
                            onClick = { viewModel.undo() },
                            enabled = state.canUndo,
                            modifier = Modifier.testTag("undo_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Undo,
                                contentDescription = "Undo",
                            )
                        }
                        IconButton(
                            onClick = { viewModel.redo() },
                            enabled = state.canRedo,
                            modifier = Modifier.testTag("redo_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Redo,
                                contentDescription = "Redo",
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Hold-to-compare Original button OR tap for split wipe
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onTap = { viewModel.toggleSplitCompare() },
                                        onPress = {
                                            viewModel.setHoldOriginal(true)
                                            tryAwaitRelease()
                                            viewModel.setHoldOriginal(false)
                                        },
                                    )
                                }
                                .testTag("compare_button"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (state.splitCompareActive) Icons.Rounded.Compare else Icons.Outlined.Compare,
                                contentDescription = "Compare original and edited",
                                tint = if (state.splitCompareActive || state.showOriginalHold) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }

                        IconButton(
                            onClick = { viewModel.toggleHistogram() },
                            modifier = Modifier.testTag("histogram_toggle_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BarChart,
                                contentDescription = "Toggle histogram",
                                tint = if (preferences.showHistogram) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }

                        IconButton(
                            onClick = { showExportSheet = true },
                            modifier = Modifier.testTag("export_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FileUpload,
                                contentDescription = "Export and share",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }

                        Box {
                            IconButton(
                                onClick = { moreMenuExpanded = true },
                                modifier = Modifier.testTag("editor_more_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "More editor actions",
                                )
                            }
                            DropdownMenu(
                                expanded = moreMenuExpanded,
                                onDismissRequest = { moreMenuExpanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Photo info & EXIF") },
                                    leadingIcon = { Icon(Icons.Outlined.Info, null) },
                                    onClick = {
                                        moreMenuExpanded = false
                                        showInfoSheet = true
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Edit history (${state.history.size})") },
                                    leadingIcon = { Icon(Icons.Outlined.History, null) },
                                    onClick = {
                                        moreMenuExpanded = false
                                        showHistorySheet = true
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (photo.isStarred) "Unstar" else "Star photo") },
                                    leadingIcon = {
                                        Icon(
                                            if (photo.isStarred) Icons.Rounded.Star else Icons.Outlined.StarOutline,
                                            null,
                                        )
                                    },
                                    onClick = {
                                        moreMenuExpanded = false
                                        viewModel.toggleStarred(photo)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Copy edits") },
                                    leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                                    onClick = {
                                        moreMenuExpanded = false
                                        viewModel.copyEdits(state.recipe)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Reset all edits") },
                                    leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                                    onClick = {
                                        moreMenuExpanded = false
                                        viewModel.resetAllEdits()
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Main interactive photo preview stage (takes all remaining vertical space)
            InteractivePhotoStage(
                baseBitmap = state.baseBitmap,
                renderedBitmap = state.renderedBitmap,
                recipe = state.recipe,
                histogram = state.histogram,
                activeTab = state.activeTab,
                activeMask = state.activeMask,
                showHistogram = preferences.showHistogram,
                showClipping = preferences.showClipping,
                splitCompareActive = state.splitCompareActive,
                showOriginalHold = state.showOriginalHold,
                wbEyedropperActive = state.wbEyedropperActive,
                colorRangePickerActive = state.colorRangePickerActive,
                brushRadius = state.brushRadius,
                brushIsEraser = state.brushIsEraser,
                isSegmentingSubject = state.isSegmentingSubject,
                onToggleClipping = { viewModel.toggleClipping() },
                onSampleWb = { nx, ny -> viewModel.sampleWhiteBalanceAt(nx, ny) },
                onSampleColorHue = { nx, ny -> viewModel.pickColorRangeHueAt(nx, ny) },
                onBrushStrokeComplete = { pts -> viewModel.appendBrushStroke(pts) },
                onSubjectCircleComplete = { pts -> viewModel.setSubjectCircle(pts) },
                onUpdateMaskGeometry = { updated, commit ->
                    viewModel.updateMask(updated.id, commit, "Moved ${updated.name}") { updated }
                },
                onUpdateCropRect = { l, t, r, b, commit ->
                    viewModel.updateRecipe(
                        state.recipe.copy(
                            cropLeft = l,
                            cropTop = t,
                            cropRight = r,
                            cropBottom = b,
                            aspectRatio = AspectRatioOption.FREE,
                        ),
                        historyLabel = if (commit) "Cropped photo" else null,
                        commitToHistory = commit,
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )

            // Active Tool Controls Tray (rounded Material You sheet feel)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Tool contents (scrollable within crisp max height so photo remains generously visible)
                    val panelScroll = rememberScrollState()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(258.dp)
                            .verticalScroll(panelScroll)
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                    ) {
                        when (state.activeTab) {
                            EditorTab.AUTO -> AutoPanel(
                                recipe = state.recipe,
                                onAutoEnhance = { viewModel.applyAutoEnhance() },
                                onResetAll = { viewModel.resetAllEdits() },
                                onSelectProfile = { profile ->
                                    viewModel.updateRecipe(
                                        state.recipe.copy(profile = profile),
                                        historyLabel = "Profile: ${profile.label}",
                                        commitToHistory = true,
                                    )
                                },
                                onProfileAmountChange = { v, commit ->
                                    if (commit) {
                                        viewModel.commitHistorySnapshot("Profile Strength")
                                    } else {
                                        viewModel.updateRecipe(state.recipe.copy(profileAmount = v))
                                    }
                                },
                            )

                            EditorTab.LIGHT -> LightPanel(
                                recipe = state.recipe,
                                onUpdate = { next, commit, label ->
                                    if (commit && label != null) viewModel.commitHistorySnapshot(label)
                                    else viewModel.updateRecipe(next, label, commit)
                                },
                            )

                            EditorTab.CURVE -> ToneCurveEditor(
                                curve = state.recipe.curve,
                                histogram = state.histogram,
                                onCurveChange = { nextCurve, commit, label ->
                                    viewModel.updateRecipe(
                                        state.recipe.copy(curve = nextCurve),
                                        historyLabel = label,
                                        commitToHistory = commit,
                                    )
                                },
                            )

                            EditorTab.COLOR -> ColorPanel(
                                recipe = state.recipe,
                                wbEyedropperActive = state.wbEyedropperActive,
                                onToggleEyedropper = { viewModel.toggleWbEyedropper() },
                                onUpdate = { next, commit, label ->
                                    if (commit && label != null && next == state.recipe) {
                                        viewModel.commitHistorySnapshot(label)
                                    } else {
                                        viewModel.updateRecipe(next, label, commit)
                                    }
                                },
                            )

                            EditorTab.EFFECTS -> EffectsPanel(
                                recipe = state.recipe,
                                onUpdate = { next, commit, label ->
                                    if (commit && label != null) viewModel.commitHistorySnapshot(label)
                                    else viewModel.updateRecipe(next, label, commit)
                                },
                            )

                            EditorTab.DETAIL -> DetailPanel(
                                recipe = state.recipe,
                                onUpdate = { next, commit, label ->
                                    if (commit && label != null) viewModel.commitHistorySnapshot(label)
                                    else viewModel.updateRecipe(next, label, commit)
                                },
                            )

                            EditorTab.OPTICS -> OpticsCropPanel(
                                recipe = state.recipe,
                                baseAspect = state.baseBitmap?.let { it.width.toFloat() / it.height.coerceAtLeast(1) } ?: 0.75f,
                                onUpdate = { next, commit, label ->
                                    if (commit && label != null && next == state.recipe) {
                                        viewModel.commitHistorySnapshot(label)
                                    } else {
                                        viewModel.updateRecipe(next, label, commit)
                                    }
                                },
                            )

                            EditorTab.MASK -> MaskingPanel(
                                masks = state.recipe.masks,
                                activeMaskId = state.activeMaskId,
                                showOverlay = state.showMaskOverlay,
                                brushRadius = state.brushRadius,
                                brushFeather = state.brushFeather,
                                brushFlow = state.brushFlow,
                                brushIsEraser = state.brushIsEraser,
                                colorPickerActive = state.colorRangePickerActive,
                                onAddMask = { viewModel.addMask(it) },
                                onSelectMask = { viewModel.selectMask(it) },
                                onToggleOverlay = { viewModel.toggleMaskOverlay() },
                                onUpdateMask = { id, commit, label, tx -> viewModel.updateMask(id, commit, label, tx) },
                                onDeleteMask = { viewModel.deleteMask(it) },
                                onDuplicateMask = { viewModel.duplicateMask(it) },
                                onClearSubjectCircle = { viewModel.clearSubjectCircle(it) },
                                onBrushChange = { r, f, fl, e -> viewModel.setBrushParams(r, f, fl, e) },
                                onToggleColorPicker = { viewModel.toggleColorRangePicker() },
                            )

                            EditorTab.PRESETS -> PresetsPanel(
                                customPresets = customPresets,
                                onApplyPreset = { viewModel.applyPreset(it) },
                                onDeleteCustomPreset = { viewModel.deleteCustomPreset(it) },
                                onSaveNewPreset = { showSavePresetDialog = true },
                            )
                        }
                    }

                    // Horizontal Pixel-pill tool navigation dock
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainer),
                    ) {
                        items(EditorTab.entries) { tab ->
                            val selected = state.activeTab == tab
                            val hasBadge = when (tab) {
                                EditorTab.LIGHT -> state.recipe.exposure != 0f || state.recipe.contrast != 0f ||
                                    state.recipe.highlights != 0f || state.recipe.shadows != 0f
                                EditorTab.CURVE -> state.recipe.curve.isModified
                                EditorTab.COLOR -> state.recipe.temperature != 0f || state.recipe.tint != 0f ||
                                    state.recipe.vibrance != 0f || state.recipe.saturation != 0f ||
                                    state.recipe.isBlackAndWhite || state.recipe.hsl.any { it.isModified } ||
                                    state.recipe.colorGrading.isModified
                                EditorTab.MASK -> state.recipe.masks.isNotEmpty()
                                EditorTab.OPTICS -> state.recipe.hasGeometryChanges
                                else -> false
                            }

                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { viewModel.setEditorTab(tab) }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                    .testTag("editor_tab_${tab.name.lowercase()}"),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (selected) MaterialTheme.colorScheme.primaryContainer
                                            else Color.Transparent,
                                        )
                                        .padding(horizontal = 14.dp, vertical = 5.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = tabIcon(tab),
                                        contentDescription = tab.label,
                                        tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    if (hasBadge && !selected) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .size(6.dp)
                                                .background(MaterialTheme.colorScheme.primary, CircleShape),
                                        )
                                    }
                                }
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    ),
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showExportSheet) {
        ExportSheet(
            photo = photo,
            isExporting = state.isExporting,
            onDismiss = { showExportSheet = false },
            onSaveToGallery = { fmt, res, q ->
                showExportSheet = false
                viewModel.exportToGallery(fmt, res, q)
            },
            onShare = { fmt, res, q ->
                showExportSheet = false
                viewModel.sharePhoto(fmt, res, q) { shareIntent ->
                    context.startActivity(Intent.createChooser(shareIntent, "Share Photo"))
                }
            },
        )
    }

    if (showInfoSheet) {
        ExifInfoSheet(photo = photo, onDismiss = { showInfoSheet = false })
    }

    if (showHistorySheet) {
        HistorySheet(
            history = state.history,
            currentIndex = state.historyIndex,
            onJumpTo = { viewModel.jumpToHistory(it) },
            onDismiss = { showHistorySheet = false },
        )
    }

    if (showSavePresetDialog) {
        SavePresetDialog(
            onDismiss = { showSavePresetDialog = false },
            onSave = { name ->
                viewModel.saveCustomPreset(name)
                showSavePresetDialog = false
            },
        )
    }
}

@Composable
private fun AutoPanel(
    recipe: EditRecipe,
    onAutoEnhance: () -> Unit,
    onResetAll: () -> Unit,
    onSelectProfile: (ProfileId) -> Unit,
    onProfileAmountChange: (Float, Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onAutoEnhance,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("auto_enhance_button"),
            ) {
                Icon(Icons.Rounded.AutoFixHigh, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Auto Enhance")
            }
            FilledTonalButton(
                onClick = onResetAll,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.height(48.dp),
            ) {
                Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Reset")
            }
        }

        Text(
            text = "Camera & Film Profiles",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ProfileId.entries) { profile ->
                val selected = recipe.profile == profile
                FilterChip(
                    selected = selected,
                    onClick = { onSelectProfile(profile) },
                    label = { Text(profile.label) },
                    shape = RoundedCornerShape(14.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                )
            }
        }

        if (recipe.profile != ProfileId.PIXEL_NEUTRAL) {
            StudioSlider(
                label = "Profile Amount",
                value = recipe.profileAmount,
                valueRange = 0f..100f,
                defaultValue = 100f,
                formatValue = { "${it.toInt()}%" },
                onValueChange = { onProfileAmountChange(it, false) },
                onValueChangeFinished = { onProfileAmountChange(recipe.profileAmount, true) },
            )
        }
    }
}

@Composable
private fun LightPanel(
    recipe: EditRecipe,
    onUpdate: (EditRecipe, Boolean, String?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        StudioSlider(
            label = "Exposure",
            value = recipe.exposure,
            valueRange = -4f..4f,
            defaultValue = 0f,
            formatValue = { String.format(Locale.US, "%+.2f EV", it) },
            onValueChange = { onUpdate(recipe.copy(exposure = it), false, null) },
            onValueChangeFinished = { onUpdate(recipe, true, "Exposure ${String.format(Locale.US, "%+.2f EV", recipe.exposure)}") },
            modifier = Modifier.testTag("slider_exposure"),
        )
        StudioSlider(
            label = "Contrast",
            value = recipe.contrast,
            onValueChange = { onUpdate(recipe.copy(contrast = it), false, null) },
            onValueChangeFinished = { onUpdate(recipe, true, "Contrast ${recipe.contrast.toInt()}") },
        )
        StudioSlider(
            label = "Highlights",
            value = recipe.highlights,
            onValueChange = { onUpdate(recipe.copy(highlights = it), false, null) },
            onValueChangeFinished = { onUpdate(recipe, true, "Highlights ${recipe.highlights.toInt()}") },
        )
        StudioSlider(
            label = "Shadows",
            value = recipe.shadows,
            onValueChange = { onUpdate(recipe.copy(shadows = it), false, null) },
            onValueChangeFinished = { onUpdate(recipe, true, "Shadows ${recipe.shadows.toInt()}") },
        )
        StudioSlider(
            label = "Whites",
            value = recipe.whites,
            onValueChange = { onUpdate(recipe.copy(whites = it), false, null) },
            onValueChangeFinished = { onUpdate(recipe, true, "Whites ${recipe.whites.toInt()}") },
        )
        StudioSlider(
            label = "Blacks",
            value = recipe.blacks,
            onValueChange = { onUpdate(recipe.copy(blacks = it), false, null) },
            onValueChangeFinished = { onUpdate(recipe, true, "Blacks ${recipe.blacks.toInt()}") },
        )
    }
}

@Composable
private fun ColorPanel(
    recipe: EditRecipe,
    wbEyedropperActive: Boolean,
    onToggleEyedropper: () -> Unit,
    onUpdate: (EditRecipe, Boolean, String?) -> Unit,
) {
    var subMode by remember { mutableIntStateOf(0) } // 0 = WB/Basic, 1 = HSL Mix, 2 = Grading
    var selectedHslIdx by remember { mutableIntStateOf(0) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Basic", "HSL Mix", "Grading").forEachIndexed { idx, label ->
                    FilterChip(
                        selected = subMode == idx,
                        onClick = { subMode = idx },
                        label = { Text(label) },
                        shape = RoundedCornerShape(14.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                        modifier = Modifier.testTag("color_subtab_${label.lowercase().replace(' ', '_')}"),
                    )
                }
            }
            if (subMode == 0) {
                IconButton(onClick = onToggleEyedropper) {
                    Icon(
                        imageVector = Icons.Outlined.Colorize,
                        contentDescription = "White balance eyedropper",
                        tint = if (wbEyedropperActive) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        when (subMode) {
            0 -> {
                StudioSlider(
                    label = "Temperature",
                    value = recipe.temperature,
                    trackGradient = listOf(StudioColors.TempCool, Color(0xFFD8DCE2), StudioColors.TempWarm),
                    formatValue = { "${(5500 + it * 35).toInt()}K" },
                    onValueChange = { onUpdate(recipe.copy(temperature = it), false, null) },
                    onValueChangeFinished = { onUpdate(recipe, true, "White Balance Temp") },
                )
                StudioSlider(
                    label = "Tint",
                    value = recipe.tint,
                    trackGradient = listOf(StudioColors.TintGreen, Color(0xFFD8DCE2), StudioColors.TintMagenta),
                    onValueChange = { onUpdate(recipe.copy(tint = it), false, null) },
                    onValueChangeFinished = { onUpdate(recipe, true, "White Balance Tint") },
                )
                StudioSlider(
                    label = "Vibrance",
                    value = recipe.vibrance,
                    onValueChange = { onUpdate(recipe.copy(vibrance = it), false, null) },
                    onValueChangeFinished = { onUpdate(recipe, true, "Vibrance ${recipe.vibrance.toInt()}") },
                )
                StudioSlider(
                    label = "Saturation",
                    value = recipe.saturation,
                    onValueChange = { onUpdate(recipe.copy(saturation = it), false, null) },
                    onValueChangeFinished = { onUpdate(recipe, true, "Saturation ${recipe.saturation.toInt()}") },
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Black & White",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Switch(
                        checked = recipe.isBlackAndWhite,
                        onCheckedChange = {
                            onUpdate(recipe.copy(isBlackAndWhite = it), true, if (it) "B&W On" else "B&W Off")
                        },
                        modifier = Modifier.testTag("bw_toggle_switch"),
                    )
                }
            }

            1 -> {
                val hslList = recipe.normalizedHsl()
                val activeAdj = hslList[selectedHslIdx]
                val band = HslColor.entries[selectedHslIdx]
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(HslColor.entries.indices.toList()) { idx ->
                        val color = StudioColors.HslColors[idx]
                        val sel = idx == selectedHslIdx
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(if (sel) color.copy(alpha = 0.25f) else Color.Transparent)
                                .clickable { selectedHslIdx = idx },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (sel) 26.dp else 20.dp)
                                    .clip(CircleShape)
                                    .background(color),
                            )
                        }
                    }
                }
                fun updateHsl(adj: HslAdjustment, commit: Boolean, label: String? = null) {
                    val next = hslList.toMutableList()
                    next[selectedHslIdx] = adj
                    onUpdate(recipe.copy(hsl = next), commit, label)
                }
                StudioSlider(
                    label = "${band.label} Hue",
                    value = activeAdj.hue,
                    onValueChange = { updateHsl(activeAdj.copy(hue = it), false) },
                    onValueChangeFinished = { updateHsl(activeAdj, true, "HSL ${band.label} Hue") },
                )
                StudioSlider(
                    label = "${band.label} Saturation",
                    value = activeAdj.saturation,
                    onValueChange = { updateHsl(activeAdj.copy(saturation = it), false) },
                    onValueChangeFinished = { updateHsl(activeAdj, true, "HSL ${band.label} Sat") },
                )
                StudioSlider(
                    label = "${band.label} Luminance",
                    value = activeAdj.luminance,
                    onValueChange = { updateHsl(activeAdj.copy(luminance = it), false) },
                    onValueChangeFinished = { updateHsl(activeAdj, true, "HSL ${band.label} Lum") },
                )
            }

            2 -> ColorGradingPanel(
                grading = recipe.colorGrading,
                onChange = { nextCg, commit, label ->
                    onUpdate(recipe.copy(colorGrading = nextCg), commit, label)
                },
            )
        }
    }
}

@Composable
private fun EffectsPanel(
    recipe: EditRecipe,
    onUpdate: (EditRecipe, Boolean, String?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        StudioSlider(
            label = "Texture",
            value = recipe.texture,
            onValueChange = { onUpdate(recipe.copy(texture = it), false, null) },
            onValueChangeFinished = { onUpdate(recipe, true, "Texture ${recipe.texture.toInt()}") },
        )
        StudioSlider(
            label = "Clarity",
            value = recipe.clarity,
            onValueChange = { onUpdate(recipe.copy(clarity = it), false, null) },
            onValueChangeFinished = { onUpdate(recipe, true, "Clarity ${recipe.clarity.toInt()}") },
        )
        StudioSlider(
            label = "Dehaze",
            value = recipe.dehaze,
            onValueChange = { onUpdate(recipe.copy(dehaze = it), false, null) },
            onValueChangeFinished = { onUpdate(recipe, true, "Dehaze ${recipe.dehaze.toInt()}") },
        )
        StudioSlider(
            label = "Vignette",
            value = recipe.vignetteAmount,
            onValueChange = { onUpdate(recipe.copy(vignetteAmount = it), false, null) },
            onValueChangeFinished = { onUpdate(recipe, true, "Vignette ${recipe.vignetteAmount.toInt()}") },
        )
        StudioSlider(
            label = "Grain",
            value = recipe.grainAmount,
            valueRange = 0f..100f,
            defaultValue = 0f,
            formatValue = { "${it.toInt()}" },
            onValueChange = { onUpdate(recipe.copy(grainAmount = it), false, null) },
            onValueChangeFinished = { onUpdate(recipe, true, "Film Grain ${recipe.grainAmount.toInt()}") },
        )
    }
}

@Composable
private fun DetailPanel(
    recipe: EditRecipe,
    onUpdate: (EditRecipe, Boolean, String?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        StudioSlider(
            label = "Sharpening",
            value = recipe.sharpening,
            valueRange = 0f..150f,
            defaultValue = 0f,
            formatValue = { "${it.toInt()}" },
            onValueChange = { onUpdate(recipe.copy(sharpening = it), false, null) },
            onValueChangeFinished = { onUpdate(recipe, true, "Sharpening ${recipe.sharpening.toInt()}") },
        )
        StudioSlider(
            label = "Noise Reduction",
            value = recipe.noiseReduction,
            valueRange = 0f..100f,
            defaultValue = 0f,
            formatValue = { "${it.toInt()}" },
            onValueChange = { onUpdate(recipe.copy(noiseReduction = it), false, null) },
            onValueChangeFinished = { onUpdate(recipe, true, "Noise Reduction") },
        )
        StudioSlider(
            label = "Color Noise Reduction",
            value = recipe.colorNoiseReduction,
            valueRange = 0f..100f,
            defaultValue = 0f,
            formatValue = { "${it.toInt()}" },
            onValueChange = { onUpdate(recipe.copy(colorNoiseReduction = it), false, null) },
            onValueChangeFinished = { onUpdate(recipe, true, "Color NR") },
        )
        StudioSlider(
            label = "Lens Vignette Correction",
            value = recipe.lensVignette,
            onValueChange = { onUpdate(recipe.copy(lensVignette = it), false, null) },
            onValueChangeFinished = { onUpdate(recipe, true, "Lens Vignette") },
        )
    }
}

@Composable
private fun OpticsCropPanel(
    recipe: EditRecipe,
    baseAspect: Float,
    onUpdate: (EditRecipe, Boolean, String?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            IconButton(
                onClick = {
                    val rot = (recipe.rotationDegrees + 270) % 360
                    onUpdate(recipe.copy(rotationDegrees = rot), true, "Rotated -90°")
                },
            ) {
                Icon(Icons.Outlined.RotateLeft, "Rotate left")
            }
            IconButton(
                onClick = {
                    val rot = (recipe.rotationDegrees + 90) % 360
                    onUpdate(recipe.copy(rotationDegrees = rot), true, "Rotated +90°")
                },
            ) {
                Icon(Icons.Outlined.RotateRight, "Rotate right")
            }
            IconButton(
                onClick = {
                    onUpdate(recipe.copy(flipHorizontal = !recipe.flipHorizontal), true, "Flipped horizontally")
                },
            ) {
                Icon(Icons.Outlined.Flip, "Flip horizontal")
            }
            FilledTonalButton(
                onClick = {
                    onUpdate(
                        recipe.copy(
                            cropLeft = 0f,
                            cropTop = 0f,
                            cropRight = 1f,
                            cropBottom = 1f,
                            rotationDegrees = 0,
                            straightenAngle = 0f,
                            flipHorizontal = false,
                            flipVertical = false,
                            perspectiveH = 0f,
                            perspectiveV = 0f,
                            aspectRatio = AspectRatioOption.ORIGINAL,
                        ),
                        true,
                        "Reset crop & geometry",
                    )
                },
            ) {
                Text("Reset")
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(AspectRatioOption.entries) { opt ->
                FilterChip(
                    selected = recipe.aspectRatio == opt,
                    onClick = {
                        val target = opt.ratio
                        if (target == null) {
                            onUpdate(
                                recipe.copy(
                                    aspectRatio = opt,
                                    cropLeft = if (opt == AspectRatioOption.ORIGINAL) 0f else recipe.cropLeft,
                                    cropTop = if (opt == AspectRatioOption.ORIGINAL) 0f else recipe.cropTop,
                                    cropRight = if (opt == AspectRatioOption.ORIGINAL) 1f else recipe.cropRight,
                                    cropBottom = if (opt == AspectRatioOption.ORIGINAL) 1f else recipe.cropBottom,
                                ),
                                true,
                                "Aspect ${opt.label}",
                            )
                        } else {
                            // Centered crop matching target ratio relative to baseAspect
                            val rel = target / baseAspect.coerceAtLeast(0.1f)
                            val (cw, ch) = if (rel >= 1f) 1f to (1f / rel).coerceIn(0.2f, 1f)
                            else rel.coerceIn(0.2f, 1f) to 1f
                            val l = (1f - cw) / 2f
                            val t = (1f - ch) / 2f
                            onUpdate(
                                recipe.copy(
                                    aspectRatio = opt,
                                    cropLeft = l,
                                    cropTop = t,
                                    cropRight = l + cw,
                                    cropBottom = t + ch,
                                ),
                                true,
                                "Aspect ${opt.label}",
                            )
                        }
                    },
                    label = { Text(opt.label) },
                    shape = RoundedCornerShape(12.dp),
                )
            }
        }

        StudioSlider(
            label = "Straighten",
            value = recipe.straightenAngle,
            valueRange = -45f..45f,
            defaultValue = 0f,
            formatValue = { String.format(Locale.US, "%+.1f°", it) },
            onValueChange = { onUpdate(recipe.copy(straightenAngle = it), false, null) },
            onValueChangeFinished = { onUpdate(recipe, true, "Straighten") },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StudioSlider(
                label = "Vertical",
                value = recipe.perspectiveV,
                onValueChange = { onUpdate(recipe.copy(perspectiveV = it), false, null) },
                onValueChangeFinished = { onUpdate(recipe, true, "Vertical Perspective") },
                modifier = Modifier.weight(1f),
            )
            StudioSlider(
                label = "Horizontal",
                value = recipe.perspectiveH,
                onValueChange = { onUpdate(recipe.copy(perspectiveH = it), false, null) },
                onValueChangeFinished = { onUpdate(recipe, true, "Horizontal Perspective") },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PresetsPanel(
    customPresets: List<PresetDefinition>,
    onApplyPreset: (PresetDefinition) -> Unit,
    onDeleteCustomPreset: (String) -> Unit,
    onSaveNewPreset: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Presets",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            FilledTonalButton(
                onClick = onSaveNewPreset,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.testTag("save_preset_button"),
            ) {
                Icon(Icons.Rounded.Add, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save Preset")
            }
        }

        if (customPresets.isNotEmpty()) {
            Text(
                text = "Your Presets",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(customPresets, key = { it.id }) { preset ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.clickable { onApplyPreset(preset) },
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = preset.name,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            IconButton(
                                onClick = { onDeleteCustomPreset(preset.id) },
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Delete preset",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        Text(
            text = "Built-in Looks",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(BuiltInPresets.all, key = { it.id }) { preset ->
                Surface(
                    onClick = { onApplyPreset(preset) },
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .width(126.dp)
                        .testTag("preset_card_${preset.id}"),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = preset.category.uppercase(Locale.ROOT),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = preset.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

private fun tabIcon(tab: EditorTab): ImageVector = when (tab) {
    EditorTab.AUTO -> Icons.Outlined.AutoFixHigh
    EditorTab.LIGHT -> Icons.Outlined.WbSunny
    EditorTab.CURVE -> Icons.Outlined.ShowChart
    EditorTab.COLOR -> Icons.Outlined.Palette
    EditorTab.EFFECTS -> Icons.Outlined.BlurOn
    EditorTab.DETAIL -> Icons.Outlined.Details
    EditorTab.OPTICS -> Icons.Outlined.Crop
    EditorTab.MASK -> Icons.Outlined.Layers
    EditorTab.PRESETS -> Icons.Outlined.AutoAwesome
}
