package com.github.lonepheasantwarrior.talkify.service.delivery

import android.media.AudioFormat
import com.github.lonepheasantwarrior.talkify.domain.immersive.SpeechPlan
import com.github.lonepheasantwarrior.talkify.domain.immersive.SpeechSegment
import com.github.lonepheasantwarrior.talkify.service.delivery.SynthesisDeliveryBridge.FailureKind
import com.github.lonepheasantwarrior.talkify.service.provider.AudioConfig
import com.github.lonepheasantwarrior.talkify.service.provider.PcmFrameAssembler
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import com.github.lonepheasantwarrior.talkify.service.provider.TtsSynthesisCapability
import com.github.lonepheasantwarrior.talkify.service.provider.TtsSynthesisListener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.milliseconds

/**
 * 共享顺序执行器：系统 TTS 与沉浸式朗读试听复用同一份计划、同一套音色覆盖与失败契约，
 * 只是音频输出适配器不同（框架 callback vs AudioTrack）。
 *
 * 线程模型：
 * - 本执行器运行在独立的生产者协程；供应商回调线程经
 *   [SynthesisDeliveryBridge] 有界入队；
 * - 消费方（合成线程/试听协程）串行读取事件；生产者不会在合成线程上等待队列；
 * - 取消会关闭交付桥；供应商生命周期由请求所有者管理。
 */
class SpeechPlanExecutor(private val scope: CoroutineScope) {

    data class Config(
        val provider: TtsSynthesisCapability,
        val providerConfig: com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig,
        val params: SynthesisParams,
        val plan: SpeechPlan,
        val bridge: SynthesisDeliveryBridge,
        val expectedAudioConfig: AudioConfig? = null,
        val timeoutMs: Long = 120_000L,
    )

    /**
     * 启动顺序合成。返回的生产者 Job 由调用方负责取消；取消后应同时
     * `bridge.cancel()` 以唤醒消费方。
     */
    fun start(
        config: Config,
        isCancelled: () -> Boolean,
    ): Job = scope.launch {
        try {
            // 格式属于整次朗读，而非单个角色。动态解码时仅首个非空包有权确定格式。
            val format = AtomicReference(config.expectedAudioConfig)
            val deadline = System.nanoTime() + config.timeoutMs * 1_000_000
            for (segment in config.plan.segments) {
                if (isCancelled() || config.bridge.isCancelled) {
                    config.bridge.cancel()
                    return@launch
                }
                val text = config.plan.spokenText(segment)
                if (text.isEmpty()) continue
                val remainingMs = (deadline - System.nanoTime()) / 1_000_000
                if (remainingMs <= 0) {
                    config.bridge.publishFailed(FailureKind.TIMEOUT)
                    return@launch
                }
                val outcome = executeSegment(
                    config = config,
                    segment = segment,
                    format = format,
                    text = text,
                    remainingMs = remainingMs,
                    isCancelled = isCancelled,
                )
                when (outcome) {
                    is SegmentOutcome.Success -> continue
                    is SegmentOutcome.Failure -> {
                        config.bridge.publishFailed(outcome.kind, outcome.message)
                        return@launch
                    }
                }
            }
            if (!isCancelled() && !config.bridge.isCancelled) {
                config.bridge.publishCompleted()
            } else {
                config.bridge.cancel()
            }
        } catch (e: CancellationException) {
            config.bridge.cancel()
            throw e
        } catch (e: Exception) {
            config.bridge.publishFailed(FailureKind.PROVIDER_ERROR, e.message)
        }
    }

    private suspend fun executeSegment(
        config: Config,
        segment: SpeechSegment,
        format: AtomicReference<AudioConfig?>,
        text: String,
        remainingMs: Long,
        isCancelled: () -> Boolean,
    ): SegmentOutcome {
        val done = AtomicBoolean(false)
        val segmentBytes = AtomicLong(0)
        val deferred = CompletableDeferred<SegmentOutcome>()
        val segmentParams = if (segment.voiceId.isBlank()) {
            config.params
        } else {
            config.params.copy(voiceOverride = segment.voiceId)
        }
        val listener = object : TtsSynthesisListener {
            // 每次 synthesize 都是独立 PCM 流。允许回调在帧中间切分，但不能跨声部补帧。
            private var frames: PcmFrameAssembler? = null

            override fun onSynthesisStarted() = Unit

            override fun onAudioAvailable(
                audioData: ByteArray,
                sampleRate: Int,
                audioFormat: Int,
                channelCount: Int,
            ) {
                if (done.get() || isCancelled()) return
                if (audioData.isEmpty()) return
                if (sampleRate <= 0 || channelCount !in 1..2 || !isSupportedPcm(audioFormat)) {
                    fail(FailureKind.FORMAT_MISMATCH)
                    return
                }
                var expected = format.get()
                if (expected == null) {
                    format.compareAndSet(null, AudioConfig(sampleRate, audioFormat, channelCount))
                    expected = format.get() ?: return
                }
                if (expected.sampleRate != sampleRate || expected.audioFormat != audioFormat ||
                    expected.channelCount != channelCount
                ) {
                    fail(FailureKind.FORMAT_MISMATCH)
                    return
                }
                val assembler = frames ?: PcmFrameAssembler(expected.frameSizeBytes).also { frames = it }
                val aligned = assembler.feed(audioData)
                if (aligned.isEmpty()) return
                val published = config.bridge.publishAudio(
                    aligned, sampleRate, audioFormat, channelCount
                )
                if (published) {
                    segmentBytes.addAndGet(aligned.size.toLong())
                } else if (done.compareAndSet(false, true)) {
                    deferred.complete(SegmentOutcome.Failure(FailureKind.PROVIDER_ERROR, null))
                }
            }

            override fun onSynthesisCompleted() {
                if (!done.compareAndSet(false, true)) return
                if (frames?.hasPendingBytes == true) {
                    deferred.complete(SegmentOutcome.Failure(FailureKind.FORMAT_MISMATCH))
                } else if (segmentBytes.get() == 0L) {
                    deferred.complete(
                        SegmentOutcome.Failure(FailureKind.ZERO_AUDIO)
                    )
                } else {
                    deferred.complete(SegmentOutcome.Success)
                }
            }

            override fun onError(error: String) {
                if (!done.compareAndSet(false, true)) return
                deferred.complete(
                    SegmentOutcome.Failure(FailureKind.PROVIDER_ERROR, error)
                )
            }

            private fun fail(kind: FailureKind) {
                if (done.compareAndSet(false, true)) {
                    deferred.complete(SegmentOutcome.Failure(kind))
                }
            }
        }

        return try {
            withTimeoutOrNull(remainingMs.milliseconds) {
                config.provider.synthesize(text, segmentParams, config.providerConfig, listener)
                deferred.await()
            } ?: SegmentOutcome.Failure(FailureKind.TIMEOUT)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SegmentOutcome.Failure(FailureKind.PROVIDER_ERROR, e.message)
        } finally {
            // 超时、取消、同步抛错也要关闭回调入口，防止迟到的音频进入交付桥。
            done.set(true)
        }
    }

    private sealed interface SegmentOutcome {
        data object Success : SegmentOutcome
        data class Failure(val kind: FailureKind, val message: String? = null) : SegmentOutcome
    }

    private companion object {
        fun isSupportedPcm(audioFormat: Int): Boolean =
            audioFormat == AudioFormat.ENCODING_PCM_16BIT ||
                audioFormat == AudioFormat.ENCODING_PCM_8BIT ||
                audioFormat == AudioFormat.ENCODING_PCM_FLOAT
    }
}
