package com.github.lonepheasantwarrior.talkify.domain.model

/**
 * 音色的语言元数据。
 *
 * 不同供应商的源数据只有三种语义，统一收敛于此，避免把展示标签、筛选标签和
 * 系统发现代码填进错误字段：
 * - [label]：源目录的人类可读标签（如 "中文"、"zh-CN"），用于展示与搜索；
 * - [tags]：目录筛选与自动配音匹配使用的 BCP-47 标签（如 "zh"、"en"、"yue"）；
 * - [discoveryCodes]：Android 系统 TTS 发现使用的 ISO 639-2/T 代码（如 "zho"、"eng"）。
 */
data class VoiceLanguages(
    val label: String = "",
    val tags: List<String> = emptyList(),
    val discoveryCodes: List<String> = emptyList(),
) {
    /** 首选标签：优先使用 BCP-47 标签，缺失时退回源目录标签。 */
    val primary: String get() = tags.firstOrNull() ?: label

    /** 按基础语种子标签匹配（忽略地区/脚本后缀与大小写）。 */
    fun supports(tag: String): Boolean {
        val base = tag.substringBefore('-').substringBefore('_')
        return base.isNotBlank() && tags.any {
            it.substringBefore('-').substringBefore('_').equals(base, ignoreCase = true)
        }
    }

    companion object {
        val NONE = VoiceLanguages()

        /** 在线目录返回的语言标签：只承担筛选/展示，无内置 XML 标签与系统发现代码。 */
        fun fromTags(tags: List<String>): VoiceLanguages =
            VoiceLanguages(tags = clean(tags))

        /** 内置 XML 目录的语言元数据。 */
        fun fromCatalog(
            label: String,
            tags: List<String>,
            discoveryCodes: List<String> = emptyList(),
        ): VoiceLanguages = VoiceLanguages(label.trim(), clean(tags), clean(discoveryCodes))

        private fun clean(values: List<String>): List<String> =
            values.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }
}
