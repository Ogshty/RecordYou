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
    val completedActionIndices: Set<Int> = emptySet(),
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
    DEEPSEEK("DeepSeek")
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
enum class AudioQuality(val label: String, val sampleRate: Int, val bitRate: Int) {
    COMPACT("Эконом (64 кбит/с)", 32000, 64000),
    STANDARD("Стандарт (128 кбит/с)", 44100, 128000),
    HIGH("Высокое (256 кбит/с)", 48000, 256000)
}

@Serializable
data class AiSettings(
    val provider: AiProviderType = AiProviderType.GEMINI,
    val apiKey: String = "",
    val geminiModel: String = "gemini-2.5-flash",
    val deepSeekApiKey: String = "",
    val deepSeekModel: String = "deepseek-chat",
    val editorialStyle: EditorialStyle = EditorialStyle.CLEAN,
    val audioQuality: AudioQuality = AudioQuality.STANDARD,
    val language: String = "ru",
    val removeFillers: Boolean = true,
    val diarizeSpeakers: Boolean = true,
    val autoTranscribeAfterRecord: Boolean = false
)
