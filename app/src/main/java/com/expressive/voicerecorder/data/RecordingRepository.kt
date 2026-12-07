package com.expressive.voicerecorder.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.expressive.voicerecorder.ai.PcmAudioTools
import com.expressive.voicerecorder.audio.AudioTrimmer
import com.expressive.voicerecorder.audio.WaveformUtils
import com.expressive.voicerecorder.model.AiSettings
import com.expressive.voicerecorder.model.BookmarkMarker
import com.expressive.voicerecorder.model.RecordingItem
import com.expressive.voicerecorder.model.RecordingStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sqrt

class RecordingRepository(private val context: Context) {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    private val indexFile = File(context.filesDir, "recordings_index.json")
    private val recordingsDir = File(context.filesDir, "recordings").apply { mkdirs() }
    private val writeMutex = Mutex()

    private val _recordings = MutableStateFlow<List<RecordingItem>>(emptyList())
    val recordings: StateFlow<List<RecordingItem>> = _recordings.asStateFlow()

    suspend fun loadInitial() {
        val loaded = withContext(Dispatchers.IO) {
            if (!indexFile.exists()) return@withContext emptyList<RecordingItem>()
            runCatching {
                val content = indexFile.readText()
                json.decodeFromString<List<RecordingItem>>(content)
                    .map { item ->
                        if (item.status == RecordingStatus.TRANSCRIBING) {
                            item.copy(status = RecordingStatus.RAW)
                        } else item
                    }
                    .sortedByDescending { it.createdAtEpochMs }
            }.getOrElse { emptyList() }
        }
        _recordings.value = loaded
    }

    fun allocateRecordingFile(): File {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return File(recordingsDir, "rec_$stamp.m4a")
    }

