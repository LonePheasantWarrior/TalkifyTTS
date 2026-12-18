package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import com.github.lonepheasantwarrior.talkify.domain.model.OnlineVoiceConfig
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import org.json.JSONArray

internal fun onlineVoiceValues(config: OnlineVoiceConfig) = mapOf(
    "api_key" to config.apiKey,
    "voice_id" to config.voiceId,
    "model_id" to config.modelId,
    "voice_language" to config.voiceLanguage.tag,
    "voice_snapshot" to JSONArray().apply {
        config.voiceSnapshot.value.take(OnlineVoiceConfig.RECENT_LIMIT).forEach {
            put(JSONArray().put(it.voiceId).put(it.displayName).put(JSONArray(it.languageTags)))
        }
    }.toString(),
)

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
    }.distinctBy { it.voiceId }.take(OnlineVoiceConfig.RECENT_LIMIT).toList()
}

private val legacySuffix = Regex(""" · ([a-z]{2,3}(?:[-_][A-Za-z]+)*(?:/[a-z]{2,3}(?:[-_][A-Za-z]+)*)*)$""")

internal fun JSONArray?.languageTags(): List<String> = if (this == null) emptyList() else
    (0 until length()).mapNotNull { (opt(it) as? String)?.trim()?.takeIf(String::isNotEmpty) }.distinct()
