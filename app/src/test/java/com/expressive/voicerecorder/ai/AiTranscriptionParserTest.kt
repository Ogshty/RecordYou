package com.expressive.voicerecorder.ai

import com.expressive.voicerecorder.data.TranscriptExporter
import com.expressive.voicerecorder.model.RecordingItem
import com.expressive.voicerecorder.model.RecordingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiTranscriptionParserTest {

    @Test
    fun parsesFencedJsonAndClampsAndSortsSegments() {
        val llmResponse = """
            Вот результат обработки:
            ```json
            {
              "title": "Планирование релиза",
              "summary": "Обсудили сроки и дизайн Material 3 Expressive.",
              "actionItems": ["Собрать APK", "Проверить микрофон"],
              "tags": ["релиз", "дизайн"],
              "segments": [
                {
                  "speaker": "Спикер 2",
                  "startMs": 4000,
                  "endMs": 15000,
                  "rawText": "ну давай проверим",
                  "cleanText": "Давайте проверим."
                },
                {
                  "speaker": "Спикер 1",
                  "startMs": -200,
                  "endMs": 3900,
                  "rawText": "э-э привет",
                  "cleanText": "Привет!"
                }
              ]
            }
            ```
        """.trimIndent()

        val result = AiTranscriptionParser.parseStructuredResponse(
            rawContent = llmResponse,
            durationMs = 10_000L,
            providerLabel = "Gemini"
        )

        assertEquals("Планирование релиза", result.suggestedTitle)
        assertEquals(2, result.segments.size)
        // Sorted by startMs and clamped to [0..10_000]
        assertEquals("Спикер 1", result.segments[0].speaker)
        assertEquals(0L, result.segments[0].startMs)
        assertEquals("Привет!", result.segments[0].cleanText)

        assertEquals("Спикер 2", result.segments[1].speaker)
        assertEquals(10_000L, result.segments[1].endMs)
        assertEquals(2, result.summary.actionItems.size)
        assertEquals("Gemini", result.summary.providerUsed)
    }

    @Test
    fun exporterProducesValidMarkdownForCleanAndRawModes() {
        val parsed = AiTranscriptionParser.parseStructuredResponse(
            rawContent = """
                {
                  "title": "Заметка",
                  "summary": "Кратко о главном.",
                  "actionItems": ["Сделать тест"],
                  "segments": [
                    {
                      "speaker": "Спикер 1",
                      "startMs": 1000,
                      "endMs": 3000,
                      "rawText": "ну типа тест",
                      "cleanText": "Тестовая запись."
                    }
                  ]
                }
            """.trimIndent(),
            durationMs = 4_000L,
            providerLabel = "Демо"
        )

        val item = RecordingItem(
            title = parsed.suggestedTitle,
            filePath = "/tmp/a.m4a",
            durationMs = 4_000L,
            createdAtEpochMs = 0L,
            status = RecordingStatus.READY,
            segments = parsed.segments,
            aiSummary = parsed.summary
        )

        val cleanMd = TranscriptExporter.toMarkdown(item, cleanMode = true)
        assertTrue(cleanMd.contains("# Заметка"))
        assertTrue(cleanMd.contains("- [ ] Сделать тест"))
        assertTrue(cleanMd.contains("Тестовая запись."))

        val rawMd = TranscriptExporter.toMarkdown(item, cleanMode = false)
        assertTrue(rawMd.contains("ну типа тест"))
    }

    @Test
    fun exporterProducesValidSrtSubtitles() {
        val parsed = AiTranscriptionParser.parseStructuredResponse(
            rawContent = """
                {
                  "title": "Субтитры",
                  "summary": "Тест SRT.",
                  "actionItems": [],
                  "segments": [
                    {
                      "speaker": "Анна",
                      "startMs": 1000,
                      "endMs": 3000,
                      "rawText": "ну привет",
                      "cleanText": "Привет!"
                    },
                    {
                      "speaker": "Иван",
                      "startMs": 62500,
                      "endMs": 65250,
                      "rawText": "как дела",
                      "cleanText": "Как дела?"
                    }
                  ]
                }
            """.trimIndent(),
            durationMs = 70_000L,
            providerLabel = "Gemini"
        )

        val item = RecordingItem(
            title = parsed.suggestedTitle,
            filePath = "/tmp/srt.m4a",
            durationMs = 70_000L,
            createdAtEpochMs = 0L,
            status = RecordingStatus.READY,
            segments = parsed.segments,
            aiSummary = parsed.summary
        )

        val srt = TranscriptExporter.toSrt(item, cleanMode = true)
        val expected = """
            1
            00:00:01,000 --> 00:00:03,000
            Анна: Привет!

            2
            00:01:02,500 --> 00:01:05,250
            Иван: Как дела?
        """.trimIndent().replace("\r\n", "\n")

        assertEquals(expected, srt.replace("\r\n", "\n"))
    }

    @Test
    fun geminiModelsParserFiltersAndSortsNewestFirst() {
        val apiJson = """
            {
              "models": [
                {
                  "name": "models/text-embedding-004",
                  "displayName": "Text Embedding",
                  "supportedGenerationMethods": ["embedContent"]
                },
                {
                  "name": "models/gemini-2.0-flash",
                  "displayName": "Gemini 2.0 Flash",
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemini-3-flash-preview",
                  "displayName": "Gemini 3 Flash Preview",
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemini-2.5-pro",
                  "displayName": "Gemini 2.5 Pro",
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemma-3-27b-it",
                  "displayName": "Gemma 3 27B",
                  "supportedGenerationMethods": ["generateContent"]
                }
              ]
            }
        """.trimIndent()

        val (parsed, next) = GeminiTranscriptionClient.parseModelsPage(apiJson)
        val sorted = GeminiTranscriptionClient.sortGeminiModels(parsed)

        assertEquals(null, next)
        assertEquals(4, sorted.size)
        // Recommended models come first, followed by preview/text models
        assertEquals("gemini-2.5-pro", sorted[0].id)
        assertTrue(sorted[0].isRecommended)
        assertEquals("gemini-2.0-flash", sorted[1].id)
        assertEquals("gemini-3-flash-preview", sorted[2].id)
        assertEquals("gemma-3-27b-it", sorted[3].id)
        assertEquals("Текстовая модель", sorted[3].badge)
    }

    @Test
    fun deepSeekModelsParserExtractsChatAndReasoner() {
        val dsJson = """
            {
              "object": "list",
              "data": [
                {"id": "deepseek-chat", "object": "model"},
                {"id": "deepseek-reasoner", "object": "model"}
              ]
            }
        """.trimIndent()
        val parsed = DeepSeekTranscriptionClient.parseModelsJson(dsJson)
        assertEquals(2, parsed.size)
        assertEquals("deepseek-chat", parsed[0].id)
        assertEquals("DeepSeek Chat (V3)", parsed[0].displayName)
        assertEquals("deepseek-reasoner", parsed[1].id)
    }

    @Test
    fun resolvesAudioMimeTypesAndParsesFilesApiMetadata() {
        assertEquals("audio/ogg", GeminiTranscriptionClient.resolveAudioMimeType("voice.ogg"))
        assertEquals("audio/ogg", GeminiTranscriptionClient.resolveAudioMimeType("msg.OPUS"))
        assertEquals("audio/mp3", GeminiTranscriptionClient.resolveAudioMimeType("podcast.mp3"))
        assertEquals("audio/wav", GeminiTranscriptionClient.resolveAudioMimeType("raw.wav"))
        assertEquals("audio/mp4", GeminiTranscriptionClient.resolveAudioMimeType("rec.m4a"))

        val filesJson = """
            {
              "file": {
                "name": "files/abc123",
                "uri": "https://generativelanguage.googleapis.com/v1beta/files/abc123",
                "state": "PROCESSING"
              }
            }
        """.trimIndent()
        val meta = GeminiTranscriptionClient.parseUploadedFileMetadata(filesJson)
        assertEquals("https://generativelanguage.googleapis.com/v1beta/files/abc123", meta.uri)
        assertEquals("PROCESSING", meta.state)
    }

    @Test
    fun localClientParsesWhisperSegmentsAndStripsThinkingTags() {
        val whisperJson = """
            {
              "language": "ru",
              "segments": [
                {"text": " Привет, проверим офлайн. ", "t0": 150, "t1": 2400},
                {"text": "   ", "t0": 2400, "t1": 2600},
                {"text": "Отлично работает!", "t0": 2700, "t1": 6500}
              ]
            }
        """.trimIndent()

        val segs = LocalAiTranscriptionClient.parseWhisperSegmentsJson(whisperJson, durationMs = 5000L)
        assertEquals(2, segs.size)
        assertEquals("Привет, проверим офлайн.", segs[0].rawText)
        assertEquals(150L, segs[0].startMs)
        assertEquals("Отлично работает!", segs[1].rawText)
        assertEquals(5000L, segs[1].endMs)

        val qwenWithThink = "<think>\nдумаю про json...\n</think>\n{\"title\":\"Тест\"}"
        assertEquals("{\"title\":\"Тест\"}", LocalAiTranscriptionClient.stripThinkingTags(qwenWithThink))
    }
}
