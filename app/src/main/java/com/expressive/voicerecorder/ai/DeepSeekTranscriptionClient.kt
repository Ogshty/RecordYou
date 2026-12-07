package com.expressive.voicerecorder.ai

import android.content.Context
import android.util.Log
import com.expressive.voicerecorder.model.AiSettings
import com.expressive.voicerecorder.model.BookmarkMarker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

/**
 * Hybrid Cloud pipeline for DeepSeek API:
 * 1) Speech-to-Text runs locally on-device via Android SpeechRecognizer (no extra ASR key needed).
 * 2) Editorial refinement, grammar/punctuation cleanup, title, summary & action items run via
 *    DeepSeek Cloud API (https://api.deepseek.com/chat/completions).
 */
class DeepSeekTranscriptionClient(
    private val context: Context,
    private val settings: AiSettings,
    private val httpClient: OkHttpClient = GeminiTranscriptionClient.defaultHttpClient()
) : AiTranscriptionClient {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun transcribeAndRefine(
        audioFile: File,
        durationMs: Long,
        bookmarks: List<BookmarkMarker>
    ): AiTranscriptionResult = withContext(Dispatchers.IO) {
        val apiKey = settings.deepSeekApiKey.trim()
        require(apiKey.isNotBlank()) { "Укажите DeepSeek API Key в настройках облака" }

        val extractor = AudioSpeechExtractor(context, settings)
        val rawSegments = extractor.extractSegments(audioFile)
        if (rawSegments.isEmpty()) {
            throw IllegalStateException("На записи не удалось распознать речь. Попробуйте сказать громче или выберите Gemini.")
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

        val model = settings.deepSeekModel.trim().ifBlank { "deepseek-chat" }
        val isReasoner = model.contains("reasoner", ignoreCase = true)

        val payload = buildJsonObject {
            put("model", JsonPrimitive(model))
            if (!isReasoner) {
                put("temperature", JsonPrimitive(0.2))
                put("response_format", buildJsonObject { put("type", JsonPrimitive("json_object")) })
            }
            put("max_tokens", JsonPrimitive(4096))
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", JsonPrimitive("system"))
                    put("content", JsonPrimitive(systemPrompt))
                })
                add(buildJsonObject {
                    put("role", JsonPrimitive("user"))
                    put("content", JsonPrimitive("Распознанная речь с таймкодами (отформатируй в JSON):\n$transcriptLines$bookmarkHint"))
                })
            })
        }

        val request = Request.Builder()
            .url("https://api.deepseek.com/chat/completions")
            .header("Authorization", "Bearer $apiKey")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        Log.d(TAG, "DeepSeek editorial request model=$model segments=${rawSegments.size}")
        val bodyStr = httpClient.newCall(request).execute().use { resp ->
            val str = resp.body?.string().orEmpty()
            Log.d(TAG, "DeepSeek HTTP ${resp.code}")
            if (!resp.isSuccessful) {
                throw IllegalStateException("DeepSeek API ошибка (${resp.code}): ${extractError(str)}")
            }
            str
        }

        val root = json.parseToJsonElement(bodyStr).jsonObject
        val content = root["choices"]?.jsonArray?.firstOrNull()
            ?.jsonObject?.get("message")
            ?.jsonObject?.get("content")
            ?.jsonPrimitive?.content
            ?.trim()
            ?: throw IllegalStateException("Пустой ответ от DeepSeek API")

        AiTranscriptionParser.parseStructuredResponse(
            rawContent = content,
            durationMs = durationMs,
            providerLabel = "DeepSeek ($model)"
        )
    }

    suspend fun askAboutTranscript(
        transcriptText: String,
        question: String
    ): String = withContext(Dispatchers.IO) {
        val apiKey = settings.deepSeekApiKey.trim()
        require(apiKey.isNotBlank()) { "Укажите DeepSeek API Key в настройках" }
        require(transcriptText.isNotBlank()) { "Сначала выполните расшифровку записи" }

        val model = settings.deepSeekModel.trim().ifBlank { "deepseek-chat" }
        val isReasoner = model.contains("reasoner", ignoreCase = true)
        val payload = buildJsonObject {
            put("model", JsonPrimitive(model))
            if (!isReasoner) put("temperature", JsonPrimitive(0.3))
            put("max_tokens", JsonPrimitive(2048))
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", JsonPrimitive("system"))
                    put("content", JsonPrimitive("Ты — умный ассистент диктофона RecordYou. Отвечай кратко, точно и структурированно на русском языке, опираясь на текст расшифровки."))
                })
                add(buildJsonObject {
                    put("role", JsonPrimitive("user"))
                    put("content", JsonPrimitive("Текст записи:\n$transcriptText\n\nВопрос: $question"))
                })
            })
        }

        val request = Request.Builder()
            .url("https://api.deepseek.com/chat/completions")
            .header("Authorization", "Bearer $apiKey")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val bodyStr = httpClient.newCall(request).execute().use { resp ->
            val str = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("DeepSeek API ошибка (${resp.code}): ${extractError(str)}")
            }
            str
        }
        val root = json.parseToJsonElement(bodyStr).jsonObject
        root["choices"]?.jsonArray?.firstOrNull()
            ?.jsonObject?.get("message")
            ?.jsonObject?.get("content")
            ?.jsonPrimitive?.content
            ?.trim()
            ?: throw IllegalStateException("Пустой ответ от DeepSeek API")
    }

    suspend fun fetchAvailableModels(): Result<List<GeminiModelInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val apiKey = settings.deepSeekApiKey.trim()
            require(apiKey.isNotBlank()) { "Введите DeepSeek API Key" }

            val req = Request.Builder()
                .url("https://api.deepseek.com/models")
                .header("Authorization", "Bearer $apiKey")
                .get()
                .build()

            val body = httpClient.newCall(req).execute().use { resp ->
                val str = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Ошибка ${resp.code}: ${extractError(str)}")
                }
                str
            }
            parseModelsJson(body)
        }
    }

    private fun extractError(body: String): String {
        return runCatching {
            val obj = json.parseToJsonElement(body).jsonObject
            obj["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content ?: body.take(220)
        }.getOrElse { body.take(220) }
    }

    companion object {
        private const val TAG = "RecordYouAI"
        private val jsonParser = Json { ignoreUnknownKeys = true }

        internal fun parseModelsJson(body: String): List<GeminiModelInfo> {
            val root = jsonParser.parseToJsonElement(body).jsonObject
            return root["data"]?.jsonArray?.mapNotNull { el ->
                val id = el.jsonObject["id"]?.jsonPrimitive?.content?.trim().orEmpty()
                if (id.isEmpty()) return@mapNotNull null
                val (title, badge, recommended) = when (id) {
                    "deepseek-chat" -> Triple("DeepSeek Chat (V3)", "★ Рекомендуется", true)
                    "deepseek-reasoner" -> Triple("DeepSeek Reasoner (R1)", "◆ Глубокий анализ", false)
                    else -> Triple(id, null, false)
                }
                GeminiModelInfo(
                    id = id,
                    displayName = title,
                    badge = badge,
                    isRecommended = recommended
                )
            }.orEmpty().distinctBy { it.id }
        }
    }
}
