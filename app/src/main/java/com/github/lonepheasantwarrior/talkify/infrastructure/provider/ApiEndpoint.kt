package com.github.lonepheasantwarrior.talkify.infrastructure.provider

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun apiUrlError(value: String): String? {
    if (value.isBlank()) return null
    val url = value.trim().toHttpUrlOrNull()
    return when {
        url == null -> "请输入有效的 HTTP 或 HTTPS 地址"
        url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null ->
            "API 基础地址不能包含账号、密码、查询参数或片段"
        else -> null
    }
}

// 保留网关路径前缀，音色目录和合成使用同一基础地址。
internal fun apiEndpoint(value: String, defaultUrl: String, path: String): HttpUrl.Builder =
    value.trim().ifBlank { defaultUrl }.trimEnd('/').toHttpUrl().newBuilder().addPathSegments(path)
