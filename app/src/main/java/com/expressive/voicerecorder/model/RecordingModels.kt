package com.expressive.voicerecorder.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class RecordingStatus {
    RECORDING,
    RAW,
    TRANSCRIBING,
    READY,
    ERROR
}

@Serializable
data class BookmarkMarker(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long,
    val label: String = ""
)

@Serializable
data class TranscriptSegment(
    val id: String = UUID.randomUUID().toString(),
    val speaker: String = "Спикер 1",
    val startMs: Long,
    val endMs: Long,
    val rawText: String,
    val cleanText: String
)

@Serializable
data class AiSummary(
    val summary: String,
    val actionItems: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val providerUsed: String = ""
)

@Serializable
data class RecordingItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val filePath: String,
    val durationMs: Long,
    val createdAtEpochMs: Long,
    val isFavorite: Boolean = false,
    val status: RecordingStatus = RecordingStatus.RAW,
    val errorMessage: String? = null,
    val waveformPeaks: List<Float> = emptyList(),
    val bookmarks: List<BookmarkMarker> = emptyList(),
    val segments: List<TranscriptSegment> = emptyList(),
    val aiSummary: AiSummary? = null
) {
    fun fullCleanText(): String = segments.joinToString("\n") { it.cleanText }
    fun fullRawText(): String = segments.joinToString("\n") { it.rawText }
}

@Serializable
enum class AiProviderType(val shortTitle: String) {
    GEMINI("Gemini"),
    DEEPSEEK("DeepSeek"),
    ON_DEVICE("На устройстве"),
    LOCAL_SERVER("Локальный ПК"),
    OPENAI("OpenAI"),
    DEMO("Демо")
}

@Serializable
enum class EditorialStyle(val title: String, val description: String) {
    CLEAN(
        "Грамотная редактура",
        "Исправляет пунктуацию, падежи и убирает слова-паразиты, сохраняя смысл."
    ),
    BUSINESS(
        "Деловой протокол",
        "Структурированный деловой стиль с чётким выделением решений и задач."
    ),
    FAITHFUL(
        "Бережная правка",
        "Только знаки препинания и орфография без изменения формулировок автора."
    )
}

@Serializable
enum class LocalAsrBackend(val title: String) {
    OPENAI_COMPATIBLE("Faster-Whisper / Speaches (/v1/audio/transcriptions)"),
    WHISPER_CPP("Whisper.cpp Server (/inference)")
}

@Serializable
data class AiSettings(
    val provider: AiProviderType = AiProviderType.GEMINI,
    val apiKey: String = "",
    val geminiModel: String = "gemini-2.5-flash",
    val deepSeekApiKey: String = "",
    val deepSeekModel: String = "deepseek-chat",
    val openAiModel: String = "gpt-4o-mini",
    val openAiBaseUrl: String = "https://api.openai.com/v1",
    val localAsrUrl: String = "http://192.168.1.100:8000",
    val localAsrBackend: LocalAsrBackend = LocalAsrBackend.OPENAI_COMPATIBLE,
    val localAsrModel: String = "Systran/faster-whisper-medium",
    val localLlmUrl: String = "http://192.168.1.100:11434",
    val localLlmModel: String = "qwen2.5:7b",
    val useGeminiNanoOnDevice: Boolean = true,
    val editorialStyle: EditorialStyle = EditorialStyle.CLEAN,
    val language: String = "ru",
    val removeFillers: Boolean = true,
    val diarizeSpeakers: Boolean = true,
    val autoTranscribeAfterRecord: Boolean = false
)
