package com.expressive.voicerecorder.ai

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.expressive.voicerecorder.model.AiSettings
import com.expressive.voicerecorder.model.BookmarkMarker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.min

/**
 * Completely offline on-device transcription pipeline:
 * 1) Decodes recorded M4A/AAC file via MediaExtractor + MediaCodec into 16kHz Mono PCM.
 * 2) Splits into natural pause-aligned chunks (<= 22s) and feeds each chunk via
 *    EXTRA_AUDIO_SOURCE into Android's On-Device SpeechRecognizer (API 33+).
 * 3) Refines raw text on-device using Gemini Nano (Pixel AICore) if available,
 *    with automatic fallback to LocalEditorialRefiner.
 */
class OnDeviceTranscriptionClient(
    private val context: Context,
    private val settings: AiSettings,
    private val nanoRefiner: GeminiNanoRefiner = GeminiNanoRefiner()
) : AiTranscriptionClient {

    override suspend fun transcribeAndRefine(
        audioFile: File,
        durationMs: Long,
        bookmarks: List<BookmarkMarker>
    ): AiTranscriptionResult {
        val rawSegments = extractRawSegmentsOnDevice(audioFile)

        if (rawSegments.isEmpty()) {
            throw IllegalStateException("На записи не удалось распознать речь. Проверьте громкость или выберите Gemini.")
        }

        if (settings.useGeminiNanoOnDevice) {
            val nanoResult = nanoRefiner.tryRefineTranscript(
                rawSegments = rawSegments,
                durationMs = durationMs,
                bookmarks = bookmarks,
                settings = settings
            )
            if (nanoResult != null && nanoResult.segments.isNotEmpty()) {
                return nanoResult
            }
        }

        return LocalEditorialRefiner.buildRefinedResult(
            rawSegments = rawSegments,
            bookmarks = bookmarks,
            removeFillers = settings.removeFillers,
            style = settings.editorialStyle,
            providerLabel = "Android On-Device + Локальный редактор"
        )
    }

    suspend fun extractRawSegmentsOnDevice(audioFile: File): List<Pair<LongRange, String>> {
        require(audioFile.exists()) { "Аудиофайл не найден" }
        require(Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            "Локальная расшифровка аудиофайлов через системный движок требует Android 13+"
        }
        val onDeviceOk = SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        val systemSpeechOk = SpeechRecognizer.isRecognitionAvailable(context)
        require(onDeviceOk || systemSpeechOk) {
            "Системное распознавание речи недоступно. Проверьте языковые пакеты Google в настройках Android или выберите Gemini."
        }

        val pcm16k = withContext(Dispatchers.IO) {
            PcmAudioTools.decodeFileTo16kMonoPcm(audioFile)
        }
        Log.d("RecordYouAI", "Decoded PCM16k bytes=${pcm16k.size} file=${audioFile.name}")
        require(pcm16k.isNotEmpty()) { "Не удалось декодировать аудиодорожку в PCM" }

        val chunks = PcmAudioTools.splitIntoChunks(pcm16k)
        val rawSegments = mutableListOf<Pair<LongRange, String>>()

        for ((idx, chunk) in chunks.withIndex()) {
            val recognized = recognizeChunkOnDevice(chunk.pcmBytes, useOnDevice = onDeviceOk)
            Log.d("RecordYouAI", "OnDevice chunk[$idx] ${chunk.startMs}..${chunk.endMs}ms -> '$recognized'")
            if (recognized.isNotBlank()) {
                rawSegments.add((chunk.startMs..chunk.endMs) to recognized)
            }
        }
        return rawSegments
    }

    private suspend fun recognizeChunkOnDevice(pcmBytes: ByteArray, useOnDevice: Boolean): String =
        withContext(Dispatchers.Main.immediate) {
            val pipe = ParcelFileDescriptor.createPipe()
            val readEnd = pipe[0]
            val writeEnd = pipe[1]

            // Feed PCM bytes in background at paced speed (~1.6x real-time) so SODA buffer never overflows
            val feederJob = launch(Dispatchers.IO) {
                ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { out ->
                    val frameSize = 640 // 20ms of 16kHz 16-bit mono
                    var offset = 0
                    while (offset < pcmBytes.size) {
                        val len = min(frameSize, pcmBytes.size - offset)
                        out.write(pcmBytes, offset, len)
                        offset += len
                        delay(12L)
                    }
                    out.flush()
                }
            }

            try {
                suspendCancellableCoroutine { cont ->
                    val recognizer = if (useOnDevice) {
                        SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                    } else {
                        SpeechRecognizer.createSpeechRecognizer(context)
                    }
                    var finished = false
                    var lastPartial = ""

                    fun cleanup() {
                        runCatching { recognizer.destroy() }
                        runCatching { readEnd.close() }
                        feederJob.cancel()
                    }

                    cont.invokeOnCancellation { cleanup() }

                    recognizer.setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {}
                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB: Float) {}
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {}
                        override fun onPartialResults(partialResults: Bundle?) {
                            val partial = partialResults
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull { it.isNotBlank() }
                                .orEmpty()
                            if (partial.isNotBlank()) {
                                lastPartial = partial
                                Log.d("RecordYouAI", "OnDevice partial='$partial'")
                            }
                        }
                        override fun onEvent(eventType: Int, params: Bundle?) {}

                        override fun onResults(results: Bundle?) {
                            if (finished) return
                            finished = true
                            val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                            Log.d("RecordYouAI", "OnDevice final list=$list lastPartial='$lastPartial'")
                            val text = list.firstOrNull { it.isNotBlank() }.orEmpty().ifBlank { lastPartial }
                            cleanup()
                            if (cont.isActive) cont.resume(text)
                        }

                        override fun onError(error: Int) {
                            if (finished) return
                            finished = true
                            Log.w("RecordYouAI", "OnDevice error=$error lastPartial='$lastPartial'")
                            cleanup()
                            if (lastPartial.isNotBlank()) {
                                if (cont.isActive) cont.resume(lastPartial)
                            } else if (error == SpeechRecognizer.ERROR_NO_MATCH ||
                                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                            ) {
                                if (cont.isActive) cont.resume("")
                            } else if (cont.isActive) {
                                cont.resumeWithException(
                                    IllegalStateException("Ошибка офлайн-распознавания (код $error). Проверьте языковой пакет на устройстве.")
                                )
                            }
                        }
                    })

                    val langTag = when (settings.language) {
                        "ru" -> "ru-RU"
                        "en" -> "en-US"
                        else -> "ru-RU"
                    }

                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
                        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readEnd)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    }
                    recognizer.startListening(intent)
                }
            } finally {
                feederJob.cancel()
                runCatching { readEnd.close() }
                runCatching { writeEnd.close() }
            }
        }
}

