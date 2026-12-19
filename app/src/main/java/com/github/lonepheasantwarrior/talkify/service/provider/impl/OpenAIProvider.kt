package com.github.lonepheasantwarrior.talkify.service.provider.impl

import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.domain.model.OpenAIConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.domain.model.ProxySettings
import com.github.lonepheasantwarrior.talkify.service.TtsErrorCode
import com.github.lonepheasantwarrior.talkify.service.provider.AudioConfig
import com.github.lonepheasantwarrior.talkify.service.provider.OpenAIErrorParser
import com.github.lonepheasantwarrior.talkify.service.provider.OpenAIParamMapper
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceCapabilityReason
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceOutputCapability
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * OpenAI 语音合成供应商实现
 *
 * 继承 [RawPcmHttpTtsProvider]，基于 OkHttp 调用 OpenAI
 * `POST /v1/audio/speech` 接口。分块调度、取消、错误分类等通用逻辑由基类提供。
 *
 * 音频输出：显式指定 `response_format = pcm`（headerless raw PCM 16bit
 * 小端 24kHz 单声道，与 [AudioConfig.PCM_16BIT_24K_MONO] 一致），响应体为纯音频
 * 字节流（chunk transfer encoding），无需解码即可对接系统 TTS 管道，
 * 也是 OpenAI 文档推荐的首包延迟最优格式。
 *
 * 风格控制：gpt-4o-mini-tts 不支持数值化 speed 参数，语体/情感/语速等
 * 持续风格经 `instructions` 自然语言描述（对应配置项"风格指令"）；
 * 系统语速明显偏离默认时自动附加语速提示短语
 * （见 [OpenAIParamMapper.speechRateStyleHint]）。
 *
 * 兼容性：大量第三方转接平台遵循 OpenAI TTS 规范，支持
 * - 自定义 API 地址（完整端点），留空自动回退官方默认端点
 * - 自定义模型 ID，留空自动回退 gpt-4o-mini-tts
 * - HTTP / SOCKS 代理（以代理协议为开关："无"= 直连；选中协议时主机与端口必填）
 *
 * 供应商 ID：openAI
 * 供应商：OpenAI
 * API 模型：gpt-4o-mini-tts
 */
class OpenAIProvider : RawPcmHttpTtsProvider() {

    companion object {
        const val DEFAULT_API_URL = "https://api.openai.com/v1/audio/speech"

        /** 音色 ID 列表为空时的兜底音色（官方文档默认音色，全模型可用） */
        const val FALLBACK_VOICE_ID = "alloy"
    }

    /**
     * 单块文本最大字符数。
     * 官方 input 上限为 4096 字符，取较小分块以获得更细的流水线
     * 并行度与取消粒度，同时留足第三方平台的限额余量
     */
    override val chunkMaxLength: Int = 1000

    override val configLabels: Map<String, Int> = mapOf(
        "api_key" to R.string.api_key_label,
        "style_instruction" to R.string.label_style_instruction,
        "custom_voice_id" to R.string.custom_voice_id_label,
        "proxy_protocol" to R.string.label_proxy_protocol,
        "proxy_host" to R.string.label_proxy_host,
        "proxy_port" to R.string.label_proxy_port
    )

    // OpenAI TTS 语言支持跟随 Whisper 模型，此处声明常用的朗读语言（N11：原伴生静态入口无外部引用）
    override val supportedLanguages: Array<String> = arrayOf(
        "zho", "yue", "eng", "jpn", "kor", "fra", "deu", "spa",
        "por", "ita", "rus", "ara", "hin", "tha", "vie"
    )

    override val fallbackVoiceId: String = FALLBACK_VOICE_ID

    override val voiceIds: List<String> by lazy {
        loadVoiceCatalog(R.xml.openai_tts_voices).ids
    }

    override fun getProviderId(): String = ProviderIds.OpenAI.providerId

    override fun getProviderName(): String = ProviderIds.OpenAI.displayName

    override fun getDefaultApiUrl(): String = DEFAULT_API_URL

    override fun getDefaultModelId(): String = ProviderIds.OpenAI.defaultModelId

    override fun getEffectiveVoiceId(
        config: BaseProviderConfig,
        voiceOverride: String?,
    ): String {
        if (!voiceOverride.isNullOrBlank()) return voiceOverride
        val openaiConfig = config as? OpenAIConfig ?: return config.voiceId
        return openaiConfig.customVoiceId.trim().takeIf { it.isNotBlank() } ?: config.voiceId
    }

    /**
     * OpenAI 兼容平台的自定义声音 ID 无需预置白名单即可请求；只要请求级覆盖
     * 非空就视为可覆盖。输出格式由 `response_format=pcm` 固定。
     */
    override fun getVoiceOutputCapability(
        config: BaseProviderConfig,
        voiceId: String,
    ): VoiceOutputCapability {
        if (voiceId.isBlank()) {
            return VoiceOutputCapability.Unsupported(VoiceCapabilityReason.VOICE_UNSUPPORTED)
        }
        return VoiceOutputCapability.Known(defaultAudioConfig)
    }

