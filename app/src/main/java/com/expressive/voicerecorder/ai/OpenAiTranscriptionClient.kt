package com.expressive.voicerecorder.ai

import com.expressive.voicerecorder.model.AiSettings
import com.expressive.voicerecorder.model.BookmarkMarker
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
import java.io.File

/**
 * Two-stage OpenAI-compatible pipeline:
 * 1) Whisper /audio/transcriptions (verbose_json) -> accurate segment timestamps
 * 2) Chat Completions editorial pass -> grammar cleanup, filler removal, summary & action items
 */
class OpenAiTranscriptionClient(
    private val settings: AiSettings,
    private val httpClient: OkHttpClient = GeminiTranscriptionClient.defaultHttpClient()
) : AiTranscriptionClient {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun transcribeAndRefine(
        audioFile: File,
        durationMs: Long,
        bookmarks: List<BookmarkMarker>
    ): AiTranscriptionResult = withContext(Dispatchers.IO) {
        require(settings.apiKey.isNotBlank()) { "Укажите API Key в настройках ИИ" }
        require(audioFile.exists()) { "Аудиофайл не найден" }

        val baseUrl = settings.openAiBaseUrl.trim().trimEnd('/').ifBlank { "https://api.openai.com/v1" }
        val apiKey = settings.apiKey.trim()

        // Stage 1: Whisper ASR with timestamps
        val multipartBuilder = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                audioFile.name,
                audioFile.asRequestBody("audio/mp4".toMediaType())
            )
            .addFormDataPart("model", "whisper-1")
            .addFormDataPart("response_format", "verbose_json")

        if (settings.language != "auto") {
            multipartBuilder.addFormDataPart("language", settings.language)
        }

        val asrRequest = Request.Builder()
            .url("$baseUrl/audio/transcriptions")
            .header("Authorization", "Bearer $apiKey")
            .post(multipartBuilder.build())
            .build()

        val asrBody = httpClient.newCall(asrRequest).execute().use { resp ->
            val str = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Whisper ошибка (${resp.code}): ${str.take(220)}")
            }
            str
        }

        val asrJson = json.parseToJsonElement(asrBody).jsonObject
        val rawFullText = asrJson["text"]?.jsonPrimitive?.content.orEmpty()
        val rawSegments = asrJson["segments"]?.jsonArray?.mapNotNull { el ->
            val obj = el.jsonObject
            val startMs = ((obj["start"]?.jsonPrimitive?.doubleOrNull ?: 0.0) * 1000.0).toLong()
            val endMs = ((obj["end"]?.jsonPrimitive?.doubleOrNull ?: 0.0) * 1000.0).toLong()
            val text = obj["text"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (text.isEmpty()) null else "[$startMs..$endMs мс] $text"
        }.orEmpty()

        val transcriptInput = if (rawSegments.isNotEmpty()) {
            rawSegments.joinToString("\n")
        } else {
            "[0..$durationMs мс] $rawFullText"
        }

        val bookmarkHint = if (bookmarks.isNotEmpty()) {
            "\nЗакладки пользователя: " + bookmarks.joinToString(", ") { "${it.timestampMs} мс (${it.label})" }
        } else ""

        // Stage 2: Editorial Refinement Pass
        val systemPrompt = AiTranscriptionParser.buildEditorialSystemPrompt(
            language = settings.language,
            removeFillers = settings.removeFillers,
            diarizeSpeakers = settings.diarizeSpeakers,
            durationMs = durationMs,
            style = settings.editorialStyle
        )
        val chatModel = settings.openAiModel.trim().ifBlank { "gpt-4o-mini" }

        val chatPayload = buildJsonObject {
            put("model", JsonPrimitive(chatModel))
            put("temperature", JsonPrimitive(0.2))
            put("response_format", buildJsonObject { put("type", JsonPrimitive("json_object")) })
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", JsonPrimitive("system"))
                    put("content", JsonPrimitive(systemPrompt))
                })
                add(buildJsonObject {
                    put("role", JsonPrimitive("user"))
                    put("content", JsonPrimitive("Сырая расшифровка Whisper с таймкодами:\n$transcriptInput$bookmarkHint"))
                })
            })
        }

        val chatRequest = Request.Builder()
            .url("$baseUrl/chat/completions")
            .header("Authorization", "Bearer $apiKey")
            .post(chatPayload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val chatBody = httpClient.newCall(chatRequest).execute().use { resp ->
            val str = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("LLM ошибка (${resp.code}): ${str.take(220)}")
            }
            str
        }

        val chatJson = json.parseToJsonElement(chatBody).jsonObject
        val content = chatJson["choices"]?.jsonArray?.firstOrNull()
            ?.jsonObject?.get("message")
            ?.jsonObject?.get("content")
            ?.jsonPrimitive?.content
            ?: throw IllegalStateException("Пустой ответ от LLM")

        AiTranscriptionParser.parseStructuredResponse(
            rawContent = content,
            durationMs = durationMs,
            providerLabel = "Whisper + $chatModel"
        )
    }
}
