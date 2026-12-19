package com.github.lonepheasantwarrior.talkify.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import java.util.Locale

/** 中文界面显示可读的语种，保留目录中的方言、场景和分组，不从名字猜测性别或风格。 */
internal fun VoiceInfo.voiceDetails(): String {
    val label = languages.label
    val language = if (label.isNotBlank() && label !in languages.tags) label else {
        languages.tags.joinToString(" · ") { tag ->
            Locale.forLanguageTag(tag.replace('_', '-')).getDisplayName(Locale.SIMPLIFIED_CHINESE).ifBlank { tag }
        }
    }
    return listOfNotNull(scenario, group, language).filter { it.isNotBlank() }.distinct().joinToString(" · ")
}

@Composable
internal fun VoiceListItem(
    voice: VoiceInfo,
    index: Int,
    count: Int,
    selected: Boolean,
    enabled: Boolean = true,
    showId: Boolean = false,
    playing: Boolean = false,
    onPreview: (() -> Unit)? = null,
    onSelect: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val title = voice.displayName.ifBlank { voice.voiceId }
    val details = remember(voice) { voice.voiceDetails() }
    SegmentedListItem(
        selected = selected,
        onClick = onSelect,
        enabled = enabled,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = ListItemDefaults.segmentedColors(
            containerColor = colors.surfaceContainerLowest,
            selectedContainerColor = colors.primaryContainer,
            selectedContentColor = colors.onPrimaryContainer,
            selectedSupportingContentColor = colors.onPrimaryContainer,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        leadingContent = {
            val (background, foreground) = when {
                selected -> colors.primary to colors.onPrimary
                voice.voiceId.hashCode() and 1 == 0 -> colors.tertiaryContainer to colors.onTertiaryContainer
                else -> colors.secondaryContainer to colors.onSecondaryContainer
            }
            Box(
                Modifier.size(40.dp).background(background, CircleShape).clearAndSetSemantics {},
                contentAlignment = Alignment.Center,
            ) {
                when {
                    selected -> Icon(Icons.Rounded.Check, null, tint = foreground)
                    playing -> EqualizerBars(4, foreground, barWidth = 3.dp, maxHeight = 20.dp)
                    else -> Text(
                        remember(title) { title.takeIf(String::isNotEmpty)?.let { it.substring(0, it.offsetByCodePoints(0, 1)) }.orEmpty() },
                        style = MaterialTheme.typography.titleMedium,
                        color = foreground,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        },
        supportingContent = if (details.isBlank() && !showId) null else ({
            Text(
                details.ifBlank { stringResource(R.string.online_voice_unknown_language) },
                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }),
        trailingContent = when {
            onPreview != null -> ({
                FilledIconButton(
                    onClick = onPreview,
                    modifier = Modifier.size(48.dp),
                    colors = if (playing || selected) IconButtonDefaults.filledIconButtonColors()
                        else IconButtonDefaults.filledTonalIconButtonColors(),
                ) {
                    Icon(
                        if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        stringResource(if (playing) R.string.voice_stop_named else R.string.voice_preview_named, title),
                    )
                }
            })
            showId -> ({ Text("…" + voice.voiceId.takeLast(5), style = MaterialTheme.typography.labelSmall) })
            else -> null
        },
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
