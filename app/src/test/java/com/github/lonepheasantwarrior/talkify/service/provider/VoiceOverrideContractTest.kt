package com.github.lonepheasantwarrior.talkify.service.provider

import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ElevenLabsConfig
import com.github.lonepheasantwarrior.talkify.domain.model.FishAudioConfig
import com.github.lonepheasantwarrior.talkify.domain.model.GoogleConfig
import com.github.lonepheasantwarrior.talkify.domain.model.MiniMaxConfig
import com.github.lonepheasantwarrior.talkify.domain.model.OpenAIConfig
import com.github.lonepheasantwarrior.talkify.domain.model.VolcengineConfig
import com.github.lonepheasantwarrior.talkify.domain.model.XiaomiConfig
import com.github.lonepheasantwarrior.talkify.service.provider.impl.ElevenLabsProvider
import com.github.lonepheasantwarrior.talkify.service.provider.impl.FishAudioProvider
import com.github.lonepheasantwarrior.talkify.service.provider.impl.GoogleProvider
import com.github.lonepheasantwarrior.talkify.service.provider.impl.MiniMaxProvider
import com.github.lonepheasantwarrior.talkify.service.provider.impl.OpenAIProvider
import com.github.lonepheasantwarrior.talkify.service.provider.impl.VolcengineProvider
import com.github.lonepheasantwarrior.talkify.service.provider.impl.XiaomiProvider
import okhttp3.Request
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 请求级音色覆盖的供应商契约测试：真实调用各供应商的请求构建点，
 * 解析实际请求体，而不是只测公共参数。
 */
class VoiceOverrideContractTest {

    private fun buildRequest(
        provider: Any,
        text: String,
        config: BaseProviderConfig,
        params: SynthesisParams,
    ): Request {
        val method = provider.javaClass.getDeclaredMethod(
            "buildHttpRequest",
            String::class.java,
            BaseProviderConfig::class.java,
            SynthesisParams::class.java,
        )
        method.isAccessible = true
        return method.invoke(provider, text, config, params) as Request
    }

    private fun bodyJson(request: Request): JSONObject {
        val buffer = Buffer()
        request.body?.writeTo(buffer)
        return JSONObject(buffer.readUtf8())
    }

    @Test
    fun `elevenlabs routes the segment voice in the path and keeps credentials out of URL and body`() {
        val provider = TtsProviderFactory.createProvider("elevenLabs") as ElevenLabsProvider
        val config = ElevenLabsConfig(" token ", "narrator", "eleven_flash_v2_5")
        val request = buildRequest(provider, "你好", config, SynthesisParams(
            speechRate = 180f, voiceOverride = "AbCd123::zho",
        ))
        assertEquals("https://api.elevenlabs.io/v1/text-to-speech/AbCd123/stream?output_format=pcm_24000",
            request.url.toString())
        assertEquals("token", request.header("xi-api-key"))
        val body = bodyJson(request)
        assertEquals("eleven_flash_v2_5", body.getString("model_id"))
        assertEquals("你好", body.getString("text"))
        assertEquals(1.2, body.getJSONObject("voice_settings").getDouble("speed"), 0.0)
        assertTrue(!body.has("language_code") && !body.toString().contains("token"))
        val normal = buildRequest(provider, "Hi", config.copy(modelId = ""), SynthesisParams(speechRate = 30f))
        assertEquals("narrator", normal.url.pathSegments[2])
        assertEquals("eleven_v4_turbo", bodyJson(normal).getString("model_id"))
        assertEquals(0.7, bodyJson(normal).getJSONObject("voice_settings").getDouble("speed"), 0.0)
        assertTrue(config.hasPrivateVoiceIds)
        assertTrue(!provider.discoveryFor(config).isVoiceIdCorrect("narrator::zho"))
        assertTrue(!provider.isConfigured(config.copy(voiceId = "")))
        assertTrue(provider.isConfigured(config))
    }

