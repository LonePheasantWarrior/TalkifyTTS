package com.github.lonepheasantwarrior.talkify.service.provider.impl

import android.util.Base64
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.domain.model.VolcengineConfig
import com.github.lonepheasantwarrior.talkify.service.TtsErrorCode
import com.github.lonepheasantwarrior.talkify.service.provider.AudioConfig
import com.github.lonepheasantwarrior.talkify.service.provider.HttpStreamingTtsProvider
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import com.github.lonepheasantwarrior.talkify.service.provider.TtsSynthesisListener
import com.github.lonepheasantwarrior.talkify.service.provider.VolcengineErrorParser
import com.github.lonepheasantwarrior.talkify.service.provider.VolcengineParamMapper
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceCapabilityReason
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceOutputCapability
import com.github.lonepheasantwarrior.talkify.service.provider.toMaskedString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID

/**
 * 火山引擎 - 豆包语音合成 3.0 供应商实现
 *
 * 继承 [HttpStreamingTtsProvider]，基于 OkHttp 调用豆包语音 3.0 HTTP 单向流式接口：
 * `POST /api/v3/text-to-speech/{voice_id}/streaming`。
 * 响应为 JSONL 事件流（`ready` / `audio` / `alignment` / `final` / `error`），
 * 音频事件携带 Base64 编码的 PCM 分片；分块调度、取消、错误分类等通用逻辑由基类提供。
 *
 * 请求要点：
 * - 认证：`X-Api-Key` 请求头；`X-Request-Id` 随机 UUID 便于排查
 * - 模型：请求体 `model_id`，默认 [DEFAULT_MODEL_ID]
 * - 输出：PCM 16-bit 24 kHz 单声道（[AudioConfig.PCM_16BIT_24K_MONO]），与系统 TTS 管道零转换对接
 * - 表达：`voice_settings` 的 speed / volume / pitch / instructions（风格指令）
 * - 阅读场景关闭 Markdown 解析与行内语音标签，按原文逐字朗读
 *
 * 供应商 ID：volcengine
 * 供应商：火山引擎
 * API 模型：doubao-seed-tts-3.0
 * API 文档：https://docs.volcengine.com/docs/zh/doubao-voice/seed-tts-3-0-http-streaming
 */
