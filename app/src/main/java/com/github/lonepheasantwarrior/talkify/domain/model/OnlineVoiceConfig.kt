package com.github.lonepheasantwarrior.talkify.domain.model

import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceCatalog
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo

/** 在线目录只在选声时展开，系统分段合成不解析快照。 */
abstract class OnlineVoiceConfig : BaseProviderConfig(), ModelIdConfigurable {
    abstract val apiKey: String
    abstract override val voiceId: String
    abstract val voiceSnapshot: Lazy<List<VoiceInfo>>
    abstract val voiceLanguage: VoiceLanguage
    abstract val modelOptions: Collection<String>
    final override val hasPrivateVoiceIds = true

    /** 元数据缺失时仍可通过已绑定的 ID 试听，不能静默换成其他声音。 */
    fun previewVoices(voices: List<VoiceInfo>) =
        if (voiceLanguage == VoiceLanguage.ALL) voices
        else voices.filter { it.voiceId == voiceId || voiceLanguage.matches(it) }

    companion object {
        const val RECENT_LIMIT = 150

        /** 保留最近选择及其同页音色，供试听与角色选声使用，不无界累积目录。 */
        fun mergeSelection(selected: VoiceInfo, page: List<VoiceInfo>, previous: VoiceCatalog) =
            VoiceCatalog((listOf(selected) + page + previous.voices).distinctBy { it.voiceId }.take(RECENT_LIMIT))
    }
}
