package com.github.lonepheasantwarrior.talkify.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.animation.core.Animatable
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.github.lonepheasantwarrior.talkify.domain.immersive.ReadingLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingValidator
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingLimits
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingMode
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.immersive.AnalyzedSegment
import com.github.lonepheasantwarrior.talkify.domain.immersive.AttributionReason
import com.github.lonepheasantwarrior.talkify.domain.immersive.Casting
import com.github.lonepheasantwarrior.talkify.domain.immersive.SegmentKind
import com.github.lonepheasantwarrior.talkify.domain.immersive.SpeechPlan
import com.github.lonepheasantwarrior.talkify.ui.theme.LocalWindowLayout
import com.github.lonepheasantwarrior.talkify.ui.theme.horizontalSafeArea
import com.github.lonepheasantwarrior.talkify.ui.theme.TalkifyMotion
import com.github.lonepheasantwarrior.talkify.ui.theme.fillContentWidth
import com.github.lonepheasantwarrior.talkify.ui.viewmodel.immersive.ImmersiveReadingState
import kotlinx.coroutines.delay

@Composable
internal fun StudioActions(
    state: ImmersiveReadingState,
    onPlay: () -> Unit,
    onStop: () -> Unit,
    onSave: () -> Unit,
    managing: Boolean,
    onDiscard: () -> Unit,
) {
    val windowLayout = LocalWindowLayout.current
    Surface(tonalElevation = 3.dp) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.horizontalSafeArea)
                .navigationBarsPadding()
                .imePadding(),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .fillContentWidth(windowLayout)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.dirty && (state.settings.profiles.isNotEmpty() || state.initialDraft != null)) {
                    TextButton(onClick = onDiscard, enabled = !state.busy) {
                        Text(stringResource(R.string.studio_revert))
                    }
                }
                if (state.dirty || (managing && state.draft != null)) {
                    OutlinedButton(onClick = onSave, enabled = !state.busy) {
                        Text(stringResource(R.string.studio_save))
                    }
                }
                Button(
                    onClick = if (state.previewPlaying) onStop else onPlay,
                    modifier = Modifier.weight(1f),
                    enabled = state.previewPlaying || state.analysis?.plan?.hasReadableContent == true,
                ) {
                    Icon(if (state.previewPlaying) Icons.Default.Stop else Icons.Default.PlayArrow, null)
                    Text(stringResource(if (state.previewPlaying) R.string.immersive_preview_stop else R.string.studio_play))
                }
            }
        }
    }
}

@Composable
private fun ReadingLayer.tint() = when (this) {
    ReadingLayer.NARRATOR -> MaterialTheme.colorScheme.surfaceContainerHigh
    ReadingLayer.DIALOGUE -> MaterialTheme.colorScheme.primaryContainer
    ReadingLayer.RESPONSE -> MaterialTheme.colorScheme.tertiaryContainer
    ReadingLayer.CHARACTER -> MaterialTheme.colorScheme.secondaryContainer
}

private val ReadingLayer.label: Int get() = when (this) {
    ReadingLayer.NARRATOR -> R.string.immersive_analysis_narration
    ReadingLayer.DIALOGUE -> R.string.studio_dialogue
    ReadingLayer.RESPONSE -> R.string.studio_response
    ReadingLayer.CHARACTER -> R.string.immersive_roles
}

