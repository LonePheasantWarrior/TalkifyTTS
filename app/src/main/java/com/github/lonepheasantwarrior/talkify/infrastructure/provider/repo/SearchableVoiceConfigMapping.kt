package com.github.lonepheasantwarrior.talkify.infrastructure.provider.repo

import com.github.lonepheasantwarrior.talkify.domain.model.SearchableVoiceConfig

internal fun searchableVoiceValues(config: SearchableVoiceConfig) = mapOf(
    "api_url" to config.apiUrl,
    "api_key" to config.apiKey,
    "voice_id" to config.voiceId,
    "model_id" to config.modelId,
    "voice_language" to config.voiceLanguage.tag,
)
