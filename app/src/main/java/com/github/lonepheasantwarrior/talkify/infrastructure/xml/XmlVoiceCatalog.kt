package com.github.lonepheasantwarrior.talkify.infrastructure.xml

import android.content.Context
import androidx.annotation.XmlRes
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.domain.model.RetiredVoiceIds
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
                VoiceInfo(
                    voiceId = it.id,
                    displayName = it.displayName,
                    group = it.group,
                    sampleRate = VoiceSampleRateParser.parseMaxHz(it.sampleRate),
                    language = it.language,
                    discoveryLanguages = tencentVoiceLanguages(it.language),
                )
            },
            RetiredVoiceIds::isRetiredTencentCloudVoice,
        )
        R.xml.volcengine_seed_tts3_voices -> VoiceCatalog(
            entries.map {
                VoiceInfo(it.id, it.displayName, language = it.language, discoveryLanguages = volcengineVoiceLanguages(it))
            },
            RetiredVoiceIds::isRetiredVolcengineVoice,
        )
        R.xml.microsoft_tts_voices -> VoiceCatalog(entries.map {
            VoiceInfo(it.id, it.displayName, language = it.id.substringBeforeLast('-'))
        })
        else -> VoiceCatalog(entries.map { VoiceInfo(it.id, it.displayName, language = it.language) })
    }
}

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
