package com.github.lonepheasantwarrior.talkify.domain.model

/**
 * 豆包语音合成 3.0 供应商配置
 *
 * 继承 [BaseProviderConfig]，封装豆包语音合成供应商所需的配置信息。
 * 基于火山引擎豆包语音 3.0 HTTP 单向流式接口，使用 API Key（`X-Api-Key`）认证。
 *
 * @property voiceId 声音 ID，如 "multi_female_tuanzi_v3_uranus_bigtts"
 *                   （完整列表见 res/xml/volcengine_seed_tts3_voices.xml）
 * @property apiUrl 自定义 API 地址，为空时使用默认地址
 *                   （默认：https://voice.cn-beijing.volces.com/api/v3/text-to-speech/{voice_id}/streaming）。
 *                   支持 `{voice_id}` 占位符；未包含占位符且非完整 `/streaming` 端点时，
 *                   按基础地址自动追加 `/{voice_id}/streaming`
 * @property modelId 自定义模型 ID，为空时使用默认模型（默认：doubao-seed-tts-3.0）
 * @property apiKey 火山引擎平台的 API Key，用于认证，从火山引擎控制台获取
 * @property styleInstruction 可选的风格指令（自然语言描述朗读风格、情绪、语气或方言），
 *                             对应 API 的 voice_settings.instructions[0]。
 *                             为空时不携带 instructions，由模型按音色默认风格朗读
 */
data class VolcengineConfig(
    override val voiceId: String = "",
    override val apiUrl: String = "",
    override val modelId: String = "",
    val apiKey: String = "",
    val styleInstruction: String = ""
) : BaseProviderConfig(voiceId), ApiUrlConfigurable, ModelIdConfigurable
