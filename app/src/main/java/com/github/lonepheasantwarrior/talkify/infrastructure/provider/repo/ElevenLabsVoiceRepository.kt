package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import com.github.lonepheasantwarrior.talkify.domain.model.ElevenLabsConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProxyConfig
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguage
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguages
import com.github.lonepheasantwarrior.talkify.domain.repository.ProviderConfigRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.RecentVoiceRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import com.github.lonepheasantwarrior.talkify.domain.repository.VoicePage
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceSource
import com.github.lonepheasantwarrior.talkify.infrastructure.provider.apiEndpoint
import com.github.lonepheasantwarrior.talkify.infrastructure.provider.sharedOkHttpClient
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

internal class ElevenLabsVoiceRepository(
    configs: ProviderConfigRepository,
    recent: RecentVoiceRepository,
    private val client: OkHttpClient = sharedOkHttpClient,
) : BaseSearchableVoiceRepository(configs, recent) {
    override val sources = listOf(VoiceSource.ALL, VoiceSource.PERSONAL, VoiceSource.WORKSPACE)

    override fun exactVoiceId(term: String): String? = term.takeIf(VOICE_ID::matches)

    override suspend fun search(
        key: String, query: String, source: VoiceSource, cursor: String?, proxy: ProxyConfig,
        language: VoiceLanguage, apiUrl: String,
    ): VoicePage {
        val term = query.trim()
        // ElevenLabs ID 区分大小写。详情查询不受当前分组和语言标签限制。
        val id = exactVoiceId(term)
        fun request(url: HttpUrl) =
            Request.Builder().url(url).header("xi-api-key", key.trim()).build()

        if (id != null) {
            val url = apiEndpoint(apiUrl, ElevenLabsConfig.DEFAULT_API_URL, "v1/voices").addPathSegment(id).build()
            return fetch(client, request(url)) { VoicePage(listOfNotNull(parseVoice(it))) }
        }

        // 服务端 language 会漏掉仅在 verified_languages 中匹配的音色。
        // 按展示的语言集合在本地筛选，跳过没有匹配项的分页。
        val visited = mutableSetOf<String>()
        var token = cursor
        while (true) {
            if (token != null) visited.add(token)
            val url = apiEndpoint(apiUrl, ElevenLabsConfig.DEFAULT_API_URL, "v2/voices").apply {
                addQueryParameter("page_size", "30")
                addQueryParameter("include_total_count", "false")
                if (token != null) addQueryParameter("next_page_token", token)
                if (term.isNotEmpty()) addQueryParameter("search", term)
                when (source) {
                    VoiceSource.PERSONAL -> addQueryParameter("voice_type", "personal")
                    VoiceSource.WORKSPACE -> addQueryParameter("voice_type", "workspace")
                    else -> Unit
                }
            }.build()
            val page = fetch(client, request(url)) { json ->
                val items = json.getJSONArray("voices")
                val voices = (0 until items.length()).mapNotNull { index ->
                    items.optJSONObject(index)?.let(::parseVoice)?.takeIf(language::matches)
                }
                val next = (json.opt("next_page_token") as? String)?.takeIf {
                    json.optBoolean("has_more") && it.isNotBlank() && it !in visited
                }
                VoicePage(voices.distinctBy { it.voiceId }, next)
            }
            if (language == VoiceLanguage.ALL || page.voices.isNotEmpty() || !page.hasNext) return page
            token = page.nextCursor
        }
    }

    private fun parseVoice(item: JSONObject): VoiceInfo? {
        val id = (item.opt("voice_id") as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val name = (item.opt("name") as? String)?.trim().orEmpty().ifBlank { id }
        val tags = linkedSetOf<String>()
        fun addLanguage(value: Any?) {
            (value as? String)?.trim()?.takeIf { it.isNotEmpty() }?.let { tags.add(it) }
        }
        addLanguage(item.optJSONObject("labels")?.opt("language"))
        item.optJSONArray("verified_languages")?.let { languages ->
            for (index in 0 until languages.length()) {
                addLanguage(languages.optJSONObject(index)?.opt("language"))
            }
        }
        return VoiceInfo(id, name, languages = VoiceLanguages.fromTags(tags.toList()))
    }

    private companion object {
        /**
         * 只把 20–21 位混合大小写且含数字的串视为音色 ID：真实 ID 同时含大小写与数字，
         * 而用户输入的 20 位纯字母英文单词不应触发详情查询（否则会以“音色不存在”代替搜索）。
         */
        private val VOICE_ID = Regex("(?=.*[0-9])(?=.*[a-z])(?=.*[A-Z])[A-Za-z0-9]{20,21}")
    }
}