    override val defaultAudioConfig: AudioConfig get() = AudioConfig.PCM_16BIT_24K_MONO

    override fun validateConfig(config: BaseProviderConfig): String? {
        if (config !is OpenAIConfig) {
            return TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_PROVIDER_NOT_CONFIGURED)
        }
        if (config.apiKey.isBlank()) {
            return TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_PROVIDER_NOT_CONFIGURED)
        }
        // N19-f：明文端点在配置校验层显式拦截（平台禁明文，晚拦只会得到"网络不可用"）
        validateHttpsEndpoint(config.apiUrl)?.let { return it }
        return ProxySettings.validationError(config)
    }

    override fun buildHttpRequest(
        text: String,
        config: BaseProviderConfig,
        params: SynthesisParams
    ): Request {
        val openaiConfig = config as OpenAIConfig
        val selectedVoice = if (openaiConfig.voiceId.isNotEmpty()) {
            extractRealVoiceName(openaiConfig.voiceId) ?: openaiConfig.voiceId
        } else {
            ""
        }
        // 沉浸式朗读请求级覆盖必须优先于 customVoiceId（普通单音色仍维持原优先级）
        val voiceId = params.voiceOverride
            ?.takeIf { it.isNotBlank() }
            ?.let { extractRealVoiceName(it) ?: it }
            ?: OpenAIVoiceResolver.resolve(
                customVoiceId = openaiConfig.customVoiceId,
                selectedVoiceId = selectedVoice,
                presetVoiceIds = voiceIds,
                fallbackVoiceId = fallbackVoiceId
            )

        val effectiveApiUrl = openaiConfig.apiUrl.ifBlank { DEFAULT_API_URL }
        val effectiveModel = openaiConfig.modelId.ifBlank { getDefaultModelId() }
        val instructions = buildInstructions(openaiConfig.styleInstruction, params.speechRate)

        val requestBody = OpenAIRequestBuilder.build(effectiveModel, text, voiceId, instructions)

        val body = requestBody.toString().toRequestBody("application/json; charset=utf-8".toMediaType())

        return Request.Builder()
            .url(effectiveApiUrl)
            .post(body)
            .header("Authorization", "Bearer ${openaiConfig.apiKey}")
            .header("Content-Type", "application/json")
            .build()
    }

    override fun mapHttpError(errorBody: String): String {
        return OpenAIErrorParser.parse(errorBody)
    }

    override fun isConfigured(config: BaseProviderConfig?): Boolean {
        return isConfiguredAs(config) { c: OpenAIConfig -> c.apiKey.isNotBlank() }
    }

    override fun createDefaultConfig(): BaseProviderConfig {
        return OpenAIConfig()
    }

    /**
     * 组装 instructions：用户风格指令 + 系统语速提示。
     * 两者皆缺省时返回 null（不携带 instructions，由模型按默认风格朗读）。
     */
    private fun buildInstructions(styleInstruction: String, speechRate: Float): String? {
        val userStyle = styleInstruction.trim()
        val rateHint = OpenAIParamMapper.speechRateStyleHint(speechRate)
        return listOfNotNull(userStyle.ifBlank { null }, rateHint)
            .joinToString(", ")
            .ifBlank { null }
    }
}

/**
 * OpenAI /v1/audio/speech 请求体构建（纯函数，便于单元测试）
 */
internal object OpenAIRequestBuilder {

    /** 指定响应格式为 headerless raw PCM（24kHz 16bit 小端，无文件头） */
    const val RESPONSE_FORMAT_PCM = "pcm"

    /**
     * 构建语音合成请求体。
     *
     * @param model 模型 ID（如 gpt-4o-mini-tts）
     * @param input 待合成文本
     * @param voice 音色 ID（如 alloy）
     * @param instructions 可选风格指令，null/空白时不携带该字段
     */
    fun build(model: String, input: String, voice: String, instructions: String? = null): JSONObject {
        return JSONObject().apply {
            put("model", model)
            put("input", input)
            put("voice", voice)
            put("response_format", RESPONSE_FORMAT_PCM)
            if (!instructions.isNullOrBlank()) {
                put("instructions", instructions)
            }
        }
    }
}

/**
 * OpenAI 生效音色解析（纯函数，便于单元测试）
 *
 * 优先级：自定义声音 ID > 用户选择的音色 > 预置音色列表首个 > 兜底音色。
 * 自定义声音 ID 面向遵循 OpenAI 规范但音色标识自定的第三方转接平台，
 * 不受预置音色列表约束；两侧互斥生效，配置界面据此联动展示
 */
internal object OpenAIVoiceResolver {

    fun resolve(
        customVoiceId: String,
        selectedVoiceId: String,
        presetVoiceIds: List<String>,
        fallbackVoiceId: String
    ): String {
        val custom = customVoiceId.trim()
        if (custom.isNotBlank()) return custom
        if (selectedVoiceId.isNotBlank()) return selectedVoiceId
        return presetVoiceIds.firstOrNull() ?: fallbackVoiceId
    }
}