    @Test
    fun customEndpointsAndModelsPreserveGatewayPathsAndVoiceRouting() {
        val base = "https://gateway.example:8443/tts/proxy/"
        val fish = FishAudioProvider()
        val fishConfig = FishAudioConfig("key", "voice", "future-fish", apiUrl = base)
        assertTrue(fish.isConfigured(fishConfig))
        assertTrue(!fish.isConfigured(fishConfig.copy(modelId = "bad\nheader")))
        val fishRequest = buildRequest(fish, "Hi", fishConfig, SynthesisParams())
        assertEquals(base + "v1/tts", fishRequest.url.toString())
        assertEquals("future-fish", fishRequest.header("model"))

        val eleven = ElevenLabsProvider()
        val config = ElevenLabsConfig("key", "voice", "future-eleven", apiUrl = base.trimEnd('/'))
        assertTrue(eleven.isConfigured(config))
        assertTrue(!eleven.isConfigured(config.copy(apiUrl = "invalid")))
        val request = buildRequest(eleven, "Hi", config, SynthesisParams())
        assertEquals(base + "v1/text-to-speech/voice/stream?output_format=pcm_24000", request.url.toString())
        assertEquals("future-eleven", bodyJson(request).getString("model_id"))
    }

    @Test
    fun `fish uses engine header and per-segment reference without modifying config`() {        val provider = FishAudioProvider()
        val config = FishAudioConfig(apiKey = "token", voiceId = "narrator", modelId = "s3-pro-free")
        val request = buildRequest(provider, "测试", config, SynthesisParams(
            speechRate = 230f, volume = 0.5f, voiceOverride = "role::zho"
        ))
        assertEquals("https://api.fish.audio/v1/tts", request.url.toString())
        assertEquals("Bearer token", request.header("Authorization"))
        assertEquals("s3-pro-free", request.header("model"))
        val body = bodyJson(request)
        assertEquals("role", body.getString("reference_id"))
        assertEquals("pcm", body.getString("format"))
        assertEquals(24000, body.getInt("sample_rate"))
        assertEquals(2.0, body.getJSONObject("prosody").getDouble("speed"), 0.0)
        assertEquals(-6.02, body.getJSONObject("prosody").getDouble("volume"), 0.01)
        val normal = buildRequest(provider, "测试", config.copy(modelId = ""), SynthesisParams())
        assertEquals("s3-pro-free", normal.header("model"))
        assertEquals("narrator", bodyJson(normal).getString("reference_id"))
        val discovery = provider.discoveryFor(config)
        assertTrue(discovery.isVoiceIdCorrect(discovery.getDefaultVoiceId("zho", null, null, config.voiceId)))
        assertTrue(!discovery.isVoiceIdCorrect("narrator::zho"))
        assertTrue(config.hasPrivateVoiceIds)
    }

    @Test
    fun `fish clamps volume decibels to documented range and maps errors`() {
        val provider = FishAudioProvider()
        val config = FishAudioConfig(apiKey = "token", voiceId = "narrator")
        fun volumeFor(volume: Float): Double = bodyJson(
            buildRequest(provider, "测试", config, SynthesisParams(volume = volume))
        ).getJSONObject("prosody").getDouble("volume")

        assertEquals(0.0, volumeFor(1f), 0.0)
        assertEquals(-6.02, volumeFor(0.5f), 0.01)
        // Fish Audio prosody.volume 允许范围 -20..20 dB；静音输入不得下探到范围外
        assertEquals(-20.0, volumeFor(0f), 0.0)
        assertEquals(-20.0, volumeFor(0.05f), 0.0)
        val mapHttpError = FishAudioProvider::class.java
            .getDeclaredMethod("mapHttpError", String::class.java)
            .apply { isAccessible = true }
        assertEquals("Fish Audio 服务繁忙，请稍后重试",
            mapHttpError.invoke(provider, """{"status":503,"message":"busy"}"""))
        assertEquals("Fish Audio 余额不足或当前模型额度已用尽，请改用免费模型或检查账户余额",
            mapHttpError.invoke(provider, """{"status":402,"message":"No payment"}"""))
    }

    @Test
    fun `xiaomi request uses override voice`() {
        val provider = XiaomiProvider()
        val config = XiaomiConfig(apiKey = "k", voiceId = "config-voice")
        val request = buildRequest(
            provider, "你好", config, SynthesisParams(voiceOverride = "role-voice")
        )
        assertEquals(
            "role-voice",
            bodyJson(request).getJSONObject("audio").getString("voice")
        )
    }

