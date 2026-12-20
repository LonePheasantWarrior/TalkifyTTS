package com.github.lonepheasantwarrior.talkify.domain.model

import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo

/**
 * 可从远端目录搜索音色的供应商配置。
 *
 * 近期音色目录由独立的本地缓存仓储维护，不随配置保存，也不参与配置相等性判断；
 * 配置只保留 API 地址、密钥、选中音色、模型与筛选偏好。
 */
abstract class SearchableVoiceConfig : BaseProviderConfig(), ModelIdConfigurable, ApiUrlConfigurable {
    abstract val apiKey: String
    abstract override val voiceId: String
    abstract val voiceLanguage: VoiceLanguage
    abstract val modelOptions: Collection<String>
    final override val hasPrivateVoiceIds = true

    /** 元数据缺失时仍可通过已绑定的 ID 试听，不能静默换成其他声音。 */
    fun previewVoices(voices: List<VoiceInfo>) =
        if (voiceLanguage == VoiceLanguage.ALL) voices
        else voices.filter { it.voiceId == voiceId || voiceLanguage.matches(it) }
}
