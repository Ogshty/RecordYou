package com.expressive.voicerecorder.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveformUtilsTest {

    @Test
    fun normalizeAmplitudeRespectsBounds() {
        assertEquals(0.06f, WaveformUtils.normalizeMediaRecorderAmplitude(0), 0.001f)
        assertEquals(1.0f, WaveformUtils.normalizeMediaRecorderAmplitude(32767), 0.001f)
        val mid = WaveformUtils.normalizeMediaRecorderAmplitude(4096)
        assertTrue(mid > 0.3f && mid < 0.95f)
    }

    @Test
    fun resamplePeaksDownsamplesUsingMaxPooling() {
        val peaks = listOf(0.1f, 0.9f, 0.2f, 0.3f, 0.8f, 0.1f)
        val downsampled = WaveformUtils.resamplePeaks(peaks, 3)
        assertEquals(3, downsampled.size)
        assertEquals(0.9f, downsampled[0], 0.01f)
        assertEquals(0.3f, downsampled[1], 0.01f)
        assertEquals(0.8f, downsampled[2], 0.01f)
    }

    @Test
    fun resamplePeaksHandlesEmptyAndUpsampling() {
        assertEquals(10, WaveformUtils.resamplePeaks(emptyList(), 10).size)
        val upsampled = WaveformUtils.resamplePeaks(listOf(0.2f, 0.8f), 3)
        assertEquals(3, upsampled.size)
        assertEquals(0.2f, upsampled[0], 0.01f)
        assertEquals(0.5f, upsampled[1], 0.01f)
        assertEquals(0.8f, upsampled[2], 0.01f)
    }

    @Test
    fun formatDurationAndStopwatchWorkCorrectly() {
        assertEquals("01:05", WaveformUtils.formatDurationMs(65_000L))
        assertEquals("1:01:05", WaveformUtils.formatDurationMs(3_665_000L))
        assertEquals("00:12.4", WaveformUtils.formatStopwatchMs(12_450L))
    }

    @Test
    fun pcmResamplerDownmixesStereoTo16kMono() {
        val sourceFrames = 480
        val stereoShorts = ShortArray(sourceFrames * 2) { 1000 }
        val bytes = ByteArray(stereoShorts.size * 2)
        java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(stereoShorts)

        val mono16k = com.expressive.voicerecorder.ai.PcmAudioTools.downmixAndResampleTo16k(
            rawPcmBytes = bytes,
            sourceSampleRate = 48000,
            sourceChannels = 2
        )
        assertEquals(160, mono16k.size)
        assertEquals(1000, mono16k[0].toInt())
    }

    @Test
    fun findSkipTargetMsSkipsConsecutiveSilenceAndIgnoresSingleDipAndTrailingSilence() {
        // 10 bars over 10_000 ms (each bar = 1000 ms)
        // idx:   0     1     2     3     4     5     6     7     8     9
        val peaks = listOf(0.8f, 0.05f, 0.08f, 0.09f, 0.7f, 0.05f, 0.7f, 0.05f, 0.04f, 0.03f)

        // Active loud bar -> returns null
        assertNull(AudioPlayerController.findSkipTargetMs(positionMs = 200L, durationMs = 10_000L, peaks = peaks))

        // Consecutive silence at idx 1..3 -> jumps to idx 4 (4000 ms)
        assertEquals(4_000L, AudioPlayerController.findSkipTargetMs(positionMs = 1_200L, durationMs = 10_000L, peaks = peaks))

        // Single-bar dip at idx 5 -> returns null so brief pauses stay natural
        assertNull(AudioPlayerController.findSkipTargetMs(positionMs = 5_100L, durationMs = 10_000L, peaks = peaks))

        // Trailing silence at idx 7..9 -> returns null (nothing left to jump to)
        assertNull(AudioPlayerController.findSkipTargetMs(positionMs = 7_100L, durationMs = 10_000L, peaks = peaks))
    }

    @Test
    fun wavHeaderHasExactRiffPcm16Mono16kMetadata() {
        val header = com.expressive.voicerecorder.ai.PcmAudioTools.buildWavHeader(pcmDataSize = 32000)
        assertEquals(44, header.size)
        assertEquals("RIFF", String(header.copyOfRange(0, 4), Charsets.US_ASCII))
        assertEquals("WAVE", String(header.copyOfRange(8, 12), Charsets.US_ASCII))
        assertEquals("fmt ", String(header.copyOfRange(12, 16), Charsets.US_ASCII))
        assertEquals("data", String(header.copyOfRange(36, 40), Charsets.US_ASCII))
        val bb = java.nio.ByteBuffer.wrap(header).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(32036, bb.getInt(4))
        assertEquals(1, bb.getShort(20).toInt())
        assertEquals(1, bb.getShort(22).toInt())
        assertEquals(16000, bb.getInt(24))
        assertEquals(16, bb.getShort(34).toInt())
        assertEquals(32000, bb.getInt(40))
    }
}
