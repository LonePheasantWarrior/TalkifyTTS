package com.github.lonepheasantwarrior.talkify.service.provider.impl

import android.util.Base64
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.domain.model.XiaomiConfig
import com.github.lonepheasantwarrior.talkify.service.TtsErrorCode
import com.github.lonepheasantwarrior.talkify.service.provider.AudioConfig
import com.github.lonepheasantwarrior.talkify.service.provider.HttpStreamingTtsProvider
import com.github.lonepheasantwarrior.talkify.service.provider.OpenAIErrorParser
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import com.github.lonepheasantwarrior.talkify.service.provider.TtsSynthesisListener
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceCapabilityReason
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceOutputCapability
import com.github.lonepheasantwarrior.talkify.service.provider.baseLanguageTag
import com.github.lonepheasantwarrior.talkify.service.provider.toMaskedString
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

/**
 * 小米 - MiMo 语音合成供应商实现
 *
 * 继承 [HttpStreamingTtsProvider]，基于 OkHttp 实现 HTTP SSE 流式音频合成。
 * 分块调度、取消、错误分类等通用逻辑由基类提供。
 *
 * 供应商 ID：xiaomi
 * 供应商：小米
 * API 模型：mimo-v2.5-tts (MiMo Speech Synthesis v2.5)
 * API 文档：https://mimo.mi.com/docs/zh-CN/quick-start/usage-guide/audio/speech-synthesis-v2.5
 */
