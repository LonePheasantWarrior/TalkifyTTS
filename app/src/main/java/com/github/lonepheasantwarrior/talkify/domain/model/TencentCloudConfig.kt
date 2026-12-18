package com.github.lonepheasantwarrior.talkify.domain.model

/**
 * 腾讯云语音合成供应商配置
 *
 * 继承 [BaseProviderConfig]，封装腾讯云流式文本语音合成所需的凭据与音色选择。
 *
 * 配置项说明：
 * - appId：腾讯云账户的 AppID（纯数字，SDK 内部按整型解析）
 * - secretId：腾讯云 API 的 SecretID
 * - secretKey：腾讯云 API 的 SecretKey
 * - voiceId：预置/复刻音色的纯数字 ID（如 "402000"），语言由音色自身决定
 *
 * 使用示例：
 * ```
 * val config = TencentCloudConfig(
 *     appId = "12345678",
 *     secretId = "AKIDxxx",
 *     secretKey = "xxx",
 *     voiceId = "402000"
 * )
 * ```
 *
 * @property voiceId 音色 ID（纯数字，如 "402000" 云晓芙、"101027" 智梅），
 *                   可用音色见 `res/xml/tencent_tts_voices.xml`
 * @property apiUrl 未使用：腾讯云流式文本合成固定使用官方 SDK 端点，保留字段仅为兼容基类配置
 * @property modelId 未使用：合成模型由音色 ID 决定，保留字段仅为兼容基类配置
 * @property appId 腾讯云账户的 AppID，从腾讯云控制台获取
 * @property secretId 腾讯云 API 的 SecretID，从腾讯云 API 密钥管理控制台获取
 * @property secretKey 腾讯云 API 的 SecretKey，从腾讯云 API 密钥管理控制台获取
 */
data class TencentCloudConfig(
    override val voiceId: String = "",
    override val apiUrl: String = "",
    override val modelId: String = "",
    val appId: String = "",
    val secretId: String = "",
    val secretKey: String = ""
) : BaseProviderConfig(voiceId, apiUrl, modelId)
