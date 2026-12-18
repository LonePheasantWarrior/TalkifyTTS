package com.github.lonepheasantwarrior.talkify.service.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParamMappersTest {

    // ---- Azure ----

    @Test
    fun `azure rate mapping`() {
        assertEquals("+0%", AzureParamMapper.convertRate(100f))
        assertEquals("+100%", AzureParamMapper.convertRate(200f))
        assertEquals("-50%", AzureParamMapper.convertRate(50f))
        assertEquals("+50%", AzureParamMapper.convertRate(150f))
    }

    @Test
    fun `azure volume mapping`() {
        assertEquals("+0%", AzureParamMapper.convertVolume(1.0f))
        assertEquals("-50%", AzureParamMapper.convertVolume(0.5f))
        assertEquals("-100%", AzureParamMapper.convertVolume(0f))
    }

    @Test
    fun `azure pitch mapping`() {
        assertEquals("+0Hz", AzureParamMapper.convertPitch(100f))
        assertEquals("+50Hz", AzureParamMapper.convertPitch(200f))
        assertEquals("-50Hz", AzureParamMapper.convertPitch(0f))
    }

    // ---- Volcengine ----

    @Test
    fun `volcengine speed mapping clamps to api range`() {
        assertEquals(0.5, VolcengineParamMapper.convertSpeed(50f), 1e-4)
        assertEquals(1.0, VolcengineParamMapper.convertSpeed(100f), 1e-4)
        assertEquals(2.0, VolcengineParamMapper.convertSpeed(200f), 1e-4)
        assertEquals(1.5, VolcengineParamMapper.convertSpeed(150f), 1e-4)
        assertEquals(0.75, VolcengineParamMapper.convertSpeed(75f), 1e-4)
        assertEquals(0.5, VolcengineParamMapper.convertSpeed(0f), 1e-4)
        assertEquals(2.0, VolcengineParamMapper.convertSpeed(250f), 1e-4)
    }

    @Test
    fun `volcengine volume mapping stays within api range`() {
        assertEquals(0.5, VolcengineParamMapper.convertVolume(0f), 1e-4)
        assertEquals(0.75, VolcengineParamMapper.convertVolume(0.5f), 1e-4)
        assertEquals(1.0, VolcengineParamMapper.convertVolume(1.0f), 1e-4)
        assertEquals(1.0, VolcengineParamMapper.convertVolume(2.0f), 1e-4)
    }

    @Test
    fun `volcengine pitch mapping converts multiplier to semitones`() {
        assertEquals(0, VolcengineParamMapper.convertPitch(100f))
        assertEquals(12, VolcengineParamMapper.convertPitch(200f))
        assertEquals(-12, VolcengineParamMapper.convertPitch(50f))
        assertEquals(6, VolcengineParamMapper.convertPitch(141.42f))
        assertEquals(-6, VolcengineParamMapper.convertPitch(70.71f))
        assertEquals(-12, VolcengineParamMapper.convertPitch(0f))
        assertEquals(12, VolcengineParamMapper.convertPitch(400f))
    }

    // ---- Tencent ----

    @Test
    fun `tencent speech rate maps continuously to official speed scale`() {
        // 官方离散锚点：-2→0.6x、-1→0.8x、0→1.0x、1→1.2x、2→1.5x、6→2.5x
        assertEquals(-2f, TencentParamMapper.convertSpeechRate(60f))
        assertEquals(-1f, TencentParamMapper.convertSpeechRate(80f))
        assertEquals(0f, TencentParamMapper.convertSpeechRate(100f))
        assertEquals(1f, TencentParamMapper.convertSpeechRate(120f))
        assertEquals(2f, TencentParamMapper.convertSpeechRate(150f))
        assertEquals(4f, TencentParamMapper.convertSpeechRate(200f))
        assertEquals(6f, TencentParamMapper.convertSpeechRate(250f))
        // 区间内线性插值并保留两位小数
        assertEquals(-2f, TencentParamMapper.convertSpeechRate(50f))
        assertEquals(-1.5f, TencentParamMapper.convertSpeechRate(70f))
        assertEquals(-0.5f, TencentParamMapper.convertSpeechRate(90f))
        assertEquals(0.5f, TencentParamMapper.convertSpeechRate(110f))
        assertEquals(1.17f, TencentParamMapper.convertSpeechRate(125f))
        assertEquals(1.5f, TencentParamMapper.convertSpeechRate(135f))
        assertEquals(3f, TencentParamMapper.convertSpeechRate(175f))
    }

    @Test
    fun `tencent volume maps normal android volume to neutral tencent volume`() {
        // 腾讯 Volume 0 为正常音量，Android 1.0 为正常音量：只衰减不放大
        assertEquals(-10f, TencentParamMapper.convertVolume(0f))
        assertEquals(0f, TencentParamMapper.convertVolume(1f))
        assertEquals(-5f, TencentParamMapper.convertVolume(0.5f))
        assertEquals(-2.5f, TencentParamMapper.convertVolume(0.75f))
        assertEquals(0f, TencentParamMapper.convertVolume(1.5f))
    }

    // ---- MiniMax ----

    @Test
    fun `minimax speech rate mapping`() {
        assertEquals(0.5f, MiniMaxParamMapper.convertSpeechRate(50f))
        assertEquals(2.0f, MiniMaxParamMapper.convertSpeechRate(200f))
        assertEquals(1.0f, MiniMaxParamMapper.convertSpeechRate(100f))
        assertEquals(1.5f, MiniMaxParamMapper.convertSpeechRate(150f))
        assertEquals(0.5f, MiniMaxParamMapper.convertSpeechRate(0f))
        assertEquals(2.0f, MiniMaxParamMapper.convertSpeechRate(250f))
    }

    @Test
    fun `minimax volume mapping`() {
        assertEquals(2.0f, MiniMaxParamMapper.convertVolume(1.0f))
        assertEquals(1.0f, MiniMaxParamMapper.convertVolume(0f))
        assertEquals(1.5f, MiniMaxParamMapper.convertVolume(0.5f))
    }

    // ---- Google ----

    @Test
    fun `google speech rate hint silent in dead zone`() {
        assertNull(GoogleParamMapper.speechRateStyleHint(100f))
        assertNull(GoogleParamMapper.speechRateStyleHint(75f))
        assertNull(GoogleParamMapper.speechRateStyleHint(150f))
    }

    @Test
    fun `google speech rate hint outside dead zone`() {
        assertEquals("speaking slowly", GoogleParamMapper.speechRateStyleHint(74.9f))
        assertEquals("speaking slowly", GoogleParamMapper.speechRateStyleHint(50f))
        assertEquals("speaking rapidly", GoogleParamMapper.speechRateStyleHint(150.1f))
        assertEquals("speaking rapidly", GoogleParamMapper.speechRateStyleHint(200f))
    }

    // ---- OpenAI ----

    @Test
    fun `openai speech rate hint silent in dead zone`() {
        assertNull(OpenAIParamMapper.speechRateStyleHint(100f))
        assertNull(OpenAIParamMapper.speechRateStyleHint(75f))
        assertNull(OpenAIParamMapper.speechRateStyleHint(150f))
    }

    @Test
    fun `openai speech rate hint outside dead zone`() {
        assertEquals("speaking slowly", OpenAIParamMapper.speechRateStyleHint(74.9f))
        assertEquals("speaking slowly", OpenAIParamMapper.speechRateStyleHint(50f))
        assertEquals("speaking rapidly", OpenAIParamMapper.speechRateStyleHint(150.1f))
        assertEquals("speaking rapidly", OpenAIParamMapper.speechRateStyleHint(200f))
    }

    // ---- Aliyun / 百炼 Qwen-Audio-TTS ----

    @Test
    fun `aliyun rate and pitch mapping clamps to api range`() {
        assertEquals(1.0f, AliyunParamMapper.convertRate(100f), 1e-4f)
        assertEquals(0.5f, AliyunParamMapper.convertRate(0f), 1e-4f)
        assertEquals(0.5f, AliyunParamMapper.convertRate(50f), 1e-4f)
        assertEquals(1.25f, AliyunParamMapper.convertRate(125f), 1e-4f)
        assertEquals(2.0f, AliyunParamMapper.convertRate(200f), 1e-4f)
        assertEquals(2.0f, AliyunParamMapper.convertRate(250f), 1e-4f)
        assertEquals(1.0f, AliyunParamMapper.convertPitch(100f), 1e-4f)
        assertEquals(0.5f, AliyunParamMapper.convertPitch(20f), 1e-4f)
        assertEquals(0.8f, AliyunParamMapper.convertPitch(80f), 1e-4f)
        assertEquals(2.0f, AliyunParamMapper.convertPitch(300f), 1e-4f)
    }

    @Test
    fun `aliyun volume maps normal android volume to provider default`() {
        assertEquals(0, AliyunParamMapper.convertVolume(0f))
        assertEquals(25, AliyunParamMapper.convertVolume(0.5f))
        assertEquals(50, AliyunParamMapper.convertVolume(1f))
        assertEquals(50, AliyunParamMapper.convertVolume(1.5f))
    }

    @Test
    fun `aliyun language hints map supported codes and omit auto`() {
        assertNull(AliyunParamMapper.languageHint(null))
        assertNull(AliyunParamMapper.languageHint(""))
        assertNull(AliyunParamMapper.languageHint("Auto"))
        assertNull(AliyunParamMapper.languageHint("xx-YY"))
        assertEquals("zh", AliyunParamMapper.languageHint("zh-CN"))
        assertEquals("zh", AliyunParamMapper.languageHint("zho"))
        assertEquals("zh", AliyunParamMapper.languageHint("zh-CN"))
        assertEquals("zh-yue", AliyunParamMapper.languageHint("zh-HK"))
        assertEquals("zh-yue", AliyunParamMapper.languageHint("zh-MO"))
        assertEquals("zh-yue", AliyunParamMapper.languageHint("yue"))
        assertEquals("zh-yue", AliyunParamMapper.languageHint("yue-HK"))
        assertEquals("zh-yue", AliyunParamMapper.languageHint("zho-HKG"))
        assertEquals("zh-yue", AliyunParamMapper.languageHint("zho-MAC"))
        assertEquals("zh", AliyunParamMapper.languageHint("zho-CHN"))
        assertEquals("en", AliyunParamMapper.languageHint("eng-USA"))
        assertEquals("zh-sh", AliyunParamMapper.languageHint("zh-SH"))
        assertEquals("zh-shan", AliyunParamMapper.languageHint("zh-shan"))
        assertEquals("zh-shan", AliyunParamMapper.languageHint("zh-Shan-CN"))
        assertEquals("zh-sc", AliyunParamMapper.languageHint("zh-sc"))
        assertEquals("zh-ne", AliyunParamMapper.languageHint("zh-ne"))
        assertEquals("en", AliyunParamMapper.languageHint("en-US"))
        assertEquals("fil", AliyunParamMapper.languageHint("fil"))
        assertEquals("fil", AliyunParamMapper.languageHint("tl"))
        assertEquals("ar", AliyunParamMapper.languageHint("ar-SA"))
        assertEquals("ja", AliyunParamMapper.languageHint("jpn"))
        assertEquals("ko", AliyunParamMapper.languageHint("ko-KR"))
        assertEquals("de", AliyunParamMapper.languageHint("deu"))
        assertEquals("fr", AliyunParamMapper.languageHint("fra"))
        assertEquals("es", AliyunParamMapper.languageHint("es_ES"))
        assertEquals("it", AliyunParamMapper.languageHint("it"))
        assertEquals("pt", AliyunParamMapper.languageHint("pt-BR"))
        assertEquals("ru", AliyunParamMapper.languageHint("rus"))
        assertEquals("th", AliyunParamMapper.languageHint("th"))
        assertEquals("id", AliyunParamMapper.languageHint("in"))
        assertEquals("vi", AliyunParamMapper.languageHint("vi-VN"))
        assertEquals("ms", AliyunParamMapper.languageHint("msa"))
        assertEquals("fil", AliyunParamMapper.languageHint("tl"))
        assertEquals("ar", AliyunParamMapper.languageHint("ar-SA"))
    }
}
