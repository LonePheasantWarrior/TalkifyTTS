package com.github.lonepheasantwarrior.talkify.domain.model

/**
 * TTS 供应商数据类
 *
 * @property id 供应商唯一标识符（ProviderIds.providerId），用于内部路由与持久化
 * @property name 供应商展示名称（ProviderIds.displayName），UI 主展示项
 * @property subtitle UI 副标题（默认模型标识或服务名称，ProviderIds.subtitle）
 */
data class TtsProvider(
    val id: String,
    val name: String,
    val subtitle: String
)
