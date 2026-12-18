package com.github.lonepheasantwarrior.talkify.infrastructure.provider

import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

// OkHttp 连接池配置：火山服务端 keep-alive 为 1 分钟，
// 客户端设置为略小于服务端的值，避免刚好 1 分钟时服务端关闭连接而客户端仍复用
private const val CONNECTION_POOL_SIZE = 5
private const val CONNECTION_POOL_KEEP_ALIVE_SECONDS = 45L

/**
 * 全局共享 OkHttp 客户端：所有 HTTP 流式供应商复用连接池与调度线程池。
 *
 * 禁止重定向：OkHttp 跨主机重定向只会剥离 Authorization，不会剥离各供应商自定义
 * 凭据头（X-Api-Key / x-goog-api-key / api-key），重定向会把密钥转发给目标主机。
 */
internal val sharedOkHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectionPool(
            ConnectionPool(CONNECTION_POOL_SIZE, CONNECTION_POOL_KEEP_ALIVE_SECONDS, TimeUnit.SECONDS)
        )
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
}
