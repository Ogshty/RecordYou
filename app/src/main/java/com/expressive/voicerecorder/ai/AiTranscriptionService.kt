package com.expressive.voicerecorder.ai

import com.expressive.voicerecorder.model.AiSummary
import com.expressive.voicerecorder.model.BookmarkMarker
import com.expressive.voicerecorder.model.EditorialStyle
import com.expressive.voicerecorder.model.TranscriptSegment
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

data class AiTranscriptionResult(
    val suggestedTitle: String,
    val segments: List<TranscriptSegment>,
    val summary: AiSummary
)

interface AiTranscriptionClient {
    suspend fun transcribeAndRefine(
        audioFile: File,
        durationMs: Long,
        bookmarks: List<BookmarkMarker>
    ): AiTranscriptionResult
}

@Serializable
internal data class LlmTranscriptPayload(
    val title: String = "",
    val summary: String = "",
    val actionItems: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val segments: List<LlmSegmentPayload> = emptyList()
)

@Serializable
internal data class LlmSegmentPayload(
    val speaker: String = "Спикер 1",
    val startMs: Long = 0L,
    val endMs: Long = 0L,
    val rawText: String = "",
    val cleanText: String = ""
)

object AiTranscriptionParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun parseStructuredResponse(
        rawContent: String,
        durationMs: Long,
        providerLabel: String
    ): AiTranscriptionResult {
        val cleanedJson = extractJsonObject(rawContent)
        val payload = json.decodeFromString(LlmTranscriptPayload.serializer(), cleanedJson)

        val safeDuration = durationMs.coerceAtLeast(1000L)
        val mappedSegments = payload.segments
            .filter { it.cleanText.isNotBlank() || it.rawText.isNotBlank() }
            .mapIndexed { index, seg ->
                val start = seg.startMs.coerceIn(0L, safeDuration)
                val end = seg.endMs.coerceIn(start, safeDuration).let {
                    if (it == start && index == payload.segments.lastIndex) safeDuration else it
                }
                val clean = seg.cleanText.trim().ifBlank { seg.rawText.trim() }
                val raw = seg.rawText.trim().ifBlank { clean }
                TranscriptSegment(
                    speaker = seg.speaker.trim().ifBlank { "Спикер 1" },
                    startMs = start,
                    endMs = end,
                    rawText = raw,
                    cleanText = clean
                )
            }
            .sortedBy { it.startMs }

        return AiTranscriptionResult(
            suggestedTitle = payload.title.trim(),
            segments = mappedSegments,
            summary = AiSummary(
                summary = payload.summary.trim(),
                actionItems = payload.actionItems.map { it.trim() }.filter { it.isNotEmpty() },
                tags = payload.tags.map { it.trim() }.filter { it.isNotEmpty() },
                providerUsed = providerLabel
            )
        )
    }

    internal fun extractJsonObject(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) return trimmed

        val fenceRegex = Regex("```(?:json)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE)
        fenceRegex.find(trimmed)?.groupValues?.getOrNull(1)?.trim()?.let { inner ->
            if (inner.startsWith("{")) return inner
        }

        val firstBrace = trimmed.indexOf('{')
        val lastBrace = trimmed.lastIndexOf('}')
        if (firstBrace != -1 && lastBrace > firstBrace) {
            return trimmed.substring(firstBrace, lastBrace + 1)
        }
        return trimmed
    }

    fun buildEditorialSystemPrompt(
        language: String,
        removeFillers: Boolean,
        diarizeSpeakers: Boolean,
        durationMs: Long,
        style: EditorialStyle = EditorialStyle.CLEAN
    ): String {
        val langInstruction = when (language.lowercase()) {
            "ru" -> "Основной язык речи: русский (учитывай англицизмы и технические термины)."
            "en" -> "Primary language: English."
            else -> "Определи язык речи автоматически и сохраняй исходный язык текста."
        }
        val styleInstruction = when (style) {
            EditorialStyle.CLEAN -> "Стиль редактуры: литературно-грамотный, естественный и читаемый."
            EditorialStyle.BUSINESS -> "Стиль редактуры: строгий деловой протокол, формулируй тезисы, решения и actionItems максимально чётко."
            EditorialStyle.FAITHFUL -> "Стиль редактуры: бережная правка — правь только орфографию и пунктуацию, не перефразируй речь."
        }
        val fillerRule = if (removeFillers && style != EditorialStyle.FAITHFUL) {
            "В поле cleanText убери слова-паразиты («э-э», «ну», «типа», «как бы», заикания, фальстарты), но сохрани смысл 100% точно без выдумывания фактов."
        } else {
            "В поле cleanText исправь пунктуацию, орфографию и границы предложений, сохраняя авторскую лексику."
        }
        val speakerRule = if (diarizeSpeakers) {
            "Разделяй реплики разных голосов как «Спикер 1», «Спикер 2» и т.д. (если голос один — везде «Спикер 1»)."
        } else {
            "Используй единого спикера «Спикер 1»."
        }

        return """
Ты — профессиональный редактор и ИИ-стенографист. Твоя задача — сделать точную и литературно грамотную расшифровку аудиозаписи длительностью $durationMs мс.
$langInstruction
$styleInstruction
$speakerRule
$fillerRule

Верни СТРОГО валидный JSON без пояснений вокруг со следующей структурой:
{
  "title": "Короткий осмысленный заголовок записи (3-6 слов)",
  "summary": "Краткое резюме сути записи (2-4 предложения)",
  "actionItems": ["Конкретная задача или договорённость 1", "Задача 2"],
  "tags": ["тег1", "тег2"],
  "segments": [
    {
      "speaker": "Спикер 1",
      "startMs": 0,
      "endMs": 4500,
      "rawText": "дословная реплика с сохранением разговорных особенностей",
      "cleanText": "Грамотно оформленная реплика с верной пунктуацией и орфографией."
    }
  ]
}
        """.trimIndent()
    }
}
