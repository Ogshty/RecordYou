package com.expressive.voicerecorder.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.expressive.voicerecorder.TranscriptQaState
import com.expressive.voicerecorder.ai.GeminiTranscriptionClient
import com.expressive.voicerecorder.audio.PlayerState
import com.expressive.voicerecorder.audio.WaveformUtils
import com.expressive.voicerecorder.model.AiProviderType
import com.expressive.voicerecorder.model.AiSettings
import com.expressive.voicerecorder.model.RecordingItem
import com.expressive.voicerecorder.model.RecordingStatus
import com.expressive.voicerecorder.model.TranscriptSegment
import com.expressive.voicerecorder.ui.components.WavyAudioScrubber
import java.io.File

private enum class DetailTab(val label: String) {
    CLEAN("Грамотно"),
    RAW("Дословно"),
    SUMMARY("Конспект")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DetailScreen(
    recording: RecordingItem,
    playerState: PlayerState,
    aiSettings: AiSettings,
    qaState: TranscriptQaState,
    initialHighlightQuery: String = "",
    onBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onToggleSkipSilence: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onToggleFavorite: () -> Unit,
    onAddBookmark: () -> Unit,
    onRename: (String) -> Unit,
    onTrim: (startMs: Long, endMs: Long) -> Unit,
    onDelete: () -> Unit,
    onUpdateSegment: (segmentId: String, speaker: String, cleanText: String, renameAllMatching: Boolean) -> Unit,
    onToggleActionItem: (index: Int) -> Unit,
    onTranscribe: (AiProviderType?) -> Unit,
    onAskQuestion: (String) -> Unit,
    onBuildExportMarkdown: (cleanMode: Boolean) -> String,
    onBuildExportSrt: (cleanMode: Boolean) -> String,
    onOpenAiSettings: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var selectedTab by remember { mutableStateOf(DetailTab.CLEAN) }
    var splitMenuExpanded by remember { mutableStateOf(false) }
    var shareMenuExpanded by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showTrimDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var editingSegment by remember { mutableStateOf<TranscriptSegment?>(null) }

    val isThisPlaying = playerState.activeRecordingId == recording.id && playerState.isPlaying
    val currentPos = if (playerState.activeRecordingId == recording.id) playerState.positionMs else 0L
    val totalDuration = if (playerState.activeRecordingId == recording.id && playerState.durationMs > 0L) {
        playerState.durationMs
    } else recording.durationMs
    val progress = if (totalDuration > 0L) (currentPos.toFloat() / totalDuration.toFloat()).coerceIn(0f, 1f) else 0f

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                },
                title = {
                    Text(
                        text = recording.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.clickable { showRenameDialog = true }
                    )
                },
                actions = {
                    if (totalDuration >= 2000L) {
                        IconButton(onClick = { showTrimDialog = true }) {
                            Icon(Icons.Filled.ContentCut, contentDescription = "Обрезать аудио")
                        }
                    }
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            imageVector = if (recording.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            contentDescription = "Избранное",
                            tint = if (recording.isFavorite) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Box {
                        IconButton(onClick = { shareMenuExpanded = true }) {
                            Icon(Icons.Filled.Share, contentDescription = "Экспорт")
                        }
                        DropdownMenu(
                            expanded = shareMenuExpanded,
                            onDismissRequest = { shareMenuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Поделиться текстом (Markdown)") },
                                onClick = {
                                    shareMenuExpanded = false
                                    val markdown = onBuildExportMarkdown(selectedTab != DetailTab.RAW)
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, recording.title)
                                        putExtra(Intent.EXTRA_TEXT, markdown)
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "Экспорт Markdown"))
                                }
                            )
                            if (recording.segments.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("Экспорт субтитров (.srt)") },
                                    onClick = {
                                        shareMenuExpanded = false
                                        val srt = onBuildExportSrt(selectedTab != DetailTab.RAW)
                                        val srtFile = File(context.cacheDir, "subtitles.srt").apply { writeText(srt) }
                                        val uri = FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            srtFile
                                        )
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "application/x-subrip"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(shareIntent, "Экспорт .srt"))
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Поделиться аудиофайлом") },
                                onClick = {
                                    shareMenuExpanded = false
                                    val audioFile = File(recording.filePath)
                                    if (audioFile.exists()) {
                                        val uri = FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            audioFile
                                        )
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = GeminiTranscriptionClient.resolveAudioMimeType(audioFile)
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(shareIntent, "Отправить аудио"))
                                    }
                                }
                            )
                        }
                    }
                    IconButton(onClick = { showDeleteDialog = true }) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Удалить")
                    }
                }
            )
        },
        bottomBar = {
            // M3 Expressive SplitButton for AI transcription & mode selection
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 3.dp
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val primaryLabel = when {
                        recording.status == RecordingStatus.TRANSCRIBING -> "ИИ обрабатывает..."
                        recording.segments.isNotEmpty() -> "Перерасшифровать"
                        else -> "Расшифровать с ИИ"
                    }

                    Box {
                        SplitButtonLayout(
                            leadingButton = {
                                SplitButtonDefaults.LeadingButton(
                                    onClick = {
                                        if (recording.status != RecordingStatus.TRANSCRIBING) {
                                            onTranscribe(null)
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(SplitButtonDefaults.LeadingIconSize)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(primaryLabel)
                                }
                            },
                            trailingButton = {
                                SplitButtonDefaults.TrailingButton(
                                    checked = splitMenuExpanded,
                                    onCheckedChange = { splitMenuExpanded = it }
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.KeyboardArrowDown,
                                        contentDescription = "Выбрать режим ИИ"
                                    )
                                }
                            }
                        )

                        DropdownMenu(
                            expanded = splitMenuExpanded,
                            onDismissRequest = { splitMenuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Google Gemini") },
                                onClick = {
                                    splitMenuExpanded = false
                                    onTranscribe(AiProviderType.GEMINI)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("DeepSeek API") },
                                onClick = {
                                    splitMenuExpanded = false
                                    onTranscribe(AiProviderType.DEEPSEEK)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Настройки ИИ...") },
                                onClick = {
                                    splitMenuExpanded = false
                                    onOpenAiSettings()
                                }
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Expressive Wavy Player Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    WavyAudioScrubber(
                        progress = progress,
                        durationMs = totalDuration,
                        isPlaying = isThisPlaying,
                        bookmarks = recording.bookmarks,
                        onSeekFraction = { frac ->
                            onSeekTo((totalDuration * frac).toLong())
                        }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = WaveformUtils.formatDurationMs(currentPos),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Surface(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleSkipSilence()
                            },
                            shape = CircleShape,
                            color = if (playerState.skipSilence) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f)
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.FastForward,
                                    contentDescription = "Пропуск тишины",
                                    modifier = Modifier.size(13.dp),
                                    tint = if (playerState.skipSilence) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Без пауз",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (playerState.skipSilence) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                        Text(
                            text = WaveformUtils.formatDurationMs(totalDuration),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            IconButton(onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onAddBookmark()
                            }) {
                                Icon(
                                    imageVector = Icons.Filled.BookmarkAdd,
                                    contentDescription = "Добавить метку",
                                    tint = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { onSeekBy(-10_000L) }) {
                                Icon(Icons.Filled.Replay10, contentDescription = "-10 сек")
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            FilledIconButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onTogglePlay()
                                },
                                modifier = Modifier.size(52.dp),
                                shape = if (isThisPlaying) RoundedCornerShape(18.dp) else CircleShape
                            ) {
                                Icon(
                                    imageVector = if (isThisPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (isThisPlaying) "Пауза" else "Играть",
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            IconButton(onClick = { onSeekBy(10_000L) }) {
                                Icon(Icons.Filled.Forward10, contentDescription = "+10 сек")
                            }
                        }

                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            TextButton(
                                onClick = {
                                    val next = when (playerState.speed) {
                                        1.0f -> 1.5f
                                        1.5f -> 2.0f
                                        else -> 1.0f
                                    }
                                    onSpeedChange(next)
                                }
                            ) {
                                Text(
                                    text = "${playerState.speed}x",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    if (recording.bookmarks.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            recording.bookmarks.forEach { marker ->
                                AssistChip(
                                    onClick = { onSeekTo(marker.timestampMs) },
                                    label = {
                                        Text(
                                            text = "${marker.label} · ${WaveformUtils.formatDurationMs(marker.timestampMs)}",
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    },
                                    shape = RoundedCornerShape(14.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Content mode switcher (M3 Expressive ButtonGroup, natural widths without clipping)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                ButtonGroup(overflowIndicator = {}) {
                    DetailTab.entries.forEach { tab ->
                        toggleableItem(
                            checked = selectedTab == tab,
                            onCheckedChange = { selectedTab = tab },
                            label = tab.label
                        )
                    }
                }
            }

            // Prominent error banner even when previous segments exist
            if (recording.status == RecordingStatus.ERROR && !recording.errorMessage.isNullOrBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = recording.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onTranscribe(null) }) {
                                Text("Повторить")
                            }
                            OutlinedButton(onClick = { onTranscribe(AiProviderType.GEMINI) }) {
                                Text("Через Gemini")
                            }
                        }
                    }
                }
            }

            // Body content
            when {
                recording.status == RecordingStatus.TRANSCRIBING -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        ContainedLoadingIndicator(modifier = Modifier.size(72.dp))
                        Spacer(modifier = Modifier.height(18.dp))
                        Text(
                            text = "ИИ расшифровывает и причёсывает текст...",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Разделяем спикеров, расставляем знаки препинания, убираем слова-паразиты и собираем конспект.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                recording.segments.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = if (recording.status == RecordingStatus.ERROR) {
                                "Не удалось расшифровать запись"
                            } else {
                                "Запись готова к расшифровке"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Нажмите «Расшифровать с ИИ» внизу. Сейчас выбран движок: ${aiSettings.provider.shortTitle}.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                selectedTab == DetailTab.SUMMARY -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val summary = recording.aiSummary
                        if (summary != null) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(24.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer
                                ) {
                                    Column(modifier = Modifier.padding(18.dp)) {
                                        Text(
                                            text = "Краткое резюме",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = summary.summary.ifBlank { "Резюме отсутствует." },
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                        if (summary.providerUsed.isNotBlank()) {
                                            Spacer(modifier = Modifier.height(10.dp))
                                            Text(
                                                text = "Модель: ${summary.providerUsed}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.78f)
                                            )
                                        }
                                    }
                                }
                            }

                            if (summary.actionItems.isNotEmpty()) {
                                item {
                                    Surface(
                                        shape = RoundedCornerShape(24.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLow
                                    ) {
                                        Column(modifier = Modifier.padding(18.dp)) {
                                            Text(
                                                text = "Задачи и договорённости",
                                                style = MaterialTheme.typography.titleMedium
                                            )
                                            Spacer(modifier = Modifier.height(10.dp))
                                            summary.actionItems.forEachIndexed { idx, task ->
                                                val done = idx in summary.completedActionIndices
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .clickable {
                                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            onToggleActionItem(idx)
                                                        }
                                                        .padding(vertical = 2.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Checkbox(
                                                        checked = done,
                                                        onCheckedChange = {
                                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            onToggleActionItem(idx)
                                                        }
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text(
                                                        text = task,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        textDecoration = if (done) TextDecoration.LineThrough else TextDecoration.None,
                                                        color = if (done) {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurface
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                TranscriptQaCard(
                                    qaState = if (qaState.recordingId == recording.id) qaState else TranscriptQaState(),
                                    providerName = aiSettings.provider.shortTitle,
                                    onAsk = onAskQuestion
                                )
                            }
                        }
                    }
                }

                else -> {
                    val isCleanMode = selectedTab == DetailTab.CLEAN
                    val listState = rememberLazyListState()
                    val highlightQuery = initialHighlightQuery.trim()

                    LaunchedEffect(recording.id, highlightQuery) {
                        if (highlightQuery.isNotEmpty() && recording.segments.isNotEmpty()) {
                            val idx = recording.segments.indexOfFirst { seg ->
                                seg.cleanText.contains(highlightQuery, ignoreCase = true) ||
                                    seg.rawText.contains(highlightQuery, ignoreCase = true)
                            }
                            if (idx >= 0) {
                                listState.animateScrollToItem(idx)
                            }
                        }
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(recording.segments, key = { it.id }) { seg ->
                            val isActiveSeg = currentPos in seg.startMs..seg.endMs
                            val segText = if (isCleanMode) seg.cleanText else seg.rawText
                            val matchesSearch = highlightQuery.isNotEmpty() &&
                                segText.contains(highlightQuery, ignoreCase = true)
                            val segBg by animateColorAsState(
                                targetValue = when {
                                    isActiveSeg -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                                    matchesSearch -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                                    else -> MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                label = "segmentHighlight"
                            )

                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(22.dp))
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSeekTo(seg.startMs)
                                    },
                                shape = RoundedCornerShape(22.dp),
                                color = segBg
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${seg.speaker} · ${WaveformUtils.formatDurationMs(seg.startMs)}",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        IconButton(
                                            onClick = { editingSegment = seg },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Edit,
                                                contentDescription = "Править реплику",
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    val highlightBg = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.28f)
                                    val annotatedBody = remember(segText, highlightQuery, highlightBg) {
                                        if (highlightQuery.isEmpty()) null
                                        else buildAnnotatedString {
                                            append(segText)
                                            var startIdx = 0
                                            while (true) {
                                                val found = segText.indexOf(highlightQuery, startIdx, ignoreCase = true)
                                                if (found < 0) break
                                                addStyle(
                                                    SpanStyle(background = highlightBg, fontWeight = FontWeight.SemiBold),
                                                    found,
                                                    found + highlightQuery.length
                                                )
                                                startIdx = found + highlightQuery.length
                                            }
                                        }
                                    }
                                    if (annotatedBody != null) {
                                        Text(
                                            text = annotatedBody,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    } else {
                                        Text(
                                            text = segText,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRenameDialog) {
        var titleDraft by remember(recording.title) { mutableStateOf(recording.title) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Переименовать запись") },
            text = {
                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    singleLine = true,
                    label = { Text("Название") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onRename(titleDraft)
                    showRenameDialog = false
                }) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Отмена") }
            }
        )
    }

    if (showTrimDialog && totalDuration >= 2000L) {
        var range by remember(totalDuration) { mutableStateOf(0f..totalDuration.toFloat()) }
        AlertDialog(
            onDismissRequest = { showTrimDialog = false },
            title = { Text("Обрезать запись") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Выберите фрагмент, который нужно оставить:",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    RangeSlider(
                        value = range,
                        onValueChange = { updated ->
                            if (updated.endInclusive - updated.start >= 500f) {
                                range = updated
                            }
                        },
                        valueRange = 0f..totalDuration.toFloat()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Начало: ${WaveformUtils.formatDurationMs(range.start.toLong())}",
                            style = MaterialTheme.typography.labelSmall
                        )
                        Text(
                            text = "Конец: ${WaveformUtils.formatDurationMs(range.endInclusive.toLong())}",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onTrim(range.start.toLong(), range.endInclusive.toLong())
                    showTrimDialog = false
                }) { Text("Обрезать") }
            },
            dismissButton = {
                TextButton(onClick = { showTrimDialog = false }) { Text("Отмена") }
            }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Удалить запись?") },
            text = { Text("Аудиофайл и расшифровка будут удалены без возможности восстановления.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteDialog = false
                    onDelete()
                }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text("Отмена") }
            }
        )
    }

    editingSegment?.let { seg ->
        var speakerDraft by remember(seg.id) { mutableStateOf(seg.speaker) }
        var textDraft by remember(seg.id) { mutableStateOf(seg.cleanText) }
        var renameAllMatching by remember(seg.id) { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { editingSegment = null },
            title = { Text("Редактировать реплику") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = speakerDraft,
                        onValueChange = { speakerDraft = it },
                        singleLine = true,
                        label = { Text("Спикер") }
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { renameAllMatching = !renameAllMatching },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = renameAllMatching,
                            onCheckedChange = { renameAllMatching = it }
                        )
                        Text(
                            text = "Заменить имя во всех репликах этого спикера",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    OutlinedTextField(
                        value = textDraft,
                        onValueChange = { textDraft = it },
                        minLines = 3,
                        maxLines = 7,
                        label = { Text("Грамотный текст") }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onUpdateSegment(seg.id, speakerDraft, textDraft, renameAllMatching)
                    editingSegment = null
                }) { Text("Применить") }
            },
            dismissButton = {
                TextButton(onClick = { editingSegment = null }) { Text("Отмена") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TranscriptQaCard(
    qaState: TranscriptQaState,
    providerName: String,
    onAsk: (String) -> Unit
) {
    var questionDraft by remember { mutableStateOf("") }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Спросить у записи ($providerName)",
                style = MaterialTheme.typography.titleMedium
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "Главные тезисы",
                    "Даты, сроки и суммы",
                    "Напиши письмо по итогам",
                    "Пост для Telegram",
                    "Перевести на English"
                ).forEach { prompt ->
                    AssistChip(
                        onClick = {
                            questionDraft = prompt
                            onAsk(prompt)
                        },
                        label = { Text(prompt) },
                        shape = RoundedCornerShape(14.dp)
                    )
                }
            }

            OutlinedTextField(
                value = questionDraft,
                onValueChange = { questionDraft = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Задайте вопрос по расшифровке") },
                trailingIcon = {
                    if (qaState.isLoading) {
                        LoadingIndicator(modifier = Modifier.size(22.dp))
                    } else {
                        IconButton(
                            onClick = {
                                if (questionDraft.isNotBlank()) onAsk(questionDraft)
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Спросить"
                            )
                        }
                    }
                },
                shape = RoundedCornerShape(18.dp)
            )

            if (!qaState.answer.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                ) {
                    Text(
                        text = qaState.answer,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else if (!qaState.error.isNullOrBlank()) {
                Text(
                    text = qaState.error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
