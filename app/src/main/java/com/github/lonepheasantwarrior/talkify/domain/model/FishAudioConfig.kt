package com.github.lonepheasantwarrior.talkify.domain.model

/** model 是合成引擎；/model 返回的是音色，ID 通过 reference_id 传递。 */
data class FishAudioConfig(
    override val apiKey: String = "",
    override val voiceId: String = "",
    override val modelId: String = "",
    override val proxyProtocol: String = ProxyConfig.NONE,
    override val proxyHost: String = "",
    override val proxyPort: String = "",
    override val voiceLanguage: VoiceLanguage = VoiceLanguage.ALL,
    override val apiUrl: String = "",
) : SearchableVoiceConfig(), ProxyConfigurable {
    override val modelOptions get() = displayModels

    companion object {
        const val DEFAULT_API_URL = "https://api.fish.audio"
        // Fish Audio 通过 HTTP 请求头传递模型 ID。
        fun modelIdError(value: String): String? =
            if (value.any { it.code !in 32..126 }) "Fish Audio 模型 ID 只能包含可打印的 ASCII 字符" else null

        val models: Set<String> = setOf("s3-pro", "s3-pro-free", "s2.1-pro", "s2.1-pro-free", "s2-pro", "s1", "drama-3")
        private val displayModels = models.sortedByDescending { it.contains("free", ignoreCase = true) }
    }
}