    suspend fun importAudioFromUri(uri: Uri): RecordingItem = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var displayName: String? = null
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) displayName = cursor.getString(idx)
            }
        }
        val mime = resolver.getType(uri).orEmpty().lowercase()
        val ext = displayName?.substringAfterLast('.', "")?.lowercase()?.takeIf { it.isNotBlank() }
            ?: when {
                mime.contains("ogg") || mime.contains("opus") -> "ogg"
                mime.contains("mpeg") || mime.contains("mp3") -> "mp3"
                mime.contains("wav") -> "wav"
                mime.contains("webm") -> "webm"
                mime.contains("flac") -> "flac"
                else -> "m4a"
            }

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val destFile = File(recordingsDir, "imp_$stamp.$ext")
        resolver.openInputStream(uri)?.use { input ->
            destFile.outputStream().use { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalStateException("Не удалось открыть выбранный аудиофайл")

        val durationMs = extractDurationMs(destFile).coerceAtLeast(1000L)
        val peaks = extractWaveformPeaks(destFile)
        val cleanTitle = displayName
            ?.substringBeforeLast('.')
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "Импорт · ${SimpleDateFormat("d MMM, HH:mm", Locale.forLanguageTag("ru")).format(Date())}"

        RecordingItem(
            title = cleanTitle,
            filePath = destFile.absolutePath,
            durationMs = durationMs,
            createdAtEpochMs = System.currentTimeMillis(),
            status = RecordingStatus.RAW,
            waveformPeaks = peaks
        )
    }

    private fun extractDurationMs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractWaveformPeaks(file: File): List<Float> {
        return runCatching {
            val pcmBytes = PcmAudioTools.decodeFileTo16kMonoPcm(file)
            if (pcmBytes.size < 64) return@runCatching List(72) { 0.35f }
            val shortCount = pcmBytes.size / 2
            val shorts = ShortArray(shortCount)
            ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)

            val bars = 72
            val step = (shortCount / bars).coerceAtLeast(1)
            List(bars) { bar ->
                val start = bar * step
                val end = ((bar + 1) * step).coerceAtMost(shortCount)
                var sumSq = 0.0
                for (i in start until end) {
                    val v = shorts[i].toDouble()
                    sumSq += v * v
                }
                val rms = sqrt(sumSq / (end - start).coerceAtLeast(1)).toInt()
                WaveformUtils.normalizeMediaRecorderAmplitude(rms)
            }
        }.getOrElse {
            List(72) { idx -> (0.22f + 0.35f * kotlin.math.abs(kotlin.math.sin(idx * 0.45))).toFloat() }
        }
    }

    suspend fun addRecording(item: RecordingItem) {
        updateAndPersist { list ->
            listOf(item) + list.filterNot { it.id == item.id }
        }
    }

    suspend fun updateRecording(id: String, transform: (RecordingItem) -> RecordingItem) {
        updateAndPersist { list ->
            list.map { if (it.id == id) transform(it) else it }
        }
    }

    suspend fun deleteRecording(id: String) {
        var deletedPath: String? = null
        updateAndPersist { list ->
            val target = list.find { it.id == id }
            deletedPath = target?.filePath
            list.filterNot { it.id == id }
        }
        withContext(Dispatchers.IO) {
            deletedPath?.let { path -> runCatching { File(path).delete() } }
        }
    }

    suspend fun updateSegmentText(
        recordingId: String,
        segmentId: String,
        newSpeaker: String,
        newCleanText: String,
        renameAllMatchingSpeakers: Boolean = false
    ) {
        updateRecording(recordingId) { rec ->
            val targetSeg = rec.segments.find { it.id == segmentId }
            val oldSpeaker = targetSeg?.speaker
            val trimmedSpeaker = newSpeaker.trim().ifBlank { oldSpeaker ?: "Спикер 1" }
            val trimmedText = newCleanText.trim()

            rec.copy(
                segments = rec.segments.map { seg ->
                    when {
                        seg.id == segmentId -> seg.copy(
                            speaker = trimmedSpeaker,
                            cleanText = trimmedText.ifBlank { seg.cleanText }
                        )
                        renameAllMatchingSpeakers && oldSpeaker != null && seg.speaker == oldSpeaker -> {
                            seg.copy(speaker = trimmedSpeaker)
                        }
                        else -> seg
                    }
                }
            )
        }
    }

    suspend fun toggleActionItem(recordingId: String, index: Int) {
        updateRecording(recordingId) { rec ->
            val summary = rec.aiSummary ?: return@updateRecording rec
            val updatedDone = if (index in summary.completedActionIndices) {
                summary.completedActionIndices - index
            } else {
                summary.completedActionIndices + index
            }
            rec.copy(aiSummary = summary.copy(completedActionIndices = updatedDone))
        }
    }

    suspend fun trimRecording(
        recordingId: String,
        startMs: Long,
        endMs: Long
    ) {
        val current = _recordings.value.find { it.id == recordingId } ?: return
        val source = File(current.filePath)
        val ext = source.extension.ifBlank { "m4a" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val trimmedFile = File(recordingsDir, "trim_$stamp.$ext")

        val newDuration = withContext(Dispatchers.IO) {
            AudioTrimmer.trimAudio(source, trimmedFile, startMs, endMs)
        }
        val newPeaks = withContext(Dispatchers.IO) {
            extractWaveformPeaks(trimmedFile)
        }

        updateRecording(recordingId) { rec ->
            val shiftedBookmarks = rec.bookmarks.mapNotNull { marker ->
                if (marker.timestampMs in startMs..endMs) {
                    marker.copy(timestampMs = (marker.timestampMs - startMs).coerceIn(0L, newDuration))
                } else null
            }
            val shiftedSegments = rec.segments.mapNotNull { seg ->
                if (seg.endMs <= startMs || seg.startMs >= endMs) null
                else seg.copy(
                    startMs = (seg.startMs - startMs).coerceIn(0L, newDuration),
                    endMs = (seg.endMs - startMs).coerceIn(0L, newDuration)
                )
            }
            rec.copy(
                filePath = trimmedFile.absolutePath,
                durationMs = newDuration,
                waveformPeaks = newPeaks,
                bookmarks = shiftedBookmarks,
                segments = shiftedSegments
            )
        }
        withContext(Dispatchers.IO) {
            runCatching { source.delete() }
        }
    }

    suspend fun addBookmarkToRecording(recordingId: String, timestampMs: Long, label: String) {
        updateRecording(recordingId) { rec ->
            val idx = rec.bookmarks.size + 1
            val marker = BookmarkMarker(
                timestampMs = timestampMs.coerceIn(0L, rec.durationMs),
                label = label.ifBlank { "Метка #$idx" }
            )
            val updated = (rec.bookmarks + marker).sortedBy { it.timestampMs }
            rec.copy(bookmarks = updated)
        }
    }

    private suspend fun updateAndPersist(transform: (List<RecordingItem>) -> List<RecordingItem>) {
        writeMutex.withLock {
            val updated = transform(_recordings.value)
            _recordings.value = updated
            withContext(Dispatchers.IO) {
                val tmp = File(context.filesDir, "recordings_index.json.tmp")
                tmp.writeText(json.encodeToString(updated))
                tmp.renameTo(indexFile)
            }
        }
    }
}

