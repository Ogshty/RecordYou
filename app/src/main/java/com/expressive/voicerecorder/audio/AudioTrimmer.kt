package com.expressive.voicerecorder.audio

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * Losslessly trims an audio file (M4A/AAC/MP4/OGG where supported by MediaMuxer)
 * between [startMs] and [endMs] without re-encoding.
 */
object AudioTrimmer {

    fun trimAudio(
        sourceFile: File,
        destFile: File,
        startMs: Long,
        endMs: Long
    ): Long {
        require(sourceFile.exists()) { "Исходный файл не найден" }
        require(endMs > startMs + 300L) { "Выбранный фрагмент слишком короткий" }

        val extractor = MediaExtractor()
        extractor.setDataSource(sourceFile.absolutePath)

        var audioTrack = -1
        var format: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val fmt = extractor.getTrackFormat(i)
            if (fmt.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                audioTrack = i
                format = fmt
                break
            }
        }
        require(audioTrack >= 0 && format != null) { "Аудиодорожка не найдена" }

        extractor.selectTrack(audioTrack)
        val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
        val outputFormat = if (mime.contains("ogg") || mime.contains("opus")) {
            MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG
        } else {
            MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
        }

        destFile.parentFile?.mkdirs()
        val muxer = MediaMuxer(destFile.absolutePath, outputFormat)
        val muxerTrack = muxer.addTrack(format)
        muxer.start()

        val startUs = startMs.coerceAtLeast(0L) * 1000L
        val endUs = endMs * 1000L
        extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

        val maxBuf = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
            format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(64 * 1024)
        } else {
            256 * 1024
        }
        val buffer = ByteBuffer.allocate(maxBuf)
        val bufferInfo = MediaCodec.BufferInfo()
        var firstSampleUs = -1L
        var lastSampleUs = 0L

        try {
            while (true) {
                bufferInfo.offset = 0
                bufferInfo.size = extractor.readSampleData(buffer, 0)
                if (bufferInfo.size < 0) break

                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs > endUs) break
                if (sampleTimeUs >= startUs) {
                    if (firstSampleUs < 0L) firstSampleUs = sampleTimeUs
                    val relativeUs = (sampleTimeUs - firstSampleUs).coerceAtLeast(0L)
                    lastSampleUs = relativeUs
                    bufferInfo.presentationTimeUs = relativeUs
                    bufferInfo.flags = extractor.sampleFlags
                    muxer.writeSampleData(muxerTrack, buffer, bufferInfo)
                }
                extractor.advance()
            }
        } finally {
            runCatching { muxer.stop() }
            runCatching { muxer.release() }
            runCatching { extractor.release() }
        }

        val resultingMs = (lastSampleUs / 1000L).coerceAtLeast(endMs - startMs)
        return resultingMs
    }
}
