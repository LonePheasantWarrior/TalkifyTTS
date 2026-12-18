package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import android.content.Context
import com.github.lonepheasantwarrior.talkify.domain.model.ElevenLabsConfig
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguage

class ElevenLabsConfigRepository private constructor(context: Context?, store: KeyValueStore?) :
    BasePrefsConfigRepository<ElevenLabsConfig>(context, ElevenLabsConfig::class.java, store) {

    constructor(context: Context) : this(context, null)
    internal constructor(store: KeyValueStore) : this(null, store)

    override fun serialize(config: ElevenLabsConfig) = onlineVoiceValues(config)

    override fun deserialize(values: Map<String, String>) = ElevenLabsConfig(
        apiKey = values["api_key"].orEmpty(),
        voiceId = values["voice_id"].orEmpty(),
        modelId = values["model_id"].orEmpty(),
        voiceLanguage = VoiceLanguage.fromTag(values["voice_language"]),
        voiceSnapshot = decodeSnapshot(values["voice_snapshot"].orEmpty()),
    )
}
