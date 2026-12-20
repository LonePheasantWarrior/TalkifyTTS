package com.github.lonepheasantwarrior.talkify.ui.components

import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import java.util.Locale

/** 配置、角色配音和近期音色共用的本地筛选，搜索范围与列表详情一致。 */
internal class VoiceFilter(private val voices: List<VoiceInfo>) {
    val languages = voices.flatMap { it.languages.tags }
        .map { it.substringBefore('-').substringBefore('_').lowercase() }.distinct()

    // 目录不变时复用本地化语言名，避免每输入一个字符就重复解析 Locale。
    private val details by lazy(LazyThreadSafetyMode.NONE) { voices.associate { it.voiceId to it.voiceDetails() } }

    /** 精确 ID 按原大小写直达，和在线搜索保持一致。 */
    fun recentResults(query: String, language: String, exactId: String?): List<VoiceInfo> =
        if (exactId != null) voices.filter { it.voiceId == exactId } else results(query, language)

    fun results(query: String, language: String = ""): List<VoiceInfo> {
        val term = query.trim()
        if (term.isEmpty() && language.isEmpty()) return voices
        return voices.filter { voice ->
            (language.isEmpty() || voice.supportsLanguageTag(language)) && (
                term.isEmpty() || voice.displayName.contains(term, ignoreCase = true) ||
                    voice.voiceId.contains(term, ignoreCase = true) ||
                    details.getValue(voice.voiceId).contains(term, ignoreCase = true) ||
                    voice.languages.tags.any { it.contains(term, ignoreCase = true) }
                )
        }
    }
}

/** 中文界面显示可读的语种，保留目录中的方言、场景和分组，不从名字猜测性别或风格。 */
internal fun VoiceInfo.voiceDetails(): String {
    val label = languages.label
    val language = if (label.isNotBlank() && label !in languages.tags) label else {
        languages.tags.joinToString(" · ") { tag ->
            Locale.forLanguageTag(tag.replace('_', '-')).getDisplayName(Locale.SIMPLIFIED_CHINESE).ifBlank { tag }
        }
    }
    return listOfNotNull(scenario, group, language).filter { it.isNotBlank() }.distinct().joinToString(" · ")
}
