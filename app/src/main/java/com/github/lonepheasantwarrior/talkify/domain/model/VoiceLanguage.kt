package com.github.lonepheasantwarrior.talkify.domain.model

import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo

/** 目录筛选偏好，不改变合成语言或系统 TTS 的语言声明。 */
enum class VoiceLanguage(val tag: String, vararg aliases: String) {
    ALL(""),
    CHINESE("zh", "zh-Hans", "zh-Hant", "zh-CN", "zh-SG", "zh-TW", "zh-HK", "zh-MO"),
    ENGLISH("en"), JAPANESE("ja"), KOREAN("ko"),
    FRENCH("fr"), GERMAN("de"), SPANISH("es"), PORTUGUESE("pt"),
    RUSSIAN("ru"), ARABIC("ar"), ITALIAN("it"), HINDI("hi");

    val queryTags = if (tag.isEmpty()) emptyList() else listOf(tag, *aliases)

    fun matches(voice: VoiceInfo): Boolean = this == ALL || voice.supportsLanguageTag(tag)

    companion object {
        // 兼容旧版保存的简体、繁体筛选偏好。
        fun fromTag(tag: String?) = when (tag) {
            "zh-Hans", "zh-Hant" -> CHINESE
            else -> entries.firstOrNull { it.tag == tag } ?: ALL
        }
    }
}
