package com.github.lonepheasantwarrior.talkify.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import com.github.lonepheasantwarrior.talkify.domain.multirole.ReadingLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.MultiRoleValidator
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.MultiRoleLimits
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.ReadingMode
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.multirole.AnalyzedSegment
import com.github.lonepheasantwarrior.talkify.domain.multirole.AttributionReason
import com.github.lonepheasantwarrior.talkify.domain.multirole.Casting
import com.github.lonepheasantwarrior.talkify.domain.multirole.SegmentKind
import com.github.lonepheasantwarrior.talkify.domain.multirole.SpeechPlan
import com.github.lonepheasantwarrior.talkify.ui.viewmodel.multirole.ImmersiveReadingState

@Composable
internal fun StudioActions(
    state: ImmersiveReadingState,
    onPlay: () -> Unit,
    onStop: () -> Unit,
    onSave: () -> Unit,
    managing: Boolean,
    onDiscard: () -> Unit,
) {
    Surface(tonalElevation = 3.dp) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(12.dp),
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
                Text(stringResource(if (state.previewPlaying) R.string.multirole_preview_stop else R.string.studio_play))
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
    ReadingLayer.NARRATOR -> R.string.multirole_analysis_narration
    ReadingLayer.DIALOGUE -> R.string.studio_dialogue
    ReadingLayer.RESPONSE -> R.string.studio_response
    ReadingLayer.CHARACTER -> R.string.multirole_roles
}

@Composable
internal fun SoundPalette(
    profile: ReadingProfile,
    voices: Map<String, String>,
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
                            Icon(Icons.Default.Edit, stringResource(R.string.multirole_change_voice), Modifier.size(14.dp))
                        }
                        Text(voices[voice?.voiceId] ?: voice?.voiceId ?: stringResource(R.string.multirole_voice_unset),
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
    onText: (String) -> Unit,
    onMode: (ReadingMode) -> Unit,
) {
    val script = profile.mode == ReadingMode.SCRIPT
    val sample = stringResource(if (script) R.string.studio_script_sample else R.string.studio_novel_sample)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        var editing by rememberSaveable(profile.id.value) { mutableStateOf(false) }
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
            TextButton(onClick = { editing = !editing }) {
                Icon(if (editing) Icons.Default.Check else Icons.Default.Edit, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(if (editing) R.string.studio_done else R.string.studio_edit))
            }
        }
        if (!editing) {
            if (text.isBlank()) {
                OutlinedButton(onClick = { onText(sample) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.multirole_use_sample))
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
                Text(stringResource(if (text.isBlank()) R.string.multirole_use_sample else R.string.studio_clear))
            }
        }
    }
}

internal fun LazyListScope.readingResults(
    profile: ReadingProfile,
    plan: SpeechPlan,
    voices: Map<String, String>,
    playingStart: Int?,
    onAssign: (List<String>) -> Unit,
    onListen: (AnalyzedSegment) -> Unit,
    onEdit: (AnalyzedSegment) -> Unit,
) {
    val visible = plan.analysis.filterNot { segment ->
        segment.kind == SegmentKind.NARRATION &&
            plan.text.substring(segment.start, segment.endExclusive).isBlank()
    }
    val names = Casting.suggestions(plan)
    val available = MultiRoleLimits.MAX_ROLES_PER_PROFILE - profile.roles.size
    val canAssign = names.isNotEmpty() && available > 0
    val warning = when {
        plan.warnings.limitExceeded || plan.warnings.budgetExceeded -> R.string.multirole_analysis_limit
        plan.warnings.unclosedQuote -> R.string.multirole_analysis_unclosed
        !plan.hasReadableContent -> R.string.multirole_preview_no_text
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
    items(visible, key = { it.start }) { segment ->
        val label = segment.roleName ?: segment.speakerLabel ?: stringResource(segment.layer.label)
        val color = segment.layer.tint()
        Surface(onClick = { onEdit(segment) }, shape = MaterialTheme.shapes.large, color = color) {
            Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 10.dp, top = 4.dp, bottom = 14.dp)) {
                val text = remember(plan, segment) { plan.text.substring(segment.start, segment.endExclusive).trim() }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                        modifier = Modifier.weight(1f), overflow = TextOverflow.Ellipsis)
                    Text(voices[segment.voiceId] ?: segment.voiceId.ifBlank { stringResource(R.string.multirole_voice_unset) },
                        style = MaterialTheme.typography.labelMedium, maxLines = 1,
                        modifier = Modifier.weight(1f), textAlign = TextAlign.End, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(8.dp))
                    if (segment.speakerLabel != null) {
                        Icon(Icons.Default.PersonAdd, stringResource(R.string.studio_bind), Modifier.size(18.dp))
                    } else {
                        Icon(Icons.Default.Edit, stringResource(R.string.multirole_change_voice), Modifier.size(16.dp))
                    }
                    val playing = playingStart == segment.start
                    IconButton(
                        onClick = { onListen(segment) },
                        enabled = remember(text) { MultiRoleValidator.hasReadableContent(text) },
                    ) {
                        Icon(if (playing) Icons.Default.Stop else Icons.Default.PlayArrow,
                            stringResource(if (playing) R.string.multirole_preview_stop else R.string.studio_clip))
                    }
                }
                Text(text, style = MaterialTheme.typography.bodyLarge, maxLines = 8, overflow = TextOverflow.Ellipsis)
                val hint = when {
                    segment.reason == AttributionReason.CONFLICT -> R.string.multirole_analysis_reason_conflict
                    segment.narrationFallback -> R.string.multirole_analysis_reason_none
                    else -> null
                }
                if (hint != null) Text(
                    stringResource(hint), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium
                )
            }
        }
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
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(names, key = { it }) { name ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = name in selected,
                                enabled = name in selected || selected.size < limit,
                                onCheckedChange = { selected = if (it) selected + name else selected - name },
                            )
                            Text(name)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onAssign(names.filter { it in selected }) }, enabled = selected.isNotEmpty()) {
                Text(stringResource(R.string.studio_confirm, selected.size))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.multirole_dialog_cancel)) } },
    )
}
