package com.github.lonepheasantwarrior.talkify.domain.model

import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo

data class ElevenLabsConfig(
    override val apiKey: String = "",
    override val voiceId: String = "",
    override val modelId: String = "",
    override val voiceSnapshot: Lazy<List<VoiceInfo>> = lazyOf(emptyList()),
    override val voiceLanguage: VoiceLanguage = VoiceLanguage.ALL,
) : OnlineVoiceConfig() {
    override val modelOptions get() = models

    companion object {
        val models = setOf("eleven_multilingual_v2", "eleven_flash_v2_5", "eleven_v3", "eleven_v4", "eleven_v4_turbo")
    }
}
