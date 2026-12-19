package com.github.lonepheasantwarrior.talkify.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import java.util.Locale
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo

/** 配置与角色配音共用已经加载的目录，不在这里发起远端搜索。 */
internal class VoiceFilter(private val voices: List<VoiceInfo>) {
    val languages = voices.flatMap { it.languages.tags }
        .map { it.substringBefore('-').substringBefore('_').lowercase() }.distinct()

    // 目录不变时复用本地化语言名，避免每输入一个字符就重复解析 Locale。
    private val details by lazy(LazyThreadSafetyMode.NONE) { voices.associate { it.voiceId to it.voiceDetails() } }

    fun results(query: String, language: String = ""): List<VoiceInfo> {
        val term = query.trim()
        if (term.isEmpty() && language.isEmpty()) return voices
        return voices.filter { voice ->
            (language.isEmpty() || voice.supportsLanguageTag(language)) && (
                term.isEmpty() || voice.displayName.contains(term, ignoreCase = true) ||
                    voice.voiceId.contains(term, ignoreCase = true) ||
                    details.getValue(voice.voiceId).contains(term, ignoreCase = true) ||
                    voice.languages.tags.any { it.contains(term, ignoreCase = true) }
                )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CatalogVoicePicker(
    title: String,
    voices: List<VoiceInfo>,
    selectedId: String?,
    onSelect: (VoiceInfo) -> Unit,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    loading: Boolean = false,
    onRetry: (() -> Unit)? = null,
    playingId: String? = null,
    onPreview: ((VoiceInfo) -> Unit)? = null,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val filter = remember(voices) { VoiceFilter(voices) }
    var language by remember(filter) { mutableStateOf("") }
    val filtered = remember(filter, query, language) { filter.results(query, language) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.imePadding().padding(12.dp).widthIn(max = 560.dp).fillMaxWidth().fillMaxHeight(.88f),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer) {
                        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                            EqualizerBars(5, MaterialTheme.colorScheme.onPrimaryContainer, barWidth = 3.dp, maxHeight = 22.dp, animated = false)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleLarge)
                        if (!loading && onRetry == null) Text(
                            listOfNotNull(subtitle, stringResource(R.string.online_voice_recent_count, filtered.size)).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, stringResource(R.string.immersive_close))
                    }
                }
                Spacer(Modifier.height(16.dp))
                val focus = LocalFocusManager.current
                TextField(
                    shape = CircleShape,
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    ),
                    value = query,
                    onValueChange = { query = it },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = if (query.isEmpty()) null else ({
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Filled.Close, stringResource(R.string.clear_voice_search))
                        }
                    }),
                    placeholder = { Text(stringResource(R.string.voice_search_placeholder), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                if (filter.languages.size > 1) {
                    val languageRowState = rememberLazyListState()
                    LazyRow(
                        state = languageRowState,
                        modifier = Modifier.horizontalEdgeFade(languageRowState),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(horizontal = 2.dp),
                    ) {
                        items(listOf("") + filter.languages, key = { it }) { tag ->
                            val label = if (tag.isEmpty()) stringResource(R.string.online_voice_all_languages)
                            else remember(tag) { Locale.forLanguageTag(tag).getDisplayLanguage(Locale.SIMPLIFIED_CHINESE) }
                            FilterChip(
                                selected = language == tag,
                                onClick = {
                                    language = if (language == tag) "" else tag
                                    focus.clearFocus()
                                },
                                label = { Text(label) },
                                shape = CircleShape,
                            )
                        }
                    }
                }
                // 固定搜索区和结果区，空结果时弹窗不随每次输入跳动。
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    when {
                        loading -> Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                            Text(
                                stringResource(R.string.immersive_voice_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        onRetry != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stringResource(R.string.immersive_voice_failed), color = MaterialTheme.colorScheme.error)
                            TextButton(onClick = onRetry) { Text(stringResource(R.string.immersive_retry)) }
                        }
                        voices.isEmpty() -> Text(
                            stringResource(R.string.immersive_voice_empty),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        filtered.isEmpty() -> Text(
                            stringResource(R.string.voice_search_empty),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        else -> key(query.trim(), language) {
                            val initial = remember(filtered, selectedId) {
                                filtered.indexOfFirst { it.voiceId == selectedId }.coerceAtLeast(0)
                            }
                            LazyColumn(
                                state = rememberLazyListState(initialFirstVisibleItemIndex = initial),
                                modifier = Modifier.fillMaxSize().selectableGroup(),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                contentPadding = PaddingValues(vertical = 4.dp),
                            ) {
                                itemsIndexed(filtered, key = { _, voice -> voice.voiceId }) { index, voice ->
                                    VoiceListItem(
                                        voice = voice,
                                        index = index,
                                        count = filtered.size,
                                        selected = voice.voiceId == selectedId,
                                        playing = playingId == voice.voiceId,
                                        onPreview = onPreview?.let { preview -> { preview(voice) } },
                                        onSelect = { onSelect(voice) },
                                    )
                                }
                            }
                        }
                    }
                }
                val playing = playingId?.let { id -> voices.find { it.voiceId == id } }
                if (playing != null && onPreview != null) {
                    FilledTonalButton(onClick = { onPreview(playing) }, modifier = Modifier.fillMaxWidth()) {
                        EqualizerBars(4, LocalContentColor.current, barWidth = 3.dp, maxHeight = 18.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.voice_stop_named, playing.displayName), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else if (onPreview != null && !WindowInsets.isImeVisible) Text(
                    modifier = Modifier.padding(top = 8.dp),
                    text = stringResource(R.string.voice_selection_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
