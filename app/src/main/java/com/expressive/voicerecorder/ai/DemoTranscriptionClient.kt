package com.expressive.voicerecorder.ai

import com.expressive.voicerecorder.model.AiSummary
import com.expressive.voicerecorder.model.BookmarkMarker
import com.expressive.voicerecorder.model.TranscriptSegment
import kotlinx.coroutines.delay
import java.io.File

/**
 * Local simulation client used when the user hasn't provided an API key yet.
 * Generates time-aligned segments matching the actual recording duration and bookmarks
 * so every UI workflow (verbatim vs refined text, click-to-seek, summary, action items)
 * can be tested out-of-the-box.
 */
class DemoTranscriptionClient : AiTranscriptionClient {

    override suspend fun transcribeAndRefine(
        audioFile: File,
        durationMs: Long,
        bookmarks: List<BookmarkMarker>
    ): AiTranscriptionResult {
        delay(1400L)

        val safeDuration = durationMs.coerceAtLeast(3000L)
        val seg1End = (safeDuration * 0.35f).toLong().coerceAtLeast(1000L)
        val seg2End = (safeDuration * 0.72f).toLong().coerceAtLeast(seg1End + 800L)

        val bookmarkNote = if (bookmarks.isNotEmpty()) {
            " Также зафиксированы ${bookmarks.size} пользовательские метки для быстрого перехода."
        } else ""

        val segments = listOf(
            TranscriptSegment(
                speaker = "Спикер 1",
                startMs = 0L,
                endMs = seg1End,
                rawText = "Так, ну, э-э, давайте проверим запись и сразу наметим основные шаги по нашему диктофону.",
                cleanText = "Давайте проверим запись и сразу наметим основные шаги по нашему диктофону."
            ),
            TranscriptSegment(
                speaker = "Спикер 2",
                startMs = seg1End,
                endMs = seg2End,
                rawText = "Ага, как бы важно, чтобы расшифровка, ну, убирала слова-паразиты и ставила нормальные знаки препинания.",
                cleanText = "Важно, чтобы расшифровка убирала слова-паразиты и корректно расставляла знаки препинания."
            ),
            TranscriptSegment(
                speaker = "Спикер 1",
                startMs = seg2End,
                endMs = safeDuration,
                rawText = "Окей, тогда в настройках ИИ можно подключить ключ Gemini или OpenAI для реального аудио.",
                cleanText = "Отлично, в настройках ИИ можно подключить ключ Gemini или OpenAI для расшифровки реальных записей."
            )
        )

        return AiTranscriptionResult(
            suggestedTitle = "Демо-разбор голосового диктофона",
            segments = segments,
            summary = AiSummary(
                summary = "Демонстрационная расшифровка вашей аудиозаписи: текст очищен от слов-паразитов, разбит по спикерам и привязан к таймкодам.$bookmarkNote",
                actionItems = listOf(
                    "Открыть настройки ИИ (иконка искры вверху) и указать ключ Gemini или OpenAI",
                    "Нажать на любую реплику в тексте, чтобы перемотать аудио на нужный момент"
                ),
                tags = listOf("Демо", "M3 Expressive", "AI-расшифровка"),
                providerUsed = "Демо-режим (без API-ключа)"
            )
        )
    }
}
