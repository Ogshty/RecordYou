package com.expressive.voicerecorder.ai

import android.content.Context
import android.os.StatFs
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class LocalModelArtifact(
    val id: String,
    val label: String,
    val fileName: String,
    val expectedBytes: Long,
    val minValidBytes: Long,
    val urls: List<String>
)

data class LocalModelsState(
    val isReady: Boolean = false,
    val isDownloading: Boolean = false,
    val currentModelLabel: String = "",
    val downloadedBytes: Long = 0L,
    val totalExpectedBytes: Long = LocalModelManager.TOTAL_EXPECTED_BYTES,
    val error: String? = null
) {
    val progress: Float
        get() = if (totalExpectedBytes <= 0L) 0f
        else (downloadedBytes.toFloat() / totalExpectedBytes.toFloat()).coerceIn(0f, 1f)
}

/**
 * Manages one-click download, resumable storage, mirror fallback, and cleanup of the offline
 * Whisper large-v3-turbo (q5_0) + Qwen3-4B (Q4_K_S) bundle (~2.75 GiB total).
 * All weights are hosted in open, un-gated Apache 2.0 / MIT repositories without login tokens.
 */
class LocalModelManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null

    private val modelsDir: File = File(context.filesDir, "local_models").apply { mkdirs() }

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _state = MutableStateFlow(computeDiskState())
    val state: StateFlow<LocalModelsState> = _state.asStateFlow()

    fun whisperModelFile(): File = File(modelsDir, WHISPER_ARTIFACT.fileName)

    fun llmModelFile(): File = File(modelsDir, QWEN_ARTIFACT.fileName)

    fun refreshState() {
        _state.value = computeDiskState(
            isDownloading = _state.value.isDownloading,
            currentLabel = _state.value.currentModelLabel,
            error = _state.value.error
        )
    }

    fun startDownload() {
        if (_state.value.isDownloading) return
        val currentDisk = computeDiskState()
        if (currentDisk.isReady) {
            _state.value = currentDisk
            return
        }

        val neededBytes = (TOTAL_EXPECTED_BYTES - currentDisk.downloadedBytes).coerceAtLeast(0L) + 150_000_000L
        val availableBytes = runCatching {
            StatFs(modelsDir.absolutePath).availableBytes
        }.getOrDefault(Long.MAX_VALUE)

        if (availableBytes < neededBytes) {
            val needGb = String.format("%.1f", neededBytes / 1_000_000_000.0)
            _state.value = currentDisk.copy(
                error = "Недостаточно памяти на устройстве (нужно около $needGb ГБ свободного места)"
            )
            return
        }

        downloadJob = scope.launch {
            _state.value = computeDiskState(
                isDownloading = true,
                currentLabel = WHISPER_ARTIFACT.label,
                error = null
            )

            try {
                for (artifact in ALL_ARTIFACTS) {
                    val destFile = File(modelsDir, artifact.fileName)
                    if (destFile.exists() && destFile.length() >= artifact.minValidBytes) {
                        continue
                    }
                    _state.value = computeDiskState(
                        isDownloading = true,
                        currentLabel = artifact.label,
                        error = null
                    )
                    downloadArtifactWithFallback(artifact, destFile)
                }

                _state.value = computeDiskState(
                    isDownloading = false,
                    currentLabel = "",
                    error = null
                )
            } catch (_: CancellationException) {
                _state.value = computeDiskState(
                    isDownloading = false,
                    currentLabel = "",
                    error = null
                )
            } catch (e: Exception) {
                Log.e(TAG, "Local model download failed", e)
                _state.value = computeDiskState(
                    isDownloading = false,
                    currentLabel = "",
                    error = e.localizedMessage ?: "Ошибка загрузки моделей"
                )
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _state.value = computeDiskState(isDownloading = false, currentLabel = "", error = null)
    }

    suspend fun deleteModels() = withContext(Dispatchers.IO) {
        cancelDownload()
        modelsDir.listFiles()?.forEach { runCatching { it.delete() } }
        _state.value = computeDiskState()
    }

    private suspend fun downloadArtifactWithFallback(artifact: LocalModelArtifact, destFile: File) {
        var lastError: Throwable? = null
        for (url in artifact.urls) {
            try {
                downloadSingleUrl(artifact, url, destFile)
                return
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.w(TAG, "Failed mirror $url for ${artifact.id}: ${e.message}")
                lastError = e
            }
        }
        throw (lastError ?: IllegalStateException("Не удалось скачать ${artifact.label}"))
    }

    private suspend fun downloadSingleUrl(
        artifact: LocalModelArtifact,
        url: String,
        destFile: File
    ) {
        val partFile = File(modelsDir, "${artifact.fileName}.part")
        var existingBytes = if (partFile.exists()) partFile.length() else 0L
        if (existingBytes > artifact.expectedBytes) {
            partFile.delete()
            existingBytes = 0L
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", "RecordYou-Android/1.3")
        if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            val code = resp.code
            if (code == 416) {
                // Local .part size already matches or exceeds remote object; restart cleanly
                partFile.delete()
                throw IllegalStateException("Повторная синхронизация файла ${artifact.label}")
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP $code при загрузке ${artifact.label}")
            }

            val append = code == 206 && existingBytes > 0L
            if (!append) {
                existingBytes = 0L
            }

            val body = resp.body ?: throw IllegalStateException("Пустой ответ сервера для ${artifact.label}")
            val buffer = ByteArray(128 * 1024)
            var bytesWritten = existingBytes
            var lastUiEmitMs = 0L

            body.byteStream().use { input ->
                FileOutputStream(partFile, append).use { output ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        bytesWritten += read

                        val now = System.currentTimeMillis()
                        if (now - lastUiEmitMs >= 250L) {
                            lastUiEmitMs = now
                            _state.value = computeDiskState(
                                isDownloading = true,
                                currentLabel = artifact.label,
                                error = null
                            )
                        }
                    }
                    output.flush()
                }
            }
        }

        if (partFile.length() < artifact.minValidBytes) {
            throw IllegalStateException("Файл ${artifact.label} скачался не полностью")
        }
        if (destFile.exists()) destFile.delete()
        if (!partFile.renameTo(destFile)) {
            partFile.copyTo(destFile, overwrite = true)
            partFile.delete()
        }
    }

    private fun computeDiskState(
        isDownloading: Boolean = false,
        currentLabel: String = "",
        error: String? = null
    ): LocalModelsState {
        var readyCount = 0
        var accumulatedBytes = 0L

        for (artifact in ALL_ARTIFACTS) {
            val finalFile = File(modelsDir, artifact.fileName)
            val partFile = File(modelsDir, "${artifact.fileName}.part")
            when {
                finalFile.exists() && finalFile.length() >= artifact.minValidBytes -> {
                    readyCount++
                    accumulatedBytes += finalFile.length()
                }
                partFile.exists() -> {
                    accumulatedBytes += partFile.length()
                }
            }
        }

        return LocalModelsState(
            isReady = readyCount == ALL_ARTIFACTS.size,
            isDownloading = isDownloading,
            currentModelLabel = currentLabel,
            downloadedBytes = accumulatedBytes,
            totalExpectedBytes = TOTAL_EXPECTED_BYTES,
            error = error
        )
    }

    companion object {
        private const val TAG = "LocalModelManager"

        val WHISPER_ARTIFACT = LocalModelArtifact(
            id = "whisper",
            label = "Whisper large-v3-turbo (q5_0)",
            fileName = "ggml-large-v3-turbo-q5_0.bin",
            expectedBytes = 574_041_195L,
            minValidBytes = 480_000_000L,
            urls = listOf(
                "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-large-v3-turbo-q5_0.bin",
                "https://hf-mirror.com/ggerganov/whisper.cpp/resolve/main/ggml-large-v3-turbo-q5_0.bin"
            )
        )

        val QWEN_ARTIFACT = LocalModelArtifact(
            id = "qwen3_4b",
            label = "Qwen3-4B (Q4_K_S)",
            fileName = "Qwen_Qwen3-4B-Q4_K_S.gguf",
            expectedBytes = 2_383_309_760L,
            minValidBytes = 2_000_000_000L,
            urls = listOf(
                "https://huggingface.co/bartowski/Qwen_Qwen3-4B-GGUF/resolve/main/Qwen_Qwen3-4B-Q4_K_S.gguf",
                "https://hf-mirror.com/bartowski/Qwen_Qwen3-4B-GGUF/resolve/main/Qwen_Qwen3-4B-Q4_K_S.gguf"
            )
        )

        val ALL_ARTIFACTS = listOf(WHISPER_ARTIFACT, QWEN_ARTIFACT)
        val TOTAL_EXPECTED_BYTES: Long = ALL_ARTIFACTS.sumOf { it.expectedBytes }
    }
}
