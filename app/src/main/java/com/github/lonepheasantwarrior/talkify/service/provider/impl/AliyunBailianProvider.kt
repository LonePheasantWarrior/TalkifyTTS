package com.github.lonepheasantwarrior.talkify.service.provider.impl

import android.speech.tts.Voice
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.AliyunBailianConfig
import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.service.TtsErrorCode
import com.github.lonepheasantwarrior.talkify.service.provider.AbstractTtsProvider
import com.github.lonepheasantwarrior.talkify.service.provider.AliyunErrorParser
import com.github.lonepheasantwarrior.talkify.service.provider.AudioConfig
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import com.github.lonepheasantwarrior.talkify.service.provider.TextChunkSplitter
import com.github.lonepheasantwarrior.talkify.service.provider.TtsSynthesisListener
import com.github.lonepheasantwarrior.talkify.service.provider.VOICE_NAME_SEPARATOR
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceOutputCapability
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * 阿里云百炼 - Qwen-Audio-TTS 流式语音合成供应商实现
 *
 * 基于百炼 NUI SDK 的流式文本语音合成能力（`NativeNui(MODE_STREAM_INPUT_TTS)`，WebSocket 双向流）：
 * - 单次合成建立一路任务：`startStreamInputTts` 建连并等待 task-started →
 *   按句/长度分片 `sendStreamInputTts` 持续发送文本 → `asyncStopStreamInputTts` 结束输入，
 *   等待 `SYNTHESIS_COMPLETE` / `TASK_FAILED`；音频以 PCM 16-bit 24 kHz 单声道分片回调；
 * - 单任务文本上限 200,000 字符、单次发送上限 20,000 字符；超长文本按句边界拆分为
 *   多个顺序任务，整次 `synthesize` 只上报一次 started / completed / error；
 * - 一个 Provider 实例独占一个 [AliyunStreamTtsEngine]（NUI SDK 实例非线程安全），
 *   认证与请求参数由 [AliyunBailianRequestBuilder] 纯函数构建，错误映射由 [AliyunErrorParser] 收敛；
 * - 会话代际（[AbstractTtsProvider.beginSynthesisSession]）隔离停止/新会话后的迟到回调；
 *   每轮 SDK 任务另分配全局唯一引擎 token，避免多任务复用同一 token 时旧终态回调误清后续任务状态；
 *   取消、完成与释放对 SDK 的调用均通过引擎单线程执行器异步化，不阻塞主线程。
 *
 * 供应商 ID：aliyunBailian
 * 供应商：阿里云百炼
 * API 模型：qwen-audio-3.1-tts-flash
 */
