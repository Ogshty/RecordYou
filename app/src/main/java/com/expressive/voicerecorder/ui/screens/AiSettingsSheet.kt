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
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.OfflineBolt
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
import androidx.compose.material3.LinearProgressIndicator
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
import com.expressive.voicerecorder.ai.GeminiModelInfo
import com.expressive.voicerecorder.ai.LocalModelsState
import com.expressive.voicerecorder.model.AiProviderType
import com.expressive.voicerecorder.model.AiSettings
import com.expressive.voicerecorder.model.AudioQuality
import com.expressive.voicerecorder.model.EditorialStyle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AiSettingsSheet(
    currentSettings: AiSettings,
    localModelsState: LocalModelsState,
    diagnostics: AiDiagnosticsState,
    onDismiss: () -> Unit,
    onSave: (AiSettings) -> Unit,
    onClearStatus: () -> Unit,
    onTestGemini: (AiSettings) -> Unit,
    onTestDeepSeek: (AiSettings) -> Unit,
    onDownloadLocalModels: () -> Unit,
    onCancelLocalDownload: () -> Unit,
    onDeleteLocalModels: () -> Unit
) {
    var draft by remember(currentSettings) { mutableStateOf(currentSettings) }
    var showKey by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var showModelPickerDialog by remember { mutableStateOf(false) }

    LaunchedEffect(draft.provider, draft.apiKey, draft.deepSeekApiKey) {
        when (draft.provider) {
            AiProviderType.GEMINI -> {
                val trimmedKey = draft.apiKey.trim()
                if (trimmedKey.length >= 24 && diagnostics.geminiModels.isEmpty() && !diagnostics.isChecking) {
                    onTestGemini(draft)
                }
            }
            AiProviderType.DEEPSEEK -> {
                val trimmedDsKey = draft.deepSeekApiKey.trim()
                if (trimmedDsKey.length >= 20 && diagnostics.deepSeekModels.isEmpty() && !diagnostics.isChecking) {
                    onTestDeepSeek(draft)
                }
            }
            AiProviderType.LOCAL -> Unit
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
            Column {
                Text(
                    text = "Настройки ИИ",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = "Выберите облачный или локальный движок ИИ",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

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
                        FilterChip(
                            selected = draft.provider == AiProviderType.LOCAL,
                            onClick = {
                                draft = draft.copy(provider = AiProviderType.LOCAL)
                                onClearStatus()
                            },
                            label = { Text("Локальный ИИ") }
                        )
                    }

                    if (draft.provider == AiProviderType.LOCAL) {
                        LocalAiDownloadPanel(
                            state = localModelsState,
                            onDownload = onDownloadLocalModels,
                            onCancel = onCancelLocalDownload,
                            onDelete = onDeleteLocalModels
                        )
                    } else {
                        val isDeepSeek = draft.provider == AiProviderType.DEEPSEEK
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = if (isDeepSeek) "DeepSeek API" else "Google Gemini",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (isDeepSeek) {
                                    "Грамотная редактура, заголовок, резюме и задачи через DeepSeek"
                                } else {
                                    "Точная расшифровка речи, спикеры, пунктуация и задачи"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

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
                    } // end cloud provider else
                }
            }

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
                            Text(
                                text = "Качество записи (AAC)",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AudioQuality.entries.forEach { quality ->
                                    FilterChip(
                                        selected = draft.audioQuality == quality,
                                        onClick = { draft = draft.copy(audioQuality = quality) },
                                        label = { Text(quality.label) }
                                    )
                                }
                            }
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
    models: List<GeminiModelInfo>,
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

@Composable
private fun LocalAiDownloadPanel(
    state: LocalModelsState,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Filled.OfflineBolt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column {
                Text(
                    text = "Whisper Turbo + Qwen3-4B",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Полностью офлайн на телефоне · без ключей и лимитов · ~2.75 ГБ",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        when {
            state.isDownloading -> {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val downloadedMb = state.downloadedBytes / (1024L * 1024L)
                        val totalMb = state.totalExpectedBytes / (1024L * 1024L)
                        val pct = (state.progress * 100f).toInt()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = state.currentModelLabel.ifBlank { "Загрузка моделей..." },
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                text = "$downloadedMb / $totalMb МБ ($pct%)",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        LinearProgressIndicator(
                            progress = { state.progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = onCancel) {
                                Text("Отменить")
                            }
                        }
                    }
                }
            }

            state.isReady -> {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "Модели скачаны и готовы",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                                Text(
                                    text = "Работает полностью без интернета",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f)
                                )
                            }
                        }
                        IconButton(onClick = onDelete) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = "Удалить локальные модели",
                                tint = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }
            }

            else -> {
                val partialMb = state.downloadedBytes / (1024L * 1024L)
                Button(
                    onClick = onDownload,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (partialMb > 5L) "Докачать модели ($partialMb МБ уже на диске)"
                        else "Скачать модели (~2.75 ГБ)"
                    )
                }
            }
        }

        AnimatedVisibility(visible = !state.error.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = state.error.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    OutlinedButton(onClick = onDownload) {
                        Text("Повтор")
                    }
                }
            }
        }
    }
}
