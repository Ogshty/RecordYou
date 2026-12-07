package com.expressive.voicerecorder

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expressive.voicerecorder.ai.AiTranscriptionClient
import com.expressive.voicerecorder.ai.DeepSeekTranscriptionClient
import com.expressive.voicerecorder.ai.GeminiModelInfo
import com.expressive.voicerecorder.ai.GeminiTranscriptionClient
import com.expressive.voicerecorder.audio.AudioPlayerController
import com.expressive.voicerecorder.audio.PlayerState
import com.expressive.voicerecorder.audio.RecorderEngineHolder
import com.expressive.voicerecorder.audio.RecorderState
import com.expressive.voicerecorder.audio.RecordingForegroundService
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
    val deepSeekModels: List<GeminiModelInfo> = emptyList()
)

data class TranscriptQaState(
    val recordingId: String? = null,
    val isLoading: Boolean = false,
    val question: String = "",
    val answer: String? = null,
    val error: String? = null
)

class RecorderViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = RecordingRepository(application)
    private val settingsRepository = AiSettingsRepository(application)
    private val recorderController = RecorderEngineHolder.get(application)
    private val playerController = AudioPlayerController()

    private val _currentScreen = MutableStateFlow<AppScreen>(AppScreen.Library)
    val currentScreen: StateFlow<AppScreen> = _currentScreen.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedFilter = MutableStateFlow(LibraryFilter.ALL)
    val selectedFilter: StateFlow<LibraryFilter> = _selectedFilter.asStateFlow()

    private val _selectedTag = MutableStateFlow<String?>(null)
    val selectedTag: StateFlow<String?> = _selectedTag.asStateFlow()

    private val _showSettingsSheet = MutableStateFlow(false)
    val showSettingsSheet: StateFlow<Boolean> = _showSettingsSheet.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _aiDiagnostics = MutableStateFlow(AiDiagnosticsState())
    val aiDiagnostics: StateFlow<AiDiagnosticsState> = _aiDiagnostics.asStateFlow()

    private val _qaState = MutableStateFlow(TranscriptQaState())
    val qaState: StateFlow<TranscriptQaState> = _qaState.asStateFlow()

    val recorderState: StateFlow<RecorderState> = recorderController.state
    val playerState: StateFlow<PlayerState> = playerController.state
    val aiSettings: StateFlow<AiSettings> = settingsRepository.settings
    val allRecordings: StateFlow<List<RecordingItem>> = repository.recordings

    val availableTags: StateFlow<List<String>> = repository.recordings
        .combine(_selectedTag) { items, _ ->
            items.flatMap { it.aiSummary?.tags.orEmpty() }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredRecordings: StateFlow<List<RecordingItem>> = combine(
        repository.recordings,
        _searchQuery,
        _selectedFilter,
        _selectedTag
    ) { items, query, filter, tag ->
        val q = query.trim().lowercase()
        items.filter { item ->
            val matchesFilter = when (filter) {
                LibraryFilter.ALL -> true
                LibraryFilter.TRANSCRIBED -> item.status == RecordingStatus.READY && item.segments.isNotEmpty()
                LibraryFilter.FAVORITES -> item.isFavorite
                LibraryFilter.BOOKMARKS -> item.bookmarks.isNotEmpty()
            }
            val matchesTag = tag == null || item.aiSummary?.tags?.any { it.equals(tag, ignoreCase = true) } == true
            val matchesQuery = q.isEmpty() ||
                item.title.lowercase().contains(q) ||
                item.aiSummary?.summary?.lowercase()?.contains(q) == true ||
                item.aiSummary?.tags?.any { it.lowercase().contains(q) } == true ||
                item.segments.any {
                    it.cleanText.lowercase().contains(q) || it.rawText.lowercase().contains(q)
                }
            matchesFilter && matchesTag && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch {
            repository.loadInitial()
            if (recorderController.state.value.isRecording) {
                _currentScreen.value = AppScreen.Studio
            }
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setFilter(filter: LibraryFilter) {
        _selectedFilter.value = filter
    }

    fun setSelectedTag(tag: String?) {
        _selectedTag.value = if (_selectedTag.value == tag) null else tag
    }

    fun openSettingsSheet() {
        _showSettingsSheet.value = true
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

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun startNewRecording() {
        playerController.stopAndReset()
        val file = repository.allocateRecordingFile()
        val quality = settingsRepository.settings.value.audioQuality
        val started = recorderController.startRecording(file, quality)
        if (started) {
            runCatching { RecordingForegroundService.start(getApplication()) }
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
        runCatching { RecordingForegroundService.stop(getApplication()) }
        _currentScreen.value = AppScreen.Library
    }

    fun finishAndSaveRecording(autoTranscribe: Boolean = false) {
        val finished = recorderController.finishRecording()
        runCatching { RecordingForegroundService.stop(getApplication()) }
        if (finished == null) {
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

    fun importAudioUri(uri: Uri) {
        playerController.stopAndReset()
        viewModelScope.launch {
            runCatching {
                repository.importAudioFromUri(uri)
            }.onSuccess { item ->
                repository.addRecording(item)
                playerController.prepareTrack(item.id, item.filePath, item.durationMs, item.waveformPeaks)
                _currentScreen.value = AppScreen.Detail(item.id)
                _snackbarMessage.value = "Аудио импортировано"
                if (settingsRepository.settings.value.autoTranscribeAfterRecord) {
                    transcribeRecording(item.id)
                }
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Не удалось импортировать аудио"
            }
        }
    }

    fun openDetail(recordingId: String) {
        val item = repository.recordings.value.find { it.id == recordingId } ?: return
        playerController.prepareTrack(item.id, item.filePath, item.durationMs, item.waveformPeaks)
        if (_qaState.value.recordingId != recordingId) {
            _qaState.value = TranscriptQaState(recordingId = recordingId)
        }
        _currentScreen.value = AppScreen.Detail(recordingId)
    }

    fun navigateBackToLibrary() {
        _currentScreen.value = AppScreen.Library
    }

    fun togglePlay(item: RecordingItem) {
        playerController.togglePlay(item.id, item.filePath, item.durationMs, item.waveformPeaks)
    }

    fun toggleSkipSilence() {
        playerController.toggleSkipSilence()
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
        newCleanText: String,
        renameAllMatchingSpeakers: Boolean = true
    ) {
        viewModelScope.launch {
            repository.updateSegmentText(
                recordingId = recordingId,
                segmentId = segmentId,
                newSpeaker = newSpeaker,
                newCleanText = newCleanText,
                renameAllMatchingSpeakers = renameAllMatchingSpeakers
            )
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

    fun askQuestionAboutRecording(recordingId: String, question: String) {
        val q = question.trim()
        if (q.isEmpty()) return
        val item = repository.recordings.value.find { it.id == recordingId } ?: return
        val transcript = item.segments.joinToString("\n") { "${it.speaker}: ${it.cleanText}" }
        if (transcript.isBlank()) {
            _snackbarMessage.value = "Сначала расшифруйте запись"
            return
        }

        val currentSettings = settingsRepository.settings.value
        viewModelScope.launch {
            _qaState.value = TranscriptQaState(
                recordingId = recordingId,
                isLoading = true,
                question = q
            )
            runCatching {
                when (currentSettings.provider) {
                    AiProviderType.GEMINI -> GeminiTranscriptionClient(currentSettings, getApplication())
                        .askAboutTranscript(transcript, q)
                    AiProviderType.DEEPSEEK -> DeepSeekTranscriptionClient(getApplication(), currentSettings)
                        .askAboutTranscript(transcript, q)
                }
            }.onSuccess { ans ->
                _qaState.value = TranscriptQaState(
                    recordingId = recordingId,
                    isLoading = false,
                    question = q,
                    answer = ans
                )
            }.onFailure { err ->
                _qaState.value = TranscriptQaState(
                    recordingId = recordingId,
                    isLoading = false,
                    question = q,
                    error = err.localizedMessage ?: "Не удалось получить ответ"
                )
            }
        }
    }

    fun toggleActionItem(recordingId: String, index: Int) {
        viewModelScope.launch {
            repository.toggleActionItem(recordingId, index)
        }
    }

    fun trimRecording(recordingId: String, startMs: Long, endMs: Long) {
        if (playerController.state.value.activeRecordingId == recordingId) {
            playerController.stopAndReset()
        }
        viewModelScope.launch {
            runCatching {
                repository.trimRecording(recordingId, startMs, endMs)
            }.onSuccess {
                val updated = repository.recordings.value.find { it.id == recordingId }
                if (updated != null) {
                    playerController.prepareTrack(updated.id, updated.filePath, updated.durationMs, updated.waveformPeaks)
                }
                _snackbarMessage.value = "Аудио обрезано"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Не удалось обрезать этот формат"
            }
        }
    }

    fun buildExportMarkdown(recording: RecordingItem, cleanMode: Boolean): String =
        TranscriptExporter.toMarkdown(recording, cleanMode)

    fun buildExportSrt(recording: RecordingItem, cleanMode: Boolean): String =
        TranscriptExporter.toSrt(recording, cleanMode)

    override fun onCleared() {
        playerController.stopAndReset()
        super.onCleared()
    }
}