    @Test
    fun `volcengine request uses override voice`() {
        val provider = VolcengineProvider()
        val config = VolcengineConfig(apiKey = "k", voiceId = "config-voice")
        val request = buildRequest(
            provider, "你好", config, SynthesisParams(voiceOverride = "role-voice")
        )
        assertEquals(
            "/api/v3/text-to-speech/role-voice/streaming",
            request.url.encodedPath
        )
        assertEquals("你好", bodyJson(request).getString("text"))
    }

    @Test
    fun `google interactions request uses override voice`() {
        val provider = GoogleProvider()
        val config = GoogleConfig(apiKey = "k", voiceId = "config-voice")
        val request = buildRequest(
            provider, "hello", config, SynthesisParams(voiceOverride = "role-voice")
        )
        val voice = bodyJson(request)
            .getJSONObject("generation_config")
            .getJSONArray("speech_config")
            .getJSONObject(0)
            .getString("voice")
        assertEquals("role-voice", voice)
    }

    @Test
    fun `openai override takes precedence over custom voice id`() {
        val provider = OpenAIProvider()
        val config = OpenAIConfig(
            apiKey = "k",
            voiceId = "alloy",
            customVoiceId = "custom-voice",
        )
        val request = buildRequest(
            provider, "hello", config, SynthesisParams(voiceOverride = "role-voice")
        )
        assertEquals("role-voice", bodyJson(request).getString("voice"))

        // 普通单音色仍维持“自定义声音优先”的既有优先级
        val normal = buildRequest(provider, "hello", config, SynthesisParams())
        assertEquals("custom-voice", bodyJson(normal).getString("voice"))
    }

    @Test
    fun `openai effective voice reflects override for telemetry`() {
        val provider = OpenAIProvider()
        val config = OpenAIConfig(apiKey = "k", voiceId = "alloy", customVoiceId = "custom")
        assertEquals("role", provider.getEffectiveVoiceId(config, "role"))
        assertEquals("custom", provider.getEffectiveVoiceId(config))
    }

    @Test
    fun `openai capability is known for non blank voice`() {
        val provider = OpenAIProvider()
        val capability = provider.getVoiceOutputCapability(OpenAIConfig(apiKey = "k"), "any")
        assertTrue(capability is VoiceOutputCapability.Known)
    }

    @Test
    fun `google and xiaomi and minimax capability accept custom voice and reject blank`() {
        val google = GoogleProvider()
        assertTrue(google.getVoiceOutputCapability(GoogleConfig(apiKey = "k"), "voice_custom") is VoiceOutputCapability.Known)
        assertTrue(google.getVoiceOutputCapability(GoogleConfig(apiKey = "k"), " ") is VoiceOutputCapability.Unsupported)
        google.release()

        val xiaomi = XiaomiProvider()
        assertTrue(xiaomi.getVoiceOutputCapability(XiaomiConfig(apiKey = "k"), "custom-clone") is VoiceOutputCapability.Known)
        assertTrue(xiaomi.getVoiceOutputCapability(XiaomiConfig(apiKey = "k"), " ") is VoiceOutputCapability.Unsupported)
        xiaomi.release()

        val miniMax = MiniMaxProvider()
        assertTrue(miniMax.getVoiceOutputCapability(MiniMaxConfig(apiKey = "k"), "custom-clone") is VoiceOutputCapability.Known)
        assertTrue(miniMax.getVoiceOutputCapability(MiniMaxConfig(apiKey = "k"), " ") is VoiceOutputCapability.Unsupported)
        miniMax.release()
    }

    @Test
    fun `azure negotiates mp3 format and rejects blank voice`() {
        val provider = com.github.lonepheasantwarrior.talkify.service.provider.impl.AzureProvider()
        val capability = provider.getVoiceOutputCapability(
            com.github.lonepheasantwarrior.talkify.domain.model.AzureConfig(),
            "zh-CN-XiaoxiaoNeural",
        )
        assertTrue(capability is VoiceOutputCapability.Negotiated)
        assertTrue(provider.getVoiceOutputCapability(
            com.github.lonepheasantwarrior.talkify.domain.model.AzureConfig(), " "
        ) is VoiceOutputCapability.Unsupported)
        provider.release()
    }
}
