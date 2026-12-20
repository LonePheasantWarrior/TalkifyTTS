package com.github.lonepheasantwarrior.talkify.domain.model

data class ElevenLabsConfig(
    override val apiKey: String = "",
    override val voiceId: String = "",
    override val modelId: String = "",
    override val voiceLanguage: VoiceLanguage = VoiceLanguage.ALL,
    override val apiUrl: String = "",
) : SearchableVoiceConfig() {
    override val modelOptions get() = models

    companion object {
        const val DEFAULT_API_URL = "https://api.elevenlabs.io"
        val models = setOf("eleven_multilingual_v2", "eleven_flash_v2_5", "eleven_v3", "eleven_v4", "eleven_v4_turbo")
    }
}
