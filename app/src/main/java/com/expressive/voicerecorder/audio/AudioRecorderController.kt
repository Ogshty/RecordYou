package com.expressive.voicerecorder.audio

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import com.expressive.voicerecorder.model.AudioQuality
import com.expressive.voicerecorder.model.BookmarkMarker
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
import java.io.File

data class RecorderState(
    val isRecording: Boolean = false,
    val isPaused: Boolean = false,
    val elapsedMs: Long = 0L,
    val currentLevel: Float = 0.06f,
    val livePeaks: List<Float> = emptyList(),
    val bookmarks: List<BookmarkMarker> = emptyList(),
    val outputFilePath: String? = null,
    val error: String? = null
)

data class FinishedRecording(
    val filePath: String,
    val durationMs: Long,
    val peaks: List<Float>,
    val bookmarks: List<BookmarkMarker>
)

class AudioRecorderController(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var recorder: MediaRecorder? = null
    private var meterJob: Job? = null

    private var activeSegmentStartMs: Long = 0L
    private var accumulatedActiveMs: Long = 0L

    private val _state = MutableStateFlow(RecorderState())
    val state: StateFlow<RecorderState> = _state.asStateFlow()

    fun startRecording(outputFile: File, quality: AudioQuality = AudioQuality.STANDARD): Boolean {
        stopInternal(deleteFile = true)
        outputFile.parentFile?.mkdirs()

        return try {
            val instance = createMediaRecorder().apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(quality.sampleRate)
                setAudioEncodingBitRate(quality.bitRate)
                setOutputFile(outputFile.absolutePath)
                prepare()
                start()
            }
            recorder = instance
            accumulatedActiveMs = 0L
            activeSegmentStartMs = SystemClock.elapsedRealtime()
            _state.value = RecorderState(
                isRecording = true,
                isPaused = false,
                elapsedMs = 0L,
                currentLevel = 0.08f,
                livePeaks = emptyList(),
                bookmarks = emptyList(),
                outputFilePath = outputFile.absolutePath,
                error = null
            )
            startMeteringLoop()
            true
        } catch (e: Exception) {
            stopInternal(deleteFile = true)
            _state.update { it.copy(error = e.localizedMessage ?: "Не удалось запустить запись") }
            false
        }
    }

    fun pauseRecording() {
        val current = _state.value
        if (!current.isRecording || current.isPaused) return
        try {
            recorder?.pause()
            accumulatedActiveMs += (SystemClock.elapsedRealtime() - activeSegmentStartMs).coerceAtLeast(0L)
            _state.update {
                it.copy(
                    isPaused = true,
                    elapsedMs = accumulatedActiveMs,
                    currentLevel = 0.06f
                )
            }
        } catch (e: Exception) {
            _state.update { it.copy(error = e.localizedMessage ?: "Ошибка паузы") }
        }
    }

    fun resumeRecording() {
        val current = _state.value
        if (!current.isRecording || !current.isPaused) return
        try {
            recorder?.resume()
            activeSegmentStartMs = SystemClock.elapsedRealtime()
            _state.update { it.copy(isPaused = false) }
        } catch (e: Exception) {
            _state.update { it.copy(error = e.localizedMessage ?: "Ошибка возобновления") }
        }
    }

    fun togglePauseResume() {
        if (_state.value.isPaused) resumeRecording() else pauseRecording()
    }

    fun addBookmark(label: String = "") {
        val current = _state.value
        if (!current.isRecording) return
        val timestamp = currentElapsedMs()
        val index = current.bookmarks.size + 1
        val marker = BookmarkMarker(
            timestampMs = timestamp,
            label = label.ifBlank { "Метка #$index" }
        )
        _state.update { it.copy(bookmarks = it.bookmarks + marker) }
    }

    fun finishRecording(): FinishedRecording? {
        val current = _state.value
        val path = current.outputFilePath ?: return null
        val duration = currentElapsedMs().coerceAtLeast(400L)
        val peaks = WaveformUtils.resamplePeaks(current.livePeaks, 72)
        val bookmarks = current.bookmarks

        stopInternal(deleteFile = false)
        return FinishedRecording(
            filePath = path,
            durationMs = duration,
            peaks = peaks,
            bookmarks = bookmarks
        )
    }

    fun cancelRecording() {
        stopInternal(deleteFile = true)
    }

    fun release() {
        stopInternal(deleteFile = false)
    }

    private fun currentElapsedMs(): Long {
        val current = _state.value
        if (!current.isRecording) return current.elapsedMs
        return if (current.isPaused) {
            accumulatedActiveMs
        } else {
            accumulatedActiveMs + (SystemClock.elapsedRealtime() - activeSegmentStartMs).coerceAtLeast(0L)
        }
    }

    private fun startMeteringLoop() {
        meterJob?.cancel()
        meterJob = scope.launch {
            while (isActive) {
                val st = _state.value
                if (!st.isRecording) break
                if (!st.isPaused) {
                    val amp = try {
                        recorder?.maxAmplitude ?: 0
                    } catch (_: Exception) {
                        0
                    }
                    val level = WaveformUtils.normalizeMediaRecorderAmplitude(amp)
                    val elapsed = currentElapsedMs()
                    _state.update { prev ->
                        val updatedPeaks = (prev.livePeaks + level).takeLast(140)
                        prev.copy(
                            elapsedMs = elapsed,
                            currentLevel = level,
                            livePeaks = updatedPeaks
                        )
                    }
                }
                delay(45L)
            }
        }
    }

    private fun stopInternal(deleteFile: Boolean) {
        meterJob?.cancel()
        meterJob = null
        val path = _state.value.outputFilePath
        try {
            recorder?.apply {
                try {
                    stop()
                } catch (_: Exception) {
                }
                reset()
                release()
            }
        } catch (_: Exception) {
        } finally {
            recorder = null
        }

        if (deleteFile && path != null) {
            runCatching { File(path).delete() }
        }
        _state.value = RecorderState()
    }

    @Suppress("DEPRECATION")
    private fun createMediaRecorder(): MediaRecorder {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            MediaRecorder()
        }
    }
}
