package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import android.content.Context
import com.github.lonepheasantwarrior.talkify.domain.model.FishAudioConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProxyConfig
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguage

class FishAudioConfigRepository private constructor(context: Context?, store: KeyValueStore?) :
    BasePrefsConfigRepository<FishAudioConfig>(context, FishAudioConfig::class.java, store) {

    constructor(context: Context) : this(context, null)
    internal constructor(store: KeyValueStore) : this(null, store)

    override fun serialize(config: FishAudioConfig) = onlineVoiceValues(config) + mapOf(
        "proxy_protocol" to config.proxyProtocol,
        "proxy_host" to config.proxyHost,
        "proxy_port" to config.proxyPort,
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
