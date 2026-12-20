package com.github.lonepheasantwarrior.talkify.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.ProxyConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProxySettings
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
    VoiceSource.ALL -> R.string.online_voice_available
    VoiceSource.PERSONAL -> R.string.online_voice_personal
    VoiceSource.WORKSPACE -> R.string.online_voice_mine
    VoiceSource.RECENT -> R.string.online_voice_recent
}

/** 搜索面板的单一状态：加载期间保留上一批结果，避免列表塌缩或闪烁。 */
private data class VoiceSearchUiState(
    val voices: List<VoiceInfo> = emptyList(),
    val nextCursor: String? = null,
    val loading: Boolean = true,
    val loaded: Boolean = false,
    val errorRes: Int? = null,
)

@Composable
internal fun VoiceSearchDialog(
    providerName: String,
    supportsProxy: Boolean,
    repository: SearchableVoiceRepository,
    apiKey: String,
    apiUrl: String,
    proxy: ProxyConfig,
    connectionError: String?,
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
        Text(
            text = when {
                selected != null -> selected.displayName
                apiKey.isBlank() -> stringResource(R.string.online_voice_key_first)
                else -> stringResource(R.string.online_voice_browse, providerName)
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (apiKey.isNotBlank() && selected == null) {
        Text(
            stringResource(R.string.online_voice_pending),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (open) {
        VoiceSearchDialogContent(
            supportsProxy = supportsProxy,
            repository = repository,
            apiKey = apiKey,
            apiUrl = apiUrl,
            proxy = proxy,
            connectionError = connectionError,
            selected = selected,
            recentVoices = recentVoices,
            initialLanguage = initialLanguage,
            onSelect = onSelect,
            onDismiss = { open = false },
        )
    }
}

@Composable
private fun VoiceSearchDialogContent(
    supportsProxy: Boolean,
    repository: SearchableVoiceRepository,
    apiKey: String,
    apiUrl: String,
    proxy: ProxyConfig,
    connectionError: String?,
    selected: VoiceInfo?,
    recentVoices: List<VoiceInfo>,
    initialLanguage: VoiceLanguage,
    onSelect: (VoiceInfo, List<VoiceInfo>, VoiceLanguage) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val sources = remember(recentVoices.isEmpty(), repository) {
        if (recentVoices.isEmpty()) repository.sources else repository.sources + VoiceSource.RECENT
    }
    val recentFilter = remember(recentVoices) { VoiceFilter(recentVoices) }
    var query by remember { mutableStateOf("") }
    var source by remember {
        mutableStateOf(if (recentVoices.isEmpty()) sources.first() else VoiceSource.RECENT)
    }
    var language by remember { mutableStateOf(initialLanguage) }
    val trimmedQuery = query.trim()
    val cursors = remember(repository, apiKey, apiUrl, proxy, trimmedQuery, source, language) { mutableStateListOf<String>() }
    val page = cursors.size + 1
    var retry by remember(trimmedQuery, source, language, page) { mutableIntStateOf(0) }
    var lastSearch by remember { mutableStateOf("") }
    var ui by remember { mutableStateOf(VoiceSearchUiState()) }
    var revision by remember { mutableIntStateOf(0) }
    val usingProxy = ProxySettings.isEnabled(proxy.proxyProtocol) && connectionError == null

    LaunchedEffect(repository, apiKey, apiUrl, proxy, connectionError, trimmedQuery, source, language, page, retry, recentVoices) {
        if (source == VoiceSource.RECENT) {
            val id = repository.exactVoiceId(trimmedQuery)
            val filtered = recentFilter.recentResults(trimmedQuery, language.tag, id)
            ui = VoiceSearchUiState(voices = filtered, loading = false, loaded = true)
            revision++
            return@LaunchedEffect
        }
        if (connectionError != null) {
            ui = VoiceSearchUiState(loading = false, loaded = true)
            return@LaunchedEffect
        }
        // 输入变化立即取消旧请求；在同一个 effect 中防抖，避免切换筛选后删回原词时漏查。
        ui = ui.copy(loading = true, errorRes = null, nextCursor = null)
        try {
            if (trimmedQuery.isNotEmpty() && trimmedQuery != lastSearch) delay(350)
            lastSearch = trimmedQuery
            val result: VoicePage = repository.search(
                key = apiKey,
                apiUrl = apiUrl,
                query = trimmedQuery,
                source = source,
                cursor = cursors.lastOrNull(),
                proxy = proxy,
                language = language,
            )
            ui = VoiceSearchUiState(
                voices = result.voices,
                nextCursor = result.nextCursor,
                loading = false,
                loaded = true,
            )
            revision++
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ui = VoiceSearchUiState(
                loading = false,
                loaded = true,
                errorRes = errorResource(e, usingProxy, supportsProxy),
            )
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.imePadding().padding(12.dp).widthIn(max = 600.dp).fillMaxWidth().fillMaxHeight(.94f),
            shape = MaterialTheme.shapes.extraLarge,
            color = colors.surfaceContainer,
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.GraphicEq, null, tint = colors.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.online_voice_picker),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, stringResource(R.string.cancel))
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = {
                        val hint = if (source == VoiceSource.RECENT) {
                            R.string.online_voice_search_recent
                        } else R.string.online_voice_search
                        Text(stringResource(hint), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = if (query.isEmpty()) null else ({
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, stringResource(R.string.clear_voice_search))
                        }
                    }),
                    shape = CircleShape,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Column(
                    modifier = Modifier.padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SourceTabs(source, sources) {
                        source = it
                        focus.clearFocus()
                    }
                    LanguageChips(language) {
                        language = it
                        focus.clearFocus()
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val summary = when {
                        ui.errorRes != null || (source != VoiceSource.RECENT && connectionError != null) -> ""
                        !ui.loaded || (ui.loading && ui.voices.isEmpty()) -> ""
                        source == VoiceSource.RECENT ->
                            stringResource(R.string.online_voice_recent_count, ui.voices.size)
                        else -> stringResource(R.string.online_voice_count, ui.voices.size)
                    }
                    Text(
                        text = summary,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                    )
                    if (ui.loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = colors.primary,
                        )
                    }
                    if (source != VoiceSource.RECENT && usingProxy) {
                        if (ui.loading) Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(
                                R.string.online_voice_proxy_route,
                                proxy.proxyProtocol.uppercase(),
                                proxy.proxyHost,
                                proxy.proxyPort,
                            ),
                            modifier = Modifier.widthIn(max = 210.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    val errorRes = ui.errorRes
                    val listState = rememberLazyListState()
                    when {
                        source != VoiceSource.RECENT && connectionError != null -> Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 12.dp)
                        ) {
                            Text(connectionError, color = colors.error)
                        }
                        errorRes != null -> Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                stringResource(errorRes),
                                color = colors.error,
                                textAlign = TextAlign.Center,
                            )
                            TextButton(onClick = { retry++ }) {
                                Text(stringResource(R.string.online_voice_retry))
                            }
                        }
                        ui.voices.isEmpty() && ui.loading -> Box(
                            Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                        ui.voices.isEmpty() -> Column(
                            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(Icons.Rounded.Search, null, tint = colors.outline, modifier = Modifier.size(36.dp))
                            Spacer(Modifier.height(8.dp))
                            Text(stringResource(R.string.voice_search_empty), color = colors.onSurfaceVariant)
                            if (source == VoiceSource.RECENT) {
                                TextButton(onClick = {
                                    source = sources.first()
                                    focus.clearFocus()
                                }) {
                                    Text(
                                        stringResource(
                                            R.string.online_voice_search_online,
                                            stringResource(sources.first().label),
                                        )
                                    )
                                }
                            }
                            if (trimmedQuery.isNotEmpty() || language != VoiceLanguage.ALL) {
                                TextButton(onClick = {
                                    query = ""
                                    language = VoiceLanguage.ALL
                                    focus.clearFocus()
                                }) {
                                    Text(stringResource(R.string.voice_filter_reset))
                                }
                            }
                        }
                        else -> {
                            LaunchedEffect(revision) {
                                if (revision > 0) listState.scrollToItem(0)
                            }
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize().selectableGroup(),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                contentPadding = PaddingValues(vertical = 4.dp),
                            ) {
                                itemsIndexed(ui.voices, key = { _, voice -> voice.voiceId }) { index, voice ->
                                    VoiceListItem(voice, index, ui.voices.size, voice.voiceId == selected?.voiceId,
                                        enabled = !ui.loading, showId = true) {
                                        // 精确 ID 直达详情，即使与当前筛选不符也能选中。
                                        val effective = if (language.matches(voice)) language else VoiceLanguage.ALL
                                        onSelect(
                                            voice,
                                            if (source == VoiceSource.RECENT) emptyList() else ui.voices,
                                            effective,
                                        )
                                        onDismiss()
                                    }
                                }
                            }
                        }
                    }
                }
                // 客户端过滤后可能整页为空；失败页也必须能返回上一页。
                if (page > 1 || ui.nextCursor != null) {
                    val next = ui.nextCursor?.takeUnless { it in cursors }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            enabled = !ui.loading && page > 1,
                            onClick = { cursors.removeLastOrNull() },
                        ) {
                            Text(stringResource(R.string.online_voice_prev))
                        }
                        Text(
                            stringResource(R.string.online_voice_page, page),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        TextButton(
                            enabled = !ui.loading && next != null,
                            onClick = {
                                if (next != null && cursors.size == page - 1) cursors.add(next)
                            },
                        ) {
                            Text(stringResource(R.string.online_voice_next))
                        }
                    }
                }
            }
        }
    }
}

