package com.expressive.voicerecorder.ai

import com.expressive.voicerecorder.model.AiSettings
import com.expressive.voicerecorder.model.BookmarkMarker
import com.expressive.voicerecorder.model.LocalAsrBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Connects to self-hosted local models over Wi-Fi / LAN:
 * 1) ASR: Faster-Whisper / Speaches (/v1/audio/transcriptions) OR Whisper.cpp (/inference with WAV 16kHz)
 * 2) Editorial LLM: Ollama (/api/chat) with automatic fallback to LocalEditorialRefiner if LLM URL is blank.
 */
class LocalServerTranscriptionClient(
    private val settings: AiSettings,
    private val httpClient: OkHttpClient = GeminiTranscriptionClient.defaultHttpClient()
) : AiTranscriptionClient {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun transcribeAndRefine(
        audioFile: File,
        durationMs: Long,
        bookmarks: List<BookmarkMarker>
    ): AiTranscriptionResult = withContext(Dispatchers.IO) {
        val asrBase = settings.localAsrUrl.trim().trimEnd('/')
        require(asrBase.isNotBlank()) { "Укажите URL локального Whisper-сервера в настройках" }
        require(audioFile.exists()) { "Аудиофайл не найден" }

        val rawSegments = when (settings.localAsrBackend) {
            LocalAsrBackend.OPENAI_COMPATIBLE -> callOpenAiCompatibleAsr(asrBase, audioFile, durationMs)
            LocalAsrBackend.WHISPER_CPP -> callWhisperCppAsr(asrBase, audioFile, durationMs)
        }

        if (rawSegments.isEmpty()) {
            return@withContext LocalEditorialRefiner.buildRefinedResult(
                rawSegments = listOf((0L..durationMs) to "Речь не обнаружена."),
                bookmarks = bookmarks,
                removeFillers = settings.removeFillers,
                style = settings.editorialStyle,
                providerLabel = "Локальный Whisper"
            )
        }

        val llmBase = settings.localLlmUrl.trim().trimEnd('/')
        if (llmBase.isBlank()) {
            return@withContext LocalEditorialRefiner.buildRefinedResult(
                rawSegments = rawSegments,
                bookmarks = bookmarks,
                removeFillers = settings.removeFillers,
                style = settings.editorialStyle,
                providerLabel = "Локальный Whisper + Локальный редактор"
            )
        }

        val systemPrompt = AiTranscriptionParser.buildEditorialSystemPrompt(
            language = settings.language,
            removeFillers = settings.removeFillers,
            diarizeSpeakers = settings.diarizeSpeakers,
            durationMs = durationMs,
            style = settings.editorialStyle
        )
        val transcriptLines = rawSegments.joinToString("\n") { (range, text) ->
            "[${range.first}..${range.last} мс] $text"
        }
        val bookmarkHint = if (bookmarks.isNotEmpty()) {
            "\nЗакладки пользователя: " + bookmarks.joinToString(", ") { "${it.timestampMs} мс (${it.label})" }
        } else ""

        val model = settings.localLlmModel.trim().ifBlank { "qwen2.5:7b" }
        val ollamaPayload = buildJsonObject {
            put("model", JsonPrimitive(model))
            put("stream", JsonPrimitive(false))
            put("format", JsonPrimitive("json"))
            put("options", buildJsonObject { put("temperature", JsonPrimitive(0.2)) })
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", JsonPrimitive("system"))
                    put("content", JsonPrimitive(systemPrompt))
                })
                add(buildJsonObject {
                    put("role", JsonPrimitive("user"))
                    put("content", JsonPrimitive("Сырая расшифровка Whisper с таймкодами:\n$transcriptLines$bookmarkHint"))
                })
            })
        }

        val chatUrl = if (llmBase.endsWith("/api/chat")) llmBase else "$llmBase/api/chat"
        val llmRequest = Request.Builder()
            .url(chatUrl)
            .post(ollamaPayload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val llmBody = httpClient.newCall(llmRequest).execute().use { resp ->
            val str = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Ollama ошибка (${resp.code}): ${str.take(220)}")
            }
            str
        }

        val llmJson = json.parseToJsonElement(llmBody).jsonObject
        val content = llmJson["message"]?.jsonObject?.get("content")?.jsonPrimitive?.content
            ?: llmJson["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")
                ?.jsonObject?.get("content")?.jsonPrimitive?.content
            ?: throw IllegalStateException("Пустой ответ от локальной LLM")

        AiTranscriptionParser.parseStructuredResponse(
            rawContent = content,
            durationMs = durationMs,
            providerLabel = "Whisper + Ollama ($model)"
        )
    }

    private fun callOpenAiCompatibleAsr(
        asrBase: String,
        audioFile: File,
        durationMs: Long
    ): List<Pair<LongRange, String>> {
        val url = when {
            asrBase.endsWith("/audio/transcriptions") -> asrBase
            asrBase.endsWith("/v1") -> "$asrBase/audio/transcriptions"
            else -> "$asrBase/v1/audio/transcriptions"
        }

        val model = settings.localAsrModel.trim().ifBlank { "whisper-1" }
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", audioFile.name, audioFile.asRequestBody("audio/mp4".toMediaType()))
            .addFormDataPart("model", model)
            .addFormDataPart("response_format", "verbose_json")
        if (settings.language != "auto") {
            multipart.addFormDataPart("language", settings.language)
        }

        val req = Request.Builder().url(url).post(multipart.build()).build()
        val body = httpClient.newCall(req).execute().use { resp ->
            val str = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Локальный ASR ошибка (${resp.code}): ${str.take(220)}")
            }
            str
        }
        return parseWhisperJson(body, durationMs)
    }

    private fun callWhisperCppAsr(
        asrBase: String,
        audioFile: File,
        durationMs: Long
    ): List<Pair<LongRange, String>> {
        val pcm = PcmAudioTools.decodeFileTo16kMonoPcm(audioFile)
        val wavBytes = wrapPcm16kMonoAsWav(pcm)
        val url = if (asrBase.endsWith("/inference")) asrBase else "$asrBase/inference"

        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", "audio.wav", wavBytes.toRequestBody("audio/wav".toMediaType()))
            .addFormDataPart("response_format", "verbose_json")
        if (settings.language != "auto") {
            multipart.addFormDataPart("language", settings.language)
        }

        val req = Request.Builder().url(url).post(multipart.build()).build()
        val body = httpClient.newCall(req).execute().use { resp ->
            val str = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Whisper.cpp ошибка (${resp.code}): ${str.take(220)}")
            }
            str
        }
        return parseWhisperJson(body, durationMs)
    }

    private fun parseWhisperJson(body: String, durationMs: Long): List<Pair<LongRange, String>> {
        val obj = json.parseToJsonElement(body).jsonObject
        val segments = obj["segments"]?.jsonArray?.mapNotNull { el ->
            val seg = el.jsonObject
            val startMs = ((seg["start"]?.jsonPrimitive?.doubleOrNull ?: 0.0) * 1000.0).toLong()
            val endMs = ((seg["end"]?.jsonPrimitive?.doubleOrNull ?: 0.0) * 1000.0).toLong()
            val text = seg["text"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (text.isEmpty()) null else (startMs..endMs.coerceAtLeast(startMs + 200L)) to text
        }.orEmpty()
        if (segments.isNotEmpty()) return segments

        val fullText = obj["text"]?.jsonPrimitive?.content?.trim().orEmpty()
        return if (fullText.isNotEmpty()) listOf((0L..durationMs) to fullText) else emptyList()
    }

    suspend fun verifyConnection(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val asrBase = settings.localAsrUrl.trim().trimEnd('/')
            require(asrBase.isNotBlank()) { "Не указан URL Whisper-сервера" }
            val asrProbeUrl = if (settings.localAsrBackend == LocalAsrBackend.WHISPER_CPP) {
                asrBase
            } else {
                "$asrBase/health"
            }
            // Any HTTP response (even 404 on root) proves TCP/HTTP reachability of host:port
            val asrCode = httpClient.newCall(Request.Builder().url(asrProbeUrl).get().build()).execute().use { it.code }

            val llmBase = settings.localLlmUrl.trim().trimEnd('/')
            val llmStatus = if (llmBase.isNotBlank()) {
                val tagsUrl = "$llmBase/api/tags"
                httpClient.newCall(Request.Builder().url(tagsUrl).get().build()).execute().use { resp ->
                    if (resp.isSuccessful) "Ollama доступна" else "Ollama ответила кодом ${resp.code}"
                }
            } else {
                "Ollama не задана (будет локальный редактор)"
            }
            "Whisper-хост ответил ($asrCode); $llmStatus"
        }
    }

    companion object {
        internal fun wrapPcm16kMonoAsWav(pcmBytes: ByteArray): ByteArray {
            val out = ByteArrayOutputStream(44 + pcmBytes.size)
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            val byteRate = 16000 * 2
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(36 + pcmBytes.size)
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16) // PCM chunk size
            header.putShort(1) // PCM format
            header.putShort(1) // Mono
            header.putInt(16000) // Sample rate
            header.putInt(byteRate)
            header.putShort(2) // Block align
            header.putShort(16) // Bits per sample
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(pcmBytes.size)
            out.write(header.array())
            out.write(pcmBytes)
            return out.toByteArray()
        }
    }
}
