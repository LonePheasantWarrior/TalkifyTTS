package com.github.lonepheasantwarrior.talkify.domain.model

/**
 * TTS 供应商配置基类
 *
 * 只保留所有供应商真正共有的属性（音色选择）。各供应商可选能力通过接口声明：
 * - [ApiUrlConfigurable]：支持自定义 API 地址
 * - [ModelIdConfigurable]：支持自定义模型 ID
 *
 * 不在基类硬塞“所有供应商都要有、但部分供应商不用”的字段，避免腾讯云这类
 * 无 API 地址/模型 ID 配置的供应商被迫携带空字段并在 UI 层用空字符串约定隐藏。
 *
 * @property voiceId 声音 ID，跨供应商通用属性
 *                   不同供应商对 voiceId 的格式和含义可能有不同要求
 */
abstract class BaseProviderConfig(
    open val voiceId: String = "",
) {
    /** 动态目录可能包含账户私有 ID；可发现不等于可原样上报。 */
    open val hasPrivateVoiceIds: Boolean get() = false
}

/** 支持自定义 API 地址的供应商配置 */
interface ApiUrlConfigurable {
    val apiUrl: String
}

/** 支持自定义模型 ID 的供应商配置 */
interface ModelIdConfigurable {
    val modelId: String
}

/** 以基类引用读取可选能力；未实现的供应商返回空字符串 */
val BaseProviderConfig.apiUrl: String
    get() = (this as? ApiUrlConfigurable)?.apiUrl.orEmpty()

/** 以基类引用读取可选能力；未实现的供应商返回空字符串 */
val BaseProviderConfig.modelId: String
    get() = (this as? ModelIdConfigurable)?.modelId.orEmpty()
