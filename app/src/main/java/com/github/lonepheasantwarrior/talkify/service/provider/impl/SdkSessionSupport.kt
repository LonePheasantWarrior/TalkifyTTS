package com.github.lonepheasantwarrior.talkify.service.provider.impl

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicReference

/**
 * SDK 流式会话共享基础设施（阿里云 NUI / 腾讯云 WebSocket 共用）。
 *
 * 统一收敛两部分重复逻辑：
 * - [SdkSessionGate]：回调线程写入终态、协程等待终态、所有回调刷新活动时间；
 * - [awaitWithIdleTimeout]：按单调时钟计算空闲时长，超时落为失败终态。
 */
internal sealed interface SdkTerminalOutcome {
    data object Completed : SdkTerminalOutcome
    data class Failed(val message: String) : SdkTerminalOutcome
}

/** 单段 SDK 流任务的执行结果（供 provider 内多段顺序合成循环使用） */
internal sealed interface SdkSessionResult {
    data object Completed : SdkSessionResult
    data class Failed(val message: String) : SdkSessionResult
    data object Cancelled : SdkSessionResult
}

internal fun SdkTerminalOutcome.toSessionResult(): SdkSessionResult = when (this) {
    SdkTerminalOutcome.Completed -> SdkSessionResult.Completed
    is SdkTerminalOutcome.Failed -> SdkSessionResult.Failed(message)
}

/**
 * 会话终态闸门：SDK 回调线程写入终态，会话协程等待；
 * 所有回调刷新活动时间用于空闲超时判定。
 */
internal class SdkSessionGate {
    private val terminal = CompletableDeferred<SdkTerminalOutcome>()
    private val outcomeRef = AtomicReference<SdkTerminalOutcome?>(null)

    @Volatile
    var lastActivityNanos: Long = System.nanoTime()
        private set

    val currentOutcome: SdkTerminalOutcome?
        get() = outcomeRef.get()

    val isTerminal: Boolean
        get() = outcomeRef.get() != null

    val failureMessage: String?
        get() = (outcomeRef.get() as? SdkTerminalOutcome.Failed)?.message

    fun touch() {
        lastActivityNanos = System.nanoTime()
    }

    fun complete(outcome: SdkTerminalOutcome) {
        if (outcomeRef.compareAndSet(null, outcome)) {
            terminal.complete(outcome)
        }
    }

    suspend fun await(): SdkTerminalOutcome = terminal.await()
}

/**
 * 等待终态；期间若超过 [timeoutMs] 无任何回调活动则返回超时失败。
 *
 * @return 终态结果；`null` 表示等待期间会话已不再活动（被取消/作废），调用方应静默退出
 */
internal suspend fun SdkSessionGate.awaitWithIdleTimeout(
    timeoutMs: Long,
    isActive: () -> Boolean,
    timeoutMessage: String,
    onTimeout: () -> Unit,
): SdkTerminalOutcome? {
    val timeoutNanos = timeoutMs * 1_000_000L
    while (true) {
        currentOutcome?.let { return it }
        if (!isActive()) return null
        // 单调时钟计算空闲时长，避免系统时间被校调时误判超时或永久等待
        val elapsedSinceActivity = System.nanoTime() - lastActivityNanos
        val remainingNanos = timeoutNanos - elapsedSinceActivity
        if (remainingNanos <= 0) {
            onTimeout()
            return SdkTerminalOutcome.Failed(timeoutMessage)
        }
        val remainingMs = (remainingNanos + 999_999L) / 1_000_000L
        val outcome = withTimeoutOrNull(remainingMs) { await() }
        if (outcome != null) return outcome
    }
}
