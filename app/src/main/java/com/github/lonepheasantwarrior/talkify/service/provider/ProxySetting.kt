package com.github.lonepheasantwarrior.talkify.service.provider

import com.github.lonepheasantwarrior.talkify.domain.model.ProxyConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProxyConfigurable
import com.github.lonepheasantwarrior.talkify.infrastructure.provider.sharedOkHttpClient
import okhttp3.OkHttpClient
import java.net.InetSocketAddress
import java.net.Proxy

/**
 * 供应商网络代理设置（纯数据）
 *
 * 与具体供应商解耦：任何需要经代理访问云端 API 的供应商均可复用。
 *
 * @property isSocks true = SOCKS 代理，false = HTTP 代理
 * @property host 代理主机地址（IP 或域名）
 * @property port 代理端口（1-65535）
 */
data class ProxySetting(
    val isSocks: Boolean,
    val host: String,
    val port: Int
) {
    /** 转换为 OkHttp/JDK 网络栈使用的 [Proxy] 实例 */
    fun toJavaProxy(): Proxy = Proxy(
        if (isSocks) Proxy.Type.SOCKS else Proxy.Type.HTTP,
        InetSocketAddress(host, port)
    )
}

/**
 * 代理配置解析结果
 */
sealed interface ProxyParseResult {
    /** 未配置代理（协议关闭），直连 */
    data object NotConfigured : ProxyParseResult

    /** 配置有效 */
    data class Valid(val setting: ProxySetting) : ProxyParseResult

    /** 配置无效，[reason] 为用户可读的错误消息 */
    data class Invalid(val reason: String) : ProxyParseResult
}

/**
 * 代理配置解析（纯函数，便于单元测试）
 *
 * 语义约定（以"代理协议"为总开关）：
 * - 协议为空或 "none"（无代理）→ 未配置代理，直连，主机/端口忽略
 * - 其他协议按 http 处理（"socks" 为 SOCKS）→ 主机必填，端口必须为
 *   1-65535 的数字，否则视为配置无效
 */
internal object ProxySettings {
    /**
     * 代理协议是否为实际启用的代理。
     *
     * 与 [parse] 共用同一判定口径（去首尾空白、忽略大小写）：UI 路由提示与显隐
     * 不应各自比较原始字符串，避免历史值 "NONE" / " none " 出现界面判定与网络
     * 路由不一致。
     */
    fun isEnabled(protocol: String): Boolean {
        val normalized = protocol.trim().lowercase()
        return normalized.isNotEmpty() && normalized != ProxyConfig.NONE
    }

    fun parse(config: ProxyConfigurable): ProxyParseResult =
        parse(config.proxyProtocol, config.proxyHost, config.proxyPort)

    fun validationError(config: ProxyConfigurable): String? =
        (parse(config) as? ProxyParseResult.Invalid)?.reason

    fun parse(protocol: String, host: String, port: String): ProxyParseResult {
        val normalizedProtocol = protocol.trim().lowercase()
        if (!isEnabled(normalizedProtocol)) {
            return ProxyParseResult.NotConfigured
        }

        if (host.isBlank()) {
            return ProxyParseResult.Invalid("代理主机不能为空：请填写代理服务器地址")
        }

        val portValue = port.trim().toIntOrNull()
        if (portValue == null || portValue !in MIN_PORT..MAX_PORT) {
            return ProxyParseResult.Invalid("代理端口无效：请填写 1-65535 之间的数字")
        }

        return ProxyParseResult.Valid(
            ProxySetting(
                isSocks = normalizedProtocol == ProxyConfig.SOCKS,
                host = host.trim(),
                port = portValue
            )
        )
    }

    private const val MIN_PORT = 1
    private const val MAX_PORT = 65535
}

/**
 * 合成与音色查询使用同一套路由规则。每个使用方仅缓存最近的代理客户端，
 * 共享底层连接池；无效配置绝不回退直连。代理主机可能需要 DNS 解析，调用方须在 IO 线程执行。
 */
internal class ProviderHttpClients(private val base: OkHttpClient = sharedOkHttpClient) {
    private var cached: Pair<ProxySetting, OkHttpClient>? = null

    fun forProxy(config: ProxyConfigurable): OkHttpClient = when (val result = ProxySettings.parse(config)) {
        ProxyParseResult.NotConfigured -> base
        is ProxyParseResult.Invalid -> throw IllegalArgumentException(result.reason)
        is ProxyParseResult.Valid -> synchronized(this) {
            val setting = result.setting
            cached?.takeIf { it.first == setting }?.second
                ?: base.newBuilder().proxy(setting.toJavaProxy()).build().also { cached = setting to it }
        }
    }
}
