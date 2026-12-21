package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.PhotoRepository
import com.example.data.local.PreferencesRepository
import com.example.data.local.UserPreferences
import com.example.data.model.BrushPoint
import com.example.data.model.BrushStroke
import com.example.data.model.EditHistoryEntry
import com.example.data.model.EditRecipe
import com.example.data.model.EditorTab
import com.example.data.model.ExportFormat
import com.example.data.model.ExportResolution
import com.example.data.model.HistogramData
import com.example.data.model.LibraryFilter
import com.example.data.model.MaskLayer
import com.example.data.model.MaskType
import com.example.data.model.PhotoItem
import com.example.data.model.PresetDefinition
import com.example.engine.ExportManager
import com.example.engine.ImageProcessor
import com.example.engine.RawDecoder
import com.example.engine.SmartSubjectSegmenter
import com.example.engine.UpdateCheckResult
import com.example.engine.UpdateChecker
import com.example.ui.components.SplashGreetings
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

data class EditorUiState(
    val photo: PhotoItem? = null,
    val baseBitmap: Bitmap? = null,
    val renderedBitmap: Bitmap? = null,
    val histogram: HistogramData = HistogramData(),
    val recipe: EditRecipe = EditRecipe(),
    val activeTab: EditorTab = EditorTab.LIGHT,
    val isLoading: Boolean = false,
    val isRendering: Boolean = false,
    val isExporting: Boolean = false,
    val isSegmentingSubject: Boolean = false,
    val activeMaskId: String? = null,
    val showMaskOverlay: Boolean = false,
    val brushRadius: Float = 0.09f,
    val brushFeather: Float = 0.55f,
    val brushFlow: Float = 0.80f,
    val brushIsEraser: Boolean = false,
    val wbEyedropperActive: Boolean = false,
    val colorRangePickerActive: Boolean = false,
    val splitCompareActive: Boolean = false,
    val showOriginalHold: Boolean = false,
    val history: List<EditHistoryEntry> = emptyList(),
    val historyIndex: Int = -1,
    val errorMessage: String? = null,
) {
    val canUndo: Boolean get() = historyIndex > 0
    val canRedo: Boolean get() = historyIndex >= 0 && historyIndex < history.lastIndex
    val activeMask: MaskLayer? get() = recipe.masks.firstOrNull { it.id == activeMaskId }
}

data class LibraryUiState(
    val photos: List<PhotoItem> = emptyList(),
    val filteredPhotos: List<PhotoItem> = emptyList(),
    val filter: LibraryFilter = LibraryFilter.ALL,
    val isImporting: Boolean = false,
    val isLoaded: Boolean = false,
    val copiedRecipe: EditRecipe? = null,
    val thumbnails: Map<String, Bitmap> = emptyMap(),
)

class ApertureViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getInstance(application)
    private val photoRepository = PhotoRepository(database.photoDao(), database.presetDao())
    private val prefsRepository = PreferencesRepository(application)

    private val _filter = MutableStateFlow(LibraryFilter.ALL)
    private val _isImporting = MutableStateFlow(false)
    private val _isLibraryLoaded = MutableStateFlow(false)
    private val _copiedRecipe = MutableStateFlow<EditRecipe?>(null)
    private val _thumbnails = MutableStateFlow<Map<String, Bitmap>>(emptyMap())

    private val _splashGreeting = MutableStateFlow(pickNextSplashGreeting(application))
    val splashGreeting: StateFlow<String> = _splashGreeting.asStateFlow()

    private val _editorState = MutableStateFlow(EditorUiState())
    val editorState: StateFlow<EditorUiState> = _editorState.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _updateCheckResult = MutableStateFlow<UpdateCheckResult>(UpdateCheckResult.Idle)
    val updateCheckResult: StateFlow<UpdateCheckResult> = _updateCheckResult.asStateFlow()

    val preferences: StateFlow<UserPreferences> = prefsRepository.preferences.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = UserPreferences(),
    )

    val customPresets: StateFlow<List<PresetDefinition>> = photoRepository.customPresets.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList(),
    )

    val libraryState: StateFlow<LibraryUiState> = combine(
        combine(photoRepository.photos, _isLibraryLoaded) { photos, loaded -> photos to loaded },
        _filter,
        _isImporting,
        _copiedRecipe,
        _thumbnails,
    ) { (photos, loaded), filter, importing, copied, thumbs ->
        val filtered = when (filter) {
            LibraryFilter.ALL -> photos
            LibraryFilter.RAW -> photos.filter { it.isRaw }
            LibraryFilter.EDITED -> photos.filter { it.recipe.hasEdits }
            LibraryFilter.STARRED -> photos.filter { it.isStarred }
        }
        LibraryUiState(
            photos = photos,
            filteredPhotos = filtered,
            filter = filter,
            isImporting = importing,
            isLoaded = loaded,
            copiedRecipe = copied,
            thumbnails = thumbs,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = LibraryUiState(),
    )

    private data class RenderRequest(
        val interactive: Boolean,
        val forceClipping: Boolean? = null,
    )

    private val renderRequests = MutableSharedFlow<RenderRequest>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private var settleJob: Job? = null
    private var saveJob: Job? = null
    private var segmentJob: Job? = null
    private var proxyBitmap: Bitmap? = null
    private var activeEditorSession: Int = 0
    private val thumbnailHashes = mutableMapOf<String, Int>()
    private val rawThumbnailCache = mutableMapOf<String, Bitmap>()

    init {
        startRenderWorker()
        viewModelScope.launch {
            photoRepository.purgeLegacySamplePhotos()
            photoRepository.photos.collect { photos ->
                _isLibraryLoaded.value = true
                generateThumbnailsFor(photos)
            }
        }
    }

    private fun pickNextSplashGreeting(context: Context): String {
        val greetings = SplashGreetings.all
        val prefs = context.getSharedPreferences("aperture_splash", Context.MODE_PRIVATE)
        val lastIdx = prefs.getInt("last_greeting_index", -1)
        val candidates = greetings.indices.filter { it != lastIdx }
        val nextIdx = if (candidates.isNotEmpty()) candidates[Random.nextInt(candidates.size)] else 0
        prefs.edit().putInt("last_greeting_index", nextIdx).apply()
        return greetings[nextIdx]
    }

    private fun startRenderWorker() {
        viewModelScope.launch {
            renderRequests.collect { request ->
                val session = activeEditorSession
                val state = _editorState.value
                val base = state.baseBitmap ?: return@collect
                val source = if (request.interactive) (proxyBitmap ?: base) else base
                val showOverlay = state.activeTab == EditorTab.MASK && state.showMaskOverlay
                val showClip = request.forceClipping ?: preferences.value.showClipping
                val applyGeo = state.activeTab != EditorTab.OPTICS

                if (!request.interactive) {
                    _editorState.update { it.copy(isRendering = true) }
                }
                val result = withContext(Dispatchers.Default) {
                    ImageProcessor.render(
                        source = source,
                        recipe = state.recipe,
                        applyCropGeometry = applyGeo,
                        activeMaskIdForOverlay = state.activeMaskId,
                        showMaskOverlay = showOverlay,
                        showClippingOverlay = showClip,
                        fastInteractive = request.interactive,
                    )
                }
                if (activeEditorSession != session) return@collect
                _editorState.update {
                    it.copy(
                        renderedBitmap = result.bitmap,
                        histogram = result.histogram,
                        isRendering = false,
                    )
                }
                if (request.interactive) {
                    settleJob?.cancel()
                    settleJob = viewModelScope.launch {
                        delay(140L)
                        if (activeEditorSession == session) {
                            renderRequests.tryEmit(RenderRequest(interactive = false))
                        }
                    }
                }
            }
        }
    }

    private fun generateThumbnailsFor(photos: List<PhotoItem>) {
        viewModelScope.launch(Dispatchers.Default) {
            val ctx = getApplication<Application>()
            val validIds = photos.mapTo(HashSet(photos.size)) { it.id }
            rawThumbnailCache.keys.retainAll(validIds)
            thumbnailHashes.keys.retainAll(validIds)

            val updates = mutableMapOf<String, Bitmap>()
            for (photo in photos) {
                val hash = photo.recipe.hashCode()
                if (thumbnailHashes[photo.id] == hash && _thumbnails.value.containsKey(photo.id)) {
                    continue
                }
                val baseThumb = rawThumbnailCache[photo.id] ?: RawDecoder.loadBitmap(ctx, photo, 480)?.also {
                    rawThumbnailCache[photo.id] = it
                } ?: continue

                val rendered = if (photo.recipe.hasEdits) {
                    ImageProcessor.render(
                        source = baseThumb,
                        recipe = photo.recipe,
                        applyCropGeometry = true,
                        fastInteractive = true,
                    ).bitmap
                } else {
                    baseThumb.copy(Bitmap.Config.ARGB_8888, false)
                }
                thumbnailHashes[photo.id] = hash
                updates[photo.id] = rendered
            }
            _thumbnails.update { old ->
                val pruned = old.filterKeys { it in validIds }
                if (updates.isNotEmpty()) pruned + updates else pruned
            }
        }
    }

    fun setFilter(filter: LibraryFilter) {
        _filter.value = filter
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefsRepository.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setDynamicColor(enabled) }
    }

    fun toggleHistogram() {
        viewModelScope.launch { prefsRepository.setShowHistogram(!preferences.value.showHistogram) }
    }

    fun toggleClipping() {
        viewModelScope.launch {
            val next = !preferences.value.showClipping
            prefsRepository.setShowClipping(next)
            triggerRender(interactive = false, forceClipping = next)
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun checkForUpdates(rawSource: String) {
        val trimmed = rawSource.trim()
        viewModelScope.launch {
            if (trimmed.isNotEmpty()) {
                prefsRepository.setUpdateSource(trimmed)
            }
            if (trimmed.isEmpty()) {
                _updateCheckResult.value = UpdateCheckResult.Error(
                    "Enter a GitHub repo (owner/repo) or an https:// release JSON URL first.",
                )
                return@launch
            }
            _updateCheckResult.value = UpdateCheckResult.Checking
            val result = UpdateChecker.checkForUpdate(trimmed)
            _updateCheckResult.value = result
            when (result) {
                is UpdateCheckResult.UpToDate -> {
                    prefsRepository.setLastUpdateCheckMillis(result.checkedAtMillis)
                    _statusMessage.value = "You're up to date (v${result.currentVersion})"
                }
                is UpdateCheckResult.UpdateAvailable -> {
                    prefsRepository.setLastUpdateCheckMillis(result.checkedAtMillis)
                    _statusMessage.value = "Update available: v${result.latestVersion}"
                }
                else -> Unit
            }
        }
    }

    fun resetUpdateCheckResult() {
        _updateCheckResult.value = UpdateCheckResult.Idle
    }

    fun importPhoto(uri: Uri, openImmediately: Boolean = true) {
        viewModelScope.launch {
            _isImporting.value = true
            val imported = RawDecoder.importUriToLibrary(getApplication(), uri)
            _isImporting.value = false
            if (imported != null) {
                photoRepository.savePhoto(imported)
                val label = if (imported.isRaw) "RAW imported (${imported.formatLabel})" else "Photo imported"
                _statusMessage.value = label
                if (openImmediately) {
                    openEditor(imported)
                }
            } else {
                _statusMessage.value = "Could not decode selected file."
            }
        }
    }

    fun toggleStarred(photo: PhotoItem) {
        viewModelScope.launch {
            photoRepository.toggleStarred(photo.id, !photo.isStarred)
            if (_editorState.value.photo?.id == photo.id) {
                _editorState.update { it.copy(photo = photo.copy(isStarred = !photo.isStarred)) }
            }
        }
    }

    fun deletePhoto(photo: PhotoItem) {
        viewModelScope.launch {
            photoRepository.deletePhoto(photo.id)
            rawThumbnailCache.remove(photo.id)
            thumbnailHashes.remove(photo.id)
            _thumbnails.update { it - photo.id }
            if (_editorState.value.photo?.id == photo.id) {
                closeEditor()
            }
            _statusMessage.value = "Removed \"${photo.title}\""
        }
    }

    fun copyEdits(recipe: EditRecipe) {
        _copiedRecipe.value = recipe
        _statusMessage.value = "Edits copied"
    }

    fun pasteEditsTo(photo: PhotoItem) {
        val copied = _copiedRecipe.value ?: return
        viewModelScope.launch {
            val merged = copied.copy(
                cropLeft = photo.recipe.cropLeft,
                cropTop = photo.recipe.cropTop,
                cropRight = photo.recipe.cropRight,
                cropBottom = photo.recipe.cropBottom,
                rotationDegrees = photo.recipe.rotationDegrees,
                straightenAngle = photo.recipe.straightenAngle,
            )
            photoRepository.saveRecipe(photo.id, merged)
            if (_editorState.value.photo?.id == photo.id) {
                updateRecipe(merged, historyLabel = "Pasted edits", commitToHistory = true)
            }
            _statusMessage.value = "Edits pasted to ${photo.title}"
        }
    }

    fun openEditor(photo: PhotoItem) {
        val session = ++activeEditorSession
        settleJob?.cancel()
        proxyBitmap = null
        _editorState.value = EditorUiState(
            photo = photo,
            recipe = photo.recipe,
            isLoading = true,
            activeTab = EditorTab.LIGHT,
            history = listOf(EditHistoryEntry("Original / Opened", photo.recipe)),
            historyIndex = 0,
        )
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val base = RawDecoder.loadBitmap(ctx, photo, maxLongEdge = 1080)
            if (activeEditorSession != session) return@launch
            if (base == null) {
                _editorState.update {
                    it.copy(isLoading = false, errorMessage = "Unable to decode this image.")
                }
                return@launch
            }
            // Build a fast 540px proxy off the main thread for silky real-time scrubbing
            val proxy = withContext(Dispatchers.Default) {
                val longEdge = max(base.width, base.height)
                if (longEdge > 540) {
                    val scale = 540f / longEdge
                    Bitmap.createScaledBitmap(
                        base,
                        (base.width * scale).roundToInt().coerceAtLeast(1),
                        (base.height * scale).roundToInt().coerceAtLeast(1),
                        true,
                    )
                } else base
            }
            if (activeEditorSession != session) return@launch
            proxyBitmap = proxy

            val updatedPhoto = if (photo.width == 0 || photo.height == 0) {
                val (rw, rh) = if (photo.sourceType == com.example.data.model.PhotoSourceType.SAMPLE) {
                    RawDecoder.resolveSampleDimensions(ctx, photo)
                } else base.width to base.height
                photo.copy(
                    width = rw,
                    height = rh,
                    exif = photo.exif.copy(width = rw, height = rh),
                )
            } else photo

            _editorState.update {
                it.copy(
                    photo = updatedPhoto,
                    baseBitmap = base,
                    isLoading = false,
                    errorMessage = null,
                )
            }
            triggerRender(interactive = false)
        }
    }

    fun closeEditor() {
        activeEditorSession++
        settleJob?.cancel()
        saveJob?.cancel()
        segmentJob?.cancel()
        proxyBitmap = null
        val current = _editorState.value
        val photo = current.photo
        if (photo != null) {
            viewModelScope.launch {
                photoRepository.saveRecipe(photo.id, current.recipe)
            }
        }
        _editorState.value = EditorUiState()
    }

    fun setEditorTab(tab: EditorTab) {
        _editorState.update { state ->
            val keepMaskOverlay = tab == EditorTab.MASK && state.showMaskOverlay
            val defaultMaskId = if (tab == EditorTab.MASK && state.activeMaskId == null) {
                state.recipe.masks.firstOrNull()?.id
            } else state.activeMaskId
            state.copy(
                activeTab = tab,
                showMaskOverlay = keepMaskOverlay,
                activeMaskId = defaultMaskId,
                wbEyedropperActive = if (tab != EditorTab.COLOR) false else state.wbEyedropperActive,
                colorRangePickerActive = if (tab != EditorTab.MASK) false else state.colorRangePickerActive,
            )
        }
        triggerRender(interactive = false)
    }

    fun updateRecipe(
        newRecipe: EditRecipe,
        historyLabel: String? = null,
        commitToHistory: Boolean = false,
    ) {
        _editorState.update { state ->
            val (nextHistory, nextIdx) = if (commitToHistory && historyLabel != null) {
                val base = state.history.take((state.historyIndex + 1).coerceAtLeast(0))
                val appended = (base + EditHistoryEntry(historyLabel, newRecipe)).takeLast(40)
                appended to appended.lastIndex
            } else {
                state.history to state.historyIndex
            }
            state.copy(
                recipe = newRecipe,
                history = nextHistory,
                historyIndex = nextIdx,
            )
        }
        triggerRender(interactive = !commitToHistory)
        scheduleSave()
    }

    fun commitHistorySnapshot(label: String) {
        _editorState.update { state ->
            val cur = state.history.getOrNull(state.historyIndex)?.recipe
            if (cur == state.recipe) return@update state
            val base = state.history.take((state.historyIndex + 1).coerceAtLeast(0))
            val appended = (base + EditHistoryEntry(label, state.recipe)).takeLast(40)
            state.copy(history = appended, historyIndex = appended.lastIndex)
        }
        triggerRender(interactive = false)
        scheduleSave()
    }

    fun undo() {
        val state = _editorState.value
        if (!state.canUndo) return
        val idx = state.historyIndex - 1
        val target = state.history[idx].recipe
        _editorState.update {
            it.copy(
                recipe = target,
                historyIndex = idx,
                activeMaskId = target.masks.firstOrNull { m -> m.id == it.activeMaskId }?.id
                    ?: target.masks.firstOrNull()?.id,
            )
        }
        triggerRender(interactive = false)
        scheduleSave()
    }

    fun redo() {
        val state = _editorState.value
        if (!state.canRedo) return
        val idx = state.historyIndex + 1
        val target = state.history[idx].recipe
        _editorState.update {
            it.copy(
                recipe = target,
                historyIndex = idx,
                activeMaskId = target.masks.firstOrNull { m -> m.id == it.activeMaskId }?.id
                    ?: target.masks.firstOrNull()?.id,
            )
        }
        triggerRender(interactive = false)
        scheduleSave()
    }

    fun jumpToHistory(index: Int) {
        val state = _editorState.value
        if (index !in state.history.indices) return
        val target = state.history[index].recipe
        _editorState.update { it.copy(recipe = target, historyIndex = index) }
        triggerRender(interactive = false)
        scheduleSave()
    }

    fun applyAutoEnhance() {
        val state = _editorState.value
        val base = state.baseBitmap ?: return
        viewModelScope.launch(Dispatchers.Default) {
            val auto = ImageProcessor.computeAutoEnhance(base, state.recipe)
            withContext(Dispatchers.Main) {
                updateRecipe(auto, historyLabel = "Auto Enhance", commitToHistory = true)
                _statusMessage.value = "Auto enhanced"
            }
        }
    }

    fun resetAllEdits() {
        updateRecipe(EditRecipe(), historyLabel = "Reset All", commitToHistory = true)
        _editorState.update { it.copy(activeMaskId = null, showMaskOverlay = false) }
        _statusMessage.value = "All edits reset"
    }

    fun setHoldOriginal(holding: Boolean) {
        _editorState.update { it.copy(showOriginalHold = holding) }
    }

    fun toggleSplitCompare() {
        _editorState.update { it.copy(splitCompareActive = !it.splitCompareActive) }
    }

    fun toggleWbEyedropper() {
        _editorState.update { it.copy(wbEyedropperActive = !it.wbEyedropperActive) }
    }

    fun sampleWhiteBalanceAt(nx: Float, ny: Float) {
        val base = _editorState.value.baseBitmap ?: return
        val (temp, tint) = ImageProcessor.sampleWhiteBalance(base, nx, ny)
        _editorState.update { it.copy(wbEyedropperActive = false) }
        updateRecipe(
            _editorState.value.recipe.copy(temperature = temp, tint = tint),
            historyLabel = "WB Eyedropper",
            commitToHistory = true,
        )
        _statusMessage.value = "White balance sampled"
    }

    // ---- Masking ----
    fun addMask(type: MaskType) {
        val currentMasks = _editorState.value.recipe.masks
        val index = currentMasks.count { it.type == type } + 1
        val mask = MaskLayer(
            id = UUID.randomUUID().toString(),
            name = "${type.label} $index",
            type = type,
        )
        val next = _editorState.value.recipe.copy(masks = currentMasks + mask)
        _editorState.update {
            it.copy(
                activeMaskId = mask.id,
                showMaskOverlay = true,
            )
        }
        updateRecipe(next, historyLabel = "Added ${mask.name}", commitToHistory = true)
    }

    fun selectMask(maskId: String?) {
        _editorState.update { it.copy(activeMaskId = maskId) }
        triggerRender(interactive = false)
    }

    fun toggleMaskOverlay() {
        _editorState.update { it.copy(showMaskOverlay = !it.showMaskOverlay) }
        triggerRender(interactive = false)
    }

    fun updateMask(maskId: String, commit: Boolean = false, label: String? = null, transform: (MaskLayer) -> MaskLayer) {
        val current = _editorState.value.recipe
        val updated = current.masks.map { if (it.id == maskId) transform(it) else it }
        updateRecipe(current.copy(masks = updated), historyLabel = label, commitToHistory = commit)
    }

    fun deleteMask(maskId: String) {
        val current = _editorState.value.recipe
        val target = current.masks.firstOrNull { it.id == maskId }
        val targetName = target?.name ?: "Mask"
        target?.subjectMaskPath?.let { path ->
            ImageProcessor.invalidateSubjectMaskCache(path)
            SmartSubjectSegmenter.deleteMaskFile(path)
        }
        val remaining = current.masks.filterNot { it.id == maskId }
        _editorState.update { it.copy(activeMaskId = remaining.firstOrNull()?.id) }
        updateRecipe(current.copy(masks = remaining), historyLabel = "Deleted $targetName", commitToHistory = true)
    }

    fun duplicateMask(maskId: String) {
        val current = _editorState.value.recipe
        val src = current.masks.firstOrNull { it.id == maskId } ?: return
        val copy = src.copy(id = UUID.randomUUID().toString(), name = "${src.name} Copy")
        _editorState.update { it.copy(activeMaskId = copy.id) }
        updateRecipe(current.copy(masks = current.masks + copy), historyLabel = "Duplicated ${src.name}", commitToHistory = true)
    }

    fun setBrushParams(radius: Float? = null, feather: Float? = null, flow: Float? = null, isEraser: Boolean? = null) {
        _editorState.update {
            it.copy(
                brushRadius = radius ?: it.brushRadius,
                brushFeather = feather ?: it.brushFeather,
                brushFlow = flow ?: it.brushFlow,
                brushIsEraser = isEraser ?: it.brushIsEraser,
            )
        }
    }

    fun appendBrushStroke(points: List<BrushPoint>) {
        val state = _editorState.value
        val maskId = state.activeMaskId ?: return
        if (points.isEmpty()) return
        val stroke = BrushStroke(
            points = points,
            radius = state.brushRadius,
            feather = state.brushFeather,
            flow = state.brushFlow,
            isEraser = state.brushIsEraser,
        )
        updateMask(maskId, commit = true, label = if (state.brushIsEraser) "Erased mask" else "Painted mask") {
            it.copy(strokes = it.strokes + stroke)
        }
    }

    fun setSubjectCircle(points: List<BrushPoint>) {
        val state = _editorState.value
        val maskId = state.activeMaskId ?: return
        val base = state.baseBitmap ?: return
        if (points.size < 3) return

        val session = activeEditorSession
        val previousMaskPath = state.recipe.masks.firstOrNull { it.id == maskId }?.subjectMaskPath
        _editorState.update { it.copy(showMaskOverlay = true, isSegmentingSubject = true) }
        // Immediately show the user's raw lasso while smart edge snapping runs
        updateMask(maskId, commit = false, label = null) {
            it.copy(subjectPolygon = points)
        }

        segmentJob?.cancel()
        segmentJob = viewModelScope.launch {
            try {
                val result = SmartSubjectSegmenter.segmentCircledSubject(
                    context = getApplication(),
                    source = base,
                    lassoPoints = points,
                    maskId = maskId,
                )
                if (activeEditorSession != session) return@launch

                if (previousMaskPath != null && previousMaskPath != result.maskFilePath) {
                    ImageProcessor.invalidateSubjectMaskCache(previousMaskPath)
                    SmartSubjectSegmenter.deleteMaskFile(previousMaskPath)
                }
                result.maskFilePath?.let { ImageProcessor.invalidateSubjectMaskCache(it) }

                val label = result.label
                updateMask(
                    maskId = maskId,
                    commit = true,
                    label = "Circled ${label ?: "subject"}",
                ) { layer ->
                    val defaultNamePattern = Regex("^Subject \\d+$")
                    val nextName = if (label != null && defaultNamePattern.matches(layer.name)) {
                        label
                    } else {
                        layer.name
                    }
                    layer.copy(
                        name = nextName,
                        subjectPolygon = result.contour,
                        subjectMaskPath = result.maskFilePath,
                        subjectLabel = label,
                    )
                }
                _statusMessage.value = if (label != null) {
                    "Snapped to $label"
                } else {
                    "Snapped to subject edges"
                }
            } catch (_: Exception) {
                if (activeEditorSession == session) {
                    commitHistorySnapshot("Circled subject mask")
                    _statusMessage.value = "Using drawn circle"
                }
            } finally {
                if (activeEditorSession == session) {
                    _editorState.update { it.copy(isSegmentingSubject = false) }
                }
            }
        }
    }

    fun clearSubjectCircle(maskId: String) {
        segmentJob?.cancel()
        val oldPath = _editorState.value.recipe.masks.firstOrNull { it.id == maskId }?.subjectMaskPath
        if (oldPath != null) {
            ImageProcessor.invalidateSubjectMaskCache(oldPath)
            SmartSubjectSegmenter.deleteMaskFile(oldPath)
        }
        _editorState.update { it.copy(isSegmentingSubject = false) }
        updateMask(maskId, commit = true, label = "Cleared subject circle") {
            it.copy(
                subjectPolygon = emptyList(),
                subjectMaskPath = null,
                subjectLabel = null,
            )
        }
    }

    fun toggleColorRangePicker() {
        _editorState.update { it.copy(colorRangePickerActive = !it.colorRangePickerActive) }
    }

    fun pickColorRangeHueAt(nx: Float, ny: Float) {
        val state = _editorState.value
        val base = state.baseBitmap ?: return
        val maskId = state.activeMaskId ?: return
        val hue = ImageProcessor.sampleHue(base, nx, ny)
        _editorState.update { it.copy(colorRangePickerActive = false, showMaskOverlay = true) }
        updateMask(maskId, commit = true, label = "Picked color range") {
            it.copy(targetHue = hue)
        }
    }

    // ---- Presets ----
    fun saveCustomPreset(name: String, category: String = "Custom") {
        val trimmed = name.trim().ifBlank { return }
        viewModelScope.launch {
            val preset = PresetDefinition(
                id = "custom_${UUID.randomUUID().toString().take(8)}",
                name = trimmed,
                category = category,
                isCustom = true,
                recipe = _editorState.value.recipe.copy(
                    cropLeft = 0f,
                    cropTop = 0f,
                    cropRight = 1f,
                    cropBottom = 1f,
                    rotationDegrees = 0,
                    straightenAngle = 0f,
                    masks = emptyList(),
                ),
            )
            photoRepository.saveCustomPreset(preset)
            _statusMessage.value = "Preset \"$trimmed\" saved"
        }
    }

    fun applyPreset(preset: PresetDefinition) {
        val cur = _editorState.value.recipe
        val applied = preset.recipe.copy(
            cropLeft = cur.cropLeft,
            cropTop = cur.cropTop,
            cropRight = cur.cropRight,
            cropBottom = cur.cropBottom,
            rotationDegrees = cur.rotationDegrees,
            straightenAngle = cur.straightenAngle,
            flipHorizontal = cur.flipHorizontal,
            flipVertical = cur.flipVertical,
            aspectRatio = cur.aspectRatio,
            perspectiveH = cur.perspectiveH,
            perspectiveV = cur.perspectiveV,
            masks = cur.masks,
        )
        updateRecipe(applied, historyLabel = "Preset: ${preset.name}", commitToHistory = true)
    }

    fun deleteCustomPreset(id: String) {
        viewModelScope.launch {
            photoRepository.deleteCustomPreset(id)
            _statusMessage.value = "Preset deleted"
        }
    }

    // ---- Export & Share ----
    fun exportToGallery(format: ExportFormat, resolution: ExportResolution, quality: Int) {
        val state = _editorState.value
        val photo = state.photo ?: return
        viewModelScope.launch {
            _editorState.update { it.copy(isExporting = true) }
            val result = ExportManager.saveToGallery(
                context = getApplication(),
                photo = photo,
                recipe = state.recipe,
                format = format,
                resolution = resolution,
                quality = quality,
            )
            _editorState.update { it.copy(isExporting = false) }
            result.onSuccess {
                _statusMessage.value = "Saved to Pictures/Aperture RAW (${format.label})"
            }.onFailure { err ->
                _statusMessage.value = "Export failed: ${err.localizedMessage ?: "Unknown error"}"
            }
        }
    }

    fun sharePhoto(
        format: ExportFormat,
        resolution: ExportResolution,
        quality: Int,
        onIntentReady: (Intent) -> Unit,
    ) {
        val state = _editorState.value
        val photo = state.photo ?: return
        viewModelScope.launch {
            _editorState.update { it.copy(isExporting = true) }
            val result = ExportManager.shareRendered(
                context = getApplication(),
                photo = photo,
                recipe = state.recipe,
                format = format,
                resolution = resolution,
                quality = quality,
            )
            _editorState.update { it.copy(isExporting = false) }
            result.onSuccess(onIntentReady)
                .onFailure { err ->
                    _statusMessage.value = "Share failed: ${err.localizedMessage ?: "Unknown error"}"
                }
        }
    }

    private fun triggerRender(interactive: Boolean = false, forceClipping: Boolean? = null) {
        if (!interactive) {
            settleJob?.cancel()
        }
        renderRequests.tryEmit(RenderRequest(interactive = interactive, forceClipping = forceClipping))
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(350L)
            val state = _editorState.value
            val photo = state.photo ?: return@launch
            photoRepository.saveRecipe(photo.id, state.recipe)
        }
    }
}
