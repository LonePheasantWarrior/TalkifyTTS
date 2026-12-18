package com.github.lonepheasantwarrior.talkify.domain.model

import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceCatalog
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo

/** model 是合成引擎；/model 返回的是音色，ID 通过 reference_id 传递。 */
data class FishAudioConfig(
    val apiKey: String = "",
    override val voiceId: String = "",
    override val modelId: String = "",
    // 目录只在选声时展开，系统分段合成不解析快照。
    val voiceSnapshot: Lazy<List<VoiceInfo>> = lazyOf(emptyList()),
) : BaseProviderConfig(voiceId), ModelIdConfigurable {
    override val hasPrivateVoiceIds = true

    companion object {
        /** 保留最近选择及其同页音色，供试听与角色选声使用，不无界累积目录。 */
        fun mergeSelection(selected: VoiceInfo, page: List<VoiceInfo>, previous: VoiceCatalog) =
            VoiceCatalog((listOf(selected) + page + previous.voices).distinctBy { it.voiceId }.take(150))

        val models: Set<String> = setOf("s3-pro", "s3-pro-free", "s2.1-pro", "s2.1-pro-free", "s2-pro", "s1", "drama-3")
    }
}
