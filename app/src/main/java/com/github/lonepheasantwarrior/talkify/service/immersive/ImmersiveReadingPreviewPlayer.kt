package com.github.lonepheasantwarrior.talkify.service.immersive

import androidx.annotation.MainThread
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.TalkifyAppHolder
import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingIssue
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.immersive.SpeechPlan
import com.github.lonepheasantwarrior.talkify.service.PreviewAudioFocus
import com.github.lonepheasantwarrior.talkify.service.TtsLogger
import com.github.lonepheasantwarrior.talkify.service.delivery.SpeechPlanExecutor
import com.github.lonepheasantwarrior.talkify.service.delivery.SynthesisDeliveryBridge
import com.github.lonepheasantwarrior.talkify.service.delivery.SynthesisDeliveryBridge.FailureKind
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import com.github.lonepheasantwarrior.talkify.service.provider.TtsProviderApi
import com.github.lonepheasantwarrior.talkify.service.provider.TtsProviderFactory
import com.github.lonepheasantwarrior.talkify.util.TalkifyAudioPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 沉浸式朗读方案试听播放器。
 *
 * 与系统 TTS 共用 [SpeechPlan] 与 [SpeechPlanExecutor]（同一解析、逐段音色
 * 覆盖与格式守卫），但输出适配为本应用内 [TalkifyAudioPlayer]，不会通过
 * 自调用系统 TTS 充当唯一测试路径。
 */
