package com.github.lonepheasantwarrior.talkify.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.ProxyConfig
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguage
import com.github.lonepheasantwarrior.talkify.domain.repository.SearchableVoiceRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceLookupException
import com.github.lonepheasantwarrior.talkify.domain.repository.VoicePage
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceSource
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private val VoiceSource.label get() = when (this) {
    VoiceSource.PUBLIC -> R.string.online_voice_public
    VoiceSource.AVAILABLE -> R.string.online_voice_available
    VoiceSource.PERSONAL -> R.string.online_voice_personal
    VoiceSource.WORKSPACE -> R.string.online_voice_mine
    VoiceSource.RECENT -> R.string.online_voice_recent
}

@Composable
internal fun OnlineVoiceSelector(
    providerName: String,
    supportsProxy: Boolean,
    repository: SearchableVoiceRepository,
    apiKey: String,
    proxy: ProxyConfig,
    proxyError: String?,
    selected: VoiceInfo?,
    recentVoices: List<VoiceInfo>,
    initialLanguage: VoiceLanguage,
    onSelect: (VoiceInfo, List<VoiceInfo>, VoiceLanguage) -> Unit,
) {
    var open by remember(apiKey) { mutableStateOf(false) }
    OutlinedButton(
        modifier = Modifier.fillMaxWidth(),
        enabled = apiKey.isNotBlank(),
        onClick = { open = true },
    ) {
        Text(when {
            selected != null -> selected.displayName
            apiKey.isBlank() -> stringResource(R.string.online_voice_key_first)
            else -> stringResource(R.string.online_voice_browse, providerName)
        })
    }
    if (apiKey.isNotBlank() && selected == null) {
        Text(
            stringResource(R.string.online_voice_pending),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (!open) return

    val usingProxy = proxy.proxyProtocol != ProxyConfig.NONE && proxyError == null
    var query by remember { mutableStateOf("") }
    val sources = if (recentVoices.isEmpty()) repository.sources else repository.sources + VoiceSource.RECENT
    var source by remember { mutableStateOf(if (recentVoices.isEmpty()) sources.first() else VoiceSource.RECENT) }
    var language by remember { mutableStateOf(initialLanguage) }
    val cursors = remember(query, source, language) { mutableStateListOf<String>() }
    val page = cursors.size + 1
    var retry by remember(query, source, language, page) { mutableIntStateOf(0) }
    var result by remember(proxy, query, source, language, page, retry) { mutableStateOf<VoicePage?>(null) }
    var error by remember(proxy, query, source, language, page, retry) { mutableIntStateOf(0) }
    LaunchedEffect(apiKey, proxy, query, source, language, page, retry) {
        if (source == VoiceSource.RECENT) {
            val term = query.trim()
            val id = repository.exactVoiceId(term)
            result = VoicePage(recentVoices.filter {
                if (id != null) it.voiceId == id
                else language.matches(it) && (it.displayName.contains(term, ignoreCase = true) ||
                    it.voiceId.contains(term, ignoreCase = true))
            })
            return@LaunchedEffect
        }
        if (proxyError != null) return@LaunchedEffect
        if (query.isNotBlank() && page == 1 && retry == 0) delay(350)
        try {
            result = repository.search(apiKey, query, source, cursors.lastOrNull(), proxy, language)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = when ((e as? VoiceLookupException)?.status) {
                401, 403 -> R.string.online_voice_auth_error
                404 -> R.string.online_voice_missing
                429 -> R.string.online_voice_rate_limit
                null -> when {
                    usingProxy -> R.string.online_voice_proxy_error
                    supportsProxy -> R.string.online_voice_proxy_hint
                    else -> R.string.online_voice_load_error
                }
                else -> R.string.online_voice_service_error
            }
        }
    }

    Dialog(onDismissRequest = { open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val colors = MaterialTheme.colorScheme
        val focus = LocalFocusManager.current
        Surface(
            modifier = Modifier.imePadding().padding(12.dp).widthIn(max = 600.dp).fillMaxWidth().fillMaxHeight(.94f),
            shape = RoundedCornerShape(28.dp),
            color = colors.surfaceContainer,
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.GraphicEq, null, tint = colors.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.online_voice_picker), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = { open = false }) {
                        Icon(Icons.Rounded.Close, stringResource(R.string.cancel))
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = {
                        val hint = if (source == VoiceSource.RECENT) R.string.online_voice_search_recent else R.string.online_voice_search
                        Text(stringResource(hint), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = if (query.isEmpty()) null else ({
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, stringResource(R.string.online_voice_clear_search))
                        }
                    }),
                    shape = CircleShape,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                val voices = result?.voices.orEmpty()
                val listState = rememberLazyListState()
                LaunchedEffect(query, source, language, page, retry) { listState.scrollToItem(0) }
                // 大屏固定筛选入口，横屏和软键盘挤占空间时允许随结果滚动。
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val pinFilters = maxHeight >= 320.dp
                    val filters: @Composable () -> Unit = {
                        Column(Modifier.background(colors.surfaceContainer)) {
                            SourceTabs(source, sources) { source = it; focus.clearFocus() }
                            LanguageChips(language) { language = it; focus.clearFocus() }
                        }
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 10.dp),
                    ) {
                        if (pinFilters) stickyHeader(key = "filters") { filters() }
                        else item(key = "filters") { filters() }
                        item(key = "summary") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (result == null) "" else stringResource(
                                        if (source == VoiceSource.RECENT) R.string.online_voice_recent_count else R.string.online_voice_count,
                                        voices.size,
                                    ),
                                    Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                                    color = colors.onSurfaceVariant,
                                )
                                if (source != VoiceSource.RECENT && usingProxy) {
                                    Text(
                                        stringResource(R.string.online_voice_proxy_route, proxy.proxyProtocol.uppercase(), proxy.proxyHost, proxy.proxyPort),
                                        Modifier.widthIn(max = 210.dp), style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        when {
                            source != VoiceSource.RECENT && proxyError != null -> item { Text(proxyError, color = colors.error) }
                            error != 0 -> item {
                                Text(stringResource(error), color = colors.error)
                                TextButton(onClick = { retry++ }) { Text(stringResource(R.string.online_voice_retry)) }
                            }
                            result == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                            voices.isEmpty() -> item {
                                Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(Icons.Rounded.Search, null, tint = colors.outline, modifier = Modifier.size(36.dp))
                                    Text(stringResource(R.string.voice_search_empty), color = colors.onSurfaceVariant)
                                    if (source == VoiceSource.RECENT) {
                                        TextButton(onClick = { source = sources.first(); focus.clearFocus() }) {
                                            Text(stringResource(R.string.online_voice_search_online, stringResource(sources.first().label)))
                                        }
                                    }
                                    if (query.isNotEmpty() || language != VoiceLanguage.ALL) {
                                        TextButton(onClick = { query = ""; language = VoiceLanguage.ALL }) {
                                            Text(stringResource(R.string.online_voice_reset))
                                        }
                                    }
                                }
                            }
                            else -> items(voices, key = { "voice:" + it.voiceId }) { voice ->
                                VoiceCard(voice, voice.voiceId == selected?.voiceId) {
                                    // 精确 ID 直达详情，即使与当前筛选不符也能选中。
                                    val effective = if (language.matches(voice)) language else VoiceLanguage.ALL
                                    onSelect(voice, if (source == VoiceSource.RECENT) emptyList() else voices, effective)
                                    open = false
                                }
                            }
                        }
                        if (page > 1 || result?.hasNext == true) item {
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                TextButton(enabled = page > 1, onClick = { cursors.removeLastOrNull() }) {
                                    Text(stringResource(R.string.online_voice_prev))
                                }
                                Text(stringResource(R.string.online_voice_page, page), style = MaterialTheme.typography.labelLarge)
                                val next = result?.nextCursor?.takeUnless { it in cursors }
                                TextButton(enabled = next != null, onClick = {
                                    if (next != null && cursors.size == page - 1) cursors.add(next)
                                }) {
                                    Text(stringResource(R.string.online_voice_next))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceTabs(source: VoiceSource, sources: List<VoiceSource>, onSelect: (VoiceSource) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().selectableGroup().background(colors.surfaceContainerHighest, CircleShape)
            .padding(4.dp),
    ) {
        sources.forEach { option ->
            val active = source == option
            Box(
                Modifier.weight(1f).clip(CircleShape)
                    .then(if (active) Modifier.background(colors.primary) else Modifier)
                    .selectable(active, role = Role.Tab) { onSelect(option) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(option.label), style = MaterialTheme.typography.labelLarge,
                    color = if (active) colors.onPrimary else colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LanguageChips(selected: VoiceLanguage, onSelect: (VoiceLanguage) -> Unit) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = selected.ordinal)
    LaunchedEffect(selected) {
        if (state.layoutInfo.visibleItemsInfo.none { it.index == selected.ordinal }) state.scrollToItem(selected.ordinal)
    }
    LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(VoiceLanguage.entries) { option ->
            FilterChip(
                selected = selected == option,
                onClick = { onSelect(option) },
                label = { Text(option.filterLabel()) },
                shape = CircleShape,
                leadingIcon = if (selected != option) null else ({
                    Icon(Icons.Rounded.Check, null, Modifier.size(16.dp))
                }),
            )
        }
    }
}

@Composable
internal fun VoiceLanguage.filterLabel(): String = when (this) {
    VoiceLanguage.ALL -> stringResource(R.string.online_voice_all_languages)
    else -> remember(this) { Locale.forLanguageTag(tag).getDisplayLanguage(Locale.SIMPLIFIED_CHINESE) }
}

@Composable
private fun VoiceCard(voice: VoiceInfo, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val title = voice.displayName.ifBlank { voice.voiceId }
    val languages = remember(voice.languageTags) {
        voice.languageTags.joinToString(" · ") { tag ->
            Locale.forLanguageTag(tag.replace('_', '-')).getDisplayName(Locale.SIMPLIFIED_CHINESE).ifBlank { tag }
        }
    }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (selected) colors.primaryContainer else colors.surfaceContainerLowest,
        border = if (selected) BorderStroke(1.dp, colors.primary) else null,
    ) {
        Row(
            Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val (background, foreground) = when (voice.voiceId.hashCode().and(3)) {
                0 -> colors.tertiaryContainer to colors.onTertiaryContainer
                1 -> colors.secondaryContainer to colors.onSecondaryContainer
                else -> colors.primaryContainer to colors.onPrimaryContainer
            }
            Box(Modifier.size(44.dp).background(background, CircleShape), contentAlignment = Alignment.Center) {
                if (selected) Icon(Icons.Rounded.Check, null, tint = foreground)
                else Text(title.take(title.offsetByCodePoints(0, 1)), color = foreground,
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    languages.ifEmpty { stringResource(R.string.online_voice_unknown_language) },
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Text("…" + voice.voiceId.takeLast(5), style = MaterialTheme.typography.labelSmall, color = colors.outline)
        }
    }
}