class VolcengineProvider internal constructor(
    callbackDispatcher: CoroutineDispatcher,
) : HttpStreamingTtsProvider(callbackDispatcher) {

    constructor() : this(Dispatchers.Main)

    companion object {
        const val DEFAULT_API_URL = VolcengineRequestBuilder.DEFAULT_API_URL
        val DEFAULT_MODEL_ID: String = VolcengineRequestBuilder.DEFAULT_MODEL_ID
        const val FALLBACK_VOICE_ID = "multi_female_tuanzi_v3_uranus_bigtts"
    }

    /** 豆包语音 3.0 HTTP 单向流式接口单次请求最大可合成 10000 字符（官方文档限制） */
    override val chunkMaxLength: Int = 10_000

    override val configLabels: Map<String, Int> = mapOf(
        "api_key" to R.string.api_key_label,
        "style_instruction" to R.string.label_style_instruction
    )

    override val supportedLanguages: Array<String> = arrayOf("zho", "eng")

    override val fallbackVoiceId: String = FALLBACK_VOICE_ID

    override val voiceIds: List<String> by lazy {
        loadVoiceIdsFromXml(R.xml.volcengine_seed_tts3_voices)
    }

    override fun getProviderId(): String = ProviderIds.Volcengine.providerId

    override fun getProviderName(): String = ProviderIds.Volcengine.provider

    override fun getDefaultApiUrl(): String = DEFAULT_API_URL

    override fun getDefaultModelId(): String = ProviderIds.Volcengine.defaultModelId

    override val defaultAudioConfig: AudioConfig get() = AudioConfig.PCM_16BIT_24K_MONO

    override fun getVoiceOutputCapability(
        config: BaseProviderConfig,
        voiceId: String,
    ): VoiceOutputCapability {
        val realVoiceId = extractRealVoiceName(voiceId)?.trim().orEmpty()
        if (realVoiceId.isEmpty()) {
            return VoiceOutputCapability.Unsupported(VoiceCapabilityReason.VOICE_UNSUPPORTED)
        }
        // 3.0 输出固定为 PCM 16-bit 24 kHz；自定义/复刻音色同样支持请求级覆盖
        return VoiceOutputCapability.Known(defaultAudioConfig)
    }

    override fun getEffectiveModelId(config: BaseProviderConfig): String {
        val configured = (config as? VolcengineConfig)?.modelId.orEmpty()
        return resolveModelId(configured)
    }

    override fun validateConfig(config: BaseProviderConfig): String? {
        if (config !is VolcengineConfig) {
            return TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_PROVIDER_NOT_CONFIGURED)
        }
        if (config.apiKey.isBlank()) {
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
        val volcConfig = config as VolcengineConfig
        val voiceId = resolveVoiceId(volcConfig, params)
        val effectiveModel = resolveModelId(volcConfig.modelId)
        val endpoint = VolcengineRequestBuilder.buildEndpoint(volcConfig.apiUrl, voiceId)
        val requestBody = VolcengineRequestBuilder.buildBody(
            text = text,
            modelId = effectiveModel,
            languageCode = VolcengineRequestBuilder.languageCode(params.language),
            audioConfig = defaultAudioConfig,
            params = params,
            styleInstruction = volcConfig.styleInstruction
        )

        val mediaType = "application/json; charset=utf-8".toMediaType()
        val body = requestBody.toString().toRequestBody(mediaType)

        val request = Request.Builder()
            .url(endpoint)
            .post(body)
            .header("X-Api-Key", volcConfig.apiKey)
            .header("Content-Type", "application/json")
            .header("X-Request-Id", UUID.randomUUID().toString())
            .build()

        logDebug("HTTP Request URL: ${request.url}")
        logDebug("HTTP Request Headers (masked for log): ${request.headers.toMaskedString()}")

        return request
    }

    /**
     * 处理流式响应（JSONL：每行一个带顶层 `event` 字段的 JSON 对象）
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
        var sawFinal = false

        try {
            body.source().use { source ->
                while (!source.exhausted() && !isCancelled) {
                    val line = source.readUtf8Line() ?: break
                    if (line.isBlank()) continue

                    when (val event = VolcengineStreamParser.parse(line)) {
                        // 原文可能包含用户文本/服务端回显：release 也会输出 ERROR 日志，只记录长度
                        null -> logError("Failed to parse JSON line (length=${line.length})")

                        is VolcengineStreamParser.Event.Ready -> {
                            logDebug("Stream ready: session_id=${event.sessionId}")
                        }

                        is VolcengineStreamParser.Event.Audio -> {
                            if (event.base64.isBlank()) continue
                            try {
                                val audioData = Base64.decode(event.base64, Base64.DEFAULT)
                                if (audioData.isNotEmpty()) {
                                    emitAudio(audioData, listener)
                                    logDebug("Received audio data: ${audioData.size} bytes")
                                }
                            } catch (e: IllegalArgumentException) {
                                logError("Failed to decode audio base64", e)
                            }
                        }

                        VolcengineStreamParser.Event.Alignment -> {
                            logDebug("Alignment event ignored (subtitle disabled)")
                        }

                        is VolcengineStreamParser.Event.Final -> {
                            logDebug("Chunk $chunkIndex synthesis finished: reason=${event.reason}")
                            sawFinal = true
                            break
                        }

                        is VolcengineStreamParser.Event.Error -> {
                            logError("API error: code=${event.code}, type=${event.type}, message=${event.message}")
                            hasError = true
                            withContext(callbackDispatcher) {
                                listener.onError(event.message)
                            }
                            break
                        }

                        is VolcengineStreamParser.Event.Ignored -> {
                            logDebug("Ignored stream event: ${event.event}")
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logError("Error reading response stream", e)
            hasError = true
            // 上抛交由基类 fetchChunk 统一分类上报：在此吞掉会让整次合成既无
            // 完成也无错误回调，服务层静默挂死至 120s 超时（P1-19）
            throw e
        }

        if (!hasError && !sawFinal) {
            // 规范要求以 final 事件收尾；流提前断开视为失败，避免交付残缺音频却静默成功
            logError("Chunk $chunkIndex stream ended without final event")
            hasError = true
        }

        return !hasError
    }

    override fun mapHttpError(errorBody: String): String {
        return VolcengineErrorParser.parse(errorBody)
    }

    override fun isConfigured(config: BaseProviderConfig?): Boolean {
        return isConfiguredAs(config) { c: VolcengineConfig -> c.apiKey.isNotBlank() }
    }

    override fun createDefaultConfig(): BaseProviderConfig {
        return VolcengineConfig()
    }

    /** 解析生效音色：请求级覆盖优先；配置为空时回落 3.0 预置首个音色 */
    private fun resolveVoiceId(config: VolcengineConfig, params: SynthesisParams): String {
        val configured = config.voiceId.trim()
            .takeIf { it.isNotEmpty() }
            ?.let { extractRealVoiceName(it) ?: it }
            ?: voiceIds.firstOrNull()
            ?: fallbackVoiceId
        return resolveRequestVoiceId(configured, params)
    }

    /** 解析生效模型：配置为空时回落 3.0 默认模型 */
    private fun resolveModelId(configured: String): String {
        return configured.trim().ifEmpty { getDefaultModelId() }
    }
}

/**
 * 火山引擎 3.0 HTTP 流式请求构建（纯函数，便于单元测试）
 */
