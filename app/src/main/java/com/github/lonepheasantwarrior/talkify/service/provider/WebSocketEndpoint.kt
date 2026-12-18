package com.github.lonepheasantwarrior.talkify.service.provider

import java.net.URI

/**
 * 校验 WebSocket 合成端点：必须为带主机名的 `wss://` 地址。
 *
 * 禁止明文 ws://、缺失主机、非法端口、片段与用户信息；供阿里云百炼、MiniMax、Azure
 * 在配置预检阶段共用同一口径，避免各自在请求构建时才抛异常。
 */
internal fun isValidWssEndpoint(apiUrl: String): Boolean {
    val trimmed = apiUrl.trim()
    if (!trimmed.startsWith("wss://", ignoreCase = true)) return false
    return try {
        val uri = URI(trimmed)
        uri.scheme.equals("wss", ignoreCase = true) &&
            !uri.host.isNullOrBlank() &&
            uri.rawFragment == null &&
            uri.rawUserInfo == null &&
            (uri.port == -1 || uri.port in 1..65535)
    } catch (_: Exception) {
        false
    }
}
