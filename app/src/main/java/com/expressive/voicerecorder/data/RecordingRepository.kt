package com.expressive.voicerecorder.data

import android.content.Context
import com.expressive.voicerecorder.audio.WaveformUtils
import com.expressive.voicerecorder.model.AiProviderType
import com.expressive.voicerecorder.model.AiSettings
import com.expressive.voicerecorder.model.AiSummary
import com.expressive.voicerecorder.model.BookmarkMarker
import com.expressive.voicerecorder.model.RecordingItem
import com.expressive.voicerecorder.model.RecordingStatus
import com.expressive.voicerecorder.model.TranscriptSegment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
        newCleanText: String
    ) {
        updateRecording(recordingId) { rec ->
            rec.copy(
                segments = rec.segments.map { seg ->
                    if (seg.id == segmentId) {
                        seg.copy(
                            speaker = newSpeaker.trim().ifBlank { seg.speaker },
                            cleanText = newCleanText.trim().ifBlank { seg.cleanText }
                        )
                    } else seg
                }
            )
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
        val normalized = if (newSettings.provider != AiProviderType.DEMO && newSettings.apiKey.isBlank()) {
            newSettings
        } else newSettings
        _settings.value = normalized
        prefs.edit().putString("ai_settings_json", json.encodeToString(normalized)).apply()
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
}