internal object VolcengineRequestBuilder {

    const val DEFAULT_API_URL = "https://voice.cn-beijing.volces.com/api/v3/text-to-speech/{voice_id}/streaming"

    /** 默认模型：豆包语音 3.0（与 ProviderIds 单一来源对齐） */
    val DEFAULT_MODEL_ID: String = ProviderIds.Volcengine.defaultModelId

    private const val VOICE_ID_PLACEHOLDER = "{voice_id}"

    /** 官方完整端点形态 `.../text-to-speech/{voice_id}/streaming`：替换其中已有的 voice 段 */
    private val OFFICIAL_STREAMING_ENDPOINT =
        Regex("(?i)(/text-to-speech/)([^/]+)(/streaming(?:\\?.*)?)$")

    /**
     * 构建请求端点。
     *
     * 自定义地址支持三种写法：
     * - 含 `{voice_id}` 占位符：按路径段编码替换（默认模板即此形式）
     * - 已以 `/streaming` 结尾：视为完整端点；若为官方
     *   `/text-to-speech/{已配置音色}/streaming` 形态，则原位替换 voice 段，
     *   保证配置音色与沉浸式请求级音色覆盖生效
     * - 其他基础地址：追加 `/{voice_id}/streaming`
     */
    fun buildEndpoint(apiUrl: String, voiceId: String): String {
        val template = apiUrl.trim().ifEmpty { DEFAULT_API_URL }
        val encodedVoiceId = URLEncoder.encode(voiceId, StandardCharsets.UTF_8.name()).replace("+", "%20")
        return when {
            template.contains(VOICE_ID_PLACEHOLDER) -> template.replace(VOICE_ID_PLACEHOLDER, encodedVoiceId)
            template.endsWith("/streaming") -> OFFICIAL_STREAMING_ENDPOINT.replace(template) { match ->
                "${match.groupValues[1]}$encodedVoiceId${match.groupValues[3]}"
            }
            else -> "${template.trimEnd('/')}/$encodedVoiceId/streaming"
        }
    }

    /** 映射 Android/系统语言标记到 3.0 `language_code`；不支持的语言返回 null（由服务端自动识别） */
    fun languageCode(language: String?): String? {
        val base = language?.trim()?.lowercase(Locale.US)
            ?.substringBefore('-')
            ?.substringBefore('_')
            ?: return null
        return when (base) {
            "zh", "zho", "chi", "cmn" -> "zh"
            "yue" -> "yue"
            "en", "eng" -> "en"
            else -> null
        }
    }

    fun buildBody(
        text: String,
        modelId: String,
        languageCode: String?,
        audioConfig: AudioConfig,
        params: SynthesisParams,
        styleInstruction: String,
    ): JSONObject = JSONObject().apply {
        put("text", text)
        put("model_id", modelId)
        if (languageCode != null) {
            put("language_code", languageCode)
        }
        put("output_format", JSONObject().apply {
            put("format", "pcm")
            put("sample_rate", audioConfig.sampleRate)
        })
        put("voice_settings", JSONObject().apply {
            put("speed", VolcengineParamMapper.convertSpeed(params.speechRate))
            put("volume", VolcengineParamMapper.convertVolume(params.volume))
            put("pitch", VolcengineParamMapper.convertPitch(params.pitch))
            val instruction = styleInstruction.trim()
            if (instruction.isNotEmpty()) {
                put("instructions", JSONArray().put(instruction))
            }
        })
        // 阅读场景按原文朗读：关闭 Markdown 解析与行内语音标签，避免正文被当作标记处理
        put("enable_markdown_filter", false)
        put("enable_inline_tag", false)
    }
}

/**
 * 火山引擎 3.0 JSONL 响应事件解析（纯函数）
 */
internal object VolcengineStreamParser {

    sealed interface Event {
        data class Ready(val sessionId: String) : Event
        data class Audio(val base64: String) : Event
        data object Alignment : Event
        data class Final(val reason: String) : Event
        data class Error(val code: String, val type: String, val message: String) : Event
        data class Ignored(val event: String) : Event
    }

    /** 解析单行 JSONL；非法 JSON 返回 null */
    fun parse(line: String): Event? {
        val json = try {
            JSONObject(line)
        } catch (_: Exception) {
            return null
        }
        return when (json.optString("event")) {
            "ready" -> Event.Ready(json.optString("session_id"))
            "audio" -> Event.Audio(json.optString("audio"))
            "alignment" -> Event.Alignment
            "final" -> Event.Final(json.optString("reason"))
            "error" -> {
                val errorObject = json.optJSONObject("error")
                Event.Error(
                    code = errorObject?.optString("code").orEmpty(),
                    type = errorObject?.optString("type").orEmpty(),
                    message = VolcengineErrorParser.parse(line)
                )
            }
            else -> Event.Ignored(json.optString("event"))
        }
    }
}