class ImmersiveReadingPreviewPlayer(
    controlDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val createProvider: (String) -> TtsProviderApi? = TtsProviderFactory::createProvider,
) {

    companion object {
        const val STATE_IDLE = 0
        const val STATE_PLAYING = 1
        const val STATE_ERROR = 3

        private const val PLAYBACK_TIMEOUT_SECONDS = 120
        private const val PREVIEW_SYNTHESIS_TIMEOUT_MS = 120_000L
    }

    // 控制与状态通知都在主线程；每次试听独占桥、生产协程与音轨。
    private val scope = CoroutineScope(SupervisorJob() + controlDispatcher)
    private val audioFocus = PreviewAudioFocus(::stop)
    private var currentState = STATE_IDLE
    private var active: Session? = null
    private var stateListener: ((Int, String?) -> Unit)? = null

    private class Session {
        val bridge = SynthesisDeliveryBridge()
        var job: Job? = null
        @Volatile var player: TalkifyAudioPlayer? = null

        fun stop() {
            bridge.cancel()
            job?.cancel()
            // 打断阻塞写入；资源只由工作线程的 finally 释放。
            player?.stop()
        }
    }

    fun setStateListener(listener: ((Int, String?) -> Unit)?) {
        stateListener = listener
    }

    @MainThread
    fun speak(
        profile: ReadingProfile,
        config: BaseProviderConfig,
        plan: SpeechPlan,
        params: SynthesisParams = SynthesisParams(language = "Auto"),
        onInvalidProfile: (List<ImmersiveReadingIssue>) -> Unit = {},
    ) {
        stop()
        if (!audioFocus.acquire()) {
            transition(STATE_ERROR, getString(R.string.immersive_preview_playback_failed))
            return
        }
        val session = Session()
        active = session
        transition(STATE_PLAYING)
        session.job = scope.launch {
            val result = try {
                withContext(Dispatchers.IO) { session.play(profile, config, plan, params) }
            } catch (e: CancellationException) {
                if (!isActive) throw e
                Failure(R.string.immersive_preview_failed)
            } catch (e: Exception) {
                TtsLogger.e("ImmersiveReading preview failed: ${e.javaClass.simpleName}", e)
                Failure(R.string.immersive_preview_failed)
            }
            if (active !== session) return@launch
            active = null
            audioFocus.release()
            if (result == null) {
                transition(STATE_IDLE)
            } else {
                transition(STATE_ERROR, getString(result.message))
                if (result.issues.isNotEmpty()) onInvalidProfile(result.issues)
            }
        }
    }

    private data class Failure(val message: Int, val issues: List<ImmersiveReadingIssue> = emptyList())

    private suspend fun Session.play(
        profile: ReadingProfile,
        config: BaseProviderConfig,
        plan: SpeechPlan,
        params: SynthesisParams,
    ): Failure? = coroutineScope {
        if (!plan.hasReadableContent || plan.segments.isEmpty()) {
            return@coroutineScope Failure(R.string.immersive_preview_no_text)
        }
        ensureActive()
        val provider = createProvider(profile.providerId)
            ?: return@coroutineScope Failure(R.string.immersive_preview_provider_unavailable)
        var producer: Job? = null
        try {
            val check = ImmersiveReadingRuntimeValidator.validateWithProvider(profile, provider, config)
            if (!check.ok) {
                return@coroutineScope Failure(R.string.immersive_preview_profile_invalid, check.issues)
            }
            ensureActive()
            producer = SpeechPlanExecutor(this).start(
                SpeechPlanExecutor.Config(
                    provider, config, params, plan, bridge, check.audioConfig, PREVIEW_SYNTHESIS_TIMEOUT_MS,
                ),
                isCancelled = { !isActive },
            )
            consumeAudio()
        } finally {
            bridge.cancel()
            producer?.cancel()
            // 清理阶段释放失败不覆盖已有终态，尽力停止全部资源
            try { provider.stop() } catch (_: Exception) {}
            try { player?.release() } catch (_: Exception) {}
            withContext(NonCancellable) { producer?.join() }
            try { provider.release() } catch (_: Exception) {}
        }
    }

    private fun Session.consumeAudio(): Failure? {
        val deadline = System.nanoTime() + PREVIEW_SYNTHESIS_TIMEOUT_MS * 1_000_000
        val playbackFailed = Failure(R.string.immersive_preview_playback_failed)
        while (true) {
            val remainingMs = (deadline - System.nanoTime()) / 1_000_000
            if (remainingMs <= 0) return Failure(R.string.immersive_preview_timeout)
            when (val event = bridge.take(remainingMs)) {
                null -> return Failure(R.string.immersive_preview_timeout)
                SynthesisDeliveryBridge.Event.Cancelled -> return Failure(R.string.immersive_preview_failed)
                is SynthesisDeliveryBridge.Event.Failed -> return Failure(previewErrorMessage(event.kind))
                SynthesisDeliveryBridge.Event.Completed -> {
                    val output = player ?: return Failure(R.string.immersive_preview_no_audio)
                    val drained = output.waitForPlaybackComplete(
                        timeoutSeconds = PLAYBACK_TIMEOUT_SECONDS,
                        shouldStop = { bridge.isCancelled },
                    )
                    return if (drained) null else playbackFailed
                }
                is SynthesisDeliveryBridge.Event.Audio -> {
                    val output = player ?: TalkifyAudioPlayer(
                        sampleRate = event.sampleRate,
                        channelCount = event.channelCount,
                        audioFormat = event.audioFormat,
                    ).also {
                        player = it
                        if (!it.createPlayer()) return playbackFailed
                    }
                    if (bridge.isCancelled || !output.play(event.data)) return playbackFailed
                }
            }
        }
    }

    @MainThread
    fun stop() {
        val session = active
        active = null
        session?.stop()
        audioFocus.release()
        if (currentState != STATE_IDLE) transition(STATE_IDLE)
    }

    @MainThread
    fun release() {
        stop()
        stateListener = null
        scope.cancel()
    }

    fun getState(): Int = currentState

    private fun transition(state: Int, message: String? = null) {
        currentState = state
        stateListener?.invoke(state, message)
    }

    private fun previewErrorMessage(kind: FailureKind): Int = when (kind) {
        FailureKind.TIMEOUT -> R.string.immersive_preview_timeout
        FailureKind.ZERO_AUDIO -> R.string.immersive_preview_no_audio
        FailureKind.FORMAT_MISMATCH -> R.string.immersive_error_audio_format
        FailureKind.PROVIDER_ERROR -> R.string.immersive_preview_failed
    }

    private fun getString(resId: Int): String =
        TalkifyAppHolder.getContext()?.getString(resId) ?: ""
}
