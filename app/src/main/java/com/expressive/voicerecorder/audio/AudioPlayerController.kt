package com.expressive.voicerecorder.audio

import android.media.MediaPlayer
import android.media.PlaybackParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlayerState(
    val activeRecordingId: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val skipSilence: Boolean = false,
    val error: String? = null
) {
    val progress: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

class AudioPlayerController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaPlayer: MediaPlayer? = null
    private var tickerJob: Job? = null
    private var activePeaks: List<Float> = emptyList()
    private var lastSkipJumpAtMs: Long = -1L

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    fun togglePlay(
        recordingId: String,
        filePath: String,
        fallbackDurationMs: Long,
        peaks: List<Float> = emptyList()
    ) {
        if (peaks.isNotEmpty()) activePeaks = peaks
        val current = _state.value
        if (current.activeRecordingId == recordingId && mediaPlayer != null) {
            if (current.isPlaying) pause() else resume()
            return
        }
        startNewTrack(recordingId, filePath, fallbackDurationMs, startImmediately = true)
    }

    fun prepareTrack(
        recordingId: String,
        filePath: String,
        fallbackDurationMs: Long,
        peaks: List<Float> = emptyList()
    ) {
        if (peaks.isNotEmpty()) activePeaks = peaks
        if (_state.value.activeRecordingId == recordingId && mediaPlayer != null) return
        startNewTrack(recordingId, filePath, fallbackDurationMs, startImmediately = false)
    }

    fun toggleSkipSilence() {
        _state.update { it.copy(skipSilence = !it.skipSilence) }
    }

    fun seekTo(positionMs: Long) {
        val mp = mediaPlayer ?: return
        val duration = _state.value.durationMs
        val clamped = positionMs.coerceIn(0L, duration.coerceAtLeast(0L))
        try {
            mp.seekTo(clamped.toInt())
            _state.update { it.copy(positionMs = clamped) }
        } catch (_: Exception) {
        }
    }

    fun seekBy(deltaMs: Long) {
        seekTo(_state.value.positionMs + deltaMs)
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.5f)
        _state.update { it.copy(speed = clamped) }
        val mp = mediaPlayer ?: return
        try {
            val wasPlaying = mp.isPlaying
            mp.playbackParams = PlaybackParams().setSpeed(clamped)
            if (!wasPlaying) {
                mp.pause()
            }
        } catch (_: Exception) {
        }
    }

    fun pause() {
        val mp = mediaPlayer ?: return
        try {
            if (mp.isPlaying) mp.pause()
            _state.update { it.copy(isPlaying = false, positionMs = mp.currentPosition.toLong()) }
        } catch (_: Exception) {
        }
    }

    fun resume() {
        val mp = mediaPlayer ?: return
        try {
            mp.start()
            applySpeedIfSupported(mp, _state.value.speed)
            _state.update { it.copy(isPlaying = true) }
            startTicker()
        } catch (_: Exception) {
        }
    }

    fun stopAndReset() {
        tickerJob?.cancel()
        tickerJob = null
        lastSkipJumpAtMs = -1L
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
        _state.value = PlayerState(
            speed = _state.value.speed,
            skipSilence = _state.value.skipSilence
        )
    }

    private fun startNewTrack(
        recordingId: String,
        filePath: String,
        fallbackDurationMs: Long,
        startImmediately: Boolean
    ) {
        val speed = _state.value.speed
        val skip = _state.value.skipSilence
        stopAndReset()
        try {
            val mp = MediaPlayer().apply {
                setDataSource(filePath)
                prepare()
            }
            mediaPlayer = mp
            val realDuration = mp.duration.toLong().takeIf { it > 0L } ?: fallbackDurationMs
            mp.setOnCompletionListener {
                _state.update { it.copy(isPlaying = false, positionMs = 0L) }
                try {
                    mp.seekTo(0)
                } catch (_: Exception) {
                }
            }
            _state.value = PlayerState(
                activeRecordingId = recordingId,
                isPlaying = false,
                positionMs = 0L,
                durationMs = realDuration,
                speed = speed,
                skipSilence = skip,
                error = null
            )
            if (startImmediately) {
                resume()
            }
        } catch (e: Exception) {
            _state.value = PlayerState(
                activeRecordingId = recordingId,
                durationMs = fallbackDurationMs,
                speed = speed,
                skipSilence = skip,
                error = e.localizedMessage ?: "Не удалось открыть аудиофайл"
            )
        }
    }

    private fun applySpeedIfSupported(mp: MediaPlayer, speed: Float) {
        if (speed == 1.0f) return
        try {
            mp.playbackParams = PlaybackParams().setSpeed(speed)
        } catch (_: Exception) {
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                val mp = mediaPlayer ?: break
                val playing = try {
                    mp.isPlaying
                } catch (_: Exception) {
                    false
                }
                if (playing) {
                    var pos = try {
                        mp.currentPosition.toLong()
                    } catch (_: Exception) {
                        _state.value.positionMs
                    }
                    val dur = _state.value.durationMs
                    if (_state.value.skipSilence && dur > 2000L && activePeaks.size >= 8) {
                        val nextActive = findSkipTargetMs(pos, dur, activePeaks)
                        if (nextActive != null && nextActive > pos + 450L && pos != lastSkipJumpAtMs) {
                            lastSkipJumpAtMs = nextActive
                            runCatching { mp.seekTo(nextActive.toInt()) }
                            pos = nextActive
                        }
                    }
                    _state.update { it.copy(positionMs = pos, isPlaying = true) }
                } else if (_state.value.isPlaying) {
                    _state.update { it.copy(isPlaying = false) }
                    break
                } else {
                    break
                }
                delay(45L)
            }
        }
    }

    companion object {
        internal fun findSkipTargetMs(
            positionMs: Long,
            durationMs: Long,
            peaks: List<Float>,
            silenceThreshold: Float = 0.13f
        ): Long? {
            if (durationMs <= 0L || peaks.isEmpty()) return null
            val idx = ((positionMs.toFloat() / durationMs.toFloat()) * peaks.size)
                .toInt()
                .coerceIn(0, peaks.lastIndex)
            if (peaks[idx] >= silenceThreshold) return null
            // Require at least 2 consecutive quiet bars before skipping so short pauses sound natural
            if (idx + 1 >= peaks.size || peaks[idx + 1] >= silenceThreshold) return null

            var nextIdx = idx + 1
            while (nextIdx < peaks.size && peaks[nextIdx] < silenceThreshold) {
                nextIdx++
            }
            if (nextIdx >= peaks.size) return null
            val targetMs = ((nextIdx.toFloat() / peaks.size.toFloat()) * durationMs).toLong()
            return targetMs.coerceIn(0L, durationMs)
        }
    }
}
