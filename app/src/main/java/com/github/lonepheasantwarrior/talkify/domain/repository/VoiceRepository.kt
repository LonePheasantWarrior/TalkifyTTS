package com.github.lonepheasantwarrior.talkify.domain.repository

import com.github.lonepheasantwarrior.talkify.domain.model.ProxyConfig
import com.github.lonepheasantwarrior.talkify.domain.model.TtsProvider
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguage
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguages

/**
 * 声音信息数据类
 *
 * @param voiceId 声音唯一标识符，用于 API 调用
 * @param displayName 声音中文显示名称，用于 UI 展示
 * @param group 声音分组，用于 UI 分组显示（可选）
 * @param sampleRate 声音支持的采样率（Hz，可选），用于供应商动态选择音频配置
 * @param languages 语言元数据（展示标签/筛选标签/系统发现代码，语义见 [VoiceLanguages]）
 * @param scenario 目录提供的场景或声音特点，仅供展示和检索
 * @param supportedModelIds 目录声明的可用模型 ID；空集合表示目录未对该音色施加模型限制
 */
data class VoiceInfo(
    val voiceId: String,
    val displayName: String,
    val group: String? = null,
    val sampleRate: Int? = null,
    val languages: VoiceLanguages = VoiceLanguages.NONE,
    val supportedModelIds: Set<String> = emptySet(),
    val scenario: String? = null,
) {
    fun supportsLanguageTag(tag: String): Boolean = languages.supports(tag)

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

/**
 * 在线音色目录的浏览来源。
 *
 * - [PUBLIC]：公共音色库（Fish Audio）
 * - [ALL]：账户全部可见音色（ElevenLabs 不附加 `voice_type` 过滤）
 * - [PERSONAL]：个人音色（ElevenLabs）
 * - [WORKSPACE]：工作区/团队音色
 * - [RECENT]：本地近期目录缓存，不发网络请求
 */
enum class VoiceSource { PUBLIC, ALL, PERSONAL, WORKSPACE, RECENT }

/**
 * 可在线搜索音色目录的仓储。
 *
 * 浏览源由各供应商声明，游标由仓储解释，界面只保存翻页路径；
 * 近期目录由 [saveRecentCatalog] 单独缓存，不写入供应商配置。
 */
interface SearchableVoiceRepository : VoiceRepository {
    val sources: List<VoiceSource>

    /** 仅对完整 ID 做供应商允许的规范化，名称搜索始终保留原始大小写。 */
    fun exactVoiceId(term: String): String?

    suspend fun search(
        key: String, query: String, source: VoiceSource, cursor: String? = null,
        proxy: ProxyConfig = ProxyConfig(), language: VoiceLanguage = VoiceLanguage.ALL,
        apiUrl: String = "",
    ): VoicePage

    /** 保存用户确认后的近期目录（本地缓存，不涉及凭据或配置字段）。 */
    fun saveRecentCatalog(provider: TtsProvider, voices: List<VoiceInfo>)
}

data class VoicePage(val voices: List<VoiceInfo>, val nextCursor: String? = null) {
    val hasNext get() = nextCursor != null
}

class VoiceLookupException(val status: Int) : Exception()
