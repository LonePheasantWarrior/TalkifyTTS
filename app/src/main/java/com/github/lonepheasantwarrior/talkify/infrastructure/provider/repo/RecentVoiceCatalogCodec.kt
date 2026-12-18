package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguages
import com.github.lonepheasantwarrior.talkify.domain.repository.RecentVoiceCatalog
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import org.json.JSONArray

/** 近期在线音色目录的 JSON 编解码；只保存目录展示所需的精简字段。 */
internal object RecentVoiceCatalogCodec {
    fun encode(voices: List<VoiceInfo>): String = JSONArray().apply {
        voices.take(RecentVoiceCatalog.LIMIT).forEach { voice ->
            put(JSONArray()
                .put(voice.voiceId)
                .put(voice.displayName)
                .put(JSONArray(voice.languages.tags)))
        }
    }.toString()

    fun decode(encoded: String): List<VoiceInfo> {
        val items = runCatching { JSONArray(encoded) }.getOrNull() ?: return emptyList()
        return (0 until items.length()).asSequence().mapNotNull { index ->
            val item = items.optJSONArray(index) ?: return@mapNotNull null
            val id = item.optString(0).takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = item.optString(1, id)
            // 旧版快照把语言代码附在名称末尾，仅迁移符合原格式的后缀。
            val legacy = if (item.length() == 2) legacySuffix.find(name) else null
            VoiceInfo(
                voiceId = id,
                displayName = legacy?.let { name.take(it.range.first) } ?: name,
                languages = VoiceLanguages.fromTags(
                    legacy?.groupValues?.get(1)?.split('/') ?: item.optJSONArray(2).languageTags()
                ),
            )
        }.distinctBy { it.voiceId }.take(RecentVoiceCatalog.LIMIT).toList()
    }

    private val legacySuffix = Regex(""" · ([a-z]{2,3}(?:[-_][A-Za-z]+)*(?:/[a-z]{2,3}(?:[-_][A-Za-z]+)*)*)$""")
}

/** 解析供应商 API 返回的 JSON 字符串数组为语言标签列表。 */
internal fun JSONArray?.languageTags(): List<String> = if (this == null) emptyList() else
    (0 until length()).mapNotNull { (opt(it) as? String)?.trim()?.takeIf(String::isNotEmpty) }.distinct()
