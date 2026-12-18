package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import com.github.lonepheasantwarrior.talkify.domain.model.ProxyConfig
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguage
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguages
import com.github.lonepheasantwarrior.talkify.domain.repository.ProviderConfigRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.RecentVoiceRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import com.github.lonepheasantwarrior.talkify.domain.repository.VoicePage
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceSource
import com.github.lonepheasantwarrior.talkify.infrastructure.provider.sharedOkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrl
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
        language: VoiceLanguage,
    ): VoicePage {
        val term = query.trim()
        // ElevenLabs ID 区分大小写。详情查询不受当前分组和语言标签限制。
        val id = exactVoiceId(term)
        val url = if (id != null) {
            "https://api.elevenlabs.io/v1/voices".toHttpUrl().newBuilder().addPathSegment(id).build()
        } else {
            "https://api.elevenlabs.io/v2/voices".toHttpUrl().newBuilder().apply {
                addQueryParameter("page_size", "30")
                addQueryParameter("include_total_count", "false")
                if (cursor != null) addQueryParameter("next_page_token", cursor)
                if (term.isNotEmpty()) addQueryParameter("search", term)
                if (language != VoiceLanguage.ALL) addQueryParameter("language", language.tag)
                when (source) {
                    VoiceSource.PERSONAL -> addQueryParameter("voice_type", "personal")
                    VoiceSource.WORKSPACE -> addQueryParameter("voice_type", "workspace")
                    else -> Unit
                }
            }.build()
        }
        val request = Request.Builder().url(url).header("xi-api-key", key.trim()).build()
        return fetch(client, request) { json ->
            if (id != null) return@fetch VoicePage(listOfNotNull(parseVoice(json)))
            val items = json.getJSONArray("voices")
            val voices = (0 until items.length()).mapNotNull { index ->
                val voice = items.optJSONObject(index)?.let(::parseVoice) ?: return@mapNotNull null
                // 查询按语言标签过滤；无元数据时沿用服务端匹配，不覆盖显式语言。
                when {
                    language.matches(voice) -> voice
                    voice.languages.tags.isEmpty() ->
                        voice.copy(languages = VoiceLanguages.fromTags(listOf(language.tag)))
                    else -> null
                }
            }
            val next = (json.opt("next_page_token") as? String)?.takeIf {
                json.optBoolean("has_more") && it.isNotBlank() && it != cursor
            }
            VoicePage(voices.distinctBy { it.voiceId }, next)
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
