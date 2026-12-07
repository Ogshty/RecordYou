package com.expressive.voicerecorder.ai

import com.expressive.voicerecorder.model.BookmarkMarker
import com.expressive.voicerecorder.model.EditorialStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class LocalModelsAndRefinerTest {

    @Test
    fun localEditorialRefinerRemovesFillersAndFixesCapitalization() {
        val raw = "ну, э-э, как бы нужно завтра отправить отчёт, типа всё готово"
        val clean = LocalEditorialRefiner.cleanText(raw, removeFillers = true, style = EditorialStyle.CLEAN)

        assertFalse(clean.contains("э-э", ignoreCase = true))
        assertFalse(clean.contains("типа", ignoreCase = true))
        assertTrue(clean.startsWith("Нужно") || clean.startsWith("Завтра"))
        assertTrue(clean.endsWith("."))
    }

    @Test
    fun localEditorialRefinerFaithfulModeKeepsWording() {
        val raw = "ну как бы привет. как дела"
        val clean = LocalEditorialRefiner.cleanText(raw, removeFillers = true, style = EditorialStyle.FAITHFUL)
        assertTrue(clean.contains("как бы"))
        assertTrue(clean.contains("Как дела."))
    }

    @Test
    fun localEditorialRefinerExtractsActionItemsAndSummary() {
        val result = LocalEditorialRefiner.buildRefinedResult(
            rawSegments = listOf(
                (0L..3000L) to "привет, обсуждаем релиз",
                (3000L..7000L) to "нужно проверить микрофон и отправить сборку"
            ),
            bookmarks = listOf(BookmarkMarker(timestampMs = 3500L, label = "Важно")),
            removeFillers = true,
            style = EditorialStyle.BUSINESS,
            providerLabel = "Android On-Device"
        )

        assertEquals(2, result.segments.size)
        assertTrue(result.summary.actionItems.any { it.contains("проверить микрофон", ignoreCase = true) })
        assertTrue(result.summary.summary.contains("Отмечено меток: 1"))
    }

    @Test
    fun pcmResamplerAndWavHeaderWorkCorrectly() {
        // 480 frames at 48kHz stereo -> should resample to ~160 frames at 16kHz mono
        val sourceFrames = 480
        val stereoShorts = ShortArray(sourceFrames * 2) { 1000 }
        val bytes = ByteArray(stereoShorts.size * 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(stereoShorts)

        val mono16k = PcmAudioTools.downmixAndResampleTo16k(
            rawPcmBytes = bytes,
            sourceSampleRate = 48000,
            sourceChannels = 2
        )
        assertEquals(160, mono16k.size)
        assertEquals(1000, mono16k[0].toInt())

        val wav = LocalServerTranscriptionClient.wrapPcm16kMonoAsWav(ByteArray(320))
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals(44 + 320, wav.size)
    }

    @Test
    fun editorialPromptReflectsBusinessStyle() {
        val prompt = AiTranscriptionParser.buildEditorialSystemPrompt(
            language = "ru",
            removeFillers = true,
            diarizeSpeakers = true,
            durationMs = 10_000L,
            style = EditorialStyle.BUSINESS
        )
        assertTrue(prompt.contains("деловой протокол"))
    }
}
