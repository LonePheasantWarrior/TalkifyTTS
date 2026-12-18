package com.github.lonepheasantwarrior.talkify.service.provider.impl

import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.service.provider.AliyunParamMapper
import com.github.lonepheasantwarrior.talkify.service.provider.AudioConfig
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/**
 * 百炼 Qwen-Audio-TTS 流式合成协议报文构建（纯映射，无网络与线程副作用）。
 *
 * 对应 NUI SDK `MODE_STREAM_INPUT_TTS` 的 `ticket`（鉴权与连接）与 `parameters`（合成参数）：
 * - ticket：`url`（WebSocket 服务地址）、`apikey`、`device_id`、`service_protocol=1`
 *   （显式指定百炼协议，保证自定义代理 URL 也能按百炼协议处理）；
 * - parameters：固定请求 `format=pcm`、`sample_rate`（24 kHz），并按模型/音色/语速/音调/
 *   音量/语言提示组装字段；不传 SSML、时间戳、热修复、AIGC 标识等与朗读链路无关的能力。
 */
internal object AliyunBailianRequestBuilder {

    /** 百炼 WebSocket 流式合成默认服务地址 */
    const val DEFAULT_API_URL = "wss://dashscope.aliyuncs.com/api-ws/v1/inference"

    /** 默认模型：Qwen-Audio-TTS 3.1 Flash（与 ProviderIds 单一来源对齐） */
    val DEFAULT_MODEL_ID: String = ProviderIds.AliyunBailian.defaultModelId

    /** 默认音色：龙安欢_v3.1（多语种/方言旗舰音色，文档示例音色） */
    const val DEFAULT_VOICE_ID = "longanhuan_v3.1"

    /** 固定输出格式：headerless raw PCM，与系统 TTS 管道零转换对接 */
    const val OUTPUT_FORMAT = "pcm"

    fun resolveApiUrl(configured: String): String =
        configured.trim().ifEmpty { DEFAULT_API_URL }

    fun resolveModelId(configured: String): String =
        configured.trim().ifEmpty { DEFAULT_MODEL_ID }

    /**
     * 解析本次请求实际使用的音色 ID：
     * 请求级覆盖（沉浸式朗读逐段音色）优先于持久配置；去除 Android Voice 展示后缀；
     * 仍为空时回落 [fallbackVoiceId]（XML 首位/默认音色）。
     */
    fun resolveVoiceId(
        configuredVoiceId: String,
        params: SynthesisParams,
        fallbackVoiceId: String,
    ): String {
        val override = params.voiceOverride?.takeIf { it.isNotBlank() }
        val candidate = override ?: configuredVoiceId
        val realId = candidate.substringBefore("::").trim()
        if (realId.isNotEmpty()) return realId
        return fallbackVoiceId.trim().ifEmpty { DEFAULT_VOICE_ID }
    }

    /** 校验 WebSocket 端点：必须为带主机名的 wss:// 地址（禁止明文与非法地址） */
    fun isValidEndpoint(apiUrl: String): Boolean {
        val trimmed = apiUrl.trim()
        if (!trimmed.startsWith("wss://", ignoreCase = true)) return false
        return try {
            val uri = URI(trimmed)
            uri.scheme.equals("wss", ignoreCase = true) && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    fun buildTicket(apiKey: String, apiUrl: String, deviceId: String): JSONObject =
        JSONObject().apply {
            put("url", resolveApiUrl(apiUrl))
            put("apikey", apiKey.trim())
            put("device_id", deviceId.trim().ifEmpty { "talkify_android" })
            put("service_protocol", 1)
        }

    fun buildParameters(
        modelId: String,
        voiceId: String,
        params: SynthesisParams,
        audioConfig: AudioConfig,
    ): JSONObject = JSONObject().apply {
        put("model", resolveModelId(modelId))
        put("voice", voiceId.ifBlank { DEFAULT_VOICE_ID })
        put("format", OUTPUT_FORMAT)
        put("sample_rate", audioConfig.sampleRate)
        put("volume", AliyunParamMapper.convertVolume(params.volume))
        put("rate", AliyunParamMapper.convertRate(params.speechRate))
        put("pitch", AliyunParamMapper.convertPitch(params.pitch))
        AliyunParamMapper.languageHint(params.language)?.let { hint ->
            put("language_hints", JSONArray().put(hint))
        }
    }
}
