package com.github.lonepheasantwarrior.talkify.service.provider

import android.speech.tts.Voice
import java.util.Locale

/**
 * 从同一份音色/语种关系派生 Android 发现、默认选声和名称校验，不依赖 Voice 实例做查找。
 *
 * 发现列表只包含「语种在 [supportedLanguages] 内且该音色实际声明支持该语种」的组合，
 * [getDefaultVoiceId] 的返回值也始终取自同一张表，保证框架按名查找一定命中。
 */
internal class IndexedVoiceDiscovery(
    private val voiceIds: List<String>,
    private val supportedLanguages: Array<String>,
    private val fallbackVoiceId: String,
    private val languagesForVoice: (String) -> Iterable<String>,
    private val defaultLanguage: () -> Array<String>,
) : TtsVoiceDiscovery {

    private val supportedLanguageSet: Set<String> by lazy {
        if (voiceIds.isEmpty()) supportedLanguages.toSet()
        else voicesByLanguage.filterValues { it.isNotEmpty() }.keys
    }

    private val voiceIdSet: Set<String> by lazy { voiceIds.toSet() }

    override fun getSupportedLanguages(): Set<String> = supportedLanguageSet

    override fun getDefaultLanguage(): Array<String> = defaultLanguage()

    private val voicesByLanguage: Map<String, Set<String>> by lazy {
        val index = LinkedHashMap<String, MutableSet<String>>()
        for (language in supportedLanguages) index[language] = linkedSetOf()
        for (id in voiceIds) {
            for (language in languagesForVoice(id)) index[language]?.add(id)
        }
        index
    }

    private val supportedVoicesCache: List<Voice> by lazy {
        buildList {
            for ((language, ids) in voicesByLanguage) {
                val locale = Locale.forLanguageTag(language)
                for (id in ids) {
                    add(
                        Voice(
                            "$id$VOICE_NAME_SEPARATOR$language",
                            locale,
                            Voice.QUALITY_NORMAL,
                            Voice.LATENCY_NORMAL,
                            true,
                            emptySet(),
                        )
                    )
                }
            }
        }
    }

    override fun getSupportedVoices(): List<Voice> = supportedVoicesCache

    /**
     * 返回必须存在于 [getSupportedVoices] 中的默认声音名。
     *
     * 配置音色不在预置列表（自定义/复刻音色）或请求语种没有任何可用音色时，回退到发现
     * 列表里实际存在的「音色::语种」组合，避免返回框架按名称查不到的声音
     * （实际合成仍以持久配置为准）。
     */
    override fun getDefaultVoiceId(
        lang: String?,
        country: String?,
        variant: String?,
        currentVoiceId: String?
    ): String {
        val requestedLang = lang?.trim().orEmpty()
        val preferredLang = when {
            requestedLang.isEmpty() -> supportedLanguages.firstOrNull().orEmpty()
            supportedLanguages.isEmpty() || requestedLang in supportedLanguageSet -> requestedLang
            else -> supportedLanguages.first()
        }
        val current = currentVoiceId
            ?.substringBefore(VOICE_NAME_SEPARATOR)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        val chosen = voicesByLanguage[preferredLang]
            ?.takeIf { it.isNotEmpty() }
            ?.let { preferredLang to it }
            ?: voicesByLanguage.entries
                .firstOrNull { it.value.isNotEmpty() }
                ?.let { it.key to it.value }
            ?: return current ?: fallbackVoiceId

        val (language, candidates) = chosen
        val voice = current?.takeIf { it in candidates } ?: candidates.first()
        return "$voice$VOICE_NAME_SEPARATOR$language"
    }

    override fun isVoiceIdCorrect(voiceId: String?): Boolean {
        if (voiceId == null) return false
        if (VOICE_NAME_SEPARATOR !in voiceId) return voiceId in voiceIdSet
        val language = voiceId.substringAfter(VOICE_NAME_SEPARATOR)
        return voicesByLanguage[language]?.contains(voiceId.substringBefore(VOICE_NAME_SEPARATOR)) == true
    }
}
