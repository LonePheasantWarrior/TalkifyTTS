package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import com.github.lonepheasantwarrior.talkify.domain.model.FishAudioConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProxyConfig
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguage
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguages
import com.github.lonepheasantwarrior.talkify.domain.repository.ProviderConfigRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.RecentVoiceRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import com.github.lonepheasantwarrior.talkify.domain.repository.VoicePage
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceSource
import com.github.lonepheasantwarrior.talkify.infrastructure.provider.ProviderHttpClients
import com.github.lonepheasantwarrior.talkify.infrastructure.provider.apiEndpoint
import com.github.lonepheasantwarrior.talkify.infrastructure.provider.sharedOkHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

internal class FishAudioVoiceRepository(
    configs: ProviderConfigRepository,
    recent: RecentVoiceRepository,
    client: OkHttpClient = sharedOkHttpClient,
) : BaseSearchableVoiceRepository(configs, recent) {
    private val clients = ProviderHttpClients(client)

    override val sources = listOf(VoiceSource.PUBLIC, VoiceSource.WORKSPACE)

    override fun exactVoiceId(term: String) = term.takeIf(VOICE_ID::matches)?.lowercase()

    override suspend fun search(
        key: String, query: String, source: VoiceSource, cursor: String?, proxy: ProxyConfig,
        language: VoiceLanguage, apiUrl: String,
    ): VoicePage {
        val page = cursor?.toInt() ?: 1
        val client = withContext(Dispatchers.IO) { clients.forProxy(proxy) }
        val term = query.trim()
        val id = exactVoiceId(term)
        val url = apiEndpoint(apiUrl, FishAudioConfig.DEFAULT_API_URL, "model").apply {
            if (id != null) addPathSegment(id)
            else {
                addQueryParameter("page_number", page.toString())
                addQueryParameter("page_size", PAGE_SIZE.toString())
                language.queryTags.forEach { addQueryParameter("language", it) }
                if (source == VoiceSource.WORKSPACE) addQueryParameter("self", "true")
                if (term.isNotBlank()) addQueryParameter("title", term)
            }
        }.build()
        val request = Request.Builder().url(url).header("Authorization", "Bearer ${key.trim()}").build()
        return fetch(client, request) { json ->
            if (id != null) VoicePage(listOfNotNull(parseVoice(json))) else parsePage(json, page, language)
        }
    }

    companion object {
        private const val PAGE_SIZE = 30
        private val VOICE_ID = Regex("[a-fA-F0-9]{32}")

        internal fun parsePage(json: JSONObject, page: Int, language: VoiceLanguage = VoiceLanguage.ALL): VoicePage {
            val items = json.getJSONArray("items")
            val nextOffset = page * PAGE_SIZE
            val limit = minOf(
                json.optInt("accessible_upper_bound", Int.MAX_VALUE),
                json.optInt("max_offset", Int.MAX_VALUE),
                if (json.optBoolean("total_is_exact", true)) json.optInt("total", Int.MAX_VALUE)
                else Int.MAX_VALUE,
            )
            val voices = (0 until items.length()).mapNotNull { items.optJSONObject(it)?.let(::parseVoice) }
                .filter(language::matches)
            val hasMore = json.optBoolean("has_more", items.length() == PAGE_SIZE)
            val next = if (hasMore && nextOffset < limit) (page + 1).toString() else null
            return VoicePage(voices.distinctBy { it.voiceId }, next)
        }

        private fun parseVoice(item: JSONObject): VoiceInfo? {
            val type = (item.opt("type") as? String) ?: "tts"
            val state = (item.opt("state") as? String) ?: "trained"
            if (type != "tts" || state != "trained" ||
                item.optBoolean("dmca_taken_down") || item.isNull("_id")
            ) return null
            val id = ((item.opt("_id") as? String) ?: "").trim().ifBlank { return null }
            val name = ((item.opt("title") as? String) ?: "").trim().ifBlank { id }
            return VoiceInfo(
                voiceId = id,
                displayName = name,
                languages = VoiceLanguages.fromTags(item.optJSONArray("languages").languageTags()),
            )
        }
    }
}
