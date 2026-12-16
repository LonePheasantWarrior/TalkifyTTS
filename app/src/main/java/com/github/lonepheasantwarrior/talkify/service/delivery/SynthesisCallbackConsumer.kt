package com.github.lonepheasantwarrior.talkify.service.delivery

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.TextToSpeech
import com.github.lonepheasantwarrior.talkify.service.delivery.SynthesisDeliveryBridge.Event
import java.util.concurrent.TimeUnit

/**
 * 在 `onSynthesizeText` 所在线程串行消费交付事件并调用框架回调。
 *
 * - `start()` 最多一次；流格式由首个实际音频确立；
 * - 每个 `audioAvailable` 写入长度 <= `getMaxBufferSize()` 且按帧边界切分；
 * - 每个请求独占一个实例，服务在本线程通过 [complete] 或 [fail] 提交终态。
 */
class SynthesisCallbackConsumer(
    private val callback: SynthesisCallback,
    /**
     * 框架先 `callback.stop()` 置内部状态为 STOPPED，之后才回调服务 onStop()；
     * 失败路径在这个窗口内调用 error() 会覆盖 STOPPED，把 onStop 变成 onError。
     * 失败提交前最多等待这么久，让并发停止信号落地；正常错误路径会承担该延迟。
     */
    private val stopSettleMs: Long = 0L,
    private val isStopped: () -> Boolean = { false },
) {
    // 仅合成线程读写。文件合成报错后 hasFinished() 仍可能为 false，不能用它去重。
    private var terminalSubmitted = false

    /** 返回框架的 done 结果；已停止或已提交终态时不再调用框架。 */
    fun complete(): Int? = finishOnce(errorCode = null)

    fun fail(errorCode: Int) {
        finishOnce(errorCode)
    }

    private fun finishOnce(errorCode: Int?): Int? {
        if (terminalSubmitted) return null
        terminalSubmitted = true
        return try {
            // 查询框架状态可能与 stop 争用同一把锁，返回后再检查本次请求是否仍有效。
            if (callback.hasFinished() || isStopped()) return null
            if (errorCode != null) {
                // 框架可能已先置 STOPPED，只是 onStop() 尚未回调到服务。
                if (stopIsRacingError()) return null
                callback.error(errorCode)
                // error 只记录状态。TextToSpeechService 仅为已 start 的请求兜底 done；
                // 此时主动补调会让 FileSynthesisCallback 重复派发 onError。
                if (callback.hasStarted() || callback.hasFinished() || isStopped()) return null
            }
            callback.done()
        } catch (_: Exception) {
            // 框架回调可能已产生副作用，不能在异常路径重试。
            TextToSpeech.ERROR
        }
    }

    private fun stopIsRacingError(): Boolean {
        if (isStopped()) return true
        if (stopSettleMs <= 0) return false
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(stopSettleMs)
        while (true) {
            if (isStopped()) return true
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0) return false
            try {
                Thread.sleep(1L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return true
            }
        }
    }

    enum class Status {
        SUCCESS,
        ERROR,
        TIMEOUT,
        CANCELLED,
        FRAMEWORK_REJECTED,
        NO_AUDIO,
        FORMAT_MISMATCH,
    }

    data class DeliveryResult(
        val status: Status,
        val providerCompleted: Boolean,
        val audioBytes: Long,
        val firstSampleRate: Int?,
        val errorMessage: String? = null,
        val frameworkDetail: String? = null,
        /**
         * 框架回调已持有终态（已调用 stop/error）。此时调用方只能返回让框架自行派发，
         * 再调用 `callback.error()` 会覆盖框架的 STOPPED 状态并错误派发 onError。
         * 仅当我们自己在调用框架前就拒绝（如 buffer 不足）时才为 false。
         */
        val frameworkTerminalHandled: Boolean = false,
    )

    fun deliver(
        bridge: SynthesisDeliveryBridge,
        timeoutMs: Long,
        isCancelled: () -> Boolean = isStopped,
    ): DeliveryResult {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs.coerceAtLeast(0))
        var started = false
        var sampleRate = 0
        var audioFormat = 0
        var channelCount = 0
        var firstSampleRate: Int? = null
        var audioBytes = 0L
        var providerCompleted = false
        var pendingFrameTail = ByteArray(0)
        val maxBufferSize = runCatching { callback.maxBufferSize }.getOrDefault(0)
        var frameSize = 0
        var chunkSize = 0

        while (true) {
            if (isCancelled() || bridge.isCancelled) {
                return DeliveryResult(
                    Status.CANCELLED, providerCompleted, audioBytes, firstSampleRate
                )
            }
            val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())
            if (remainingMs <= 0) {
                return DeliveryResult(
                    Status.TIMEOUT, providerCompleted, audioBytes, firstSampleRate
                )
            }
            val event = bridge.take(remainingMs) ?: return DeliveryResult(
                Status.TIMEOUT, providerCompleted, audioBytes, firstSampleRate
            )
            when (event) {
                is Event.Cancelled -> return DeliveryResult(
                    Status.CANCELLED, providerCompleted, audioBytes, firstSampleRate
                )

                is Event.Audio -> {
                    if (!started) {
                        if (isCancelled()) {
                            return DeliveryResult(Status.CANCELLED, providerCompleted, audioBytes, firstSampleRate)
                        }
                        frameSize = event.channelCount * bytesPerSample(event.audioFormat)
                        if (event.sampleRate <= 0 || event.channelCount !in 1..2 || frameSize <= 0) {
                            return DeliveryResult(
                                Status.FORMAT_MISMATCH, false, 0, null,
                                errorMessage = "invalid_audio_format",
                            )
                        }
                        if (maxBufferSize < frameSize) {
                            return DeliveryResult(
                                Status.FRAMEWORK_REJECTED, false, 0, null,
                                frameworkDetail = "insufficient_buffer",
                            )
                        }
                        chunkSize = maxBufferSize / frameSize * frameSize
                        val startResult = callback.start(
                            event.sampleRate, event.audioFormat, event.channelCount
                        )
                        if (startResult != TextToSpeech.SUCCESS) {
                            return DeliveryResult(
                                Status.FRAMEWORK_REJECTED,
                                providerCompleted,
                                audioBytes,
                                firstSampleRate,
                                frameworkDetail = "start_$startResult",
                                frameworkTerminalHandled = true,
                            )
                        }
                        started = true
                        sampleRate = event.sampleRate
                        audioFormat = event.audioFormat
                        channelCount = event.channelCount
                        firstSampleRate = event.sampleRate
                    } else if (sampleRate != event.sampleRate ||
                        audioFormat != event.audioFormat ||
                        channelCount != event.channelCount
                    ) {
                        return DeliveryResult(
                            Status.FORMAT_MISMATCH,
                            providerCompleted,
                            audioBytes,
                            firstSampleRate,
                            errorMessage = "audio_format_changed_mid_stream",
                            frameworkDetail = "${event.sampleRate}/${event.audioFormat}/${event.channelCount}",
                        )
                    }
                    // 供应商分块/交付桥切片可能落在帧中间：跨事件缓存不足一帧的尾字节，
                    // 只把完整帧写入框架；请求结束时仍有残留则按格式异常失败，避免错位
                    val data = if (pendingFrameTail.isEmpty()) {
                        event.data
                    } else {
                        pendingFrameTail + event.data
                    }
                    val usableBytes = data.size - (data.size % frameSize)
                    pendingFrameTail = if (usableBytes < data.size) {
                        data.copyOfRange(usableBytes, data.size)
                    } else {
                        ByteArray(0)
                    }
                    if (usableBytes > 0) {
                        var offset = 0
                        while (offset < usableBytes) {
                            if (isCancelled()) {
                                return DeliveryResult(Status.CANCELLED, providerCompleted, audioBytes, firstSampleRate)
                            }
                            val size = minOf(chunkSize, usableBytes - offset)
                            val result = callback.audioAvailable(data, offset, size)
                            if (result != TextToSpeech.SUCCESS) {
                                return DeliveryResult(
                                    Status.FRAMEWORK_REJECTED,
                                    providerCompleted,
                                    audioBytes,
                                    firstSampleRate,
                                    frameworkDetail = "audio_$result",
                                    frameworkTerminalHandled = true,
                                )
                            }
                            audioBytes += size
                            offset += size
                        }
                    }
                }

                Event.Completed -> {
                    providerCompleted = true
                    if (pendingFrameTail.isNotEmpty() && started) {
                        return DeliveryResult(
                            Status.FORMAT_MISMATCH,
                            providerCompleted = true,
                            audioBytes = audioBytes,
                            firstSampleRate = firstSampleRate,
                            errorMessage = "unaligned_audio_frame",
                        )
                    }
                    return if (!started || audioBytes == 0L) {
                        DeliveryResult(
                            Status.NO_AUDIO,
                            providerCompleted = true,
                            audioBytes = audioBytes,
                            firstSampleRate = firstSampleRate,
                        )
                    } else {
                        DeliveryResult(
                            Status.SUCCESS,
                            providerCompleted = true,
                            audioBytes = audioBytes,
                            firstSampleRate = firstSampleRate,
                        )
                    }
                }

                is Event.Failed -> return DeliveryResult(
                    when (event.kind) {
                        SynthesisDeliveryBridge.FailureKind.TIMEOUT -> Status.TIMEOUT
                        SynthesisDeliveryBridge.FailureKind.ZERO_AUDIO -> Status.NO_AUDIO
                        SynthesisDeliveryBridge.FailureKind.FORMAT_MISMATCH -> Status.FORMAT_MISMATCH
                        SynthesisDeliveryBridge.FailureKind.PROVIDER_ERROR -> Status.ERROR
                    },
                    providerCompleted,
                    audioBytes,
                    firstSampleRate,
                    errorMessage = event.message,
                )
            }
        }
    }

    private fun bytesPerSample(format: Int): Int = when (format) {
        AudioFormat.ENCODING_PCM_8BIT -> 1
        AudioFormat.ENCODING_PCM_FLOAT -> 4
        AudioFormat.ENCODING_PCM_16BIT -> 2
        else -> 0
    }
}
