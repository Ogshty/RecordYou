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
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import com.expressive.voicerecorder.AiDiagnosticsState
import com.expressive.voicerecorder.ai.GeminiNanoAvailability
import com.expressive.voicerecorder.model.AiProviderType
import com.expressive.voicerecorder.model.AiSettings
import com.expressive.voicerecorder.model.EditorialStyle
import com.expressive.voicerecorder.model.LocalAsrBackend

private enum class SettingsTab(val label: String) {
    CLOUD("Облако"),
    OFFLINE("Офлайн"),
    CUSTOM("Свой сервер")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AiSettingsSheet(
    currentSettings: AiSettings,
    diagnostics: AiDiagnosticsState,
    onDismiss: () -> Unit,
    onSave: (AiSettings) -> Unit,
    onClearStatus: () -> Unit,
    onTestGemini: (AiSettings) -> Unit,
    onTestDeepSeek: (AiSettings) -> Unit,
    onTestLocalServer: (AiSettings) -> Unit,
    onDownloadGeminiNano: () -> Unit
) {
    var draft by remember(currentSettings) { mutableStateOf(currentSettings) }
    var showKey by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var showModelPickerDialog by remember { mutableStateOf(false) }

    val activeTab = when (draft.provider) {
        AiProviderType.GEMINI, AiProviderType.DEEPSEEK -> SettingsTab.CLOUD
        AiProviderType.ON_DEVICE -> SettingsTab.OFFLINE
        AiProviderType.LOCAL_SERVER, AiProviderType.OPENAI, AiProviderType.DEMO -> SettingsTab.CUSTOM
    }

    LaunchedEffect(draft.provider, draft.apiKey, draft.deepSeekApiKey) {
        if (draft.provider == AiProviderType.GEMINI) {
            val trimmedKey = draft.apiKey.trim()
            if (trimmedKey.length >= 24 && diagnostics.geminiModels.isEmpty() && !diagnostics.isChecking) {
                onTestGemini(draft)
            }
        } else if (draft.provider == AiProviderType.DEEPSEEK) {
            val trimmedDsKey = draft.deepSeekApiKey.trim()
            if (trimmedDsKey.length >= 20 && diagnostics.deepSeekModels.isEmpty() && !diagnostics.isChecking) {
                onTestDeepSeek(draft)
            }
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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Настройки ИИ",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        text = "Выберите способ расшифровки",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (draft.provider == AiProviderType.DEMO) {
                    FilterChip(
                        selected = true,
                        onClick = { draft = draft.copy(provider = AiProviderType.GEMINI) },
                        label = { Text("Демо вкл.") }
                    )
                }
            }

            // 1. Clean 3-tab selector (Облако / Офлайн / Свой сервер)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                ButtonGroup(overflowIndicator = {}) {
                    SettingsTab.entries.forEach { tab ->
                        toggleableItem(
                            checked = activeTab == tab,
                            onCheckedChange = {
                                onClearStatus()
                                draft = when (tab) {
                                    SettingsTab.CLOUD -> {
                                        if (draft.provider == AiProviderType.DEEPSEEK) draft
                                        else draft.copy(provider = AiProviderType.GEMINI)
                                    }
                                    SettingsTab.OFFLINE -> draft.copy(provider = AiProviderType.ON_DEVICE)
                                    SettingsTab.CUSTOM -> {
                                        if (draft.provider in setOf(
                                                AiProviderType.LOCAL_SERVER,
                                                AiProviderType.OPENAI,
                                                AiProviderType.DEMO
                                            )
                                        ) draft else draft.copy(provider = AiProviderType.LOCAL_SERVER)
                                    }
                                }
                            },
                            label = tab.label
                        )
                    }
                }
            }

            // 2. Concise card for the chosen mode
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
                    when (activeTab) {
                        SettingsTab.CLOUD -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = draft.provider == AiProviderType.GEMINI,
                                    onClick = {
                                        draft = draft.copy(provider = AiProviderType.GEMINI)
                                        onClearStatus()
                                    },
                                    label = { Text("Google Gemini") }
                                )
                                FilterChip(
                                    selected = draft.provider == AiProviderType.DEEPSEEK,
                                    onClick = {
                                        draft = draft.copy(provider = AiProviderType.DEEPSEEK)
                                        onClearStatus()
                                    },
                                    label = { Text("DeepSeek API") }
                                )
                            }

                            val isDeepSeek = draft.provider == AiProviderType.DEEPSEEK
                            SectionTitle(
                                icon = Icons.Filled.AutoAwesome,
                                title = if (isDeepSeek) "DeepSeek API" else "Google Gemini",
                                subtitle = if (isDeepSeek) {
                                    "Речь на телефоне + умная редактура и конспект через DeepSeek"
                                } else {
                                    "Точная расшифровка речи, спикеры, пунктуация и задачи"
                                }
                            )

                            OutlinedTextField(
                                value = if (isDeepSeek) draft.deepSeekApiKey else draft.apiKey,
                                onValueChange = { value ->
                                    draft = if (isDeepSeek) {
                                        draft.copy(deepSeekApiKey = value)
                                    } else {
                                        draft.copy(apiKey = value)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text(if (isDeepSeek) "API-ключ DeepSeek" else "API-ключ Gemini") },
                                placeholder = {
                                    Text(if (isDeepSeek) "sk-..." else "Вставьте ключ из Google AI Studio")
                                },
                                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                                supportingText = {
                                    ApiKeyHelpLink(
                                        prefix = "Нет ключа? ",
                                        linkLabel = if (isDeepSeek) "DeepSeek Platform ↗" else "Google AI Studio ↗",
                                        url = if (isDeepSeek) {
                                            "https://platform.deepseek.com/api_keys"
                                        } else {
                                            "https://aistudio.google.com/apikey"
                                        }
                                    )
                                },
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

                            val currentModelId = if (isDeepSeek) draft.deepSeekModel else draft.geminiModel
                            val currentModels = if (isDeepSeek) diagnostics.deepSeekModels else diagnostics.geminiModels
                            val matchedModel = currentModels.find { it.id == currentModelId }

                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable {
                                        if (isDeepSeek) {
                                            if (diagnostics.deepSeekModels.isEmpty() && draft.deepSeekApiKey.trim().length >= 20) {
                                                onTestDeepSeek(draft)
                                            }
                                        } else {
                                            if (diagnostics.geminiModels.isEmpty() && draft.apiKey.trim().length >= 24) {
                                                onTestGemini(draft)
                                            }
                                        }
                                        showModelPickerDialog = true
                                    },
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Модель",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = matchedModel?.displayName ?: currentModelId,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (matchedModel != null) {
                                            val subtitleText = buildString {
                                                if (matchedModel.displayName != matchedModel.id) {
                                                    append(matchedModel.id)
                                                }
                                                matchedModel.badge?.let { b ->
                                                    if (isNotEmpty()) append(" · ")
                                                    append(b)
                                                }
                                            }
                                            if (subtitleText.isNotEmpty()) {
                                                Text(
                                                    text = subtitleText,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (matchedModel.isRecommended) {
                                                        MaterialTheme.colorScheme.tertiary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                    if (diagnostics.isChecking) {
                                        LoadingIndicator(modifier = Modifier.size(22.dp))
                                    } else {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (currentModels.isNotEmpty()) {
                                                Text(
                                                    text = "${currentModels.size}",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            Icon(
                                                imageVector = Icons.Filled.ChevronRight,
                                                contentDescription = "Выбрать модель",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        SettingsTab.OFFLINE -> {
                            SectionTitle(
                                icon = Icons.Filled.PhoneAndroid,
                                title = "Автономно на телефоне",
                                subtitle = "Работает без интернета и платных ключей"
                            )

                            StatusRow(
                                label = "Распознавание речи",
                                value = if (diagnostics.onDeviceSpeechAvailable) "Готово" else "Нет языкового пакета",
                                isOk = diagnostics.onDeviceSpeechAvailable
                            )
                            StatusRow(
                                label = "Gemini Nano (Pixel)",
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
                                    Text(diagnostics.nanoDownloadInfo ?: "Скачать Gemini Nano")
                                }
                            }

                            SwitchRow(
                                title = "Редактор Gemini Nano",
                                subtitle = "Иначе применяется встроенный локальный корректор",
                                checked = draft.useGeminiNanoOnDevice,
                                onCheckedChange = { draft = draft.copy(useGeminiNanoOnDevice = it) }
                            )
                        }

                        SettingsTab.CUSTOM -> {
                            SectionTitle(
                                icon = Icons.Filled.Computer,
                                title = "Свой сервер или API",
                                subtitle = "Локальный ПК по Wi-Fi (Whisper + Ollama), OpenAI или Демо"
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = draft.provider == AiProviderType.LOCAL_SERVER,
                                    onClick = {
                                        draft = draft.copy(provider = AiProviderType.LOCAL_SERVER)
                                        onClearStatus()
                                    },
                                    label = { Text("ПК (Whisper + Ollama)") }
                                )
                                FilterChip(
                                    selected = draft.provider == AiProviderType.OPENAI,
                                    onClick = {
                                        draft = draft.copy(provider = AiProviderType.OPENAI)
                                        onClearStatus()
                                    },
                                    label = { Text("OpenAI API") }
                                )
                                FilterChip(
                                    selected = draft.provider == AiProviderType.DEMO,
                                    onClick = {
                                        draft = draft.copy(provider = AiProviderType.DEMO)
                                        onClearStatus()
                                    },
                                    label = { Text("Демо") }
                                )
                            }

                            when (draft.provider) {
                                AiProviderType.LOCAL_SERVER -> {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(
                                            selected = draft.localAsrBackend == LocalAsrBackend.OPENAI_COMPATIBLE,
                                            onClick = { draft = draft.copy(localAsrBackend = LocalAsrBackend.OPENAI_COMPATIBLE) },
                                            label = { Text("Faster-Whisper") }
                                        )
                                        FilterChip(
                                            selected = draft.localAsrBackend == LocalAsrBackend.WHISPER_CPP,
                                            onClick = { draft = draft.copy(localAsrBackend = LocalAsrBackend.WHISPER_CPP) },
                                            label = { Text("Whisper.cpp") }
                                        )
                                    }
                                    OutlinedTextField(
                                        value = draft.localAsrUrl,
                                        onValueChange = { draft = draft.copy(localAsrUrl = it) },
                                        modifier = Modifier.fillMaxWidth(),
                                        singleLine = true,
                                        label = { Text("Адрес Whisper") },
                                        placeholder = { Text("http://192.168.1.100:8000") },
                                        shape = RoundedCornerShape(18.dp)
                                    )
                                    OutlinedTextField(
                                        value = draft.localLlmUrl,
                                        onValueChange = { draft = draft.copy(localLlmUrl = it) },
                                        modifier = Modifier.fillMaxWidth(),
                                        singleLine = true,
                                        label = { Text("Адрес Ollama (необязательно)") },
                                        placeholder = { Text("http://192.168.1.100:11434") },
                                        shape = RoundedCornerShape(18.dp)
                                    )
                                    if (draft.localLlmUrl.isNotBlank()) {
                                        OutlinedTextField(
                                            value = draft.localLlmModel,
                                            onValueChange = { draft = draft.copy(localLlmModel = it) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true,
                                            label = { Text("Модель Ollama") },
                                            shape = RoundedCornerShape(18.dp)
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { onTestLocalServer(draft) },
                                        enabled = !diagnostics.isChecking,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(16.dp)
                                    ) {
                                        Text(if (diagnostics.isChecking) "Проверка..." else "Проверить сервер")
                                    }
                                }

                                AiProviderType.OPENAI -> {
                                    OutlinedTextField(
                                        value = draft.apiKey,
                                        onValueChange = { draft = draft.copy(apiKey = it) },
                                        modifier = Modifier.fillMaxWidth(),
                                        singleLine = true,
                                        label = { Text("OpenAI API Key") },
                                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                                        supportingText = {
                                            ApiKeyHelpLink(
                                                prefix = "Нет ключа? ",
                                                linkLabel = "OpenAI Platform ↗",
                                                url = "https://platform.openai.com/api-keys"
                                            )
                                        },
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
                                        label = { Text("Модель-редактор") },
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

                                else -> {
                                    Text(
                                        text = "Демо-режим создаёт тестовую расшифровку и конспект без сети и API-ключей.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    AnimatedVisibility(visible = !diagnostics.statusMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (diagnostics.isSuccess) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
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

            // 3. Essential transcription settings only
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
                    Text(
                        text = "Язык и автоматизация",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        ButtonGroup(overflowIndicator = {}) {
                            listOf("auto" to "Авто", "ru" to "Русский", "en" to "English").forEach { (code, label) ->
                                toggleableItem(
                                    checked = draft.language == code,
                                    onCheckedChange = { draft = draft.copy(language = code) },
                                    label = label
                                )
                            }
                        }
                    }
                    SwitchRow(
                        title = "Расшифровывать сразу после записи",
                        subtitle = "Автоматически запускать ИИ по кнопке «Готово»",
                        checked = draft.autoTranscribeAfterRecord,
                        onCheckedChange = { draft = draft.copy(autoTranscribeAfterRecord = it) }
                    )
                }
            }

            // 4. Progressive Disclosure: Advanced editorial & speaker options
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .clickable { showAdvanced = !showAdvanced },
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("Тонкая настройка редактуры", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = draft.editorialStyle.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Icon(
                            imageVector = if (showAdvanced) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = null
                        )
                    }

                    AnimatedVisibility(visible = showAdvanced) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            HorizontalDivider()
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
                            SwitchRow(
                                title = "Убирать слова-паразиты",
                                subtitle = "Очищает «э-э», «ну», «как бы», «типа»",
                                checked = draft.removeFillers,
                                onCheckedChange = { draft = draft.copy(removeFillers = it) }
                            )
                            SwitchRow(
                                title = "Разделять спикеров",
                                subtitle = "Помечает участников диалога",
                                checked = draft.diarizeSpeakers,
                                onCheckedChange = { draft = draft.copy(diarizeSpeakers = it) }
                            )
                        }
                    }
                }
            }

            Button(
                onClick = { onSave(draft) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(20.dp)
            ) {
                Text("Сохранить", style = MaterialTheme.typography.titleMedium)
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (showModelPickerDialog) {
        val isDeepSeek = draft.provider == AiProviderType.DEEPSEEK
        CloudModelPickerDialog(
            title = if (isDeepSeek) "Модель DeepSeek" else "Модель Gemini",
            selectedModelId = if (isDeepSeek) draft.deepSeekModel else draft.geminiModel,
            models = if (isDeepSeek) diagnostics.deepSeekModels else diagnostics.geminiModels,
            isLoading = diagnostics.isChecking,
            onRefresh = { if (isDeepSeek) onTestDeepSeek(draft) else onTestGemini(draft) },
            onSelect = { modelId ->
                draft = if (isDeepSeek) {
                    draft.copy(deepSeekModel = modelId)
                } else {
                    draft.copy(geminiModel = modelId)
                }
                showModelPickerDialog = false
            },
            onDismiss = { showModelPickerDialog = false }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CloudModelPickerDialog(
    title: String,
    selectedModelId: String,
    models: List<com.expressive.voicerecorder.ai.GeminiModelInfo>,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var customId by remember(selectedModelId) { mutableStateOf(selectedModelId) }

    val filtered = remember(models, search) {
        val q = search.trim().lowercase()
        if (q.isEmpty()) models else models.filter {
            it.id.lowercase().contains(q) ||
                it.displayName.lowercase().contains(q) ||
                (it.badge?.lowercase()?.contains(q) == true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = onRefresh, enabled = !isLoading) {
                    if (isLoading) {
                        LoadingIndicator(modifier = Modifier.size(20.dp))
                    } else {
                        Icon(Icons.Filled.Refresh, contentDescription = "Обновить список")
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (models.isNotEmpty()) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Поиск (2.5, 3, flash, pro)") },
                        shape = RoundedCornerShape(16.dp)
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        filtered.forEach { info ->
                            val selected = info.id == selectedModelId
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onSelect(info.id) },
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = info.displayName,
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = info.id,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        info.badge?.let { badgeText ->
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (info.isRecommended) {
                                                    MaterialTheme.colorScheme.tertiaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                                }
                                            ) {
                                                Text(
                                                    text = badgeText,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (info.isRecommended) {
                                                        MaterialTheme.colorScheme.onTertiaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Text(
                        text = if (isLoading) {
                            "Загружаем доступные модели с ключа..."
                        } else {
                            "Нажмите значок обновления или введите ID модели вручную."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OutlinedTextField(
                    value = customId,
                    onValueChange = { customId = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Или введите ID вручную") },
                    shape = RoundedCornerShape(16.dp)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val id = customId.trim()
                if (id.isNotEmpty()) onSelect(id) else onDismiss()
            }) { Text("Выбрать") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        }
    )
}

@Composable
private fun SectionTitle(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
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
private fun SwitchRow(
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

@Composable
private fun ApiKeyHelpLink(
    prefix: String,
    linkLabel: String,
    url: String
) {
    val linkColor = MaterialTheme.colorScheme.primary
    val annotated = remember(prefix, linkLabel, url, linkColor) {
        buildAnnotatedString {
            append(prefix)
            withLink(
                LinkAnnotation.Url(
                    url = url,
                    styles = TextLinkStyles(
                        style = SpanStyle(
                            color = linkColor.copy(alpha = 0.88f),
                            textDecoration = TextDecoration.Underline
                        )
                    )
                )
            ) {
                append(linkLabel)
            }
        }
    }
    Text(
        text = annotated,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