class XiaomiProvider internal constructor(
    callbackDispatcher: CoroutineDispatcher?,
) : HttpStreamingTtsProvider(callbackDispatcher) {

    constructor() : this(null)

    companion object {
        const val DEFAULT_API_URL = "https://api.xiaomimimo.com/v1/chat/completions"
    }

    override val chunkMaxLength: Int = 768

    override val configLabels: Map<String, Int> = mapOf(
        "api_key" to R.string.api_key_label,
        "style_instruction" to R.string.label_style_instruction
    )

    override val supportedLanguages: Array<String> = arrayOf("zho", "eng")

    override val fallbackVoiceId: String = "mimo_default"

    override val voiceIds: List<String> by lazy {
        loadVoiceCatalog(R.xml.xiaomi_mimo_voices_v2p5).ids
    }

    override fun getProviderId(): String = ProviderIds.Xiaomi.providerId

    override fun getProviderName(): String = ProviderIds.Xiaomi.provider

    override fun getDefaultApiUrl(): String = DEFAULT_API_URL

    override fun getDefaultModelId(): String = ProviderIds.Xiaomi.defaultModelId

    override val defaultAudioConfig: AudioConfig get() = AudioConfig.PCM_16BIT_24K_MONO

    /**
     * 预置与自定义音色都经请求 `audio.voice` 生效，输出固定 PCM 16-bit 24 kHz；
     * 非空音色即视为可请求级覆盖。
     */
    override fun getVoiceOutputCapability(
        config: BaseProviderConfig,
        voiceId: String,
    ): VoiceOutputCapability {
        val realVoiceId = extractRealVoiceName(voiceId)?.trim().orEmpty()
        if (realVoiceId.isEmpty()) {
            return VoiceOutputCapability.Unsupported(VoiceCapabilityReason.VOICE_UNSUPPORTED)
        }
        return VoiceOutputCapability.Known(defaultAudioConfig)
    }

    override fun validateConfig(config: BaseProviderConfig): String? {
        if (config !is XiaomiConfig) {
            return TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_PROVIDER_NOT_CONFIGURED)
        }
        if (config.apiKey.isEmpty()) {
            return TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_PROVIDER_NOT_CONFIGURED)
        }
        // N19-f：明文端点在配置校验层显式拦截（平台禁明文，晚拦只会得到"网络不可用"）
        validateCleartextEndpoint(config.apiUrl)?.let { return it }
        return null
    }

    override fun buildHttpRequest(
        text: String,
        config: BaseProviderConfig,
        params: SynthesisParams
    ): Request {
        val mimoConfig = config as XiaomiConfig
        val configuredVoice = if (mimoConfig.voiceId.isNotEmpty()) {
            extractRealVoiceName(mimoConfig.voiceId) ?: mimoConfig.voiceId
        } else {
            voiceIds.firstOrNull() ?: fallbackVoiceId
        }
        val voiceId = resolveRequestVoiceId(configuredVoice, params)

        // 请求级覆盖即明确角色音色，不能被“语言默认音色”再次改写
        val effectiveVoice = if (params.voiceOverride.isNullOrBlank()) {
            resolveXiaomiVoiceForLanguage(voiceId, params.language)
        } else {
            voiceId
        }

        // 构建请求体 - 小米 MiMo v2.5 Speech Synthesis 格式
        // v2.5 API 支持 user role 用于风格指令（自然语言描述朗读风格、语气等）
        val effectiveModel = mimoConfig.modelId.ifBlank { getDefaultModelId() }
        val requestBody = JSONObject().apply {
            put("model", effectiveModel)
            put("messages", JSONArray().apply {
                // user role: 可选的风格指令（v2.5 新特性）
                if (mimoConfig.styleInstruction.isNotBlank()) {
                    put(JSONObject().apply {
                        put("role", "user")
                        put("content", mimoConfig.styleInstruction)
                    })
                }
                // assistant role: 实际合成文本（必需，v2.5 API 当前仅支持一个 assistant 消息）
                put(JSONObject().apply {
                    put("role", "assistant")
                    put("content", text)
                })
            })
            put("audio", JSONObject().apply {
                put("format", "pcm16")
                put("voice", effectiveVoice)
            })
            put("stream", true)
        }

        val mediaType = "application/json; charset=utf-8".toMediaType()
        val body = requestBody.toString().toRequestBody(mediaType)

        val request = Request.Builder()
            .url(mimoConfig.apiUrl.ifBlank { DEFAULT_API_URL })
            .post(body)
            .header("api-key", mimoConfig.apiKey)
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .header("Connection", "keep-alive")
            .build()

        logDebug("HTTP Request URL: ${request.url}")
        logDebug("HTTP Request Headers (masked for log): ${request.headers.toMaskedString()}")

        return request
    }

    /**
     * 处理流式响应（SSE 格式：`data: {...}` 行）
     */
    override suspend fun processStreamResponse(
        response: Response,
        chunkIndex: Int,
        config: BaseProviderConfig,
        params: SynthesisParams,
        listener: TtsSynthesisListener
    ): Boolean {
        val body = response.body
        if (body == null) {
            logError("Response body is null")
            return false
        }

        var hasError = false

        try {
            body.source().use { source ->
                while (!source.exhausted() && listener.isStreamSessionActive()) {
                    val line = source.readUtf8Line() ?: break
                    if (line.isBlank()) continue

                    // SSE 格式: data: {...}
                    if (!line.startsWith("data:")) continue

                    val data = line.removePrefix("data:").trim()
                    if (data.isBlank()) continue

                    // [DONE] 表示流结束
                    if (data == "[DONE]") {
                        logDebug("Stream completed for chunk $chunkIndex")
                        break
                    }

                    try {
                        val json = JSONObject(data)

                        // 检查是否有错误
                        if (json.has("error")) {
                            val errorObj = json.getJSONObject("error")
                            val errMsg = errorObj.optString("message", "Unknown error")
                            logError("API error: $errMsg")
                            hasError = true
                            withContext(callbackDispatcher) {
                                listener.onError(errMsg)
                            }
                            break
                        }

                        // 提取音频数据
                        // SSE 格式中，音频数据在 choices[0].delta.audio.data 或 audio 字段中
                        val audioData = extractAudioFromSSE(json)
                        if (audioData != null && audioData.isNotEmpty()) {
                            emitAudio(audioData, listener)
                            logDebug("Received audio data: ${audioData.size} bytes")
                        }

                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // 帧体可能含用户文本或 Base64 音频：不把原文写进 release 也会输出的 ERROR 日志
                        logError("Failed to parse SSE data (length=${data.length})", e)
                        // 继续处理下一行，不中断
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            logError("Error reading response stream", e)
            hasError = true
            // 上抛交由基类 fetchChunk 统一分类上报：在此吞掉会让整次合成既无
            // 完成也无错误回调，服务层静默挂死至 120s 超时（P1-19）
            throw e
        }

        return !hasError
    }

    /**
     * 从 SSE JSON 数据中提取音频数据
     * 格式参考 Python SDK: delta.audio["data"]
     */
    private fun extractAudioFromSSE(json: JSONObject): ByteArray? {
        return try {
            // 方式1: choices[0].delta.audio.data (base64 encoded) - 与 Python SDK 一致
            if (json.has("choices")) {
                val choices = json.getJSONArray("choices")
                if (choices.length() > 0) {
                    val choice = choices.getJSONObject(0)
                    if (choice.has("delta")) {
                        val delta = choice.getJSONObject("delta")
                        if (delta.has("audio")) {
                            val audioObj = delta.get("audio")
                            if (audioObj is JSONObject) {
                                val audioData = audioObj.optString("data")
                                if (audioData.isNotBlank()) {
                                    return Base64.decode(audioData, Base64.DEFAULT)
                                }
                            }
                        }
                    }
                }
            }

            // 方式2: audio 字段直接包含 base64 数据
            if (json.has("audio")) {
                val audioObj = json.get("audio")
                if (audioObj is String) {
                    return Base64.decode(audioObj, Base64.DEFAULT)
                } else if (audioObj is JSONObject) {
                    val audioData = audioObj.optString("data")
                    if (audioData.isNotBlank()) {
                        return Base64.decode(audioData, Base64.DEFAULT)
                    }
                }
            }

            null
        } catch (e: Exception) {
            logError("Failed to extract audio data", e)
            null
        }
    }

    override fun mapHttpError(errorBody: String): String {
        // 小米的对象型 error 与 OpenAI 兼容：统一经 OpenAI 兼容解析器处理，
        // 与自身 SSE 路径的解析一致，避免把原始 JSON 透传给用户（P2-B7）
        return OpenAIErrorParser.parse(errorBody)
    }

    override fun isConfigured(config: BaseProviderConfig?): Boolean {
        return isConfiguredAs(config) { c: XiaomiConfig -> c.apiKey.isNotBlank() }
    }

    override fun createDefaultConfig(): BaseProviderConfig {
        return XiaomiConfig()
    }

}

/**
 * 根据语言解析小米实际发声的音色（纯函数，便于单测）。
 *
 * `mimo_default` 在非中国集群默认 Mia（台湾腔），故按基础语言显式落位为具体
 * 中文/英文音色；语言标签带地区后缀（`zh-CN`/`en-US`）时只取基础语种判断。
 */
internal fun resolveXiaomiVoiceForLanguage(voiceId: String, language: String?): String {
    if (voiceId.isBlank() || voiceId == "mimo_default") {
        return when (baseLanguageTag(language)) {
            "zh", "zho", "chi", "cmn", "cn" -> "冰糖"
            "en", "eng" -> "Mia"
            else -> "冰糖"
        }
    }
    return voiceId
}
