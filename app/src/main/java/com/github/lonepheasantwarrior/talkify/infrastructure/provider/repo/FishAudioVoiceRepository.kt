package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import com.github.lonepheasantwarrior.talkify.domain.model.FishAudioConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProxyConfig
import com.github.lonepheasantwarrior.talkify.domain.model.TtsProvider
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguage
import com.github.lonepheasantwarrior.talkify.domain.repository.ProviderConfigRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.SearchableVoiceRepository
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceCatalog
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceLookupException
import com.github.lonepheasantwarrior.talkify.domain.repository.VoicePage
import com.github.lonepheasantwarrior.talkify.infrastructure.provider.sharedOkHttpClient
import com.github.lonepheasantwarrior.talkify.service.provider.ProviderHttpClients
import java.io.IOException
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject

internal class FishAudioVoiceRepository(
    private val configs: ProviderConfigRepository,
    client: OkHttpClient = sharedOkHttpClient,
) : SearchableVoiceRepository {
    private val clients = ProviderHttpClients(client)

    // 常规读取只使用与配置一起提交的快照，编辑时的未保存密钥不会写入缓存。
    override suspend fun catalogFor(provider: TtsProvider) = withContext(Dispatchers.IO) {
        val config = configs.getConfig(provider.id) as FishAudioConfig
        val voices = config.voiceSnapshot.value
        if (config.voiceId.isBlank() || voices.any { it.voiceId == config.voiceId }) {
            VoiceCatalog(voices)
        } else {
            val current = VoiceInfo(config.voiceId, config.voiceId)
            VoiceCatalog(listOf(current) + voices.take(FishAudioConfig.RECENT_LIMIT - 1))
        }
    }

    override suspend fun search(
        key: String, query: String, mine: Boolean, page: Int, proxy: ProxyConfig,
        language: VoiceLanguage,
    ): VoicePage {
        val client = withContext(Dispatchers.IO) { clients.forProxy(proxy) }
        val term = query.trim()
        val byId = VOICE_ID.matches(term)
        val url = "https://api.fish.audio/model".toHttpUrl().newBuilder().apply {
            if (byId) addPathSegment(term.lowercase())
            else {
                addQueryParameter("page_number", page.toString())
                addQueryParameter("page_size", PAGE_SIZE.toString())
                language.queryTags.forEach { addQueryParameter("language", it) }
                if (mine) addQueryParameter("self", "true")
                if (term.isNotBlank()) addQueryParameter("title", term)
            }
        }.build()
        val request = Request.Builder().url(url).header("Authorization", "Bearer ${key.trim()}").build()
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

                override fun onResponse(call: Call, response: Response) {
                    continuation.resumeWith(runCatching {
                        response.use {
                            if (!it.isSuccessful) throw VoiceLookupException(it.code)
                            val json = JSONObject(it.body?.string().orEmpty())
                            if (byId) VoicePage(listOfNotNull(parseVoice(json)), false)
                            else parsePage(json, page, language)
                        }
                    })
                }
            })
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
            return VoicePage(voices.distinctBy { it.voiceId }, hasMore && nextOffset < limit)
        }

        private fun parseVoice(item: JSONObject): VoiceInfo? {
            if (item.optString("type", "tts") != "tts" || item.optString("state", "trained") != "trained" ||
                item.optBoolean("dmca_taken_down") || item.isNull("_id")
            ) return null
            val id = item.optString("_id").trim().ifBlank { return null }
            val name = item.optString("title", "").trim().ifBlank { id }
            return VoiceInfo(id, name, languageTags = item.optJSONArray("languages").languageTags())
        }
    }
}
