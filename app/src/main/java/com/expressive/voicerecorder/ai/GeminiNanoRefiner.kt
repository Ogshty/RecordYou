package com.expressive.voicerecorder.ai

import com.expressive.voicerecorder.model.AiSettings
import com.expressive.voicerecorder.model.BookmarkMarker
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

enum class GeminiNanoAvailability(val label: String) {
    AVAILABLE("Доступна (готова к работе)"),
    DOWNLOADABLE("Можно загрузить на устройство"),
    DOWNLOADING("Загружается через AICore..."),
    UNAVAILABLE("Недоступна на этом устройстве")
}

sealed interface NanoDownloadProgress {
    data object Started : NanoDownloadProgress
    data class Progress(val bytesDownloaded: Long) : NanoDownloadProgress
    data object Completed : NanoDownloadProgress
    data class Failed(val reason: String) : NanoDownloadProgress
}

class GeminiNanoRefiner {

    suspend fun checkAvailability(): GeminiNanoAvailability = withContext(Dispatchers.IO) {
        val client = Generation.getClient()
        try {
            when (client.checkStatus()) {
                FeatureStatus.AVAILABLE -> GeminiNanoAvailability.AVAILABLE
                FeatureStatus.DOWNLOADABLE -> GeminiNanoAvailability.DOWNLOADABLE
                FeatureStatus.DOWNLOADING -> GeminiNanoAvailability.DOWNLOADING
                else -> GeminiNanoAvailability.UNAVAILABLE
            }
        } catch (_: Exception) {
            GeminiNanoAvailability.UNAVAILABLE
        } finally {
            runCatching { client.close() }
        }
    }

    fun downloadModel(): Flow<NanoDownloadProgress> {
        val client = Generation.getClient()
        return client.download()
            .map { status ->
                when (status) {
                    is DownloadStatus.DownloadStarted -> NanoDownloadProgress.Started
                    is DownloadStatus.DownloadProgress -> NanoDownloadProgress.Progress(status.totalBytesDownloaded)
                    is DownloadStatus.DownloadCompleted -> {
                        runCatching { client.close() }
                        NanoDownloadProgress.Completed
                    }
                    is DownloadStatus.DownloadFailed -> {
                        runCatching { client.close() }
                        NanoDownloadProgress.Failed(
                            status.e.localizedMessage ?: "Ошибка AICore (${status.e.errorCode})"
                        )
                    }
                    else -> NanoDownloadProgress.Started
                }
            }
            .catch { err ->
                runCatching { client.close() }
                emit(NanoDownloadProgress.Failed(err.localizedMessage ?: "Ошибка загрузки Gemini Nano"))
            }
    }

    /**
     * Attempts on-device LLM refinement with Gemini Nano (via AICore).
     * Returns null if Gemini Nano is unavailable or fails so caller can fall back gracefully.
     */
    suspend fun tryRefineTranscript(
        rawSegments: List<Pair<LongRange, String>>,
        durationMs: Long,
        bookmarks: List<BookmarkMarker>,
        settings: AiSettings
    ): AiTranscriptionResult? = withContext(Dispatchers.IO) {
        val client = Generation.getClient()
        try {
            if (client.checkStatus() != FeatureStatus.AVAILABLE) {
                return@withContext null
            }
            val system = AiTranscriptionParser.buildEditorialSystemPrompt(
                language = settings.language,
                removeFillers = settings.removeFillers,
                diarizeSpeakers = false,
                durationMs = durationMs,
                style = settings.editorialStyle
            )
            val inputLines = rawSegments.joinToString("\n") { (range, text) ->
                "[${range.first}..${range.last} мс] $text"
            }
            val bookmarkHint = if (bookmarks.isNotEmpty()) {
                "\nМетки пользователя: " + bookmarks.joinToString(", ") { "${it.timestampMs} мс (${it.label})" }
            } else ""

            val prompt = "$system\n\nСырой текст распознавания речи:\n$inputLines$bookmarkHint"
            val response = client.generateContent(prompt)
            val text = response.candidates.firstOrNull()?.text ?: return@withContext null

            AiTranscriptionParser.parseStructuredResponse(
                rawContent = text,
                durationMs = durationMs,
                providerLabel = "Gemini Nano (на устройстве)"
            )
        } catch (_: Exception) {
            null
        } finally {
            runCatching { client.close() }
        }
    }
}