data class PcmChunk(
    val startMs: Long,
    val endMs: Long,
    val pcmBytes: ByteArray
)

object PcmAudioTools {

    fun decodeFileTo16kMonoPcm(audioFile: File): ByteArray {
        val extractor = MediaExtractor()
        extractor.setDataSource(audioFile.absolutePath)

        var trackIndex = -1
        var inputFormat: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val fmt = extractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith("audio/")) {
                trackIndex = i
                inputFormat = fmt
                break
            }
        }
        require(trackIndex >= 0 && inputFormat != null) { "В файле не найдена аудиодорожка" }

        extractor.selectTrack(trackIndex)
        val mime = inputFormat.getString(MediaFormat.KEY_MIME)!!
        var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(inputFormat, null, null, 0)
        codec.start()

        val rawPcmOut = ByteArrayOutputStream()
        val bufferInfo = MediaCodec.BufferInfo()
        var sawInputEos = false
        var sawOutputEos = false

        try {
            while (!sawOutputEos) {
                if (!sawInputEos) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf: ByteBuffer = codec.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sawInputEos = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val chunk = ByteArray(bufferInfo.size)
                            outBuf.get(chunk)
                            rawPcmOut.write(chunk)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            sawOutputEos = true
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val newFmt = codec.outputFormat
                        if (newFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = newFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (newFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = newFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { extractor.release() }
        }

        val monoShorts = downmixAndResampleTo16k(
            rawPcmBytes = rawPcmOut.toByteArray(),
            sourceSampleRate = sampleRate,
            sourceChannels = channels
        )
        val result = ByteArray(monoShorts.size * 2)
        ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(monoShorts)
        return result
    }

    internal fun downmixAndResampleTo16k(
        rawPcmBytes: ByteArray,
        sourceSampleRate: Int,
        sourceChannels: Int
    ): ShortArray {
        val shortCount = rawPcmBytes.size / 2
        if (shortCount == 0 || sourceChannels <= 0 || sourceSampleRate <= 0) return ShortArray(0)

        val shorts = ShortArray(shortCount)
        ByteBuffer.wrap(rawPcmBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)

        val frameCount = shortCount / sourceChannels
        val mono = ShortArray(frameCount)
        if (sourceChannels == 1) {
            System.arraycopy(shorts, 0, mono, 0, frameCount)
        } else {
            for (i in 0 until frameCount) {
                var sum = 0
                val base = i * sourceChannels
                for (c in 0 until sourceChannels) {
                    sum += shorts[base + c]
                }
                mono[i] = (sum / sourceChannels).toShort()
            }
        }

        if (sourceSampleRate == 16000) return mono

        val targetFrames = ((frameCount.toLong() * 16000L) / sourceSampleRate.toLong()).toInt().coerceAtLeast(1)
        val resampled = ShortArray(targetFrames)
        val ratio = (frameCount - 1).toDouble() / (targetFrames - 1).coerceAtLeast(1).toDouble()
        for (i in 0 until targetFrames) {
            val pos = i * ratio
            val low = pos.toInt().coerceIn(0, frameCount - 1)
            val high = min(low + 1, frameCount - 1)
            val frac = pos - low
            val valInterp = mono[low] * (1.0 - frac) + mono[high] * frac
            resampled[i] = valInterp.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return resampled
    }

    /**
     * Splits 16kHz 16-bit mono PCM into natural chunks of 12..22 seconds by picking
     * the quietest 100ms window near the end of each segment.
     */
    internal fun splitIntoChunks(pcm16kBytes: ByteArray): List<PcmChunk> {
        val bytesPerSecond = 32000 // 16000 Hz * 2 bytes
        val minChunkBytes = 12 * bytesPerSecond
        val maxChunkBytes = 22 * bytesPerSecond
        if (pcm16kBytes.size <= maxChunkBytes) {
            val endMs = (pcm16kBytes.size.toLong() * 1000L) / bytesPerSecond
            return listOf(PcmChunk(0L, endMs.coerceAtLeast(500L), pcm16kBytes))
        }

        val chunks = mutableListOf<PcmChunk>()
        var cursor = 0
        while (cursor < pcm16kBytes.size) {
            val remaining = pcm16kBytes.size - cursor
            val cut = if (remaining <= maxChunkBytes) {
                pcm16kBytes.size
            } else {
                findQuietestOffset(
                    bytes = pcm16kBytes,
                    searchStart = cursor + minChunkBytes,
                    searchEnd = (cursor + maxChunkBytes).coerceAtMost(pcm16kBytes.size)
                )
            }
            val alignedCut = (cut / 2) * 2
            val slice = pcm16kBytes.copyOfRange(cursor, alignedCut)
            val startMs = (cursor.toLong() * 1000L) / bytesPerSecond
            val endMs = (alignedCut.toLong() * 1000L) / bytesPerSecond
            chunks.add(PcmChunk(startMs, endMs.coerceAtLeast(startMs + 200L), slice))
            cursor = alignedCut
        }
        return chunks
    }

    private fun findQuietestOffset(bytes: ByteArray, searchStart: Int, searchEnd: Int): Int {
        val windowBytes = 3200 // 100ms
        var bestPos = searchEnd
        var bestEnergy = Long.MAX_VALUE
        var pos = (searchStart / 2) * 2
        while (pos + windowBytes <= searchEnd) {
            var energy = 0L
            var i = pos
            while (i + 1 < pos + windowBytes) {
                val sample = ((bytes[i + 1].toInt() shl 8) or (bytes[i].toInt() and 0xFF)).toShort().toInt()
                energy += abs(sample)
                i += 2
            }
            if (energy < bestEnergy) {
                bestEnergy = energy
                bestPos = pos + windowBytes / 2
            }
            pos += 1600
        }
        return bestPos
    }
}
