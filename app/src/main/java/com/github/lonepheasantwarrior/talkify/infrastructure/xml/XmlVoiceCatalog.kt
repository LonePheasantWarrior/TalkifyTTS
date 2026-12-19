package com.github.lonepheasantwarrior.talkify.infrastructure.xml

import android.content.Context
import androidx.annotation.XmlRes
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.domain.model.RetiredVoiceIds
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguages
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceCatalog
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import java.util.concurrent.ConcurrentHashMap

/** 只缓存映射后的目录，不持有 Context 或 XML 中未使用的字段。 */
internal object XmlVoiceCatalog {
    private val cache = ConcurrentHashMap<Int, VoiceCatalog>()

    fun load(context: Context, @XmlRes resource: Int): VoiceCatalog =
        cache.computeIfAbsent(resource) { build(it, VoiceXmlParser.parse(context, it)) }

    fun build(@XmlRes resource: Int, entries: List<VoiceXmlEntry>): VoiceCatalog = when (resource) {
        R.xml.bailian_qwen_audio_tts_voices -> VoiceCatalog(
            entries.map { it.toAliyunVoiceInfo() },
            RetiredVoiceIds::isRetiredAliyunVoice,
            ProviderIds.AliyunBailian.defaultModelId,
        )
        R.xml.tencent_tts_voices -> VoiceCatalog(
            entries.map {
                val discoveryCodes = tencentVoiceLanguages(it.language)
                VoiceInfo(
                    voiceId = it.id,
                    displayName = it.displayName,
                    scenario = it.scenario.ifBlank { null },
                    group = it.group,
                    sampleRate = VoiceSampleRateParser.parseMaxHz(it.sampleRate),
                    languages = VoiceLanguages.fromCatalog(
                        label = it.language,
                        tags = languageTagsFor(discoveryCodes),
                        discoveryCodes = discoveryCodes,
                    ),
                )
            },
            RetiredVoiceIds::isRetiredTencentCloudVoice,
        )
        R.xml.volcengine_seed_tts3_voices -> VoiceCatalog(
            entries.map {
                val discoveryCodes = volcengineVoiceLanguages(it)
                VoiceInfo(
                    voiceId = it.id,
                    displayName = it.displayName,
                    scenario = it.scenario.ifBlank { null },
                    languages = VoiceLanguages.fromCatalog(
                        label = it.language,
                        tags = languageTagsFor(discoveryCodes),
                        discoveryCodes = discoveryCodes,
                    ),
                )
            },
            RetiredVoiceIds::isRetiredVolcengineVoice,
        )
        R.xml.microsoft_tts_voices -> VoiceCatalog(entries.map {
            val locale = it.id.substringBeforeLast('-')
            VoiceInfo(
                voiceId = it.id,
                displayName = it.displayName,
                languages = VoiceLanguages.fromCatalog(label = locale, tags = listOf(locale)),
            )
        })
        else -> VoiceCatalog(entries.map {
            VoiceInfo(
                voiceId = it.id,
                displayName = it.displayName,
                scenario = it.scenario.ifBlank { null },
                languages = VoiceLanguages.fromCatalog(
                    label = it.language,
                    tags = labelLanguageTags(it.language),
                ),
            )
        })
    }
}

private val ISO3_LANGUAGE_TAGS = mapOf(
    "zho" to "zh", "eng" to "en", "yue" to "yue", "jpn" to "ja", "kor" to "ko",
    "fra" to "fr", "deu" to "de", "spa" to "es", "ita" to "it", "por" to "pt",
    "rus" to "ru", "ara" to "ar", "hin" to "hi", "tha" to "th", "ind" to "id",
    "vie" to "vi", "msa" to "ms", "fil" to "fil",
)

/** 将系统发现的 ISO 639-2/T 代码映射为目录筛选使用的 BCP-47 标签。 */
internal fun languageTagsFor(discoveryCodes: List<String>): List<String> =
    discoveryCodes.map { ISO3_LANGUAGE_TAGS[it] ?: it }.distinct()

/** 内置 XML 源标签 → 目录筛选/自动配音匹配标签；未知标签不猜测。 */
internal fun labelLanguageTags(label: String): List<String> {
    val trimmed = label.trim()
    return when (trimmed) {
        "中文", "中文(普通话)", "中文（普通话）", "普通话" -> listOf("zh")
        "英文", "英语" -> listOf("en")
        "中文(粤语)", "中文（粤语）" -> listOf("yue")
        "中英文" -> listOf("zh", "en")
        "粤语", "广东话" -> listOf("yue")
        "日语" -> listOf("ja")
        "韩语" -> listOf("ko")
        else -> trimmed.takeIf { TAG_PATTERN.matches(it) }?.let(::listOf).orEmpty()
    }
}

private val TAG_PATTERN = Regex("[A-Za-z]{2,3}(?:[-_][A-Za-z0-9]+)*")

internal fun tencentVoiceLanguages(label: String): List<String> = when (label.trim()) {
    "中英文" -> listOf("zho", "eng")
    "中文" -> listOf("zho")
    "英文" -> listOf("eng")
    "广粤/英文", "港粤/英文" -> listOf("yue", "eng")
    else -> emptyList()
}

/**
 * 火山引擎 3.0 音色的系统发现语种映射。
 *
 * XML 的 `language` 只分 zh/en 两类；粤语等方言音色（ID/名称/描述含粤语标记）单独归入
 * `yue`，避免把所有中/英文音色都同时暴露给粤语请求。
 */
internal fun volcengineVoiceLanguages(entry: VoiceXmlEntry): List<String> {
    val isCantonese = entry.id.contains("cantonese", ignoreCase = true) ||
        entry.displayName.contains("粤语") ||
        entry.description.contains("粤语")
    if (isCantonese) return listOf("yue")
    return when (entry.language.trim().lowercase()) {
        "zh", "zho", "chi", "cmn" -> listOf("zho")
        "en", "eng" -> listOf("eng")
        "yue" -> listOf("yue")
        else -> emptyList()
    }
}
