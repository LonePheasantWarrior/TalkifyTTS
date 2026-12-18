package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import android.content.Context
import com.github.lonepheasantwarrior.talkify.domain.model.FishAudioConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProxyConfig
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguage
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import org.json.JSONArray

class FishAudioConfigRepository private constructor(context: Context?, store: KeyValueStore?) :
    BasePrefsConfigRepository<FishAudioConfig>(context, FishAudioConfig::class.java, store) {

    constructor(context: Context) : this(context, null)
    internal constructor(store: KeyValueStore) : this(null, store)

    override fun serialize(config: FishAudioConfig) = mapOf(
        "api_key" to config.apiKey,
        "voice_id" to config.voiceId,
        "model_id" to config.modelId,
        "proxy_protocol" to config.proxyProtocol,
        "proxy_host" to config.proxyHost,
        "proxy_port" to config.proxyPort,
        "voice_language" to config.voiceLanguage.tag,
        "voice_snapshot" to JSONArray().apply {
            config.voiceSnapshot.value.take(FishAudioConfig.RECENT_LIMIT).forEach {
                put(JSONArray().put(it.voiceId).put(it.displayName).put(JSONArray(it.languageTags)))
            }
        }.toString(),
    )

    override fun deserialize(values: Map<String, String>) = FishAudioConfig(
        apiKey = values["api_key"].orEmpty(),
        voiceId = values["voice_id"].orEmpty(),
        modelId = values["model_id"].orEmpty(),
        proxyProtocol = values["proxy_protocol"].orEmpty().ifBlank { ProxyConfig.NONE },
        proxyHost = values["proxy_host"].orEmpty(),
        proxyPort = values["proxy_port"].orEmpty(),
        voiceLanguage = VoiceLanguage.fromTag(values["voice_language"]),
        voiceSnapshot = decodeSnapshot(values["voice_snapshot"].orEmpty()),
    )
}

internal fun decodeSnapshot(encoded: String): Lazy<List<VoiceInfo>> = lazy {
    val items = runCatching { JSONArray(encoded) }.getOrNull()
    if (items == null) emptyList() else (0 until items.length()).asSequence().mapNotNull { index ->
        val item = items.optJSONArray(index) ?: return@mapNotNull null
        val id = item.optString(0).takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val name = item.optString(1, id)
        // 旧版快照把语言代码附在名称末尾，仅迁移符合原格式的后缀。
        val legacy = if (item.length() == 2) legacySuffix.find(name) else null
        VoiceInfo(
            id, legacy?.let { name.take(it.range.first) } ?: name,
            languageTags = legacy?.groupValues?.get(1)?.split('/') ?: item.optJSONArray(2).languageTags(),
        )
    }.distinctBy { it.voiceId }.take(FishAudioConfig.RECENT_LIMIT).toList()
}

private val legacySuffix = Regex(""" · ([a-z]{2,3}(?:[-_][A-Za-z]+)*(?:/[a-z]{2,3}(?:[-_][A-Za-z]+)*)*)$""")

internal fun JSONArray?.languageTags(): List<String> = if (this == null) emptyList() else
    (0 until length()).mapNotNull { (opt(it) as? String)?.trim()?.takeIf(String::isNotEmpty) }.distinct()
