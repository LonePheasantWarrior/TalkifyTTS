package com.github.lonepheasantwarrior.talkify.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.ConfigItem
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import com.github.lonepheasantwarrior.talkify.ui.theme.TalkifyMotion
import com.github.lonepheasantwarrior.talkify.ui.viewmodel.localmodel.DownloadProgress

/**
 * 配置编辑器组件
 *
 * 展示并编辑供应商配置，包括 API Key 输入和声音选择
 *
 * @param providerName 供应商名称
 * @param configItems 配置项列表
 * @param availableVoices 可选声音列表
 * @param onItemValueChange 配置项值变化的回调
 * @param onSaveClick 保存按钮点击的回调
 * @param onVoiceSelected 声音选择的回调
 * @param modifier 修饰符
 * @param advancedItemKeys 应放入"高级设置"折叠面板的配置项 key 集合
 * @param downloadingModelProgress 本地模型下载进度（model_id 项下方展示进度条；null 或已完成不展示）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfigEditor(
    providerName: String,
    configItems: List<ConfigItem>,
    availableVoices: List<VoiceInfo>,
    onItemValueChange: (ConfigItem, String) -> Unit,
    onSaveClick: () -> Unit,
    onVoiceSelected: (VoiceInfo) -> Unit,
    modifier: Modifier = Modifier,
    advancedItemKeys: Set<String> = setOf("api_url", "model_id"),
    downloadingModelProgress: DownloadProgress? = null,
    validationError: String? = null,
    voiceEditor: (@Composable (ConfigItem, (String) -> Unit) -> Unit)? = null,
    voicesLoading: Boolean = false,
) {
    var isModified by remember { mutableStateOf(false) }
    var advancedExpanded by remember { mutableStateOf(false) }

    val regularItems = configItems.filter { it.key !in advancedItemKeys }
    val advancedItems = configItems.filter { it.key in advancedItemKeys }
    val hasVisibleAdvancedItems = advancedItems.any { it.isVisibleIn(configItems) }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = stringResource(R.string.config_title_format, providerName),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(16.dp))

            // 基础配置项
            regularItems.forEach { item ->
                AnimatedConfigItem(item = item, allItems = configItems) {
                    val change: (String) -> Unit = { newValue ->
                        isModified = true
                        onItemValueChange(item, newValue)
                    }
                    if (item.isVoiceSelector && voicesLoading) {
                        VoiceLoadingField(item)
                    } else if (item.isVoiceSelector && voiceEditor != null) {
                        voiceEditor(item, change)
                    } else {
                        ConfigItemEditor(
                            item = item,
                            availableVoices = availableVoices,
                            onValueChange = change,
                            onVoiceSelected = onVoiceSelected
                        )
                    }
                    val downloadState = downloadingModelProgress
                    if (item.key == "model_id" && downloadState != null && !downloadState.isCompleted) {
                        val animatedProgress by animateFloatAsState(
                            targetValue = downloadState.progress / 100f,
                            animationSpec = TalkifyMotion.effectsDefault,
                            label = "model_download_progress"
                        )
                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(
                                R.string.model_download_progress,
                                downloadState.displayName,
                                downloadState.progress
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (hasVisibleAdvancedItems) {
                Spacer(modifier = Modifier.height(4.dp))

                AdvancedSettingsSection(
                    expanded = advancedExpanded,
                    onToggle = { advancedExpanded = !advancedExpanded },
                    advancedItems = advancedItems,
                    allItems = configItems,
                    availableVoices = availableVoices,
                    voicesLoading = voicesLoading,
                    onValueChange = { item, newValue ->
                        isModified = true
                        onItemValueChange(item, newValue)
                    },
                    onVoiceSelected = onVoiceSelected
                )

                Spacer(modifier = Modifier.height(12.dp))
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (validationError != null) {
                Text(validationError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
            }
            Button(
                onClick = onSaveClick,
                enabled = isModified && validationError == null && !voicesLoading,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.save_config))
            }
        }
    }
}

/**
 * 配置项在给定列表语境下是否展示（[ConfigItem.visibleWhen] 为 null 时始终展示）
 */
private fun ConfigItem.isVisibleIn(items: List<ConfigItem>): Boolean =
    visibleWhen?.invoke(items) ?: true

/**
 * 配置项条目的出现/消失过渡容器。
 *
 * 依据 [ConfigItem.visibleWhen] 以「展开/收起 + 淡入/淡出」过渡条目的展示与隐藏
 * （动画语言与"高级设置"折叠面板一致），避免配置项联动显隐时的突兀跳变。
 * 隐藏仅影响渲染，条目值仍保留在配置列表中随保存持久化。
 */
