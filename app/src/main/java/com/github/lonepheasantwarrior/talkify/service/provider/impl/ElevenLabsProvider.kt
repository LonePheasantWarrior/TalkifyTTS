package com.github.lonepheasantwarrior.talkify.service.provider.impl

import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ElevenLabsConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.service.provider.AudioConfig
import com.github.lonepheasantwarrior.talkify.service.provider.HttpStreamingTtsProvider
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import com.github.lonepheasantwarrior.talkify.service.provider.TtsSynthesisListener
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceCapabilityReason
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceOutputCapability
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSource
import org.json.JSONObject

class ElevenLabsProvider : HttpStreamingTtsProvider() {
    override val chunkMaxLength = 768
    override val defaultAudioConfig = AudioConfig.PCM_16BIT_24K_MONO
    override val configLabels = mapOf(
        "api_key" to R.string.api_key_label,
    )
    override val supportedLanguages = arrayOf("zho", "eng", "jpn", "kor", "fra", "deu", "spa", "por", "rus", "ara", "ita", "hin")

    override fun getProviderId() = ProviderIds.ElevenLabs.providerId
    override fun getProviderName() = ProviderIds.ElevenLabs.provider
    override fun getDefaultModelId() = ProviderIds.ElevenLabs.defaultModelId
    override fun getKnownModelIds(): Set<String> = ElevenLabsConfig.models
    override fun createDefaultConfig() = ElevenLabsConfig()

    // 系统 TTS 始终使用应用内选择。稳定别名既不泄露工作区 ID，也不随选声使系统缓存失效。
    override val voiceIds = listOf("elevenlabs-default")

    override fun isConfigured(config: BaseProviderConfig?) =
        config is ElevenLabsConfig && validateConfig(config) == null

    override fun validateConfig(config: BaseProviderConfig): String? = when {
        config !is ElevenLabsConfig || config.apiKey.isBlank() -> "请先配置 ElevenLabs API Key"
        config.voiceId.isBlank() -> "请先选择 ElevenLabs 音色"
        getEffectiveModelId(config) !in ElevenLabsConfig.models -> "请选择有效的 ElevenLabs 合成模型"
        else -> null
    }

    override fun getVoiceOutputCapability(config: BaseProviderConfig, voiceId: String) =
        if (extractRealVoiceName(voiceId).isNullOrBlank()) {
            VoiceOutputCapability.Unsupported(VoiceCapabilityReason.VOICE_UNSUPPORTED)
        } else VoiceOutputCapability.Known(defaultAudioConfig)

    override fun buildHttpRequest(text: String, config: BaseProviderConfig, params: SynthesisParams): Request {
        config as ElevenLabsConfig
        val voiceId = resolveRequestVoiceId(config.voiceId, params)
        val url = "https://api.elevenlabs.io/v1/text-to-speech".toHttpUrl().newBuilder()
            .addPathSegment(voiceId)
            .addPathSegments("stream/with-timestamps")
            .addQueryParameter("output_format", "pcm_24000")
            .build()
        val body = JSONObject()
            .put("text", text)
            .put("model_id", getEffectiveModelId(config))
            .put("voice_settings", JSONObject().put("speed", (params.speechRate / 100.0).coerceIn(0.7, 1.2)))
        return Request.Builder()
            .url(url)
            .header("xi-api-key", config.apiKey.trim())
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
    }

    override fun mapHttpError(errorBody: String): String {
        val detail = runCatching { JSONObject(errorBody).optJSONObject("detail") }.getOrNull()
        return when (detail?.optString("status")) {
            "invalid_api_key", "missing_permissions" -> "请检查 ElevenLabs API Key 和语音合成权限"
            "quota_exceeded" -> "ElevenLabs 可用额度不足"
            "voice_not_found", "voice_not_allowed" -> "ElevenLabs 音色不可用，请重新选择"
            "too_many_concurrent_requests", "rate_limit_exceeded" -> "ElevenLabs 请求过于频繁，请稍后重试"
            else -> "ElevenLabs 合成失败，请检查密钥、音色和模型权限"
        }
    }

    override suspend fun processStreamResponse(
        response: Response,
        chunkIndex: Int,
        config: BaseProviderConfig,
        params: SynthesisParams,
        listener: TtsSynthesisListener,
    ): Boolean {
        val source = response.body?.source() ?: return false
        return readElevenLabsStream(source, { listener.isStreamSessionActive() }) {
            emitAudio(it, listener)
        }
    }
}

/** 每行一个 JSON 对象；网络分包与 JSON 行、PCM 样本边界均无关。 */
internal suspend fun readElevenLabsStream(
    source: BufferedSource,
    active: () -> Boolean,
    emit: suspend (ByteArray) -> Unit,
): Boolean {
    var bytes = 0L
    while (active()) {
        val line = source.readUtf8Line() ?: break
        if (line.isBlank()) continue
        val pcm = runCatching { readAudioPayload(line) }.getOrNull() ?: return false
        if (pcm.isNotEmpty()) {
            bytes += pcm.size
            emit(pcm)
        }
    }
    return active() && bytes > 0 && bytes % 2 == 0L
}
