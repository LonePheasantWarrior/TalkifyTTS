package com.github.lonepheasantwarrior.talkify.domain.model

/**
 * 供应商元数据，声明顺序即选择器顺序。路由、持久化与遥测只使用稳定的 [providerId]，
 * 不能依赖枚举名称或序号。[displayName] 和 [subtitle] 仅用于展示。
 */
enum class ProviderIds(
    val providerId: String,
    val displayName: String,
    val defaultModelId: String,
    val subtitle: String = defaultModelId,
) {
    Azure("azure", "Azure", "microsoft-tts"),
    Volcengine("volcengine", "火山引擎", "doubao-seed-tts-3.0"),
    // 腾讯云由音色决定模型，服务名称不是可传给接口的模型 ID。
    TencentCloud("tencentCloud", "腾讯云", "", subtitle = "语音合成"),
    AliyunBailian("aliyunBailian", "阿里云百炼", "qwen-audio-3.1-tts-flash"),
    Xiaomi("xiaomi", "小米", "mimo-v2.5-tts"),
    MiniMax("miniMax", "MiniMax", "speech-2.8-turbo"),
    Google("google", "Google", "gemini-3.8-flash-lite-tts"),
    OpenAI("openAI", "OpenAI", "gpt-4o-mini-tts"),
    FishAudio("fishAudio", "Fish Audio", "s3-pro-free"),
    ElevenLabs("elevenLabs", "ElevenLabs", "eleven_v4_turbo"),
    LocalModel("localModel", "本地模型", "zipvoice_distill"),
}

fun ProviderIds.toTtsProvider() = TtsProvider(id = providerId, name = displayName, subtitle = subtitle)