private fun errorResource(e: Exception, usingProxy: Boolean, supportsProxy: Boolean): Int =
    when ((e as? VoiceLookupException)?.status) {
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

@Composable
private fun SourceTabs(source: VoiceSource, sources: List<VoiceSource>, onSelect: (VoiceSource) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectableGroup()
            .background(colors.surfaceContainerHighest, CircleShape)
            .padding(2.dp),
    ) {
        sources.forEach { option ->
            val active = source == option
            Box(
                Modifier.weight(1f).heightIn(min = 44.dp).clip(CircleShape)
                    .then(if (active) Modifier.background(colors.primary) else Modifier)
                    .selectable(active, role = Role.Tab) { onSelect(option) }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(option.label),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (active) colors.onPrimary else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun LanguageChips(selected: VoiceLanguage, onSelect: (VoiceLanguage) -> Unit) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = selected.ordinal)
    LaunchedEffect(selected) {
        if (state.layoutInfo.visibleItemsInfo.none { it.index == selected.ordinal }) {
            state.scrollToItem(selected.ordinal)
        }
    }
    LazyRow(state = state, modifier = Modifier.horizontalEdgeFade(state), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(VoiceLanguage.entries) { option ->
            FilterChip(
                selected = selected == option,
                onClick = { onSelect(if (option == selected) VoiceLanguage.ALL else option) },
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
