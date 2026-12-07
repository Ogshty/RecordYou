package com.expressive.voicerecorder

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.expressive.voicerecorder.audio.RecordQuickTileService
import com.expressive.voicerecorder.ui.screens.AiSettingsSheet
import com.expressive.voicerecorder.ui.screens.DetailScreen
import com.expressive.voicerecorder.ui.screens.LibraryScreen
import com.expressive.voicerecorder.ui.screens.RecordingStudioScreen
import com.expressive.voicerecorder.ui.theme.ExpressiveVoiceRecorderTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val sharedViewModel: RecorderViewModel by viewModels()

    private var pendingQuickRecord = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingAudioIntent(intent)
        setContent {
            ExpressiveVoiceRecorderTheme {
                ExpressiveRecorderRoot(
                    vm = sharedViewModel,
                    consumeQuickRecord = {
                        val flag = pendingQuickRecord
                        pendingQuickRecord = false
                        flag
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingAudioIntent(intent)
    }

    @Suppress("DEPRECATION")
    private fun handleIncomingAudioIntent(intent: Intent?) {
        if (intent?.action == RecordQuickTileService.ACTION_QUICK_RECORD) {
            pendingQuickRecord = true
            intent.action = null
            return
        }
        if (intent?.action != Intent.ACTION_SEND) return
        val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        if (uri != null) {
            sharedViewModel.importAudioUri(uri)
            intent.action = null
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ExpressiveRecorderRoot(
    vm: RecorderViewModel,
    consumeQuickRecord: () -> Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val screen by vm.currentScreen.collectAsState()
    val recordings by vm.filteredRecordings.collectAsState()
    val availableTags by vm.availableTags.collectAsState()
    val selectedTag by vm.selectedTag.collectAsState()
    val allRecordings by vm.allRecordings.collectAsState()
    val searchQuery by vm.searchQuery.collectAsState()
    val selectedFilter by vm.selectedFilter.collectAsState()
    val recorderState by vm.recorderState.collectAsState()
    val playerState by vm.playerState.collectAsState()
    val aiSettings by vm.aiSettings.collectAsState()
    val aiDiagnostics by vm.aiDiagnostics.collectAsState()
    val qaState by vm.qaState.collectAsState()
    val showSettingsSheet by vm.showSettingsSheet.collectAsState()
    val snackbarMessage by vm.snackbarMessage.collectAsState()

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        vm.clearSnackbar()
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        vm.startNewRecording()
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                vm.startNewRecording()
            }
        } else {
            scope.launch {
                snackbarHostState.showSnackbar("Нужен доступ к микрофону для записи голоса")
            }
        }
    }

    val importAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            vm.importAudioUri(uri)
        }
    }

    val requestStartRecording = {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                vm.startNewRecording()
            }
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val effectsSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()

    LaunchedEffect(Unit) {
        if (consumeQuickRecord() && !recorderState.isRecording) {
            requestStartRecording()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = screen,
            transitionSpec = {
                (fadeIn(effectsSpec) + scaleIn(initialScale = 0.96f, animationSpec = spatialSpec))
                    .togetherWith(
                        fadeOut(effectsSpec) + scaleOut(targetScale = 0.98f, animationSpec = spatialSpec)
                    )
            },
            label = "screenTransition"
        ) { current ->
            when (current) {
                is AppScreen.Library -> {
                    LibraryScreen(
                        recordings = recordings,
                        availableTags = availableTags,
                        selectedTag = selectedTag,
                        searchQuery = searchQuery,
                        selectedFilter = selectedFilter,
                        playerState = playerState,
                        aiSettings = aiSettings,
                        onSearchChange = vm::setSearchQuery,
                        onFilterChange = vm::setFilter,
                        onSelectTag = vm::setSelectedTag,
                        onStartRecording = requestStartRecording,
                        onImportAudio = { importAudioLauncher.launch(arrayOf("audio/*")) },
                        onOpenDetail = vm::openDetail,
                        onTogglePlay = vm::togglePlay,
                        onToggleFavorite = vm::toggleFavorite,
                        onOpenSettings = vm::openSettingsSheet
                    )
                }

                is AppScreen.Studio -> {
                    RecordingStudioScreen(
                        state = recorderState,
                        onTogglePauseResume = vm::toggleStudioPauseResume,
                        onAddBookmark = vm::addStudioBookmark,
                        onFinish = vm::finishAndSaveRecording,
                        onCancel = vm::cancelStudioRecording
                    )
                }

                is AppScreen.Detail -> {
                    val item = allRecordings.find { it.id == current.recordingId }
                    if (item == null) {
                        LaunchedEffect(current.recordingId) {
                            vm.navigateBackToLibrary()
                        }
                    } else {
                        DetailScreen(
                            recording = item,
                            playerState = playerState,
                            aiSettings = aiSettings,
                            qaState = qaState,
                            initialHighlightQuery = searchQuery,
                            onBack = vm::navigateBackToLibrary,
                            onTogglePlay = { vm.togglePlay(item) },
                            onToggleSkipSilence = vm::toggleSkipSilence,
                            onSeekTo = vm::seekTo,
                            onSeekBy = vm::seekBy,
                            onSpeedChange = vm::setPlaybackSpeed,
                            onToggleFavorite = { vm.toggleFavorite(item.id) },
                            onAddBookmark = { vm.addBookmarkAtCurrentPosition(item.id) },
                            onRename = { newTitle -> vm.renameRecording(item.id, newTitle) },
                            onTrim = { startMs, endMs -> vm.trimRecording(item.id, startMs, endMs) },
                            onDelete = { vm.deleteRecording(item.id) },
                            onUpdateSegment = { segId, spk, txt, renameAll ->
                                vm.updateSegment(item.id, segId, spk, txt, renameAll)
                            },
                            onToggleActionItem = { idx -> vm.toggleActionItem(item.id, idx) },
                            onTranscribe = { override -> vm.transcribeRecording(item.id, override) },
                            onAskQuestion = { q -> vm.askQuestionAboutRecording(item.id, q) },
                            onBuildExportMarkdown = { clean -> vm.buildExportMarkdown(item, clean) },
                            onBuildExportSrt = { clean -> vm.buildExportSrt(item, clean) },
                            onOpenAiSettings = vm::openSettingsSheet
                        )
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        )
    }

    if (showSettingsSheet) {
        AiSettingsSheet(
            currentSettings = aiSettings,
            diagnostics = aiDiagnostics,
            onDismiss = vm::closeSettingsSheet,
            onSave = vm::saveAiSettings,
            onClearStatus = vm::clearDiagnosticsMessage,
            onTestGemini = vm::testGeminiConnection,
            onTestDeepSeek = vm::testDeepSeekConnection
        )
    }
}
