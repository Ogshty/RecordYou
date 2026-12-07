package com.expressive.voicerecorder

import android.app.Application
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expressive.voicerecorder.ai.AiTranscriptionClient
import com.expressive.voicerecorder.ai.DeepSeekTranscriptionClient
import com.expressive.voicerecorder.ai.DemoTranscriptionClient
import com.expressive.voicerecorder.ai.GeminiModelInfo
import com.expressive.voicerecorder.ai.GeminiNanoAvailability
import com.expressive.voicerecorder.ai.GeminiNanoRefiner
import com.expressive.voicerecorder.ai.GeminiTranscriptionClient
import com.expressive.voicerecorder.ai.LocalServerTranscriptionClient
import com.expressive.voicerecorder.ai.NanoDownloadProgress
import com.expressive.voicerecorder.ai.OnDeviceTranscriptionClient
import com.expressive.voicerecorder.ai.OpenAiTranscriptionClient
import com.expressive.voicerecorder.audio.AudioPlayerController
import com.expressive.voicerecorder.audio.AudioRecorderController
import com.expressive.voicerecorder.audio.PlayerState
import com.expressive.voicerecorder.audio.RecorderState
import com.expressive.voicerecorder.data.AiSettingsRepository
import com.expressive.voicerecorder.data.RecordingRepository
import com.expressive.voicerecorder.data.TranscriptExporter
import com.expressive.voicerecorder.model.AiProviderType
import com.expressive.voicerecorder.model.AiSettings
import com.expressive.voicerecorder.model.RecordingItem
import com.expressive.voicerecorder.model.RecordingStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface AppScreen {
    data object Library : AppScreen
    data object Studio : AppScreen
    data class Detail(val recordingId: String) : AppScreen
}

enum class LibraryFilter(val label: String) {
    ALL("Все"),
    TRANSCRIBED("С текстом"),
    FAVORITES("Избранное"),
    BOOKMARKS("Метки")
}

data class AiDiagnosticsState(
    val isChecking: Boolean = false,
    val statusMessage: String? = null,
    val isSuccess: Boolean = false,
    val geminiModels: List<GeminiModelInfo> = emptyList(),
    val deepSeekModels: List<GeminiModelInfo> = emptyList(),
    val onDeviceSpeechAvailable: Boolean = false,
    val nanoAvailability: GeminiNanoAvailability = GeminiNanoAvailability.UNAVAILABLE,
    val isDownloadingNano: Boolean = false,
    val nanoDownloadInfo: String? = null
)

class RecorderViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = RecordingRepository(application)
    private val settingsRepository = AiSettingsRepository(application)
    private val recorderController = AudioRecorderController(application)
    private val playerController = AudioPlayerController()
    private val nanoRefiner = GeminiNanoRefiner()

    private val _currentScreen = MutableStateFlow<AppScreen>(AppScreen.Library)
    val currentScreen: StateFlow<AppScreen> = _currentScreen.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedFilter = MutableStateFlow(LibraryFilter.ALL)
    val selectedFilter: StateFlow<LibraryFilter> = _selectedFilter.asStateFlow()

    private val _showSettingsSheet = MutableStateFlow(false)
    val showSettingsSheet: StateFlow<Boolean> = _showSettingsSheet.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _aiDiagnostics = MutableStateFlow(AiDiagnosticsState())
    val aiDiagnostics: StateFlow<AiDiagnosticsState> = _aiDiagnostics.asStateFlow()

    val recorderState: StateFlow<RecorderState> = recorderController.state
    val playerState: StateFlow<PlayerState> = playerController.state
    val aiSettings: StateFlow<AiSettings> = settingsRepository.settings
    val allRecordings: StateFlow<List<RecordingItem>> = repository.recordings

    val filteredRecordings: StateFlow<List<RecordingItem>> = combine(
        repository.recordings,
        _searchQuery,
        _selectedFilter
    ) { items, query, filter ->
        val q = query.trim().lowercase()
        items.filter { item ->
            val matchesFilter = when (filter) {
                LibraryFilter.ALL -> true
                LibraryFilter.TRANSCRIBED -> item.status == RecordingStatus.READY && item.segments.isNotEmpty()
                LibraryFilter.FAVORITES -> item.isFavorite
                LibraryFilter.BOOKMARKS -> item.bookmarks.isNotEmpty()
            }
            val matchesQuery = q.isEmpty() ||
                item.title.lowercase().contains(q) ||
                item.aiSummary?.summary?.lowercase()?.contains(q) == true ||
                item.aiSummary?.tags?.any { it.lowercase().contains(q) } == true ||
                item.segments.any {
                    it.cleanText.lowercase().contains(q) || it.rawText.lowercase().contains(q)
                }
            matchesFilter && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch {
            repository.loadInitial()
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setFilter(filter: LibraryFilter) {
        _selectedFilter.value = filter
    }

    fun openSettingsSheet() {
        _showSettingsSheet.value = true
        refreshOnDeviceDiagnostics()
        val current = settingsRepository.settings.value
        if (current.provider == AiProviderType.GEMINI &&
            current.apiKey.isNotBlank() &&
            _aiDiagnostics.value.geminiModels.isEmpty()
        ) {
            fetchGeminiModels(current, silent = true)
        } else if (current.provider == AiProviderType.DEEPSEEK &&
            current.deepSeekApiKey.isNotBlank() &&
            _aiDiagnostics.value.deepSeekModels.isEmpty()
        ) {
            fetchDeepSeekModels(current, silent = true)
        }
    }

    fun closeSettingsSheet() {
        _showSettingsSheet.value = false
    }

    fun saveAiSettings(settings: AiSettings) {
        settingsRepository.save(settings)
        _showSettingsSheet.value = false
        _snackbarMessage.value = "Настройки ИИ (${settings.provider.shortTitle}) сохранены"
    }

    fun clearDiagnosticsMessage() {
        _aiDiagnostics.update { it.copy(statusMessage = null) }
    }

    fun refreshOnDeviceDiagnostics() {
        viewModelScope.launch {
            val speechOk = runCatching {
                SpeechRecognizer.isOnDeviceRecognitionAvailable(getApplication())
            }.getOrDefault(false)
            val nanoStatus = nanoRefiner.checkAvailability()
            _aiDiagnostics.update {
                it.copy(
                    onDeviceSpeechAvailable = speechOk,
                    nanoAvailability = nanoStatus
                )
            }
        }
    }

    fun downloadGeminiNano() {
        if (_aiDiagnostics.value.isDownloadingNano) return
        viewModelScope.launch {
            _aiDiagnostics.update {
                it.copy(isDownloadingNano = true, nanoDownloadInfo = "Запуск загрузки Gemini Nano...")
            }
            nanoRefiner.downloadModel().collect { progress ->
                when (progress) {
                    is NanoDownloadProgress.Started -> {
                        _aiDiagnostics.update {
                            it.copy(isDownloadingNano = true, nanoDownloadInfo = "Скачивание модели AICore...")
                        }
                    }
                    is NanoDownloadProgress.Progress -> {
                        val mb = progress.bytesDownloaded / (1024.0 * 1024.0)
                        _aiDiagnostics.update {
                            it.copy(
                                isDownloadingNano = true,
                                nanoDownloadInfo = "Загружено %.1f МБ...".format(mb)
                            )
                        }
                    }
                    is NanoDownloadProgress.Completed -> {
                        _aiDiagnostics.update {
                            it.copy(
                                isDownloadingNano = false,
                                nanoAvailability = GeminiNanoAvailability.AVAILABLE,
                                nanoDownloadInfo = "Gemini Nano готова к работе!",
                                statusMessage = "Gemini Nano загружена на устройство",
                                isSuccess = true
                            )
                        }
                    }
                    is NanoDownloadProgress.Failed -> {
                        _aiDiagnostics.update {
                            it.copy(
                                isDownloadingNano = false,
                                nanoDownloadInfo = progress.reason,
                                statusMessage = progress.reason,
                                isSuccess = false
                            )
                        }
                    }
                }
            }
        }
    }

    fun testGeminiConnection(draft: AiSettings) {
        fetchGeminiModels(draft, silent = false)
    }

    fun testDeepSeekConnection(draft: AiSettings) {
        fetchDeepSeekModels(draft, silent = false)
    }

    private fun fetchDeepSeekModels(draft: AiSettings, silent: Boolean) {
        viewModelScope.launch {
            _aiDiagnostics.update {
                it.copy(
                    isChecking = true,
                    statusMessage = if (silent) it.statusMessage else null
                )
            }
            val result = DeepSeekTranscriptionClient(getApplication(), draft).fetchAvailableModels()
            _aiDiagnostics.update { prev ->
                result.fold(
                    onSuccess = { models ->
                        prev.copy(
                            isChecking = false,
                            deepSeekModels = models,
                            statusMessage = if (silent) prev.statusMessage else {
                                "DeepSeek ключ действителен · моделей: ${models.size}"
                            },
                            isSuccess = if (silent) prev.isSuccess else true
                        )
                    },
                    onFailure = { err ->
                        prev.copy(
                            isChecking = false,
                            statusMessage = if (silent) prev.statusMessage else {
                                err.localizedMessage ?: "Ошибка подключения к DeepSeek"
                            },
                            isSuccess = if (silent) prev.isSuccess else false
                        )
                    }
                )
            }
        }
    }

    private fun fetchGeminiModels(draft: AiSettings, silent: Boolean) {
        viewModelScope.launch {
            _aiDiagnostics.update {
                it.copy(
                    isChecking = true,
                    statusMessage = if (silent) it.statusMessage else null
                )
            }
            val result = GeminiTranscriptionClient(draft).fetchAvailableModels()
            _aiDiagnostics.update { prev ->
                result.fold(
                    onSuccess = { models ->
                        prev.copy(
                            isChecking = false,
                            geminiModels = models,
                            statusMessage = if (silent) prev.statusMessage else {
                                "Ключ действителен · загружено ${models.size} моделей"
                            },
                            isSuccess = if (silent) prev.isSuccess else true
                        )
                    },
                    onFailure = { err ->
                        prev.copy(
                            isChecking = false,
                            statusMessage = if (silent) prev.statusMessage else {
                                err.localizedMessage ?: "Ошибка подключения"
                            },
                            isSuccess = if (silent) prev.isSuccess else false
                        )
                    }
                )
            }
        }
    }

    fun testLocalServerConnection(draft: AiSettings) {
        viewModelScope.launch {
            _aiDiagnostics.update { it.copy(isChecking = true, statusMessage = null) }
            val result = LocalServerTranscriptionClient(draft).verifyConnection()
            _aiDiagnostics.update {
                it.copy(
                    isChecking = false,
                    statusMessage = result.getOrElse { err -> err.localizedMessage ?: "Сервер недоступен" },
                    isSuccess = result.isSuccess
                )
            }
        }
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun startNewRecording() {
        playerController.stopAndReset()
        val file = repository.allocateRecordingFile()
        val started = recorderController.startRecording(file)
        if (started) {
            _currentScreen.value = AppScreen.Studio
        } else {
            _snackbarMessage.value = recorderController.state.value.error ?: "Не удалось начать запись"
        }
    }

    fun toggleStudioPauseResume() {
        recorderController.togglePauseResume()
    }

    fun addStudioBookmark() {
        recorderController.addBookmark()
    }

    fun cancelStudioRecording() {
        recorderController.cancelRecording()
        _currentScreen.value = AppScreen.Library
    }

    fun finishAndSaveRecording(autoTranscribe: Boolean = false) {
        val finished = recorderController.finishRecording() ?: run {
            _currentScreen.value = AppScreen.Library
            return
        }
        val dateTitle = SimpleDateFormat("d MMM, HH:mm", Locale.forLanguageTag("ru")).format(Date())
        val item = RecordingItem(
            title = "Запись · $dateTitle",
            filePath = finished.filePath,
            durationMs = finished.durationMs,
            createdAtEpochMs = System.currentTimeMillis(),
            status = RecordingStatus.RAW,
            waveformPeaks = finished.peaks,
            bookmarks = finished.bookmarks
        )
        val shouldRunAi = autoTranscribe || settingsRepository.settings.value.autoTranscribeAfterRecord
        viewModelScope.launch {
            repository.addRecording(item)
            _currentScreen.value = AppScreen.Detail(item.id)
            if (shouldRunAi) {
                transcribeRecording(item.id)
            }
        }
    }

    fun openDetail(recordingId: String) {
        val item = repository.recordings.value.find { it.id == recordingId } ?: return
        playerController.prepareTrack(item.id, item.filePath, item.durationMs)
        _currentScreen.value = AppScreen.Detail(recordingId)
    }

    fun navigateBackToLibrary() {
        _currentScreen.value = AppScreen.Library
    }

    fun togglePlay(item: RecordingItem) {
        playerController.togglePlay(item.id, item.filePath, item.durationMs)
    }

    fun seekTo(positionMs: Long) {
        playerController.seekTo(positionMs)
    }

    fun seekBy(deltaMs: Long) {
        playerController.seekBy(deltaMs)
    }

    fun setPlaybackSpeed(speed: Float) {
        playerController.setSpeed(speed)
    }

    fun toggleFavorite(recordingId: String) {
        viewModelScope.launch {
            repository.updateRecording(recordingId) { it.copy(isFavorite = !it.isFavorite) }
        }
    }

    fun renameRecording(recordingId: String, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            repository.updateRecording(recordingId) { it.copy(title = trimmed) }
        }
    }

    fun addBookmarkAtCurrentPosition(recordingId: String) {
        val pos = if (playerController.state.value.activeRecordingId == recordingId) {
            playerController.state.value.positionMs
        } else 0L
        viewModelScope.launch {
            repository.addBookmarkToRecording(recordingId, pos, "")
            _snackbarMessage.value = "Метка добавлена"
        }
    }

    fun updateSegment(
        recordingId: String,
        segmentId: String,
        newSpeaker: String,
        newCleanText: String
    ) {
        viewModelScope.launch {
            repository.updateSegmentText(recordingId, segmentId, newSpeaker, newCleanText)
        }
    }

    fun deleteRecording(recordingId: String) {
        if (playerController.state.value.activeRecordingId == recordingId) {
            playerController.stopAndReset()
        }
        viewModelScope.launch {
            repository.deleteRecording(recordingId)
            if ((_currentScreen.value as? AppScreen.Detail)?.recordingId == recordingId) {
                _currentScreen.value = AppScreen.Library
            }
            _snackbarMessage.value = "Запись удалена"
        }
    }

    fun transcribeRecording(
        recordingId: String,
        overrideProvider: AiProviderType? = null
    ) {
        val target = repository.recordings.value.find { it.id == recordingId } ?: return
        if (target.status == RecordingStatus.TRANSCRIBING) return

        val currentSettings = settingsRepository.settings.value
        val effectiveSettings = if (overrideProvider != null) {
            currentSettings.copy(provider = overrideProvider)
        } else currentSettings

        val client: AiTranscriptionClient = when (effectiveSettings.provider) {
            AiProviderType.GEMINI -> GeminiTranscriptionClient(effectiveSettings, getApplication())
            AiProviderType.DEEPSEEK -> DeepSeekTranscriptionClient(getApplication(), effectiveSettings)
            AiProviderType.ON_DEVICE -> OnDeviceTranscriptionClient(getApplication(), effectiveSettings, nanoRefiner)
            AiProviderType.LOCAL_SERVER -> LocalServerTranscriptionClient(effectiveSettings)
            AiProviderType.OPENAI -> OpenAiTranscriptionClient(effectiveSettings)
            AiProviderType.DEMO -> DemoTranscriptionClient()
        }

        viewModelScope.launch {
            Log.d("RecordYouAI", "Start transcription id=$recordingId provider=${effectiveSettings.provider}")
            repository.updateRecording(recordingId) {
                it.copy(status = RecordingStatus.TRANSCRIBING, errorMessage = null)
            }
            runCatching {
                client.transcribeAndRefine(
                    audioFile = File(target.filePath),
                    durationMs = target.durationMs,
                    bookmarks = target.bookmarks
                )
            }.onSuccess { result ->
                Log.d("RecordYouAI", "Transcription success id=$recordingId segments=${result.segments.size}")
                repository.updateRecording(recordingId) { rec ->
                    val updatedTitle = if (rec.title.startsWith("Запись ·") && result.suggestedTitle.isNotBlank()) {
                        result.suggestedTitle
                    } else rec.title
                    rec.copy(
                        title = updatedTitle,
                        status = RecordingStatus.READY,
                        errorMessage = null,
                        segments = result.segments,
                        aiSummary = result.summary
                    )
                }
            }.onFailure { err ->
                Log.e("RecordYouAI", "Transcription failed id=$recordingId", err)
                repository.updateRecording(recordingId) { rec ->
                    rec.copy(
                        status = RecordingStatus.ERROR,
                        errorMessage = err.localizedMessage ?: "Ошибка расшифровки ИИ"
                    )
                }
                _snackbarMessage.value = err.localizedMessage ?: "Ошибка расшифровки"
            }
        }
    }

    fun buildExportMarkdown(recording: RecordingItem, cleanMode: Boolean): String =
        TranscriptExporter.toMarkdown(recording, cleanMode)

    override fun onCleared() {
        recorderController.release()
        playerController.stopAndReset()
        super.onCleared()
    }
}