class AliyunBailianProvider internal constructor(
    private val engineFactory: AliyunStreamTtsEngineFactory,
    private val deviceIdProvider: () -> String,
    private val sessionIdleTimeoutMs: Long,
) : AbstractTtsProvider() {

    constructor() : this(
        engineFactory = AliyunStreamTtsEngineFactory { NuiStreamTtsEngine() },
        deviceIdProvider = { AliyunDeviceId.resolve() },
        sessionIdleTimeoutMs = SESSION_IDLE_TIMEOUT_MS,
    )

    companion object {
        const val DEFAULT_API_URL = AliyunBailianRequestBuilder.DEFAULT_API_URL
        const val DEFAULT_MODEL_ID = AliyunBailianRequestBuilder.DEFAULT_MODEL_ID
        const val DEFAULT_VOICE_ID = AliyunBailianRequestBuilder.DEFAULT_VOICE_ID

        /** 服务端限制：单次 send 文本最多 20,000 字符 */
        internal const val MAX_SEND_TEXT_CHARS = 20_000

        /** 服务端限制：单任务累计文本最多 200,000 字符 */
        internal const val MAX_TASK_TEXT_CHARS = 200_000

        /** 会话空闲超时：等待终态期间无事件/音频超过该时长视为协议挂起 */
        internal const val SESSION_IDLE_TIMEOUT_MS = 30_000L

        internal const val TIMEOUT_ERROR_MESSAGE = "语音合成超时，请检查网络连接"

        internal const val INVALID_ENDPOINT_MESSAGE = "接口地址无效：请使用 wss:// 开头的 WebSocket 地址"
    }

    /**
     * 支持的语言（ISO 639-2/T 三字母代码）：Qwen-Audio-TTS 3.1 的 16 种基础语种 + 粤语；
     * 方言（川渝、上海话等）由请求语言标签隐含传递（如 zh-HK → zh-yue），不单独声明为系统语言。
     */
    override val supportedLanguages: Array<String> = arrayOf(
        "zho", "eng", "yue", "jpn", "kor", "fra", "deu", "spa", "ita", "por", "rus",
        "tha", "ind", "vie", "msa", "fil", "ara"
    )

    override val configLabels: Map<String, Int> = mapOf(
        "api_key" to R.string.api_key_label
    )

    override val fallbackVoiceId: String = DEFAULT_VOICE_ID

    override val voiceIds: List<String> by lazy {
        loadVoiceIdsFromXml(R.xml.bailian_qwen_audio_tts_voices)
    }

    /** 发现入口会反复调用 onGetVoices：缓存 音色 × 语言 的 Voice 列表，避免重复构造 */
    private val supportedVoicesCache: List<Voice> by lazy {
        val voices = mutableListOf<Voice>()
        for (langCode in supportedLanguages) {
            val locale = Locale.forLanguageTag(langCode)
            for (voiceId in voiceIds) {
                voices.add(
                    Voice(
                        "$voiceId$VOICE_NAME_SEPARATOR$langCode",
                        locale,
                        Voice.QUALITY_NORMAL,
                        Voice.LATENCY_NORMAL,
                        true,
                        emptySet()
                    )
                )
            }
        }
        voices
    }

    private val providerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var synthesisJob: Job? = null

    @Volatile
    private var engineInstance: AliyunStreamTtsEngine? = null

    /** 当前正在执行的 SDK 任务 token（每轮任务唯一），stop()/release() 用于定向取消活动任务 */
    @Volatile
    private var activeEngineToken: Long = 0L

    /** SDK 任务 token 生成器：单调递增、跨任务唯一，禁止与会话代际或其他任务共用 */
    private val engineTokenSeq = AtomicLong(0L)

    override fun getProviderId(): String = ProviderIds.AliyunBailian.providerId

    override fun getProviderName(): String = ProviderIds.AliyunBailian.provider

    override fun getDefaultApiUrl(): String = DEFAULT_API_URL

    override fun getDefaultModelId(): String = ProviderIds.AliyunBailian.defaultModelId

    override fun getAudioConfig(): AudioConfig = AudioConfig.QWEN_AUDIO_TTS

    override fun getEffectiveModelId(config: BaseProviderConfig): String =
        AliyunBailianRequestBuilder.resolveModelId(config.modelId)

    override fun getVoiceOutputCapability(
        config: BaseProviderConfig,
        voiceId: String,
    ): VoiceOutputCapability = knownPcmCapability(voiceId, AudioConfig.QWEN_AUDIO_TTS)

    override fun getSupportedVoices(): List<Voice> = supportedVoicesCache

    override fun synthesize(
        text: String,
        params: SynthesisParams,
        config: BaseProviderConfig,
        listener: TtsSynthesisListener,
    ) {
        checkNotReleased()

        val aliyunConfig = config as? AliyunBailianConfig
        if (aliyunConfig == null) {
            logError("Invalid config type, expected AliyunBailianConfig")
            listener.onError(TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_PROVIDER_NOT_CONFIGURED))
            return
        }

        if (aliyunConfig.apiKey.isBlank()) {
            logError("API Key is not configured")
            listener.onError(TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_PROVIDER_NOT_CONFIGURED))
            return
        }

        if (text.isEmpty()) {
            logWarning("待朗读文本内容为空")
            listener.onSynthesisCompleted()
            return
        }
        if (!containsReadableText(text)) {
            logWarning("文本不包含可朗读的文字内容")
            listener.onSynthesisCompleted()
            return
        }

        val apiUrl = AliyunBailianRequestBuilder.resolveApiUrl(aliyunConfig.apiUrl)
        if (!AliyunBailianRequestBuilder.isValidEndpoint(apiUrl)) {
            logError("Invalid WebSocket endpoint: $apiUrl")
            listener.onError(INVALID_ENDPOINT_MESSAGE)
            return
        }

        val modelId = AliyunBailianRequestBuilder.resolveModelId(aliyunConfig.modelId)
        val voiceId = AliyunBailianRequestBuilder.resolveVoiceId(
            configuredVoiceId = aliyunConfig.voiceId,
            params = params,
            fallbackVoiceId = voiceIds.firstOrNull() ?: fallbackVoiceId,
        )

        logInfo(
            "Starting streaming synthesis: textLength=${text.length}, model=$modelId, " +
                "voice=$voiceId, pitch=${params.pitch}, speechRate=${params.speechRate}"
        )
        logDebug("Audio config: ${getAudioConfig().getFormatDescription()}")

        val engine = getOrCreateEngine()
        // 会话代际：入口取消旧任务并捕获快照，全部回调出口校验（P1-15）
        val session = beginSynthesisSession()
        val previousToken = activeEngineToken
        activeEngineToken = 0L
        if (previousToken != 0L) {
            engine.cancel(previousToken)
        }
        val previousJob = synthesisJob
        synthesisJob = null
        previousJob?.cancel()

        synthesisJob = providerScope.launch {
            runSynthesis(
                text = text,
                config = aliyunConfig,
                params = params,
                voiceId = voiceId,
                modelId = modelId,
                apiUrl = apiUrl,
                engine = engine,
                listener = listener,
                session = session,
            )
        }
    }

    private suspend fun runSynthesis(
        text: String,
        config: AliyunBailianConfig,
        params: SynthesisParams,
        voiceId: String,
        modelId: String,
        apiUrl: String,
        engine: AliyunStreamTtsEngine,
        listener: TtsSynthesisListener,
        session: Long,
    ) {
        try {
            val taskTexts = TextChunkSplitter.split(text, MAX_TASK_TEXT_CHARS)
            val startedNotified = AtomicBoolean(false)
            var failureMessage: String? = null
            var cancelled = false

            for (taskText in taskTexts) {
                if (!isSynthesisSessionActive(session)) return
                when (
                    val result = synthesizeTask(
                        taskText = taskText,
                        config = config,
                        params = params,
                        voiceId = voiceId,
                        modelId = modelId,
                        apiUrl = apiUrl,
                        engine = engine,
                        listener = listener,
                        session = session,
                        startedNotified = startedNotified,
                    )
                ) {
                    TaskResult.Completed -> Unit
                    TaskResult.Cancelled -> {
                        cancelled = true
                    }

                    is TaskResult.Failed -> failureMessage = result.message
                }
                if (cancelled || failureMessage != null) break
            }

            if (cancelled) return
            val failure = failureMessage
            if (failure != null) {
                reportError(failure, listener, session)
            } else if (isSynthesisSessionActive(session)) {
                listener.onSynthesisCompleted()
                logInfo("Synthesis completed successfully")
            }
        } catch (e: CancellationException) {
            // 取消不是合成错误：stop()/新会话取消旧任务后原样上抛交由协程取消语义收尾
            throw e
        } catch (e: Exception) {
            logError("Unexpected error during synthesis", e)
            reportError(
                TtsErrorCode.getErrorMessage(
                    TtsErrorCode.ERROR_SYNTHESIS_FAILED,
                    e.message ?: "未知错误"
                ),
                listener,
                session,
            )
        }
    }

    /**
     * 在单个 NUI 流式任务内完成一段文本的合成。
     *
     * 返回 [TaskResult.Cancelled] 表示会话已被取消/作废（调用方静默退出），
     * 失败原因由调用方统一通过 [reportError] 上报，保证单终态。
     */
    private suspend fun synthesizeTask(
        taskText: String,
        config: AliyunBailianConfig,
        params: SynthesisParams,
        voiceId: String,
        modelId: String,
        apiUrl: String,
        engine: AliyunStreamTtsEngine,
        listener: TtsSynthesisListener,
        session: Long,
        startedNotified: AtomicBoolean,
    ): TaskResult {
        if (!isSynthesisSessionActive(session)) return TaskResult.Cancelled
        val audioConfig = getAudioConfig()
        val taskId = UUID.randomUUID().toString()
        val ticket = AliyunBailianRequestBuilder.buildTicket(
            apiKey = config.apiKey,
            apiUrl = apiUrl,
            deviceId = deviceIdProvider(),
        )
        val parameters = AliyunBailianRequestBuilder.buildParameters(
            modelId = modelId,
            voiceId = voiceId,
            params = params,
            audioConfig = audioConfig,
        )
        logDebug("Session request: model=${parameters.optString("model")}, voice=${parameters.optString("voice")}")

        // 每轮 SDK 任务分配唯一 token：同一 synthesize 的多任务顺序执行时，
        // 上一任务的迟到 terminal 回调或 complete() 绝不能清掉下一任务的引擎活动状态
        val taskToken = engineTokenSeq.incrementAndGet()
        activeEngineToken = taskToken

        val gate = AliyunSessionGate()
        // SDK 包装层在正常完成后仍会持有回调对象直到下一轮 start/cancel：
        // 回调内只弱引用当前监听器，任务收尾即置空，避免保留上一场次的交付桥/监听器
        val listenerRef = AtomicReference<TtsSynthesisListener?>(listener)
        val callbacks = object : AliyunStreamCallbacks {
            override fun onEvent(
                event: AliyunStreamEvent,
                retCode: Int,
                errorMessage: String?,
                timestamp: String?,
                allResponse: String?,
            ) {
                gate.touch()
                if (!isSynthesisSessionActive(session) || gate.isTerminal) return
                when (event) {
                    AliyunStreamEvent.SYNTHESIS_STARTED -> {
                        logDebug("Synthesis task started: $taskId")
                        notifyStarted(listenerRef, session, startedNotified)
                    }

                    AliyunStreamEvent.SENTENCE_BEGIN,
                    AliyunStreamEvent.SENTENCE_SYNTHESIS,
                    AliyunStreamEvent.SENTENCE_END -> Unit

                    AliyunStreamEvent.SYNTHESIS_COMPLETE -> {
                        logDebug("Synthesis task complete: $taskId")
                        gate.complete(TaskOutcome.Completed)
                    }

                    AliyunStreamEvent.TASK_FAILED -> {
                        val message = AliyunErrorParser.fromTaskFailure(
                            retCode,
                            errorMessage,
                            allResponse,
                        )
                        logError("Synthesis task failed: code=$retCode, message=$message")
                        gate.complete(TaskOutcome.Failed(message))
                    }

                    AliyunStreamEvent.UNKNOWN -> {
                        logDebug("Unknown SDK event: $retCode")
                    }
                }
            }

            override fun onAudio(data: ByteArray) {
                gate.touch()
                if (!isSynthesisSessionActive(session) || gate.isTerminal) return
                if (data.isEmpty()) return
                val activeListener = listenerRef.get() ?: return
                notifyStarted(listenerRef, session, startedNotified)
                activeListener.onAudioAvailable(
                    data,
                    audioConfig.sampleRate,
                    audioConfig.audioFormat,
                    audioConfig.channelCount,
                )
            }
        }

        var finalResult: TaskResult = TaskResult.Cancelled
        try {
            val startCode = engine.start(
                token = taskToken,
                ticket = ticket.toString(),
                parameters = parameters.toString(),
                sessionId = taskId,
                callbacks = callbacks,
            )
            gate.touch()
            if (startCode != 0) {
                finalResult = failureResultFor(startCode, gate)
                return finalResult
            }
            if (!isSynthesisSessionActive(session)) return TaskResult.Cancelled
            gate.currentOutcome?.let {
                finalResult = it.toTaskResult()
                return finalResult
            }
            notifyStarted(listenerRef, session, startedNotified)

            val sendChunks = TextChunkSplitter.split(taskText, MAX_SEND_TEXT_CHARS)
            for (chunk in sendChunks) {
                if (!isSynthesisSessionActive(session)) return TaskResult.Cancelled
                gate.currentOutcome?.let {
                    finalResult = it.toTaskResult()
                    return finalResult
                }
                val sendCode = engine.send(taskToken, chunk)
                gate.touch()
                if (sendCode != 0) {
                    finalResult = failureResultFor(sendCode, gate)
                    return finalResult
                }
            }

            if (!isSynthesisSessionActive(session)) return TaskResult.Cancelled
            gate.currentOutcome?.let {
                finalResult = it.toTaskResult()
                return finalResult
            }
            val stopCode = engine.asyncStop(taskToken)
            gate.touch()
            if (stopCode != 0) {
                finalResult = failureResultFor(stopCode, gate)
                return finalResult
            }

            finalResult = awaitOutcome(gate, session)
            return finalResult
        } catch (e: CancellationException) {
            finalResult = TaskResult.Cancelled
            throw e
        } catch (e: Exception) {
            logError("Synthesis task failed unexpectedly", e)
            finalResult = TaskResult.Failed(
                TtsErrorCode.getErrorMessage(
                    TtsErrorCode.ERROR_SYNTHESIS_FAILED,
                    e.message ?: "未知错误"
                )
            )
            return finalResult
        } finally {
            listenerRef.set(null)
            // 终态清理异步化：取消/完成均通过引擎串行执行器落位，不阻塞本协程退出
            if (finalResult is TaskResult.Completed) {
                engine.complete(taskToken)
            } else {
                engine.cancel(taskToken)
            }
            if (activeEngineToken == taskToken) activeEngineToken = 0L
        }
    }

    /**
     * 非 0 SDK 返回码统一收敛：若回调已先一步落定终态（TASK_FAILED/COMPLETED），
     * 以回调终态为准（可保留服务端 header 错误详情），否则再按本地错误码映射。
     */
    private fun failureResultFor(code: Int, gate: AliyunSessionGate): TaskResult {
        return gate.currentOutcome?.toTaskResult()
            ?: TaskResult.Failed(AliyunErrorParser.friendlyMessage(code))
    }

    private suspend fun awaitOutcome(
        gate: AliyunSessionGate,
        session: Long,
    ): TaskResult {
        val timeoutNanos = sessionIdleTimeoutMs * 1_000_000L
        while (true) {
            gate.currentOutcome?.let { return it.toTaskResult() }
            if (!isSynthesisSessionActive(session)) return TaskResult.Cancelled
            // 单调时钟计算空闲时长，避免系统时间校调造成误判
            val elapsedSinceActivity = System.nanoTime() - gate.lastActivityNanos
            val remainingNanos = timeoutNanos - elapsedSinceActivity
            if (remainingNanos <= 0) {
                logError("Synthesis task timed out after ${sessionIdleTimeoutMs}ms without activity")
                return TaskResult.Failed(TIMEOUT_ERROR_MESSAGE)
            }
            val remainingMs = (remainingNanos + 999_999L) / 1_000_000L
            val outcome = withTimeoutOrNull(remainingMs) { gate.await() }
            if (outcome != null) return outcome.toTaskResult()
        }
    }

    private fun notifyStarted(
        listenerRef: AtomicReference<TtsSynthesisListener?>,
        session: Long,
        startedNotified: AtomicBoolean,
    ) {
        if (!isSynthesisSessionActive(session)) return
        if (startedNotified.compareAndSet(false, true)) {
            listenerRef.get()?.onSynthesisStarted()
        }
    }

    private fun reportError(message: String, listener: TtsSynthesisListener, session: Long) {
        if (!isSynthesisSessionActive(session)) return
        logError(message)
        // 错误即本场终态：先作废会话，防止后续迟到回调再发 completed/音频
        invalidateSynthesisSession()
        listener.onError(message)
    }

    private fun getOrCreateEngine(): AliyunStreamTtsEngine {
        engineInstance?.let { return it }
        return synchronized(this) {
            engineInstance ?: engineFactory.create().also { engineInstance = it }
        }
    }

    override fun stop() {
        logInfo("Stopping synthesis")
        // 作废当前会话代际：停止后到达的残留回调被出口校验静默丢弃（P1-15）
        invalidateSynthesisSession()
        val token = activeEngineToken
        activeEngineToken = 0L
        if (token != 0L) engineInstance?.cancel(token)
        synthesisJob?.cancel()
        synthesisJob = null
    }

    override fun release() {
        logInfo("Releasing provider")
        invalidateSynthesisSession()
        val token = activeEngineToken
        activeEngineToken = 0L
        if (token != 0L) engineInstance?.cancel(token)
        synthesisJob?.cancel()
        synthesisJob = null
        providerScope.cancel()
        val engine = engineInstance
        engineInstance = null
        engine?.release()
        super.release()
    }

    override fun isConfigured(config: BaseProviderConfig?): Boolean {
        return isConfiguredAs(config) { c: AliyunBailianConfig -> c.apiKey.isNotBlank() }
    }

    override fun createDefaultConfig(): BaseProviderConfig {
        return AliyunBailianConfig()
    }
}

