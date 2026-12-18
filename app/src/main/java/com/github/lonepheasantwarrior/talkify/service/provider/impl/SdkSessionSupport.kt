package com.github.lonepheasantwarrior.talkify.service.provider.impl

import com.github.lonepheasantwarrior.talkify.service.TtsErrorCode
import com.github.lonepheasantwarrior.talkify.service.TtsLogger
import com.github.lonepheasantwarrior.talkify.service.provider.PcmFrameAssembler
import com.github.lonepheasantwarrior.talkify.service.provider.TextChunkSplitter
import com.github.lonepheasantwarrior.talkify.service.provider.TtsSynthesisListener
import com.github.lonepheasantwarrior.talkify.service.provider.synthesisCallbackDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
internal class SdkSessionGate(frameSizeBytes: Int, private val expectsAudio: Boolean) {
    private val frames = PcmFrameAssembler(frameSizeBytes)
    private var hasAudio = false

    /** SDK 按流顺序回调，每个任务独占帧尾；完整帧走零拷贝路径。 */
    fun acceptAudio(data: ByteArray): ByteArray {
        val aligned = frames.feed(data)
        if (aligned.isNotEmpty()) hasAudio = true
        return aligned
    }

    fun finishAudio() {
        complete(when {
            expectsAudio && !hasAudio -> SdkTerminalOutcome.Failed(
                TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_SYNTHESIS_FAILED, "未收到音频")
            )
            else -> SdkTerminalOutcome.Completed
        })
    }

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
            val timeout = SdkTerminalOutcome.Failed(timeoutMessage)
            complete(timeout)
            if (currentOutcome === timeout) onTimeout()
            return await()
        }
        val remainingMs = (remainingNanos + 999_999L) / 1_000_000L
        val outcome = withTimeoutOrNull(remainingMs) { await() }
        if (outcome != null) return outcome
    }
}

/**
 * 同步 SDK 回调与播放端之间的有界队列。SDK 返回后可复用入参，跨线程前取得副本；
 * 队列满时给生产者背压，不能丢 PCM。队列不持有外部监听器。
 */
internal class SdkAudioSink {
    private sealed interface Event {
        data object Started : Event
        class Audio(val bytes: ByteArray, val rate: Int, val format: Int, val channels: Int) : Event
    }

    private val events = Channel<Event>(capacity = 8)

    fun start() {
        events.trySendBlocking(Event.Started)
    }

    fun audio(data: ByteArray, rate: Int, format: Int, channels: Int) {
        events.trySendBlocking(Event.Audio(data.copyOf(), rate, format, channels))
    }

    fun close() { events.close() }
    fun cancel() { events.cancel() }

    suspend fun deliver(listener: TtsSynthesisListener, isActive: () -> Boolean) {
        var started = false
        for (event in events) {
            if (!isActive()) break
            // 音频可能早于 SDK 的 started 事件，整批任务仅派发一次开始。
            if (!started) {
                started = true
                listener.onSynthesisStarted()
            }
            if (event is Event.Audio && isActive()) {
                listener.onAudioAvailable(event.bytes, event.rate, event.format, event.channels)
            }
        }
    }
}

/**
 * 取消时先唤醒被背压阻塞的 SDK 生产者，不能等待播放回调退出或 SDK 自身取消完成。
 * 每次朗读独占一个句柄，后继朗读不会复用已关闭的队列。
 */
internal class SdkSynthesisJob(scope: CoroutineScope, run: suspend (SdkAudioSink) -> Unit) {
    private val sink = SdkAudioSink()
    private val job: Job = scope.launch { run(sink) }

    fun cancel() {
        sink.cancel()
        job.cancel()
    }
}

/** 整批独占引擎；退出互斥区并排空音频后，才竞争唯一终态。 */
internal suspend fun runSdkSynthesis(
    mutex: Mutex,
    text: String,
    maxTaskLength: Int,
    listener: TtsSynthesisListener,
    isActive: () -> Boolean,
    finish: () -> Boolean,
    callbackDispatcher: CoroutineDispatcher = synthesisCallbackDispatcher,
    sink: SdkAudioSink = SdkAudioSink(),
    synthesizeTask: suspend (String, SdkAudioSink) -> SdkSessionResult,
) {
    val result = try {
        coroutineScope {
            val delivery = launch(callbackDispatcher) { sink.deliver(listener, isActive) }
            // 即使消费协程启动前就取消，也要唤醒等待队列空间的 SDK 回调。
            delivery.invokeOnCompletion { sink.cancel() }
            try {
                mutex.withLock {
                    for (part in TextChunkSplitter.split(text, maxTaskLength)) {
                        if (!isActive()) return@withLock SdkSessionResult.Cancelled
                        val outcome = synthesizeTask(part, sink)
                        if (outcome != SdkSessionResult.Completed) return@withLock outcome
                    }
                    SdkSessionResult.Completed
                }
            } finally {
                sink.close()
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        TtsLogger.e("SDK synthesis failed", e)
        SdkSessionResult.Failed(TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_SYNTHESIS_FAILED))
    }
    if (result == SdkSessionResult.Cancelled) return
    withContext(callbackDispatcher) {
        if (!finish()) return@withContext
        if (result is SdkSessionResult.Failed) listener.onError(result.message)
        else listener.onSynthesisCompleted()
    }
}
