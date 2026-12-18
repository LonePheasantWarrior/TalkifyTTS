package com.github.lonepheasantwarrior.talkify.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import com.github.lonepheasantwarrior.talkify.ui.theme.TalkifyMotion

@Composable
fun VoicePreview(
    inputText: String,
    onInputTextChange: (String) -> Unit,
    availableVoices: List<VoiceInfo>,
    selectedVoice: VoiceInfo?,
    onVoiceSelected: (VoiceInfo) -> Unit,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    waveform: FloatArray = FloatArray(0),
    onPlayClick: () -> Unit,
    onStopClick: () -> Unit,
    onBrowseVoices: (() -> Unit)? = null,
    languageLabel: String? = null,
    voicesLoading: Boolean = false,
) {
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
        ) {
            Text(
                text = stringResource(R.string.voice_preview),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = inputText,
                onValueChange = onInputTextChange,
                label = { Text(stringResource(R.string.input_text_label)) },
                placeholder = { Text(stringResource(R.string.input_text_placeholder)) },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                minLines = 3,
                maxLines = 5
            )

            Spacer(modifier = Modifier.height(16.dp))

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = languageLabel ?: stringResource(R.string.select_voice),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (onBrowseVoices != null) {
                    TextButton(onClick = onBrowseVoices) { Text(stringResource(R.string.online_voice_settings)) }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (availableVoices.isEmpty() && voicesLoading) {
                // 与音色条保持近似高度，避免加载完成时卡片突然增高。
                Box(
                    modifier = Modifier.fillMaxWidth().height(40.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                }
            } else if (availableVoices.isEmpty()) {
                Text(
                    text = stringResource(
                        if (onBrowseVoices == null) R.string.no_voices_available else R.string.online_voice_hint
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                val hasGroups = availableVoices.any { it.group != null }
                if (hasGroups) {
                    GroupedVoiceList(
                        voices = availableVoices,
                        selectedVoice = selectedVoice,
                        onVoiceSelected = onVoiceSelected
                    )
                } else {
                    key(languageLabel, availableVoices.first().voiceId) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            items(availableVoices) { voice ->
                                VoiceItem(
                                    voiceInfo = voice,
                                    isSelected = voice.voiceId == selectedVoice?.voiceId,
                                    onClick = { onVoiceSelected(voice) }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlayStopButton(
                    isPlaying = isPlaying,
                    waveform = waveform,
                    onPlayClick = onPlayClick,
                    onStopClick = onStopClick
                )
            }
        }
    }
}

@Composable
private fun GroupedVoiceList(
    voices: List<VoiceInfo>,
    selectedVoice: VoiceInfo?,
    onVoiceSelected: (VoiceInfo) -> Unit
) {
    val groupedVoices = remember(voices) { voices.groupBy { it.group } }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.heightIn(max = 200.dp)
    ) {
        groupedVoices.forEach { (group, groupVoices) ->
            item {
                if (group != null) {
                    Text(
                        text = group,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) {
                    items(groupVoices) { voice ->
                        VoiceItem(
                            voiceInfo = voice,
                            isSelected = voice.voiceId == selectedVoice?.voiceId,
                            onClick = { onVoiceSelected(voice) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceItem(
    voiceInfo: VoiceInfo,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(percent = 50)
    val containerColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        animationSpec = TalkifyMotion.effectsDefaultOf(),
        label = "voice_chip_container"
    )
    val contentColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = TalkifyMotion.effectsDefaultOf(),
        label = "voice_chip_content"
    )

    // 固定选项宽度，勾选标记从留白中展开，不推动相邻音色。
    val selection = animateFloatAsState(
        targetValue = if (isSelected) 1f else 0f,
        animationSpec = TalkifyMotion.effectsDefault,
        label = "voice_selection"
    )
    Row(
        modifier = modifier
            .clip(shape)
            .background(containerColor)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 1f - selection.value), shape)
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
            .padding(start = 8.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Check,
            contentDescription = null,
            modifier = Modifier.size(16.dp).graphicsLayer {
                alpha = selection.value
                scaleX = selection.value
                scaleY = selection.value
            },
            tint = contentColor
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = voiceInfo.displayName,
            modifier = Modifier.graphicsLayer { translationX = -8.dp.toPx() * (1f - selection.value) },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = contentColor
        )
    }
}

@Composable
private fun PlayStopButton(
    isPlaying: Boolean,
    waveform: FloatArray,
    onPlayClick: () -> Unit,
    onStopClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = TalkifyMotion.spatialFast,
        label = "play_button_scale"
    )
    val containerColor by animateColorAsState(
        targetValue = if (isPlaying) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.primaryContainer
        },
        animationSpec = TalkifyMotion.effectsDefaultOf(),
        label = "play_button_container"
    )
    val contentColor by animateColorAsState(
        targetValue = if (isPlaying) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onPrimaryContainer
        },
        animationSpec = TalkifyMotion.effectsDefaultOf(),
        label = "play_button_content"
    )
    val shape = RoundedCornerShape(percent = 50)

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .defaultMinSize(minHeight = 52.dp)
            .clip(shape)
            .background(containerColor)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                if (isPlaying) onStopClick() else onPlayClick()
            }
            .padding(horizontal = 28.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        AnimatedContent(
            targetState = isPlaying,
            transitionSpec = {
                (scaleIn(
                    animationSpec = TalkifyMotion.spatialFast,
                    initialScale = 0.8f
                ) + fadeIn(animationSpec = TalkifyMotion.effectsDefaultOf())).togetherWith(
                    scaleOut(
                        animationSpec = TalkifyMotion.spatialFast,
                        targetScale = 0.8f
                    ) + fadeOut(animationSpec = TalkifyMotion.effectsDefaultOf())
                )
            },
            label = "play_button_state"
        ) { playing ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (playing) {
                    VoiceWaveBars(
                        amplitudes = waveform,
                        color = contentColor,
                        modifier = Modifier
                            .width(76.dp)
                            .height(20.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.cd_play_button),
                        tint = contentColor
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(if (playing) R.string.stop else R.string.play),
                    style = MaterialTheme.typography.labelLarge,
                    color = contentColor
                )
            }
        }
    }
}
