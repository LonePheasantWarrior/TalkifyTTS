package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import com.github.lonepheasantwarrior.talkify.domain.model.ProxyConfig
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguage
import com.github.lonepheasantwarrior.talkify.domain.repository.ProviderConfigRepository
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
    private val client: OkHttpClient = sharedOkHttpClient,
) : OnlineVoiceRepository(configs) {
    override val sources = listOf(VoiceSource.AVAILABLE, VoiceSource.PERSONAL, VoiceSource.WORKSPACE)

    override fun exactVoiceId(term: String) = term.takeIf(VOICE_ID::matches)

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
                    voice.languageTags.isEmpty() -> voice.copy(languageTags = listOf(language.tag))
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
        return VoiceInfo(id, name, languageTags = tags.toList())
    }

    private companion object {
        val VOICE_ID = Regex("[A-Za-z0-9]{20,21}")
    }
}
