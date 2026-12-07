package com.expressive.voicerecorder.ai

import android.content.Context
import android.util.Log
import com.expressive.voicerecorder.model.AiSettings
import com.expressive.voicerecorder.model.AiSummary
import com.expressive.voicerecorder.model.BookmarkMarker
import com.expressive.voicerecorder.model.TranscriptSegment
import com.llamatik.core.platform.LlamaBridge
import com.llamatik.core.platform.WhisperBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
internal data class WhisperSegmentsDocument(
    val language: String = "",
    val segments: List<WhisperSegmentEntry> = emptyList(),
    val error: String? = null
)

@Serializable
internal data class WhisperSegmentEntry(
    val text: String = "",
    val t0: Long = 0L,
    val t1: Long = 0L
)

/**
 * Fully offline AI pipeline running locally via Llamatik JNI:
 * 1) Decodes any recorded audio to 16kHz mono PCM16 WAV.
 * 2) Transcribes speech with exact millisecond timestamps using Whisper large-v3-turbo (q5_0),
 *    then releases Whisper RAM immediately.
 * 3) Refines punctuation, cleans filler words, extracts title, summary & action items via Qwen3-4B (Q4_K_S),
 *    falling back cleanly to raw Whisper segments if Qwen JSON exceeds mobile context limits.
 */
