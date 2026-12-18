package com.github.lonepheasantwarrior.talkify.domain.model

/** 代理按供应商配置，协议关闭时保留主机和端口，便于再次启用。 */
interface ProxyConfigurable {
    val proxyProtocol: String
    val proxyHost: String
    val proxyPort: String
}

/** 选声时使用编辑中的代理参数，不依赖已落盘的配置。 */
data class ProxyConfig(
    override val proxyProtocol: String = NONE,
    override val proxyHost: String = "",
    override val proxyPort: String = "",
) : ProxyConfigurable {
    companion object {
        const val NONE = "none"
        const val HTTP = "http"
        const val SOCKS = "socks"
        val ITEM_KEYS = setOf("proxy_protocol", "proxy_host", "proxy_port")
    }
}
