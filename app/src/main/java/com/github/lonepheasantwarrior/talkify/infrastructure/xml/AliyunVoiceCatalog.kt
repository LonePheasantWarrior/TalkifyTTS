package com.github.lonepheasantwarrior.talkify.infrastructure.xml

import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguages
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo

/**
 * 阿里云百炼音色 XML 元数据解析：模型声明与语种标签映射。
 *
 * 由 Provider（系统声音发现）与 VoiceRepository（配置/选声）共用，避免同一 XML 语义
 * 在服务层与基础设施仓储层各解析一份（也避免服务层反向依赖仓储实现）。
 */
internal fun VoiceXmlEntry.toAliyunVoiceInfo(): VoiceInfo {
    val discoveryCodes = AliyunVoiceLanguages.localesFor(language, AliyunVoiceLanguages.supported)
    return VoiceInfo(
        voiceId = id,
        displayName = displayName,
        group = group.ifBlank { null },
        languages = VoiceLanguages.fromCatalog(
            label = language,
            tags = languageTagsFor(discoveryCodes),
            discoveryCodes = discoveryCodes,
        ),
        supportedModelIds = model.split('、').map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
    )
}

/**
 * 阿里云音色 XML 的 `language` 中文标签 → Android 系统发现的 ISO 639-2/T 语言代码。
 *
 * 仅映射本供应商声明支持的语种；小语种音色仍存在于配置面板的音色列表（按音色 ID 可选），
 * 但不加入系统 TTS 的语言化声音列表，避免声明外的语言混入。
 */
internal object AliyunVoiceLanguages {
    val supported = listOf(
        "zho", "eng", "yue", "jpn", "kor", "fra", "deu", "spa", "ita", "por", "rus",
        "tha", "ind", "vie", "msa", "fil", "ara"
    )

    private const val MULTILINGUAL_LABEL = "多语种与方言"

    private val LABEL_TO_CODES: Map<String, List<String>> = mapOf(
        "中文" to listOf("zho"),
        "英文" to listOf("eng"),
        "中英文" to listOf("zho", "eng"),
        "粤语" to listOf("yue"),
        "广东话" to listOf("yue"),
        "日语" to listOf("jpn"),
        "韩语" to listOf("kor"),
        "法语" to listOf("fra"),
        "德语" to listOf("deu"),
        "西班牙语" to listOf("spa"),
        "墨西哥西班牙语" to listOf("spa"),
        "意大利语" to listOf("ita"),
        "葡萄牙语" to listOf("por"),
        "巴西葡萄牙语" to listOf("por"),
        "俄语" to listOf("rus"),
        "泰语" to listOf("tha"),
        "印尼语" to listOf("ind"),
        "越南语" to listOf("vie"),
        "马来语" to listOf("msa"),
        "菲律宾语（他加禄语）" to listOf("fil"),
        "阿拉伯语" to listOf("ara"),
    )

    fun localesFor(languageLabel: String, supportedLanguages: List<String>): List<String> {
        val label = languageLabel.trim()
        if (label.isEmpty()) return emptyList()
        if (label == MULTILINGUAL_LABEL) return supportedLanguages
        val codes = LABEL_TO_CODES[label] ?: return emptyList()
        return codes.filter { it in supportedLanguages }
    }
}
