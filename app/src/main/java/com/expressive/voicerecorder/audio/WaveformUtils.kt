package com.expressive.voicerecorder.audio

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

object WaveformUtils {

    /**
     * Converts Android MediaRecorder maxAmplitude (0..32767) into a perceptually smooth
     * logarithmic value in [0.06f..1.0f] suitable for expressive UI waveforms.
     */
    fun normalizeMediaRecorderAmplitude(maxAmplitude: Int): Float {
        if (maxAmplitude <= 0) return 0.06f
        val clamped = maxAmplitude.coerceIn(1, 32767)
        val db = 20.0 * log10(clamped.toDouble() / 32767.0) // -90 dB .. 0 dB
        val normalized = ((db + 55.0) / 55.0).toFloat()
        return normalized.coerceIn(0.06f, 1.0f)
    }

    /**
     * Downsamples or upsamples an arbitrary list of waveform peaks to [targetCount] bars
     * using peak-max pooling when shrinking and linear interpolation when expanding.
     */
    fun resamplePeaks(peaks: List<Float>, targetCount: Int): List<Float> {
        if (targetCount <= 0) return emptyList()
        if (peaks.isEmpty()) return List(targetCount) { 0.12f }
        if (peaks.size == targetCount) return peaks.map { it.coerceIn(0.06f, 1f) }

        if (peaks.size > targetCount) {
            val step = peaks.size.toFloat() / targetCount
            return List(targetCount) { idx ->
                val start = (idx * step).toInt().coerceIn(0, peaks.lastIndex)
                val end = (((idx + 1) * step).toInt()).coerceIn(start + 1, peaks.size)
                var maxPeak = 0.06f
                for (i in start until end) {
                    maxPeak = max(maxPeak, peaks[i])
                }
                maxPeak.coerceIn(0.06f, 1f)
            }
        }

        return List(targetCount) { idx ->
            val pos = idx.toFloat() * (peaks.size - 1) / max(1, targetCount - 1)
            val low = pos.toInt().coerceIn(0, peaks.lastIndex)
            val high = min(low + 1, peaks.lastIndex)
            val frac = pos - low
            val interpolated = peaks[low] * (1f - frac) + peaks[high] * frac
            interpolated.coerceIn(0.06f, 1f)
        }
    }

    fun formatDurationMs(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%02d:%02d".format(minutes, seconds)
        }
    }

    fun formatStopwatchMs(ms: Long): String {
        val safeMs = ms.coerceAtLeast(0L)
        val totalSeconds = safeMs / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        val tenths = (safeMs % 1000L) / 100L
        return "%02d:%02d.%d".format(minutes, seconds, tenths)
    }
}
