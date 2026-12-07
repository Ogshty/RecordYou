package com.expressive.voicerecorder.audio

import org.junit.Assert.assertEquals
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
}