@Composable
internal fun SoundPalette(
    profile: ReadingProfile,
    voices: Map<String, String>,
    voicesLoading: Boolean = false,
    onPick: (ReadingLayer) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(profile.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(providerName(profile.providerId), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val layers = buildList {
                add(ReadingLayer.NARRATOR to profile.narratorVoice)
                add(ReadingLayer.DIALOGUE to profile.defaultRoleVoice)
                if (profile.mode == ReadingMode.NOVEL) add(ReadingLayer.RESPONSE to profile.effectiveResponse)
            }
            for ((layer, voice) in layers) {
                Surface(onClick = { onPick(layer) }, modifier = Modifier.weight(1f),
                    shape = MaterialTheme.shapes.large, color = layer.tint()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(layer.label), style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.weight(1f))
                            Icon(Icons.Default.Edit, stringResource(R.string.immersive_change_voice), Modifier.size(14.dp))
                        }
                        val voiceLabel = when {
                            voice == null -> stringResource(R.string.immersive_voice_unset)
                            voices[voice.voiceId] != null -> voices[voice.voiceId].orEmpty()
                            voicesLoading -> stringResource(R.string.immersive_voice_loading)
                            else -> voice.voiceId
                        }
                        Text(voiceLabel,
                            style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ScriptEditor(
    profile: ReadingProfile,
    text: String,
    editing: Boolean,
    onEditingChange: (Boolean) -> Unit,
    onText: (String) -> Unit,
    onMode: (ReadingMode) -> Unit,
) {
    val script = profile.mode == ReadingMode.SCRIPT
    val sample = stringResource(if (script) R.string.studio_script_sample else R.string.studio_novel_sample)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                ReadingMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = mode == profile.mode,
                        onClick = { onMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index, ReadingMode.entries.size),
                    ) {
                        Text(stringResource(if (mode == ReadingMode.NOVEL) R.string.studio_novel else R.string.studio_script))
                    }
                }
            }
            TextButton(onClick = { onEditingChange(!editing) }) {
                Icon(if (editing) Icons.Default.Check else Icons.Default.Edit, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(if (editing) R.string.studio_done else R.string.studio_edit))
            }
        }
        if (!editing) {
            if (text.isBlank()) {
                OutlinedButton(onClick = { onText(sample) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.immersive_use_sample))
                }
            }
            return@Column
        }
        OutlinedTextField(
            value = text, onValueChange = onText, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.studio_input)) },
            minLines = 3, maxLines = 7, shape = MaterialTheme.shapes.large,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.studio_privacy), Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { onText(if (text.isBlank()) sample else "") }) {
                Text(stringResource(if (text.isBlank()) R.string.immersive_use_sample else R.string.studio_clear))
            }
        }
    }
}

internal fun LazyListScope.readingResults(
    profile: ReadingProfile,
    plan: SpeechPlan,
    voices: Map<String, String>,
    voicesLoading: Boolean,
    playingStart: Int?,
    revealedStarts: MutableSet<Int>,
    onAssign: (List<String>) -> Unit,
    onListen: (AnalyzedSegment) -> Unit,
    onEdit: (AnalyzedSegment) -> Unit,
) {
    val visible = plan.analysis.filterNot { segment ->
        segment.kind == SegmentKind.NARRATION &&
            plan.text.substring(segment.start, segment.endExclusive).isBlank()
    }
    val names = Casting.suggestions(plan)
    val available = ImmersiveReadingLimits.MAX_ROLES_PER_PROFILE - profile.roles.size
    val canAssign = names.isNotEmpty() && available > 0
    val warning = when {
        plan.warnings.limitExceeded || plan.warnings.budgetExceeded -> R.string.immersive_analysis_limit
        plan.warnings.unclosedQuote -> R.string.immersive_analysis_unclosed
        !plan.hasReadableContent -> R.string.immersive_preview_no_text
        else -> null
    }
    if (warning != null || canAssign) item {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (warning != null) Text(stringResource(warning), color = MaterialTheme.colorScheme.tertiary)
            if (canAssign) {
                var choosing by remember(plan) { mutableStateOf(false) }
                if (choosing) {
                    CastingDialog(names, available, { choosing = false }) {
                        choosing = false
                        onAssign(it)
                    }
                }
                FilledTonalButton(
                    onClick = { choosing = true },
                    enabled = profile.defaultRoleVoice != null && profile.narratorVoice != null && voices.isNotEmpty(),
                ) { Text(stringResource(R.string.studio_assign, minOf(names.size, available))) }
            }
        }
    }
    itemsIndexed(visible, key = { _, segment -> segment.start }) { index, segment ->
        val label = segment.roleName ?: segment.speakerLabel ?: stringResource(segment.layer.label)
        val color = segment.layer.tint()
        val voiceLabel = voices[segment.voiceId]
            ?: if (voicesLoading) stringResource(R.string.immersive_voice_loading)
            else segment.voiceId.ifBlank { stringResource(R.string.immersive_voice_unset) }
        Surface(
            onClick = { onEdit(segment) },
            modifier = Modifier.revealOnFirstAppear(segment.start, index, revealedStarts),
            shape = MaterialTheme.shapes.large,
            color = color,
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 10.dp, top = 4.dp, bottom = 14.dp)) {
                val text = remember(plan, segment) { plan.text.substring(segment.start, segment.endExclusive).trim() }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                        modifier = Modifier.weight(1f), overflow = TextOverflow.Ellipsis)
                    Text(voiceLabel,
                        style = MaterialTheme.typography.labelMedium, maxLines = 1,
                        modifier = Modifier.weight(1f), textAlign = TextAlign.End, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(8.dp))
                    if (segment.speakerLabel != null) {
                        Icon(Icons.Default.PersonAdd, stringResource(R.string.studio_bind), Modifier.size(18.dp))
                    } else {
                        Icon(Icons.Default.Edit, stringResource(R.string.immersive_change_voice), Modifier.size(16.dp))
                    }
                    val playing = playingStart == segment.start
                    IconButton(
                        onClick = { onListen(segment) },
                        enabled = remember(text) { ImmersiveReadingValidator.hasReadableContent(text) },
                    ) {
                        Icon(if (playing) Icons.Default.Stop else Icons.Default.PlayArrow,
                            stringResource(if (playing) R.string.immersive_preview_stop else R.string.studio_clip))
                    }
                }
                Text(text, style = MaterialTheme.typography.bodyLarge, maxLines = 8, overflow = TextOverflow.Ellipsis)
                val hint = when {
                    segment.reason == AttributionReason.CONFLICT -> R.string.immersive_analysis_reason_conflict
                    segment.narrationFallback -> R.string.immersive_analysis_reason_none
                    else -> null
                }
                if (hint != null) Text(
                    stringResource(hint), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}

