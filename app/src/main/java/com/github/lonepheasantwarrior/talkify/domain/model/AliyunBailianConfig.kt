package com.github.lonepheasantwarrior.talkify.domain.model

/**
 * 阿里云百炼语音合成供应商配置
 *
 * 接入百炼 Qwen-Audio-TTS 双向流式语音合成服务（NUI SDK `MODE_STREAM_INPUT_TTS`）。
 *
 * 配置项说明：
 * - apiKey：阿里云百炼 API Key（长期 `sk-` 或服务端下发的临时 `st-`）
 * - voiceId：音色参数，例如 `longanhuan_v3.1`；也支持控制台创建的复刻/声音设计音色 ID
 * - apiUrl：百炼 WebSocket 服务地址，为空时使用默认地址
 * - modelId：模型 ID，为空时使用默认模型 `qwen-audio-3.1-tts-flash`
 *
 * @property voiceId 音色 ID；可用系统音色见 `res/xml/bailian_qwen_audio_tts_voices.xml`
 * @property apiUrl 自定义 WebSocket 服务地址（`wss://.../api-ws/v1/inference`），
 *                  支持按业务空间替换主机名（`wss://{WorkspaceId}.cn-beijing.maas.aliyuncs.com/...`）
 * @property modelId 自定义模型 ID；需与音色匹配，默认 `qwen-audio-3.1-tts-flash`
 * @property apiKey 阿里云百炼 API Key，从百炼控制台获取
 */
data class AliyunBailianConfig(
    override val voiceId: String = "",
    override val apiUrl: String = "",
    override val modelId: String = "",
    val apiKey: String = ""
) : BaseProviderConfig(voiceId), ApiUrlConfigurable, ModelIdConfigurable
