package com.github.lonepheasantwarrior.talkify.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.repository.SearchableVoiceRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceLookupException
import com.github.lonepheasantwarrior.talkify.domain.repository.VoicePage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private enum class VoiceSource(val label: Int) {
    ONLINE(R.string.fish_online),
    WORKSPACE(R.string.fish_mine),
    SAVED(R.string.fish_saved),
}

@Composable
internal fun FishVoiceSelector(
    repository: SearchableVoiceRepository,
    apiKey: String,
    selected: VoiceInfo?,
    savedVoices: List<VoiceInfo>,
    onSelect: (VoiceInfo, List<VoiceInfo>) -> Unit,
) {
    var open by remember(apiKey) { mutableStateOf(false) }
    OutlinedButton(
        modifier = Modifier.fillMaxWidth(),
        enabled = apiKey.isNotBlank(),
        onClick = { open = true },
    ) {
        Text(selected?.displayName ?: stringResource(
            if (apiKey.isBlank()) R.string.fish_key_first else R.string.fish_browse
        ))
    }
    if (!open) return

    var query by remember { mutableStateOf("") }
    var source by remember { mutableStateOf(VoiceSource.ONLINE) }
    var page by remember(query, source) { mutableIntStateOf(1) }
    var retry by remember { mutableIntStateOf(0) }
    var result by remember(query, source, page, retry) { mutableStateOf<VoicePage?>(null) }
    var error by remember(query, source, page, retry) { mutableIntStateOf(0) }
    LaunchedEffect(apiKey, query, source, page, retry) {
        if (source == VoiceSource.SAVED) {
            val term = query.trim()
            result = VoicePage(savedVoices.filter {
                it.displayName.contains(term, ignoreCase = true) || it.voiceId.contains(term, ignoreCase = true)
            }, hasNext = false)
            return@LaunchedEffect
        }
        if (query.isNotBlank()) delay(350)
        try {
            result = repository.search(apiKey, query, source == VoiceSource.WORKSPACE, page)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = when ((e as? VoiceLookupException)?.status) {
                401, 403 -> R.string.fish_auth_error
                404 -> R.string.fish_missing
                429 -> R.string.fish_rate_limit
                else -> R.string.fish_load_error
            }
        }
    }

    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.voice_select_label)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.fish_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    VoiceSource.entries.forEach { option ->
                        if (option != VoiceSource.SAVED || savedVoices.isNotEmpty()) {
                            FilterChip(
                                selected = source == option,
                                onClick = { source = option },
                                label = { Text(stringResource(option.label)) },
                            )
                        }
                    }
                }
                val voices = result?.voices.orEmpty()
                when {
                    error != 0 -> {
                        Text(stringResource(error), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { retry++ }) { Text(stringResource(R.string.fish_retry)) }
                    }
                    result == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    voices.isEmpty() -> Text(stringResource(R.string.voice_search_empty))
                    else -> LazyColumn(Modifier.weight(1f, fill = false)) {
                        items(voices, key = { it.voiceId }) { voice ->
                            ListItem(
                                supportingContent = { Text(voice.voiceId, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.clickable {
                                    onSelect(voice, if (source == VoiceSource.SAVED) emptyList() else voices)
                                    open = false
                                },
                            ) { Text(voice.displayName) }
                        }
                    }
                }
            }
        },
        dismissButton = {
            if (page > 1) TextButton(onClick = { page-- }) { Text(stringResource(R.string.fish_prev)) }
            if (result?.hasNext == true) TextButton(onClick = { page++ }) { Text(stringResource(R.string.fish_next)) }
        },
        confirmButton = {
            TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) }
        }
    )
}
