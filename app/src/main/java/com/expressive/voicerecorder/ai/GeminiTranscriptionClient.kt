package com.expressive.voicerecorder.ai

import android.content.Context
import android.util.Base64
import android.util.Log
import com.expressive.voicerecorder.model.AiSettings
import com.expressive.voicerecorder.model.BookmarkMarker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class GeminiModelInfo(
    val id: String,
    val displayName: String,
    val description: String = "",
    val badge: String? = null,
    val isRecommended: Boolean = false
)

class GeminiTranscriptionClient(
    private val settings: AiSettings,
    private val context: Context? = null,
    private val httpClient: OkHttpClient = defaultHttpClient()
) : AiTranscriptionClient {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun transcribeAndRefine(
        audioFile: File,
        durationMs: Long,
        bookmarks: List<BookmarkMarker>
    ): AiTranscriptionResult = withContext(Dispatchers.IO) {
        val apiKey = settings.apiKey.trim()
        require(apiKey.isNotBlank()) { "Укажите Gemini API Key в настройках ИИ" }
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

        val requestedModel = settings.geminiModel.trim().ifBlank { "gemini-2.5-flash" }
        val fallbackModels = listOf(
            "gemini-2.5-flash",
            "gemini-2.5-flash-lite",
            "gemini-2.0-flash"
        ).filter { it != requestedModel }
        val modelsToTry = listOf(requestedModel) + fallbackModels

        var cachedOnDeviceLines: String? = null
        var lastError: Throwable? = null

        for (model in modelsToTry) {
            val isTextOnlyFamily = model.lowercase().startsWith("gemma")
            val maxAttemptsForModel = if (isTextOnlyFamily) 1 else 2

            for (attempt in 1..maxAttemptsForModel) {
                try {
                    val useTextMode = isTextOnlyFamily || cachedOnDeviceLines != null
                    val payload = if (useTextMode) {
                        if (cachedOnDeviceLines == null) {
                            val ctx = context
                                ?: throw IllegalStateException("Модель $model не поддерживает прямое аудио без контекста устройства")
                            val segs = OnDeviceTranscriptionClient(ctx, settings).extractRawSegmentsOnDevice(audioFile)
                            if (segs.isEmpty()) {
                                throw IllegalStateException("На записи не удалось распознать речь для текстовой модели $model")
                            }
                            cachedOnDeviceLines = segs.joinToString("\n") { (r, t) -> "[${r.first}..${r.last} мс] $t" }
                        }
                        buildTextOnlyPayload(
                            systemPrompt = systemPrompt,
                            transcriptLines = cachedOnDeviceLines!!,
                            bookmarkHint = bookmarkHint,
                            allowSystemInstruction = !isTextOnlyFamily
                        )
                    } else {
                        buildAudioInlinePayload(
                            systemPrompt = systemPrompt,
                            bookmarkHint = bookmarkHint,
                            audioBase64 = audioBase64
                        )
                    }

                    val text = executeGenerateContent(apiKey, model, payload)
                    val label = when {
                        model != requestedModel -> "Gemini ($model · fallback с $requestedModel)"
                        useTextMode -> "$model (речь с телефона)"
                        else -> "Gemini ($model)"
                    }
                    return@withContext AiTranscriptionParser.parseStructuredResponse(
                        rawContent = text,
                        durationMs = durationMs,
                        providerLabel = label
                    )
                } catch (httpErr: GeminiHttpException) {
                    Log.w(TAG, "Gemini HTTP ${httpErr.code} on $model (attempt=$attempt): ${httpErr.message}")
                    lastError = IllegalStateException("Gemini API ошибка (${httpErr.code}): ${httpErr.message}")

                    // If model rejects audio inlineData with 400 and we haven't tried text mode yet, retry as text!
                    if (httpErr.code == 400 && !isTextOnlyFamily && cachedOnDeviceLines == null && context != null &&
                        (httpErr.message.contains("audio", ignoreCase = true) ||
                            httpErr.message.contains("inline", ignoreCase = true) ||
                            httpErr.message.contains("modality", ignoreCase = true) ||
                            httpErr.message.contains("unsupported", ignoreCase = true))
                    ) {
                        runCatching {
                            val segs = OnDeviceTranscriptionClient(context, settings).extractRawSegmentsOnDevice(audioFile)
                            if (segs.isNotEmpty()) {
                                cachedOnDeviceLines = segs.joinToString("\n") { (r, t) -> "[${r.first}..${r.last} мс] $t" }
                            }
                        }
                        if (cachedOnDeviceLines != null) continue
                    }

                    // 429 quota exceeded or 404/400 -> immediately move to next model in fallback chain
                    if (httpErr.code == 429 || httpErr.code == 404 || httpErr.code == 400) {
                        break
                    }
                    // 503 high demand -> short wait once, then fallback on 2nd failure
                    if (httpErr.code == 503 && attempt < maxAttemptsForModel) {
                        delay(1100L)
                        continue
                    }
                    break
                } catch (e: Exception) {
                    Log.w(TAG, "Gemini error on $model: ${e.message}")
                    lastError = e
                    break
                }
            }
        }

        throw (lastError ?: IllegalStateException("Не удалось выполнить расшифровку через Gemini"))
    }

    private fun buildAudioInlinePayload(
        systemPrompt: String,
        bookmarkHint: String,
        audioBase64: String
    ) = buildJsonObject {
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

    private fun buildTextOnlyPayload(
        systemPrompt: String,
        transcriptLines: String,
        bookmarkHint: String,
        allowSystemInstruction: Boolean
    ) = buildJsonObject {
        if (allowSystemInstruction) {
            put("systemInstruction", buildJsonObject {
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", JsonPrimitive(systemPrompt)) })
                })
            })
        }
        val userContent = if (allowSystemInstruction) {
            "$bookmarkHint\n\nРаспознанная речь с таймкодами:\n$transcriptLines"
        } else {
            "$systemPrompt\n\n$bookmarkHint\n\nРаспознанная речь с таймкодами:\n$transcriptLines"
        }
        put("contents", buildJsonArray {
            add(buildJsonObject {
                put("role", JsonPrimitive("user"))
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", JsonPrimitive(userContent)) })
                })
            })
        })
        put("generationConfig", buildJsonObject {
            put("temperature", JsonPrimitive(0.2))
            if (allowSystemInstruction) {
                put("responseMimeType", JsonPrimitive("application/json"))
            }
        })
    }

    private fun executeGenerateContent(
        apiKey: String,
        model: String,
        payload: kotlinx.serialization.json.JsonObject
    ): String {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val request = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        Log.d(TAG, "Gemini transcribe model=$model")
        val responseText = httpClient.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            Log.d(TAG, "Gemini HTTP ${response.code} for model=$model")
            if (!response.isSuccessful) {
                throw GeminiHttpException(response.code, extractApiError(bodyStr))
            }
            bodyStr
        }

        val root = json.parseToJsonElement(responseText).jsonObject
        return root["candidates"]?.jsonArray?.firstOrNull()
            ?.jsonObject?.get("content")
            ?.jsonObject?.get("parts")
            ?.jsonArray?.firstOrNull()
            ?.jsonObject?.get("text")
            ?.jsonPrimitive?.content
            ?: throw IllegalStateException("Пустой ответ от Gemini API")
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

    private class GeminiHttpException(val code: Int, override val message: String) : Exception(message)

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
                if (lower.contains("embedding") || lower.contains("imagen") ||
                    lower.contains("veo") || lower.contains("aqa") ||
                    lower.contains("-tts") || lower.contains("robotics") ||
                    lower.contains("computer-use")
                ) {
                    return@mapNotNull null
                }

                val displayName = obj["displayName"]?.jsonPrimitive?.content?.trim().orEmpty()
                    .ifBlank { id }
                val description = obj["description"]?.jsonPrimitive?.content?.trim().orEmpty()
                val (badge, recommended) = recommendationForModel(lower)
                GeminiModelInfo(
                    id = id,
                    displayName = displayName,
                    description = description,
                    badge = badge,
                    isRecommended = recommended
                )
            }.orEmpty()
            return list to nextToken
        }

        internal fun recommendationForModel(lowerId: String): Pair<String?, Boolean> {
            return when {
                lowerId == "gemini-2.5-flash" -> "★ Лучшая для диктофона" to true
                lowerId == "gemini-2.5-flash-lite" -> "⚡ Быстрая · высокий лимит" to true
                lowerId == "gemini-2.5-pro" -> "◆ Максимум качества" to true
                lowerId == "gemini-2.0-flash" -> "✓ Стабильный резерв" to true
                lowerId.startsWith("gemma") -> "Текст · речь с телефона" to false
                lowerId.contains("flash-latest") || Regex("""gemini-[3-9]""").containsMatchIn(lowerId) ->
                    "Preview · лимит 20/день" to false
                else -> null to false
            }
        }

        internal fun sortGeminiModels(models: List<GeminiModelInfo>): List<GeminiModelInfo> {
            val versionRegex = Regex("""gemini-(\d+)(?:\.(\d+))?""")
            val preferredOrder = mapOf(
                "gemini-2.5-flash" to 400,
                "gemini-2.5-flash-lite" to 390,
                "gemini-2.5-pro" to 380,
                "gemini-2.0-flash" to 370
            )
            return models.sortedWith(
                compareByDescending<GeminiModelInfo> { m ->
                    preferredOrder[m.id.lowercase()] ?: 0
                }.thenByDescending { m ->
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