private sealed interface TaskOutcome {
    data object Completed : TaskOutcome
    data class Failed(val message: String) : TaskOutcome
}

private sealed interface TaskResult {
    data object Completed : TaskResult
    data class Failed(val message: String) : TaskResult
    data object Cancelled : TaskResult
}

private fun TaskOutcome.toTaskResult(): TaskResult = when (this) {
    TaskOutcome.Completed -> TaskResult.Completed
    is TaskOutcome.Failed -> TaskResult.Failed(message)
}

/**
 * 会话终态闸门：SDK 回调线程写入终态，会话协程等待；
 * 所有回调刷新活动时间用于空闲超时判定。
 */
private class AliyunSessionGate {
    private val terminal = CompletableDeferred<TaskOutcome>()
    private val outcomeRef = AtomicReference<TaskOutcome?>(null)

    @Volatile
    var lastActivityNanos: Long = System.nanoTime()
        private set

    val currentOutcome: TaskOutcome?
        get() = outcomeRef.get()

    val isTerminal: Boolean
        get() = outcomeRef.get() != null

    val failureMessage: String?
        get() = (outcomeRef.get() as? TaskOutcome.Failed)?.message

    fun touch() {
        lastActivityNanos = System.nanoTime()
    }

    fun complete(outcome: TaskOutcome) {
        if (outcomeRef.compareAndSet(null, outcome)) {
            terminal.complete(outcome)
        }
    }

    suspend fun await(): TaskOutcome = terminal.await()
}
