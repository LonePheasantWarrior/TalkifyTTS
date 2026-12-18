package com.github.lonepheasantwarrior.talkify.service.provider.impl

import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.domain.model.FishAudioConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.service.provider.AudioConfig
import com.github.lonepheasantwarrior.talkify.service.provider.HttpStreamingTtsProvider
import com.github.lonepheasantwarrior.talkify.service.provider.ProxySettings
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import com.github.lonepheasantwarrior.talkify.service.provider.TtsSynthesisListener
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceCapabilityReason
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceOutputCapability
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import kotlin.math.log10

class FishAudioProvider : HttpStreamingTtsProvider() {
    override val chunkMaxLength = 768
    override val defaultAudioConfig = AudioConfig.PCM_16BIT_24K_MONO
    override val configLabels = mapOf(
        "api_key" to R.string.api_key_label,
        "proxy_protocol" to R.string.label_proxy_protocol,
        "proxy_host" to R.string.label_proxy_host,
        "proxy_port" to R.string.label_proxy_port,
    )
    override val supportedLanguages = arrayOf("zho", "eng", "jpn", "kor", "fra", "deu", "spa", "por", "rus", "ara", "ita")

    override fun getProviderId() = ProviderIds.FishAudio.providerId
    override fun getProviderName() = ProviderIds.FishAudio.provider
    override fun getDefaultModelId() = ProviderIds.FishAudio.defaultModelId
    override fun getKnownModelIds(): Set<String> = FishAudioConfig.models
    override fun createDefaultConfig() = FishAudioConfig()

    // 系统 TTS 始终使用应用内选择。稳定别名既不泄露工作区 ID，也不随选声使系统缓存失效。
    override val voiceIds = listOf("fish-default")

    override fun isConfigured(config: BaseProviderConfig?) =
        config is FishAudioConfig && validateConfig(config) == null

    override fun validateConfig(config: BaseProviderConfig): String? = when {
        config !is FishAudioConfig || config.apiKey.isBlank() -> "请先配置 Fish Audio API Key"
        config.voiceId.isBlank() -> "请先选择 Fish Audio 音色"
        getEffectiveModelId(config) !in FishAudioConfig.models -> "请选择有效的 Fish Audio 合成模型"
        else -> ProxySettings.validationError(config)
    }

    override fun getVoiceOutputCapability(config: BaseProviderConfig, voiceId: String) =
        if (extractRealVoiceName(voiceId).isNullOrBlank()) {
            VoiceOutputCapability.Unsupported(VoiceCapabilityReason.VOICE_UNSUPPORTED)
        } else VoiceOutputCapability.Known(defaultAudioConfig)

    override fun buildHttpRequest(text: String, config: BaseProviderConfig, params: SynthesisParams): Request {
        config as FishAudioConfig
        // 官方 prosody.volume 单位为 dB，SDK 约束范围 -20..20；Android 音量 1.0 为 0 dB，
        // 只做衰减不主动放大，并夹在文档下限 -20 dB（更低值可能被服务端以 400 拒绝）。
        val volumeDb = (20 * log10(params.volume.toDouble().coerceIn(MIN_VOLUME_DB_RATIO, 1.0)))
            .coerceIn(MIN_VOLUME_DB, 0.0)
        val body = JSONObject()
            .put("text", text)
            .put("reference_id", resolveRequestVoiceId(config.voiceId, params))
            .put("format", "pcm")
            .put("sample_rate", defaultAudioConfig.sampleRate)
            .put("latency", "balanced")
            .put("prosody", JSONObject()
                .put("speed", (params.speechRate / 100.0).coerceIn(0.5, 2.0))
                .put("volume", volumeDb)
            )
        return Request.Builder()
            .url("https://api.fish.audio/v1/tts")
            .header("Authorization", "Bearer ${config.apiKey.trim()}")
            .header("model", getEffectiveModelId(config))
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
    }

    override fun mapHttpError(errorBody: String): String {
        val error = runCatching { JSONObject(errorBody) }.getOrNull()
        return when (error?.optInt("status")) {
            401, 403 -> "Fish Audio 认证失败，请检查 API Key 和模型权限"
            402 -> "Fish Audio 余额不足或当前模型额度已用尽，请改用免费模型或检查账户余额"
            429 -> "Fish Audio 请求过于频繁，请稍后重试"
            503 -> "Fish Audio 服务繁忙，请稍后重试"
            else -> if (error?.optString("message") == "Reference not found") {
                "Fish Audio 音色不可用，请重新选择"
            } else "Fish Audio 合成失败，请检查音色与模型配置"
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
        return readPcmStream(
            source = source,
            frameSizeBytes = defaultAudioConfig.frameSizeBytes,
            active = { listener.isStreamSessionActive() },
            emit = { emitAudio(it, listener) },
        )
    }

    private companion object {
        const val MIN_VOLUME_DB = -20.0
        const val MIN_VOLUME_DB_RATIO = 0.1
    }
}

