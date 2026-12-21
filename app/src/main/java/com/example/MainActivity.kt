package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.engine.RawDecoder
import com.example.ui.ApertureViewModel
import com.example.ui.components.StudioSplashScreen
import com.example.ui.screens.EditorScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.theme.ApertureRawTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private val viewModel: ApertureViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { uri -> viewModel.importPhoto(uri, openImmediately = true) }
        }

        setContent {
            val preferences by viewModel.preferences.collectAsStateWithLifecycle()
            val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
            val editorState by viewModel.editorState.collectAsStateWithLifecycle()
            val customPresets by viewModel.customPresets.collectAsStateWithLifecycle()
            val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
            val updateCheckResult by viewModel.updateCheckResult.collectAsStateWithLifecycle()
            val splashGreeting by viewModel.splashGreeting.collectAsStateWithLifecycle()

            var minSplashDone by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                delay(1150L)
                minSplashDone = true
            }
            val showSplash = !minSplashDone || !libraryState.isLoaded

            val snackbarHostState = remember { SnackbarHostState() }

            // Zero-permission Android Photo Picker for standard images
            val galleryPicker = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.PickVisualMedia(),
            ) { uri ->
                if (uri != null) {
                    viewModel.importPhoto(uri, openImmediately = true)
                }
            }

            // Storage Access Framework document picker for RAW / DNG camera files
            val rawDocumentPicker = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument(),
            ) { uri ->
                if (uri != null) {
                    viewModel.importPhoto(uri, openImmediately = true)
                }
            }

            LaunchedEffect(statusMessage) {
                val msg = statusMessage ?: return@LaunchedEffect
                snackbarHostState.showSnackbar(msg)
                viewModel.clearStatusMessage()
            }

            ApertureRawTheme(
                themeMode = preferences.themeMode,
                dynamicColor = preferences.dynamicColor,
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Crossfade(
                        targetState = editorState.photo != null,
                        animationSpec = tween(220),
                        label = "screen_crossfade",
                    ) { inEditor ->
                        if (inEditor) {
                            EditorScreen(
                                state = editorState,
                                preferences = preferences,
                                customPresets = customPresets,
                                viewModel = viewModel,
                            )
                        } else {
                            LibraryScreen(
                                uiState = libraryState,
                                preferences = preferences,
                                onFilterSelected = { viewModel.setFilter(it) },
                                onOpenPhoto = { viewModel.openEditor(it) },
                                onPickGalleryPhoto = {
                                    galleryPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                },
                                onPickRawFile = {
                                    rawDocumentPicker.launch(RawDecoder.supportedRawMimeTypes)
                                },
                                onToggleStar = { viewModel.toggleStarred(it) },
                                onDeletePhoto = { viewModel.deletePhoto(it) },
                                onCopyEdits = { viewModel.copyEdits(it.recipe) },
                                onPasteEdits = { viewModel.pasteEditsTo(it) },
                                onThemeModeChange = { viewModel.setThemeMode(it) },
                                onDynamicColorChange = { viewModel.setDynamicColor(it) },
                                updateCheckResult = updateCheckResult,
                                onCheckForUpdates = { viewModel.checkForUpdates(it) },
                                onResetUpdateCheck = { viewModel.resetUpdateCheckResult() },
                            )
                        }
                    }

                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = if (editorState.photo != null) 72.dp else 16.dp),
                    )

                    AnimatedVisibility(
                        visible = showSplash,
                        exit = fadeOut(animationSpec = tween(420)),
                    ) {
                        StudioSplashScreen(greeting = splashGreeting)
                    }
                }
            }
        }
    }
}