class AiSettingsRepository(context: Context) {

    private val prefs = context.getSharedPreferences("ai_settings_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AiSettings> = _settings.asStateFlow()

    private fun load(): AiSettings {
        val raw = prefs.getString("ai_settings_json", null) ?: return AiSettings()
        return runCatching { json.decodeFromString<AiSettings>(raw) }.getOrElse { AiSettings() }
    }

    fun save(newSettings: AiSettings) {
        _settings.value = newSettings
        prefs.edit().putString("ai_settings_json", json.encodeToString(newSettings)).apply()
    }
}

object TranscriptExporter {

    fun toMarkdown(recording: RecordingItem, cleanMode: Boolean = true): String {
        val sb = StringBuilder()
        sb.appendLine("# ${recording.title}")
        sb.appendLine()
        sb.appendLine("- Длительность: ${WaveformUtils.formatDurationMs(recording.durationMs)}")
        recording.aiSummary?.let { summary ->
            if (summary.providerUsed.isNotBlank()) {
                sb.appendLine("- ИИ-движок: ${summary.providerUsed}")
            }
            if (summary.tags.isNotEmpty()) {
                sb.appendLine("- Теги: ${summary.tags.joinToString(", ") { "#$it" }}")
            }
            sb.appendLine()
            if (summary.summary.isNotBlank()) {
                sb.appendLine("## Краткое резюме")
                sb.appendLine(summary.summary)
                sb.appendLine()
            }
            if (summary.actionItems.isNotEmpty()) {
                sb.appendLine("## Задачи и договорённости")
                summary.actionItems.forEach { sb.appendLine("- [ ] $it") }
                sb.appendLine()
            }
        }
        if (recording.segments.isNotEmpty()) {
            sb.appendLine("## Расшифровка (${if (cleanMode) "грамотная" else "дословная"})")
            recording.segments.forEach { seg ->
                val ts = WaveformUtils.formatDurationMs(seg.startMs)
                val body = if (cleanMode) seg.cleanText else seg.rawText
                sb.appendLine("**[$ts] ${seg.speaker}:** $body")
                sb.appendLine()
            }
        }
        return sb.toString().trim()
    }

    fun toSrt(recording: RecordingItem, cleanMode: Boolean = true): String {
        if (recording.segments.isEmpty()) return ""
        val sb = StringBuilder()
        recording.segments.forEachIndexed { idx, seg ->
            val start = formatSrtTime(seg.startMs)
            val end = formatSrtTime(seg.endMs.coerceAtLeast(seg.startMs + 500L))
            val text = if (cleanMode) seg.cleanText else seg.rawText
            sb.appendLine(idx + 1)
            sb.appendLine("$start --> $end")
            sb.appendLine("${seg.speaker}: $text")
            sb.appendLine()
        }
        return sb.toString().trim()
    }

    private fun formatSrtTime(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val mins = (safe % 3_600_000L) / 60_000L
        val secs = (safe % 60_000L) / 1_000L
        val millis = safe % 1_000L
        return "%02d:%02d:%02d,%03d".format(hours, mins, secs, millis)
    }
}
