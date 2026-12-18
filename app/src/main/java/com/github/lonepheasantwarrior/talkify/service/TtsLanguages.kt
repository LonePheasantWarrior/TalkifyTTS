package com.github.lonepheasantwarrior.talkify.service

import java.util.Locale
import java.util.MissingResourceException

/** Android 发现入口可传二字母语言或三字母语言；供应商能力使用 ISO 639-2/T。 */
internal object TtsLanguages {
    /**
     * 组合 Android SynthesisRequest 的语言/地区为 BCP-47 风格标签（如 `zh-HK`）。
     *
     * 方言/地区音色（粤语 `zh-HK → zh-yue`、阿里云方言提示等）依赖地区信息，
     * 只传 `request.language` 会丢失国家/地区，导致相关提示永远不可达。
     */
    fun requestTag(language: String?, country: String?): String? {
        val lang = language?.trim().orEmpty()
        if (lang.isEmpty()) return null
        val region = country?.trim().orEmpty()
        return if (region.isEmpty()) lang else "$lang-$region"
    }

    fun languageCode(tag: String): String {
        val language = tag.substringBefore('-').substringBefore('_').lowercase(Locale.ROOT)
        if (language.length != 2) return language
        return try {
            Locale.forLanguageTag(language).isO3Language
        } catch (_: MissingResourceException) {
            language
        }
    }

    fun partition(supported: Set<String>, requested: List<String>?): Pair<ArrayList<String>, ArrayList<String>> {
        if (requested.isNullOrEmpty()) return ArrayList(supported) to arrayListOf()
        val available = arrayListOf<String>()
        val unavailable = arrayListOf<String>()
        for (tag in requested) {
            if (languageCode(tag) in supported) available += tag else unavailable += tag
        }
        return available to unavailable
    }
}
