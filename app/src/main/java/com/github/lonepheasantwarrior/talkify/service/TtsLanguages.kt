package com.github.lonepheasantwarrior.talkify.service

import java.util.Locale
import java.util.MissingResourceException

/** Android 发现入口可传二字母语言或三字母语言；供应商能力使用 ISO 639-2/T。 */
internal object TtsLanguages {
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
