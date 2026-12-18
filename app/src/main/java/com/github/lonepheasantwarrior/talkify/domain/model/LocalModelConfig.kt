package com.github.lonepheasantwarrior.talkify.domain.model

/**
 * 本地模型供应商配置
 *
 * 继承 [BaseProviderConfig]，本地模型不使用 API Key / API 地址，仅保存选中的本地模型 ID
 * 与音色 ID。
 *
 * @param voiceId 当前选中的音色 ID
 * @param modelId 用户选中的本地模型 ID
 */
data class LocalModelConfig(
    override val voiceId: String = "",
    override val modelId: String = ""
) : BaseProviderConfig(voiceId), ModelIdConfigurable
