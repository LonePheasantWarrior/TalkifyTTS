package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import android.content.Context
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import org.json.JSONArray
import com.github.lonepheasantwarrior.talkify.domain.model.FishAudioConfig

class FishAudioConfigRepository private constructor(context: Context?, store: KeyValueStore?) :
    BasePrefsConfigRepository<FishAudioConfig>(context, FishAudioConfig::class.java, store) {

    constructor(context: Context) : this(context, null)
    internal constructor(store: KeyValueStore) : this(null, store)

    override fun serialize(config: FishAudioConfig) = mapOf(
        "api_key" to config.apiKey,
        "voice_id" to config.voiceId,
        "model_id" to config.modelId,
        "voice_snapshot" to JSONArray().apply {
            config.voiceSnapshot.value.forEach { put(JSONArray().put(it.voiceId).put(it.displayName)) }
        }.toString(),
    )

    override fun deserialize(values: Map<String, String>) = FishAudioConfig(
        apiKey = values["api_key"].orEmpty(),
        voiceId = values["voice_id"].orEmpty(),
        modelId = values["model_id"].orEmpty(),
        voiceSnapshot = decodeSnapshot(values["voice_snapshot"].orEmpty()),
    )
}

internal fun decodeSnapshot(encoded: String): Lazy<List<VoiceInfo>> = lazy {
    val items = runCatching { JSONArray(encoded) }.getOrNull()
    if (items == null) emptyList() else (0 until items.length()).mapNotNull { index ->
        val item = items.optJSONArray(index) ?: return@mapNotNull null
        val id = item.optString(0).takeIf { it.isNotBlank() } ?: return@mapNotNull null
        VoiceInfo(id, item.optString(1, id))
    }.distinctBy { it.voiceId }
}
