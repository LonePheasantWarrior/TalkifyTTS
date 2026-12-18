package com.github.lonepheasantwarrior.talkify.domain.repository

import com.github.lonepheasantwarrior.talkify.domain.model.ProxyConfig
import com.github.lonepheasantwarrior.talkify.domain.model.TtsProvider
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguage

/**
 * 声音信息数据类
 *
 * @param voiceId 声音唯一标识符，用于 API 调用
 * @param displayName 声音中文显示名称，用于 UI 展示
 * @param group 声音分组，用于 UI 分组显示（可选）
 * @param sampleRate 声音支持的采样率（Hz，可选），用于供应商动态选择音频配置
 * @param language 音色语种标签（XML 原文，如“中文”/“中英文”）
 * @param languageTags 在线目录声明的语言标签，供本地筛选和自动配音使用
 * @param discoveryLanguages 系统发现使用的语言代码（逐音色声明时）
 * @param supportedModelIds 目录声明的可用模型 ID；空集合表示目录未对该音色施加模型限制
 */
data class VoiceInfo(
    val voiceId: String,
    val displayName: String,
    val group: String? = null,
    val sampleRate: Int? = null,
    val language: String = "",
    val discoveryLanguages: List<String> = emptyList(),
    val supportedModelIds: Set<String> = emptySet(),
    val languageTags: List<String> = emptyList(),
) {
    fun supportsLanguageTag(tag: String): Boolean {
        val base = tag.substringBefore('-').substringBefore('_')
        return base.isNotBlank() && languageTags.any {
            it.substringBefore('-').substringBefore('_').equals(base, ignoreCase = true)
        }
    }

    fun supportsModel(modelId: String): Boolean =
        supportedModelIds.isEmpty() || modelId in supportedModelIds
}

/**
 * 声音仓储接口
 *
 * 定义获取可用声音列表的标准方法
 * 采用接口设计，便于后续接入更多 TTS 供应商服务
 */
interface VoiceRepository {
    /**
     * 获取供应商目录，供配置编辑器在本地切换模型视图
     *
     * @param provider TTS 供应商
     * @return 未限定模型的音色目录
     */
    suspend fun catalogFor(provider: TtsProvider): VoiceCatalog

    suspend fun voicesFor(provider: TtsProvider, modelId: String): List<VoiceInfo> =
        catalogFor(provider).voicesFor(modelId)
}

enum class VoiceSource { PUBLIC, AVAILABLE, PERSONAL, WORKSPACE, RECENT }

/** 在线浏览和本地目录读取分离。游标由仓储解释，界面只保存翻页路径。 */
interface SearchableVoiceRepository : VoiceRepository {
    val sources: List<VoiceSource>

    /** 仅对完整 ID 做供应商允许的规范化，名称搜索始终保留原始大小写。 */
    fun exactVoiceId(term: String): String?

    suspend fun search(
        key: String, query: String, source: VoiceSource, cursor: String? = null,
        proxy: ProxyConfig = ProxyConfig(), language: VoiceLanguage = VoiceLanguage.ALL,
    ): VoicePage
}

data class VoicePage(val voices: List<VoiceInfo>, val nextCursor: String? = null) {
    val hasNext get() = nextCursor != null
}

class VoiceLookupException(val status: Int) : Exception()
