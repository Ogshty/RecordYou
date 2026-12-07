package com.expressive.voicerecorder.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.expressive.voicerecorder.AiDiagnosticsState
import com.expressive.voicerecorder.ai.GeminiNanoAvailability
import com.expressive.voicerecorder.model.AiProviderType
import com.expressive.voicerecorder.model.AiSettings
import com.expressive.voicerecorder.model.EditorialStyle
import com.expressive.voicerecorder.model.LocalAsrBackend

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AiSettingsSheet(
    currentSettings: AiSettings,
    diagnostics: AiDiagnosticsState,
    onDismiss: () -> Unit,
    onSave: (AiSettings) -> Unit,
    onClearStatus: () -> Unit,
    onTestGemini: (AiSettings) -> Unit,
    onTestLocalServer: (AiSettings) -> Unit,
    onDownloadGeminiNano: () -> Unit
) {
    var draft by remember(currentSettings) { mutableStateOf(currentSettings) }
    var showKey by remember { mutableStateOf(false) }
    var modelSearch by remember { mutableStateOf("") }

    // Auto-fetch live models once user enters a full Gemini API key
    LaunchedEffect(draft.provider, draft.apiKey) {
        val trimmedKey = draft.apiKey.trim()
        if (draft.provider == AiProviderType.GEMINI &&
            trimmedKey.startsWith("AIza") &&
            trimmedKey.length >= 32 &&
            diagnostics.geminiModels.isEmpty() &&
            !diagnostics.isChecking
        ) {
            onTestGemini(draft)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
            Text(
                text = "Движок ИИ и расшифровка",
                style = MaterialTheme.typography.headlineMedium
            )

            Text(
                text = "Выберите, где обрабатывать голос: через облачный Gemini, автономно на смартфоне или через локальные модели на ПК.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Provider selection cards
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ProviderOptionCard(
                    selected = draft.provider == AiProviderType.GEMINI,
                    icon = Icons.Filled.AutoAwesome,
                    title = "Google Gemini (Cloud)",
                    subtitle = "Прямое распознавание аудио + умная редактура, спикеры, резюме и задачи",
                    onClick = {
                        draft = draft.copy(provider = AiProviderType.GEMINI)
                        onClearStatus()
                    }
                )
                ProviderOptionCard(
                    selected = draft.provider == AiProviderType.ON_DEVICE,
                    icon = Icons.Filled.PhoneAndroid,
                    title = "Локально на телефоне (Офлайн)",
                    subtitle = "Системный SpeechRecognizer + Gemini Nano (AICore) / локальный редактор",
                    onClick = {
                        draft = draft.copy(provider = AiProviderType.ON_DEVICE)
                        onClearStatus()
                    }
                )
                ProviderOptionCard(
                    selected = draft.provider == AiProviderType.LOCAL_SERVER,
                    icon = Icons.Filled.Computer,
                    title = "Локальные модели на ПК / сервере",
                    subtitle = "Faster-Whisper или Whisper.cpp + Ollama (Qwen, Gemma, Llama) по Wi-Fi",
                    onClick = {
                        draft = draft.copy(provider = AiProviderType.LOCAL_SERVER)
                        onClearStatus()
                    }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ProviderCompactCard(
                        selected = draft.provider == AiProviderType.OPENAI,
                        icon = Icons.Filled.Cloud,
                        title = "OpenAI",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            draft = draft.copy(provider = AiProviderType.OPENAI)
                            onClearStatus()
                        }
                    )
                    ProviderCompactCard(
                        selected = draft.provider == AiProviderType.DEMO,
                        icon = Icons.Filled.Science,
                        title = "Демо-режим",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            draft = draft.copy(provider = AiProviderType.DEMO)
                            onClearStatus()
                        }
                    )
                }
            }

            // Provider-specific detailed settings
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (draft.provider) {
                        AiProviderType.GEMINI -> {
                            Text(
                                text = "Настройки Google Gemini",
                                style = MaterialTheme.typography.titleMedium
                            )
                            OutlinedTextField(
                                value = draft.apiKey,
                                onValueChange = { draft = draft.copy(apiKey = it) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("Gemini API Key (AI Studio)") },
                                placeholder = { Text("AIza...") },
                                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { showKey = !showKey }) {
                                        Icon(
                                            imageVector = if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                            contentDescription = "Показать ключ"
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(18.dp)
                            )

                            OutlinedButton(
                                onClick = { onTestGemini(draft) },
                                enabled = !diagnostics.isChecking,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                if (diagnostics.isChecking) {
                                    LoadingIndicator(modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(
                                    if (diagnostics.geminiModels.isEmpty()) {
                                        "Проверить ключ и загрузить модели"
                                    } else {
                                        "Обновить список моделей (${diagnostics.geminiModels.size})"
                                    }
                                )
                            }

                            if (diagnostics.geminiModels.isNotEmpty()) {
                                Text(
                                    text = "Доступные модели по вашему ключу:",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                if (diagnostics.geminiModels.size > 6) {
                                    OutlinedTextField(
                                        value = modelSearch,
                                        onValueChange = { modelSearch = it },
                                        modifier = Modifier.fillMaxWidth(),
                                        singleLine = true,
                                        label = { Text("Фильтр моделей (например 3, 2.5, pro)") },
                                        shape = RoundedCornerShape(16.dp)
                                    )
                                }

                                val filteredModels = remember(diagnostics.geminiModels, modelSearch) {
                                    val q = modelSearch.trim().lowercase()
                                    if (q.isEmpty()) {
                                        diagnostics.geminiModels
                                    } else {
                                        diagnostics.geminiModels.filter {
                                            it.id.lowercase().contains(q) ||
                                                it.displayName.lowercase().contains(q)
                                        }
                                    }
                                }

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 230.dp)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    filteredModels.forEach { modelInfo ->
                                        val isSelected = draft.geminiModel == modelInfo.id
                                        Surface(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(16.dp))
                                                .clickable { draft = draft.copy(geminiModel = modelInfo.id) },
                                            shape = RoundedCornerShape(16.dp),
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerHigh
                                            }
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = modelInfo.displayName,
                                                        style = MaterialTheme.typography.labelLarge,
                                                        color = if (isSelected) {
                                                            MaterialTheme.colorScheme.onPrimaryContainer
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurface
                                                        }
                                                    )
                                                    Text(
                                                        text = modelInfo.id,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (isSelected) {
                                                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        }
                                                    )
                                                }
                                                if (isSelected) {
                                                    Icon(
                                                        imageVector = Icons.Filled.CheckCircle,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    text = "После ввода ключа автоматически подгрузится полный актуальный список моделей (включая новейшие версии Gemini).",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            OutlinedTextField(
                                value = draft.geminiModel,
                                onValueChange = { draft = draft.copy(geminiModel = it) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("Выбранная модель Gemini (ID)") },
                                shape = RoundedCornerShape(18.dp)
                            )
                        }

                        AiProviderType.ON_DEVICE -> {
                            Text(
                                text = "Автономная работа на смартфоне",
                                style = MaterialTheme.typography.titleMedium
                            )
                            StatusRow(
                                label = "Офлайн-речь Android",
                                value = if (diagnostics.onDeviceSpeechAvailable) {
                                    "Доступна на устройстве"
                                } else {
                                    "Нужен языковой пакет (Настройки → Язык)"
                                },
                                isOk = diagnostics.onDeviceSpeechAvailable
                            )
                            StatusRow(
                                label = "Gemini Nano (AICore)",
                                value = diagnostics.nanoAvailability.label,
                                isOk = diagnostics.nanoAvailability == GeminiNanoAvailability.AVAILABLE
                            )

                            if (diagnostics.nanoAvailability == GeminiNanoAvailability.DOWNLOADABLE ||
                                diagnostics.isDownloadingNano
                            ) {
                                OutlinedButton(
                                    onClick = onDownloadGeminiNano,
                                    enabled = !diagnostics.isDownloadingNano,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp)
                                ) {
                                    if (diagnostics.isDownloadingNano) {
                                        LoadingIndicator(modifier = Modifier.size(18.dp))
                                    } else {
                                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(diagnostics.nanoDownloadInfo ?: "Загрузить Gemini Nano")
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Редактура через Gemini Nano", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "Если Gemini Nano недоступна, сработает встроенный локальный редактор",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = draft.useGeminiNanoOnDevice,
                                    onCheckedChange = { draft = draft.copy(useGeminiNanoOnDevice = it) }
                                )
                            }
                        }

                        AiProviderType.LOCAL_SERVER -> {
                            Text(
                                text = "Локальный Whisper + Ollama",
                                style = MaterialTheme.typography.titleMedium
                            )

                            Text(
                                text = "Движок распознавания речи (ASR)",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            ButtonGroup(
                                modifier = Modifier.fillMaxWidth(),
                                overflowIndicator = {}
                            ) {
                                toggleableItem(
                                    weight = 1f,
                                    checked = draft.localAsrBackend == LocalAsrBackend.OPENAI_COMPATIBLE,
                                    onCheckedChange = {
                                        draft = draft.copy(localAsrBackend = LocalAsrBackend.OPENAI_COMPATIBLE)
                                    },
                                    label = "Faster-Whisper"
                                )
                                toggleableItem(
                                    weight = 1f,
                                    checked = draft.localAsrBackend == LocalAsrBackend.WHISPER_CPP,
                                    onCheckedChange = {
                                        draft = draft.copy(localAsrBackend = LocalAsrBackend.WHISPER_CPP)
                                    },
                                    label = "Whisper.cpp"
                                )
                            }

                            OutlinedTextField(
                                value = draft.localAsrUrl,
                                onValueChange = { draft = draft.copy(localAsrUrl = it) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("URL сервера Whisper") },
                                placeholder = { Text("http://192.168.1.100:8000") },
                                shape = RoundedCornerShape(18.dp)
                            )

                            if (draft.localAsrBackend == LocalAsrBackend.OPENAI_COMPATIBLE) {
                                OutlinedTextField(
                                    value = draft.localAsrModel,
                                    onValueChange = { draft = draft.copy(localAsrModel = it) },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    label = { Text("Модель Whisper") },
                                    placeholder = { Text("Systran/faster-whisper-medium") },
                                    shape = RoundedCornerShape(18.dp)
                                )
                            }

                            HorizontalDivider()

                            OutlinedTextField(
                                value = draft.localLlmUrl,
                                onValueChange = { draft = draft.copy(localLlmUrl = it) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("URL Ollama для редактуры (пусто = локальный редактор)") },
                                placeholder = { Text("http://192.168.1.100:11434") },
                                shape = RoundedCornerShape(18.dp)
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf("qwen2.5:7b", "gemma3:4b", "llama3.2").forEach { model ->
                                    FilterChip(
                                        selected = draft.localLlmModel == model,
                                        onClick = { draft = draft.copy(localLlmModel = model) },
                                        label = { Text(model) }
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = draft.localLlmModel,
                                onValueChange = { draft = draft.copy(localLlmModel = it) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("Модель Ollama") },
                                shape = RoundedCornerShape(18.dp)
                            )

                            OutlinedButton(
                                onClick = { onTestLocalServer(draft) },
                                enabled = !diagnostics.isChecking,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                if (diagnostics.isChecking) {
                                    LoadingIndicator(modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text("Проверить связь с сервером")
                            }
                        }

                        AiProviderType.OPENAI -> {
                            Text(
                                text = "OpenAI / Совместимый API",
                                style = MaterialTheme.typography.titleMedium
                            )
                            OutlinedTextField(
                                value = draft.apiKey,
                                onValueChange = { draft = draft.copy(apiKey = it) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("API Key") },
                                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { showKey = !showKey }) {
                                        Icon(
                                            imageVector = if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                            contentDescription = "Показать ключ"
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(18.dp)
                            )
                            OutlinedTextField(
                                value = draft.openAiModel,
                                onValueChange = { draft = draft.copy(openAiModel = it) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("LLM-редактор (поверх Whisper)") },
                                shape = RoundedCornerShape(18.dp)
                            )
                            OutlinedTextField(
                                value = draft.openAiBaseUrl,
                                onValueChange = { draft = draft.copy(openAiBaseUrl = it) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("Base URL") },
                                shape = RoundedCornerShape(18.dp)
                            )
                        }

                        AiProviderType.DEMO -> {
                            Text(
                                text = "Демо-режим",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Моделирует расшифровку по таймкодам вашей записи, разделение спикеров и конспект без интернета и API-ключей.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    AnimatedVisibility(visible = !diagnostics.statusMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (diagnostics.isSuccess) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (diagnostics.isSuccess) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                                    contentDescription = null,
                                    tint = if (diagnostics.isSuccess) {
                                        MaterialTheme.colorScheme.onTertiaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = diagnostics.statusMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (diagnostics.isSuccess) {
                                        MaterialTheme.colorScheme.onTertiaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Common transcription & editorial controls
            Text(
                text = "Стиль грамотной редактуры",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                ButtonGroup(overflowIndicator = {}) {
                    listOf(
                        EditorialStyle.CLEAN to "Грамотно",
                        EditorialStyle.BUSINESS to "Деловой",
                        EditorialStyle.FAITHFUL to "Бережно"
                    ).forEach { (style, label) ->
                        toggleableItem(
                            checked = draft.editorialStyle == style,
                            onCheckedChange = { draft = draft.copy(editorialStyle = style) },
                            label = label
                        )
                    }
                }
            }
            Text(
                text = draft.editorialStyle.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                text = "Язык речи",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                ButtonGroup(overflowIndicator = {}) {
                    listOf("ru" to "Русский", "en" to "English", "auto" to "Авто").forEach { (code, label) ->
                        toggleableItem(
                            checked = draft.language == code,
                            onCheckedChange = { draft = draft.copy(language = code) },
                            label = label
                        )
                    }
                }
            }

            SwitchPreferenceRow(
                title = "Убирать слова-паразиты",
                subtitle = "Очищает «э-э», «ну», «как бы», «типа» и фальстарты",
                checked = draft.removeFillers,
                onCheckedChange = { draft = draft.copy(removeFillers = it) }
            )

            SwitchPreferenceRow(
                title = "Разделять по спикерам",
                subtitle = "Определяет реплики участников диалога",
                checked = draft.diarizeSpeakers,
                onCheckedChange = { draft = draft.copy(diarizeSpeakers = it) }
            )

            SwitchPreferenceRow(
                title = "Авто-расшифровка после записи",
                subtitle = "Сразу запускает выбранный ИИ-движок при нажатии «Готово»",
                checked = draft.autoTranscribeAfterRecord,
                onCheckedChange = { draft = draft.copy(autoTranscribeAfterRecord = it) }
            )

            Button(
                onClick = { onSave(draft) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(20.dp)
            ) {
                Text("Сохранить настройки", style = MaterialTheme.typography.titleMedium)
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ProviderOptionCard(
    selected: Boolean,
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}

@Composable
private fun ProviderCompactCard(
    selected: Boolean,
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun StatusRow(
    label: String,
    value: String,
    isOk: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = if (isOk) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error
        )
    }
}

@Composable
private fun SwitchPreferenceRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
