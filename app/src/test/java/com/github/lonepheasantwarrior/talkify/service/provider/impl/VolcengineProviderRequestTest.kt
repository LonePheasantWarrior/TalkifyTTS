package com.github.lonepheasantwarrior.talkify.service.provider.impl

import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.domain.model.VolcengineConfig
import com.github.lonepheasantwarrior.talkify.service.provider.AudioConfig
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import okhttp3.Request
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VolcengineProviderRequestTest {

    private fun buildRequest(
        config: VolcengineConfig,
        params: SynthesisParams = SynthesisParams(),
        text: String = "你好",
    ): Request {
        val provider = VolcengineProvider()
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
    fun `request targets 3_0 streaming endpoint with api key auth`() {
        val config = VolcengineConfig(
            apiKey = "test-key",
            voiceId = "multi_female_tuanzi_v3_uranus_bigtts",
        )
        val request = buildRequest(config)

        assertEquals(
            "https://voice.cn-beijing.volces.com/api/v3/text-to-speech/multi_female_tuanzi_v3_uranus_bigtts/streaming",
            request.url.toString()
        )
        assertEquals("test-key", request.header("X-Api-Key"))
        assertNull(request.header("X-Api-Resource-Id"))
        val requestId = request.header("X-Request-Id")
        assertNotNull(requestId)
        assertTrue(requestId!!.isNotBlank())

        val body = bodyJson(request)
        assertEquals("你好", body.getString("text"))
        assertEquals("doubao-seed-tts-3.0", body.getString("model_id"))
        assertFalse(body.has("req_params"))

        val outputFormat = body.getJSONObject("output_format")
        assertEquals("pcm", outputFormat.getString("format"))
        assertEquals(24000, outputFormat.getInt("sample_rate"))
        assertFalse(outputFormat.has("bit_rate"))

        val voiceSettings = body.getJSONObject("voice_settings")
        assertEquals(1.0, voiceSettings.getDouble("speed"), 1e-4)
        assertEquals(1.0, voiceSettings.getDouble("volume"), 1e-4)
        assertEquals(0, voiceSettings.getInt("pitch"))
        assertFalse(voiceSettings.has("instructions"))

        assertFalse(body.getBoolean("enable_markdown_filter"))
        assertFalse(body.getBoolean("enable_inline_tag"))
    }

    @Test
    fun `blank voice and model fall back to 3_0 defaults`() {
        val provider = VolcengineProvider()
        val config = VolcengineConfig(apiKey = "k")
        val request = buildRequest(config)

        assertEquals(
            "/api/v3/text-to-speech/${VolcengineProvider.FALLBACK_VOICE_ID}/streaming",
            request.url.encodedPath
        )
        assertEquals("doubao-seed-tts-3.0", bodyJson(request).getString("model_id"))
        assertEquals("doubao-seed-tts-3.0", provider.getEffectiveModelId(config))
    }

    @Test
    fun `provider declares 3_0 metadata`() {
        val provider = VolcengineProvider()
        assertEquals(
            "https://voice.cn-beijing.volces.com/api/v3/text-to-speech/{voice_id}/streaming",
            provider.getDefaultApiUrl()
        )
        assertEquals("doubao-seed-tts-3.0", provider.getDefaultModelId())
        assertEquals(AudioConfig.PCM_16BIT_24K_MONO, provider.resolveAudioConfig(VolcengineConfig(apiKey = "k"), null))
        assertFalse(provider.isConfigured(VolcengineConfig(apiKey = "  ")))
        assertTrue(provider.isConfigured(VolcengineConfig(apiKey = "k")))
    }

    @Test
    fun `custom model and voice are preserved`() {
        val config = VolcengineConfig(
            apiKey = "k",
            voiceId = "multi_male_m191_v3_uranus_bigtts",
            modelId = "doubao-seed-tts-3.0-custom",
        )
        val request = buildRequest(config)

        assertEquals(
            "/api/v3/text-to-speech/multi_male_m191_v3_uranus_bigtts/streaming",
            request.url.encodedPath
        )
        assertEquals("doubao-seed-tts-3.0-custom", bodyJson(request).getString("model_id"))
    }

    @Test
    fun `request maps synthesis params and style instruction`() {
        val config = VolcengineConfig(
            apiKey = "k",
            voiceId = "multi_female_wenroushunv_v3_uranus_bigtts",
            styleInstruction = "  用温柔的语气朗读  ",
        )
        val request = buildRequest(
            config = config,
            params = SynthesisParams(
                pitch = 200f,
                speechRate = 150f,
                volume = 0.5f,
                language = "zh_CN",
            ),
        )

        val body = bodyJson(request)
        assertEquals("zh", body.getString("language_code"))
        val voiceSettings = body.getJSONObject("voice_settings")
        assertEquals(1.5, voiceSettings.getDouble("speed"), 1e-4)
        assertEquals(0.75, voiceSettings.getDouble("volume"), 1e-4)
        assertEquals(12, voiceSettings.getInt("pitch"))
        val instructions = voiceSettings.getJSONArray("instructions")
        assertEquals(1, instructions.length())
        assertEquals("用温柔的语气朗读", instructions.getString(0))
    }

    @Test
    fun `english language maps to en and unknown language is auto detected`() {
        val config = VolcengineConfig(
            apiKey = "k",
            voiceId = "multi_male_jamie_v3_uranus_bigtts",
        )
        val english = bodyJson(buildRequest(config, SynthesisParams(language = "eng")))
        assertEquals("en", english.getString("language_code"))

        val unknown = bodyJson(buildRequest(config, SynthesisParams(language = "ja")))
        assertFalse(unknown.has("language_code"))
    }

    @Test
    fun `Cantonese region and script tags select yue`() {
        for (tag in listOf("yue", "zh-Hant-HK", "zho-HKG", "zh_MO")) {
            assertEquals("yue", VolcengineRequestBuilder.languageCode(tag))
        }
        assertEquals("zh", VolcengineRequestBuilder.languageCode("zh-Hant-TW"))
    }

    @Test
    fun `endpoint builder supports placeholder base prefix and full endpoint`() {
        assertEquals(
            "https://voice.cn-beijing.volces.com/api/v3/text-to-speech/multi_female_tuanzi_v3_uranus_bigtts/streaming",
            VolcengineRequestBuilder.buildEndpoint("", "multi_female_tuanzi_v3_uranus_bigtts")
        )
        assertEquals(
            "https://proxy.example.com/tts/multi_female_tuanzi_v3_uranus_bigtts/streaming",
            VolcengineRequestBuilder.buildEndpoint(
                "https://proxy.example.com/tts/{voice_id}/streaming",
                "multi_female_tuanzi_v3_uranus_bigtts"
            )
        )
        assertEquals(
            "https://proxy.example.com/api/v3/text-to-speech/multi_female_tuanzi_v3_uranus_bigtts/streaming",
            VolcengineRequestBuilder.buildEndpoint(
                "https://proxy.example.com/api/v3/text-to-speech/",
                "multi_female_tuanzi_v3_uranus_bigtts"
            )
        )
        assertEquals(
            "https://proxy.example.com/custom/streaming",
            VolcengineRequestBuilder.buildEndpoint(
                "https://proxy.example.com/custom/streaming",
                "multi_female_tuanzi_v3_uranus_bigtts"
            )
        )
        assertEquals(
            "https://proxy.example.com/text-to-speech/a%2Fb/streaming?key=abc",
            VolcengineRequestBuilder.buildEndpoint(
                "https://proxy.example.com/text-to-speech/old/streaming?key=abc", "a/b"
            )
        )
        assertEquals(
            "https://proxy.example.com/base/a/streaming?key=abc",
            VolcengineRequestBuilder.buildEndpoint("https://proxy.example.com/base/?key=abc", "a")
        )
        // 官方完整端点形态必须原位替换 voice 段，保证配置音色与请求级覆盖生效
        assertEquals(
            "https://proxy.example.com/api/v3/text-to-speech/role%20voice/streaming",
            VolcengineRequestBuilder.buildEndpoint(
                "https://proxy.example.com/api/v3/text-to-speech/old_voice/streaming",
                "role voice"
            )
        )
    }

    @Test
    fun `capability accepts custom voice with fixed pcm format`() {
        val provider = VolcengineProvider()
        val capability = provider.getVoiceOutputCapability(
            VolcengineConfig(apiKey = "k"),
            "custom-clone-voice",
        )
        assertTrue(capability is com.github.lonepheasantwarrior.talkify.service.provider.VoiceOutputCapability.Known)
        assertTrue(
            provider.getVoiceOutputCapability(VolcengineConfig(apiKey = "k"), " ")
                is com.github.lonepheasantwarrior.talkify.service.provider.VoiceOutputCapability.Unsupported
        )
        provider.release()
    }

    @Test
    fun `endpoint builder encodes voice id path segment`() {
        assertEquals(
            "https://voice.cn-beijing.volces.com/api/v3/text-to-speech/voice%20with%2Fslash/streaming",
            VolcengineRequestBuilder.buildEndpoint("", "voice with/slash")
        )
    }

    @Test
    fun `body builder honors audio config sample rate`() {
        val body = VolcengineRequestBuilder.buildBody(
            text = "hello",
            modelId = "doubao-seed-tts-3.0",
            languageCode = null,
            audioConfig = AudioConfig.PCM_16BIT_24K_MONO,
            params = SynthesisParams(),
            styleInstruction = "",
        )
        assertEquals("pcm", body.getJSONObject("output_format").getString("format"))
        assertEquals(AudioConfig.PCM_16BIT_24K_MONO.sampleRate, body.getJSONObject("output_format").getInt("sample_rate"))
    }
}
