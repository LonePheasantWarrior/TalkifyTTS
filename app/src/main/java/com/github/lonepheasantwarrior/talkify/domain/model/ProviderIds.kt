package com.github.lonepheasantwarrior.talkify.domain.model

/**
 * 供应商 ID 密封类
 *
 * 提供类型安全的供应商标识定义，使用密封类确保只有已定义的供应商可用。
 *
 * 字段语义：
 * - [providerId]：供应商唯一标识符，如 "aliyunBailian"、"volcengine"，用于内部路由与持久化
 * - [defaultModelId]：该供应商的默认模型标识符，如 "qwen-audio-3.1-tts-flash"、"doubao-seed-tts-3.0"；
 *   无模型概念的供应商（腾讯云，由音色决定模型）为空字符串
 * - [subtitle]：UI 供应商副标题，默认等于 [defaultModelId]；无模型概念的供应商可给出服务名称展示
 * - [provider]：供应商展示名称，如 "阿里云百炼"、"火山引擎"
 */
sealed class ProviderIds {
    /**
     * 火山引擎
     */
    data object Volcengine : ProviderIds() {
        override val providerId: String = "volcengine"
        override val defaultModelId: String = "doubao-seed-tts-3.0"
        override val provider: String = "火山引擎"
    }

    /**
     * 腾讯云
     */
    data object TencentCloud : ProviderIds() {
        override val providerId: String = "tencentCloud"

        /** 流式文本语音合成由音色 ID 决定模型，无独立模型字段 */
        override val defaultModelId: String = ""
        override val subtitle: String = "流式文本语音合成"
        override val provider: String = "腾讯云"
    }

    /**
     * 阿里云百炼
     */
    data object AliyunBailian : ProviderIds() {
        override val providerId: String = "aliyunBailian"
        override val defaultModelId: String = "qwen-audio-3.1-tts-flash"
        override val provider: String = "阿里云百炼"
    }

    /**
     * Azure - 微软语音合成供应商
     */
    data object Azure : ProviderIds() {
        override val providerId: String = "azure"
        override val defaultModelId: String = "microsoft-tts"
        override val provider: String = "Azure"
    }

    /**
     * 小米 - MiMo 语音合成供应商
     */
    data object Xiaomi : ProviderIds() {
        override val providerId: String = "xiaomi"
        override val defaultModelId: String = "mimo-v2.5-tts"
        override val provider: String = "小米"
    }

    /**
     * MiniMax - 语音合成供应商
     */
    data object MiniMax : ProviderIds() {
        override val providerId: String = "miniMax"
        override val defaultModelId: String = "speech-2.8-turbo"
        override val provider: String = "MiniMax"
    }

    /**
     * Google - Gemini TTS 语音合成供应商
     */
    data object Google : ProviderIds() {
        override val providerId: String = "google"
        override val defaultModelId: String = "gemini-3.8-flash-lite-tts"
        override val provider: String = "Google"
    }

    /**
     * OpenAI - 语音合成供应商
     *
     * 兼容 OpenAI /v1/audio/speech 规范的云端 TTS 服务，
     * 大量第三方转接平台亦遵循该规范
     */
    data object OpenAI : ProviderIds() {
        override val providerId: String = "openAI"
        override val defaultModelId: String = "gpt-4o-mini-tts"
        override val provider: String = "OpenAI"
    }

    data object ElevenLabs : ProviderIds() {
        override val providerId = "elevenLabs"
        override val defaultModelId = "eleven_multilingual_v2"
        override val provider = "ElevenLabs"
    }

    data object FishAudio : ProviderIds() {
        override val providerId = "fishAudio"
        override val defaultModelId = "s3-pro-free"
        override val provider = "Fish Audio"
    }

    /**
     * 本地模型 - 离线 AI 语音合成
     */
    data object LocalModel : ProviderIds() {
        override val providerId: String = "localModel"
        override val defaultModelId: String = "zipvoice_distill"
        override val provider: String = "本地模型"
    }

    /**
     * 供应商唯一标识符，用于内部路由、注册表 key 和持久化键。
     */
    abstract val providerId: String

    /**
     * 该供应商的默认模型标识符（如 "qwen-audio-3.1-tts-flash"、"doubao-seed-tts-3.0"）。
     * 无模型概念的供应商为空字符串。
     */
    abstract val defaultModelId: String

    /**
     * 供应商副标题（UI 次展示项），默认取 [defaultModelId]。
     */
    open val subtitle: String
        get() = defaultModelId

    /**
     * 供应商展示名称，用于 UI 呈现。
     */
    abstract val provider: String

    companion object {
        /**
         * 获取所有定义的供应商 ID 列表
         */
        val entries: List<ProviderIds> by lazy {
            listOf(Azure, Volcengine, TencentCloud, AliyunBailian, Xiaomi, MiniMax, Google, OpenAI, FishAudio, ElevenLabs, LocalModel)
        }
    }
}

/**
 * 将供应商 ID 转换为 [TtsProvider] 数据类。
 *
 * 字段映射：
 * - [TtsProvider.id] ← [ProviderIds.providerId]（内部路由与持久化用）
 * - [TtsProvider.name] ← [ProviderIds.provider]（UI 主展示名）
 * - [TtsProvider.subtitle] ← [ProviderIds.subtitle]（UI 副标题：默认模型标识或服务名称）
 *
 * @return TtsProvider 实例
 */
fun ProviderIds.toTtsProvider(): TtsProvider {
    return TtsProvider(
        id = this.providerId,
        name = this.provider,
        subtitle = this.subtitle
    )
}