class LocalAiTranscriptionClient(
    private val context: Context,
    private val settings: AiSettings,
    private val modelManager: LocalModelManager
) : AiTranscriptionClient {

    override suspend fun transcribeAndRefine(
        audioFile: File,
        durationMs: Long,
        bookmarks: List<BookmarkMarker>
    ): AiTranscriptionResult = withContext(Dispatchers.IO) {
        require(audioFile.exists()) { "Аудиофайл не найден" }
        val whisperFile = modelManager.whisperModelFile()
        val qwenFile = modelManager.llmModelFile()
        require(modelManager.state.value.isReady && whisperFile.exists() && qwenFile.exists()) {
            "Локальные модели не скачаны. Откройте Настройки ИИ и нажмите «Скачать модели»."
        }

        val pcm16k = PcmAudioTools.decodeFileTo16kMonoPcm(audioFile)
        require(pcm16k.isNotEmpty()) { "Не удалось декодировать аудиодорожку" }

        val tempWav = File(context.cacheDir, "whisper_${System.currentTimeMillis()}.wav")
        PcmAudioTools.writeWav16kMonoFile(pcm16k, tempWav)

        inferenceMutex.withLock {
            try {
                // Step 1: Whisper STT
                val langCode = when (settings.language.lowercase()) {
                    "ru" -> "ru"
                    "en" -> "en"
                    else -> null
                }
                val initialPrompt = when (settings.language.lowercase()) {
                    "ru" -> "Голосовая заметка диктофона на русском языке."
                    "en" -> "Voice memo recording in English."
                    else -> null
                }

                val whisperSegments = try {
                    val ok = WhisperBridge.initModel(whisperFile.absolutePath)
                    check(ok) { "Не удалось инициализировать локальную модель Whisper" }
                    val rawJson = WhisperBridge.transcribeWavSegments(
                        wavPath = tempWav.absolutePath,
                        language = langCode,
                        initialPrompt = initialPrompt,
                        translate = false,
                        diarize = false
                    )
                    Log.d(TAG, "Whisper JSON len=${rawJson.length}")
                    parseWhisperSegmentsJson(rawJson, durationMs)
                } finally {
                    runCatching { WhisperBridge.release() }
                    runCatching { tempWav.delete() }
                }

                if (whisperSegments.isEmpty()) {
                    throw IllegalStateException("На записи не удалось распознать речь локально")
                }

                // Step 2: Qwen3-4B editorial refinement & summary
                val transcriptLines = whisperSegments.joinToString("\n") { seg ->
                    "[${seg.startMs}..${seg.endMs} мс] ${seg.rawText}"
                }.take(9000)

                val systemPrompt = AiTranscriptionParser.buildEditorialSystemPrompt(
                    language = settings.language,
                    removeFillers = settings.removeFillers,
                    diarizeSpeakers = settings.diarizeSpeakers,
                    durationMs = durationMs,
                    style = settings.editorialStyle
                ) + "\n/no_think"

                val bookmarkHint = if (bookmarks.isNotEmpty()) {
                    "\nЗакладки пользователя: " + bookmarks.joinToString(", ") { "${it.timestampMs} мс (${it.label})" }
                } else ""

                val userPrompt = "Распознанная через Whisper речь с таймкодами (отформатируй в JSON):\n$transcriptLines$bookmarkHint\n/no_think"

                val qwenRaw = runCatching {
                    val loaded = LlamaBridge.initGenerateModel(qwenFile.absolutePath)
                    check(loaded) { "Не удалось загрузить Qwen3-4B в память" }
                    try {
                        configureQwenParams(maxTokens = 2048, temperature = 0.15f)
                        LlamaBridge.generateWithContext(systemPrompt, "", userPrompt)
                    } finally {
                        runCatching { LlamaBridge.shutdown() }
                    }
                }.getOrNull()

                if (!qwenRaw.isNullOrBlank()) {
                    val cleaned = stripThinkingTags(qwenRaw)
                    val parsed = runCatching {
                        AiTranscriptionParser.parseStructuredResponse(
                            rawContent = cleaned,
                            durationMs = durationMs,
                            providerLabel = LOCAL_PROVIDER_LABEL
                        )
                    }.getOrNull()
                    if (parsed != null && parsed.segments.isNotEmpty()) {
                        return@withLock parsed
                    }
                }

                // Safe fallback: preserve exact Whisper segments + attempt compact summary via Qwen
                val plainSummary = runCatching {
                    val loaded = LlamaBridge.initGenerateModel(qwenFile.absolutePath)
                    if (!loaded) return@runCatching null
                    try {
                        configureQwenParams(maxTokens = 512, temperature = 0.2f)
                        val resp = LlamaBridge.generateWithContext(
                            "Сделай короткий заголовок и резюме записи (2-3 предложения) на русском языке. /no_think",
                            transcriptLines.take(5000),
                            "Сформируй краткое резюме. /no_think"
                        )
                        stripThinkingTags(resp).trim().takeIf { it.isNotBlank() }
                    } finally {
                        runCatching { LlamaBridge.shutdown() }
                    }
                }.getOrNull()

                return@withLock AiTranscriptionResult(
                    suggestedTitle = "",
                    segments = whisperSegments,
                    summary = AiSummary(
                        summary = plainSummary ?: "Расшифровано офлайн моделью Whisper large-v3-turbo.",
                        actionItems = emptyList(),
                        providerUsed = LOCAL_PROVIDER_LABEL
                    )
                )
            } finally {
                runCatching { tempWav.delete() }
            }
        }
    }

    suspend fun askAboutTranscript(
        transcriptText: String,
        question: String
    ): String = withContext(Dispatchers.IO) {
        val qwenFile = modelManager.llmModelFile()
        require(modelManager.state.value.isReady && qwenFile.exists()) {
            "Локальные модели не скачаны. Откройте Настройки ИИ и нажмите «Скачать модели»."
        }
        require(transcriptText.isNotBlank()) { "Сначала выполните расшифровку записи" }

        inferenceMutex.withLock {
            val loaded = LlamaBridge.initGenerateModel(qwenFile.absolutePath)
            check(loaded) { "Не удалось загрузить Qwen3-4B в память" }
            try {
                configureQwenParams(maxTokens = 1024, temperature = 0.25f)
                val sys = "Ты — умный офлайн-ассистент диктофона RecordYou. Отвечай кратко, точно и структурированно на русском языке, опираясь только на текст расшифровки. /no_think"
                val raw = LlamaBridge.generateWithContext(
                    sys,
                    transcriptText.take(8000),
                    "$question /no_think"
                )
                stripThinkingTags(raw).trim().ifBlank { "Не удалось сформировать ответ." }
            } finally {
                runCatching { LlamaBridge.shutdown() }
            }
        }
    }

    private fun configureQwenParams(maxTokens: Int, temperature: Float) {
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
        LlamaBridge.updateGenerateParams(
            temperature = temperature,
            maxTokens = maxTokens,
            topP = 0.9f,
            topK = 40,
            repeatPenalty = 1.08f,
            contextLength = 4096,
            numThreads = threads,
            useMmap = true,
            flashAttention = true,
            batchSize = 512,
            gpuLayers = 0
        )
    }

    companion object {
        private const val TAG = "LocalAiClient"
        private const val LOCAL_PROVIDER_LABEL = "Локальный ИИ (Whisper Turbo + Qwen3-4B)"

        private val inferenceMutex = Mutex()
        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }
        private val thinkRegex = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)

        internal fun stripThinkingTags(raw: String): String =
            raw.replace(thinkRegex, "").trim()

        internal fun parseWhisperSegmentsJson(rawJson: String, durationMs: Long): List<TranscriptSegment> {
            val doc = json.decodeFromString(WhisperSegmentsDocument.serializer(), rawJson)
            if (!doc.error.isNullOrBlank()) {
                throw IllegalStateException("Whisper: ${doc.error}")
            }
            val safeDur = durationMs.coerceAtLeast(1000L)
            return doc.segments
                .mapNotNull { seg ->
                    val text = seg.text.trim()
                    if (text.isEmpty()) return@mapNotNull null
                    val start = seg.t0.coerceIn(0L, safeDur)
                    val end = seg.t1.coerceIn(start, safeDur)
                    TranscriptSegment(
                        speaker = "Спикер 1",
                        startMs = start,
                        endMs = end,
                        rawText = text,
                        cleanText = text
                    )
                }
        }
    }
}