/**
 * 解析结果卡片首次出现时的入场修饰：线性渐显 + 轻微上移。
 *
 * - 解析结果晚于页面骨架到达，若直接出现会有明显跳动；这里用 [graphicsLayer]
 *   只改变绘制属性，不触发布局二次测量，卡片占位稳定。
 * - [revealedStarts] 记录已展示过的片段起点，滚动回收后重新组合不重复播放。
 * - 逐项错峰封顶在 [TalkifyMotion.LIST_REVEAL_MAX_STAGGER_STEPS] 步，长文本
 *   不会让列表末尾等待过久。
 */
@Composable
private fun Modifier.revealOnFirstAppear(
    key: Int,
    index: Int,
    revealedStarts: MutableSet<Int>,
): Modifier {
    val animate = remember(key) { revealedStarts.add(key) }
    val progress = remember(key) { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(key) {
        if (animate) {
            val delayMs = minOf(index, TalkifyMotion.LIST_REVEAL_MAX_STAGGER_STEPS) *
                TalkifyMotion.LIST_REVEAL_STAGGER_MS
            if (delayMs > 0) delay(delayMs)
            progress.animateTo(1f, TalkifyMotion.listReveal)
        }
    }
    return this.graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 8.dp.toPx()
    }
}

@Composable
private fun CastingDialog(
    names: List<String>,
    limit: Int,
    onDismiss: () -> Unit,
    onAssign: (List<String>) -> Unit,
) {
    var selected by remember { mutableStateOf(names.take(limit).toSet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.studio_choose)) },
        text = {
            Column {
                Text(stringResource(R.string.studio_choose_hint, limit))
                LazyColumn(Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    itemsIndexed(names, key = { _, name -> name }) { index, name ->
                        val checked = name in selected
                        val enabled = checked || selected.size < limit
                        SegmentedListItem(
                            checked = checked,
                            enabled = enabled,
                            onCheckedChange = { selected = if (it) selected + name else selected - name },
                            shapes = ListItemDefaults.segmentedShapes(index, names.size),
                            leadingContent = { Checkbox(checked, onCheckedChange = null, enabled = enabled) },
                        ) { Text(name) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onAssign(names.filter { it in selected }) }, enabled = selected.isNotEmpty()) {
                Text(stringResource(R.string.studio_confirm, selected.size))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.immersive_dialog_cancel)) } },
    )
}
