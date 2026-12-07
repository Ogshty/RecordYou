package com.expressive.voicerecorder.ai

import android.util.Base64
import android.util.Log
import com.expressive.voicerecorder.model.AiSettings
import com.expressive.voicerecorder.model.BookmarkMarker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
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
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class GeminiModelInfo(
    val id: String,
    val displayName: String,
    val description: String = ""
)

class GeminiTranscriptionClient(
    private val settings: AiSettings,
    private val httpClient: OkHttpClient = defaultHttpClient()
) : AiTranscriptionClient {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun transcribeAndRefine(
        audioFile: File,
        durationMs: Long,
        bookmarks: List<BookmarkMarker>
    ): AiTranscriptionResult = withContext(Dispatchers.IO) {
        require(settings.apiKey.isNotBlank()) { "Укажите Gemini API Key в настройках ИИ" }
        require(audioFile.exists()) { "Аудиофайл не найден" }

        val maxInlineBytes = 18 * 1024 * 1024
        require(audioFile.length() <= maxInlineBytes) {
            "Файл больше 18 МБ для inline-отправки. Используйте более короткий фрагмент."
        }

        val audioBase64 = Base64.encodeToString(audioFile.readBytes(), Base64.NO_WRAP)
        val systemPrompt = AiTranscriptionParser.buildEditorialSystemPrompt(
            language = settings.language,
            removeFillers = settings.removeFillers,
            diarizeSpeakers = settings.diarizeSpeakers,
            durationMs = durationMs,
            style = settings.editorialStyle
        )
        val bookmarkHint = if (bookmarks.isNotEmpty()) {
            val formatted = bookmarks.joinToString(", ") { "${it.timestampMs} мс (${it.label})" }
            "Пользователь отметил важные моменты на таймкодах: $formatted. Учти их при формировании резюме и задач."
        } else {
            "Выполни расшифровку, разбей на логические реплики с таймкодами и сделай резюме."
        }

        val requestPayload = buildJsonObject {
            put("systemInstruction", buildJsonObject {
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", JsonPrimitive(systemPrompt)) })
                })
            })
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", JsonPrimitive("user"))
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", JsonPrimitive(bookmarkHint)) })
                        add(buildJsonObject {
                            put("inlineData", buildJsonObject {
                                put("mimeType", JsonPrimitive("audio/mp4"))
                                put("data", JsonPrimitive(audioBase64))
                            })
                        })
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                put("temperature", JsonPrimitive(0.2))
                put("responseMimeType", JsonPrimitive("application/json"))
            })
        }

        val requestedModel = settings.geminiModel.trim().ifBlank { "gemini-2.5-flash" }
        val modelsToTry = if (requestedModel != "gemini-2.5-flash") {
            listOf(requestedModel, requestedModel, "gemini-2.5-flash")
        } else {
            listOf(requestedModel, requestedModel)
        }

        var lastError: Throwable? = null
        for ((attemptIdx, model) in modelsToTry.withIndex()) {
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=${settings.apiKey.trim()}"
            val request = Request.Builder()
                .url(url)
                .post(requestPayload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            Log.d(TAG, "Gemini transcribe attempt=${attemptIdx + 1} model=$model bytes=${audioFile.length()}")
            try {
                val responseText = httpClient.newCall(request).execute().use { response ->
                    val bodyStr = response.body?.string().orEmpty()
                    Log.d(TAG, "Gemini HTTP ${response.code} for model=$model")
                    if (!response.isSuccessful) {
                        val msg = extractApiError(bodyStr)
                        val isTransient = response.code == 503 || response.code == 429 ||
                            (response.code == 404 && model != "gemini-2.5-flash")
                        if (isTransient && attemptIdx < modelsToTry.lastIndex) {
                            throw RetryableGeminiException(response.code, msg)
                        }
                        throw IllegalStateException("Gemini API ошибка (${response.code}): $msg")
                    }
                    bodyStr
                }

                val root = json.parseToJsonElement(responseText).jsonObject
                val text = root["candidates"]?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("content")
                    ?.jsonObject?.get("parts")
                    ?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("text")
                    ?.jsonPrimitive?.content
                    ?: throw IllegalStateException("Пустой ответ от Gemini API")

                val label = if (model != requestedModel) {
                    "Gemini ($model · fallback с $requestedModel)"
                } else {
                    "Gemini ($model)"
                }
                return@withContext AiTranscriptionParser.parseStructuredResponse(
                    rawContent = text,
                    durationMs = durationMs,
                    providerLabel = label
                )
            } catch (retry: RetryableGeminiException) {
                Log.w(TAG, "Transient Gemini error (${retry.code}) on $model: ${retry.message}")
                lastError = IllegalStateException("Gemini API ошибка (${retry.code}): ${retry.message}")
                delay(1200L)
            }
        }
        throw (lastError ?: IllegalStateException("Не удалось выполнить расшифровку через Gemini"))
    }

    suspend fun fetchAvailableModels(): Result<List<GeminiModelInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val key = settings.apiKey.trim()
            require(key.isNotBlank()) { "Введите Gemini API Key" }

            val collected = mutableListOf<GeminiModelInfo>()
            var pageToken: String? = null
            var pages = 0
            do {
                val tokenParam = if (!pageToken.isNullOrBlank()) {
                    "&pageToken=${URLEncoder.encode(pageToken, "UTF-8")}"
                } else ""
                val url = "https://generativelanguage.googleapis.com/v1beta/models?pageSize=200$tokenParam&key=$key"
                val req = Request.Builder().url(url).get().build()
                val body = httpClient.newCall(req).execute().use { resp ->
                    val str = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("Ошибка ${resp.code}: ${extractApiError(str)}")
                    }
                    str
                }
                val (pageModels, nextToken) = parseModelsPage(body)
                collected.addAll(pageModels)
                pageToken = nextToken
                pages++
            } while (!pageToken.isNullOrBlank() && pages < 5)

            sortGeminiModels(collected.distinctBy { it.id })
        }
    }

    private fun extractApiError(body: String): String {
        return runCatching {
            val obj = json.parseToJsonElement(body).jsonObject
            obj["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content ?: body.take(220)
        }.getOrElse { body.take(220) }
    }

    private class RetryableGeminiException(val code: Int, override val message: String) : Exception(message)

    companion object {
        private const val TAG = "RecordYouAI"
        private val jsonParser = Json { ignoreUnknownKeys = true }

        internal fun parseModelsPage(body: String): Pair<List<GeminiModelInfo>, String?> {
            val root = jsonParser.parseToJsonElement(body).jsonObject
            val nextToken = root["nextPageToken"]?.jsonPrimitive?.content
            val list = root["models"]?.jsonArray?.mapNotNull { el ->
                val obj = el.jsonObject
                val fullName = obj["name"]?.jsonPrimitive?.content.orEmpty()
                val id = fullName.removePrefix("models/").trim()
                if (id.isEmpty()) return@mapNotNull null

                val methods = obj["supportedGenerationMethods"]?.jsonArray
                    ?.mapNotNull { runCatching { it.jsonPrimitive.content }.getOrNull() }
                    .orEmpty()
                if ("generateContent" !in methods) return@mapNotNull null

                val lower = id.lowercase()
                // Skip non-audio/text utility models like pure imagen/veo/aqa/embedding/tts
                if (lower.contains("embedding") || lower.contains("imagen") ||
                    lower.contains("veo") || lower.contains("aqa") || lower.contains("-tts")
                ) {
                    return@mapNotNull null
                }

                val displayName = obj["displayName"]?.jsonPrimitive?.content?.trim().orEmpty()
                    .ifBlank { id }
                val description = obj["description"]?.jsonPrimitive?.content?.trim().orEmpty()
                GeminiModelInfo(
                    id = id,
                    displayName = displayName,
                    description = description
                )
            }.orEmpty()
            return list to nextToken
        }

        internal fun sortGeminiModels(models: List<GeminiModelInfo>): List<GeminiModelInfo> {
            val versionRegex = Regex("""gemini-(\d+)(?:\.(\d+))?""")
            return models.sortedWith(
                compareByDescending<GeminiModelInfo> { m ->
                    val id = m.id.lowercase()
                    val match = versionRegex.find(id)
                    when {
                        match != null -> {
                            val major = match.groupValues[1].toIntOrNull() ?: 0
                            val minor = match.groupValues.getOrNull(2)?.toIntOrNull() ?: 0
                            major * 100 + minor
                        }
                        id.contains("latest") -> 999
                        id.startsWith("gemini") -> 10
                        else -> 0
                    }
                }.thenByDescending { m ->
                    val id = m.id.lowercase()
                    when {
                        id.contains("flash") && !id.contains("lite") -> 3
                        id.contains("pro") -> 2
                        id.contains("flash-lite") -> 1
                        else -> 0
                    }
                }.thenBy { it.id }
            )
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .callTimeout(75, TimeUnit.SECONDS)
            .build()
    }
}