@Composable
private fun AnimatedConfigItem(
    item: ConfigItem,
    allItems: List<ConfigItem>,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = item.isVisibleIn(allItems),
        enter = expandVertically(
            animationSpec = TalkifyMotion.spatialDefaultOf(IntSize.VisibilityThreshold)
        ) + fadeIn(animationSpec = TalkifyMotion.effectsDefaultOf()),
        exit = shrinkVertically(
            animationSpec = TalkifyMotion.spatialDefaultOf(IntSize.VisibilityThreshold)
        ) + fadeOut(animationSpec = TalkifyMotion.effectsDefaultOf())
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

/**
 * 高级设置折叠面板
 *
 * 遵循 Material 3 Expressive 设计规范，将 API 地址、模型 ID 等非核心配置项
 * 折叠为一个可展开的"高级设置"区域，保持配置界面的清爽整洁。
 *
 * @param advancedItems 待渲染的高级配置项（不含条件隐藏过滤，显隐由条目过渡动画承接）
 * @param allItems 全部配置项，作为 [ConfigItem.visibleWhen] 的联动判断语境
 */
@Composable
private fun AdvancedSettingsSection(
    expanded: Boolean,
    onToggle: () -> Unit,
    advancedItems: List<ConfigItem>,
    allItems: List<ConfigItem>,
    availableVoices: List<VoiceInfo>,
    voicesLoading: Boolean,
    onValueChange: (ConfigItem, String) -> Unit,
    onVoiceSelected: (VoiceInfo) -> Unit
) {
    val rotationAngle by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = TalkifyMotion.spatialFast,
        label = "chevron_rotation"
    )

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 0.dp
    ) {
        Column {
            // 折叠标题栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.advanced_settings),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = if (expanded)
                        stringResource(R.string.collapse)
                    else
                        stringResource(R.string.expand),
                    modifier = Modifier
                        .size(20.dp)
                        .rotate(rotationAngle),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 高级设置内容（带动画展开/折叠）
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(
                    animationSpec = TalkifyMotion.spatialDefaultOf(IntSize.VisibilityThreshold)
                ) + fadeIn(animationSpec = TalkifyMotion.effectsDefaultOf()),
                exit = shrinkVertically(
                    animationSpec = TalkifyMotion.spatialDefaultOf(IntSize.VisibilityThreshold)
                ) + fadeOut(animationSpec = TalkifyMotion.effectsDefaultOf())
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                ) {
                    // 顶部分割线
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(0.5.dp)
                    ) {}

                    Spacer(modifier = Modifier.height(16.dp))

                    advancedItems.forEach { item ->
                        AnimatedConfigItem(item = item, allItems = allItems) {
                            if (item.isVoiceSelector && voicesLoading) {
                                VoiceLoadingField(item)
                            } else {
                                ConfigItemEditor(
                                    item = item,
                                    availableVoices = availableVoices,
                                    onValueChange = { newValue ->
                                        onValueChange(item, newValue)
                                    },
                                    onVoiceSelected = onVoiceSelected
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 音色目录加载中的占位输入框：占位高度与常规声音选择一致，避免配置面板高度跳动。 */
@Composable
private fun VoiceLoadingField(item: ConfigItem) {
    OutlinedTextField(
        value = "",
        onValueChange = {},
        readOnly = true,
        enabled = false,
        label = { Text(item.label) },
        placeholder = { Text(stringResource(R.string.voice_select_placeholder)) },
        trailingIcon = {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
            )
        },
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("DEPRECATION") // 受控单行输入框仍使用 PasswordVisualTransformation 隐藏 API Key
@Composable
private fun ConfigItemEditor(
    item: ConfigItem,
    availableVoices: List<VoiceInfo>,
    onValueChange: (String) -> Unit,
    onVoiceSelected: (VoiceInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    if (item.isVoiceSelector && availableVoices.isNotEmpty()) {
        var expanded by remember { mutableStateOf(false) }
        var query by remember { mutableStateOf("") }
        val selectedVoice = availableVoices.find { it.voiceId == item.value }

        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = {
                expanded = it
                if (!it) query = ""
            },
            modifier = modifier
        ) {
            OutlinedTextField(
                value = item.displayValue
                    ?: selectedVoice?.displayName
                    ?: stringResource(R.string.voice_select_placeholder),
                onValueChange = {},
                readOnly = true,
                label = { Text(item.label) },
                shape = MaterialTheme.shapes.medium,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
            )

            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = {
                    expanded = false
                    query = ""
                }
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.voice_search_placeholder)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                )
                val keyword = query.trim()
                val filteredVoices = if (keyword.isEmpty()) {
                    availableVoices
                } else {
                    availableVoices.filter { voice ->
                        voice.displayName.contains(keyword, ignoreCase = true) ||
                            voice.voiceId.contains(keyword, ignoreCase = true) ||
                            voice.group?.contains(keyword, ignoreCase = true) == true ||
                            voice.languages.label.contains(keyword, ignoreCase = true) ||
                            voice.languages.tags.any { it.contains(keyword, ignoreCase = true) }
                    }
                }
                if (filteredVoices.isEmpty()) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.voice_search_empty)) },
                        onClick = {},
                        enabled = false
                    )
                } else {
                    // 阿里云 153 项量级：懒加载 + 搜索，而非展开时一次性组合全部菜单项
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                    ) {
                        items(filteredVoices, key = { it.voiceId }) { voice ->
                            val label = voice.group?.takeIf { it.isNotBlank() }
                                ?.let { "$it · ${voice.displayName}" }
                                ?: voice.displayName
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = label,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                onClick = {
                                    onValueChange(voice.voiceId)
                                    onVoiceSelected(voice)
                                    query = ""
                                    expanded = false
                                }
                            )
                        }
                    }
                }
            }
        }
    } else if (item.dropdownOptions != null) {
        var expanded by remember { mutableStateOf(false) }
        val selectedOption = item.dropdownOptions.find { it.first == item.value }
        val displayText = item.displayValue ?: selectedOption?.second ?: item.value

        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = it },
            modifier = modifier
        ) {
            OutlinedTextField(
                value = displayText,
                onValueChange = {},
                readOnly = true,
                label = { Text(item.label) },
                shape = MaterialTheme.shapes.medium,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
            )

            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                item.dropdownOptions.forEach { (optionValue, optionLabel) ->
                    DropdownMenuItem(
                        text = { Text(optionLabel) },
                        onClick = {
                            onValueChange(optionValue)
                            expanded = false
                        }
                    )
                }
            }
        }
    } else if (item.isDialogEditor) {
        DialogEditorField(
            item = item,
            onValueChange = onValueChange
        )
    } else {
        OutlinedTextField(
            value = item.displayValue ?: item.value,
            onValueChange = onValueChange,
            label = { Text(item.label) },
            placeholder = item.placeholder?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(
                keyboardType = if (item.isNumericKeyboard) KeyboardType.Number else KeyboardType.Text
            ),
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            singleLine = true,
            enabled = !item.isVoiceSelector,
            visualTransformation = if (item.isPassword) {
                androidx.compose.ui.text.input.PasswordVisualTransformation()
            } else {
                androidx.compose.ui.text.input.VisualTransformation.None
            }
        )
    }
}

