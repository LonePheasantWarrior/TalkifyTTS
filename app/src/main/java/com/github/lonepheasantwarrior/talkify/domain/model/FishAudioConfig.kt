package com.github.lonepheasantwarrior.talkify.domain.model

import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo

/** model 是合成引擎；/model 返回的是音色，ID 通过 reference_id 传递。 */
data class FishAudioConfig(
    override val apiKey: String = "",
    override val voiceId: String = "",
    override val modelId: String = "",
    override val voiceSnapshot: Lazy<List<VoiceInfo>> = lazyOf(emptyList()),
    override val proxyProtocol: String = ProxyConfig.NONE,
    override val proxyHost: String = "",
    override val proxyPort: String = "",
    override val voiceLanguage: VoiceLanguage = VoiceLanguage.ALL,
) : OnlineVoiceConfig(), ProxyConfigurable {
    override val modelOptions get() = displayModels

    companion object {
        val models: Set<String> = setOf("s3-pro", "s3-pro-free", "s2.1-pro", "s2.1-pro-free", "s2-pro", "s1", "drama-3")
        private val displayModels = models.sortedByDescending { it.contains("free", ignoreCase = true) }
    }
}