/**
 * 弹窗式多行文本编辑器
 *
 * 用于需要输入大段自然语言描述的配置项（如小米风格指令）。
 * 展示一个可点击的摘要卡片，点击后弹出遵循 Material 3 规范的对话框，
 * 通过多行文本输入框编辑完整内容，并支持辅助说明文字。
 */
@Composable
private fun DialogEditorField(
    item: ConfigItem,
    onValueChange: (String) -> Unit
) {
    // N19-c：对话框可见性与草稿用 rememberSaveable——旋转/配置变更后对话框消失、
    // 大段草稿丢失是纯 remember 状态的固有行为
    var showEditorDialog by rememberSaveable { mutableStateOf(false) }
    var showGuideDialog by rememberSaveable { mutableStateOf(false) }
    var draftValue by rememberSaveable(item.value) { mutableStateOf(item.value) }

    // 摘要卡片：模拟输入框外观，点击唤起编辑对话框
    OutlinedCard(
        onClick = {
            draftValue = item.value
            showEditorDialog = true
        },
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(4.dp))
                if (item.value.isNotBlank()) {
                    Text(
                        text = item.value,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        text = item.placeholder ?: "",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    // 编辑对话框：多行文本输入，支持大段文字
    if (showEditorDialog) {
        AlertDialog(
            onDismissRequest = { showEditorDialog = false },
            title = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item.editorTitle ?: item.label,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (item.guideContent != null) {
                            IconButton(onClick = { showGuideDialog = true }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                                    contentDescription = stringResource(R.string.usage_guide_help_icon),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    // 辅助说明文字紧贴标题下方展示
                    item.supportingText?.let { supportingText ->
                        Text(
                            text = supportingText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Start,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = draftValue,
                        onValueChange = { draftValue = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = item.placeholder?.let { { Text(it) } },
                        minLines = 4
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onValueChange(draftValue)
                        showEditorDialog = false
                    }
                ) {
                    Text(
                        text = stringResource(R.string.confirm),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showEditorDialog = false }
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        )
    }

    // 使用指南对话框
    if (showGuideDialog) {
        UsageGuideDialog(
            content = item.guideContent.orEmpty(),
            onDismiss = { showGuideDialog = false }
        )
    }
}

/**
 * 使用指南对话框
 *
 * 展示配置项的使用指南（Markdown 格式内容），支持长内容滚动浏览。
 * 遵循 Material 3 对话框规范：标题使用 HeadlineSmall，正文左对齐。
 */
@Composable
private fun UsageGuideDialog(
    content: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.usage_guide_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                MarkdownText(
                    content = content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.action_got_it),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    )
}
