package com.github.lonepheasantwarrior.talkify.service.provider.impl

import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.TalkifyAppHolder
import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.domain.model.TencentCloudConfig
import com.github.lonepheasantwarrior.talkify.infrastructure.xml.VoiceXmlParser
import com.github.lonepheasantwarrior.talkify.service.TtsErrorCode
import com.github.lonepheasantwarrior.talkify.service.TtsLogger
import com.github.lonepheasantwarrior.talkify.service.provider.AbstractTtsProvider
import com.github.lonepheasantwarrior.talkify.service.provider.AudioConfig
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import com.github.lonepheasantwarrior.talkify.service.provider.TencentErrorParser
import com.github.lonepheasantwarrior.talkify.service.provider.TencentParamMapper
import com.github.lonepheasantwarrior.talkify.service.provider.TextChunkSplitter
import com.github.lonepheasantwarrior.talkify.service.provider.TtsSynthesisListener
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceCapabilityReason
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceOutputCapability
import com.tencent.cloud.stream.tts.FlowingSpeechSynthesizer
import com.tencent.cloud.stream.tts.FlowingSpeechSynthesizerListener
import com.tencent.cloud.stream.tts.FlowingSpeechSynthesizerRequest
import com.tencent.cloud.stream.tts.SpeechSynthesizerResponse
import com.tencent.cloud.stream.tts.core.exception.SynthesizerException
import com.tencent.cloud.stream.tts.core.ws.Credential
import com.tencent.cloud.stream.tts.core.ws.SpeechClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * 腾讯云语音合成供应商实现
 *
 * 基于腾讯云官方流式文本语音合成 SDK（`FlowingSpeechSynthesizer`，接口 `stream_wsv2`）：
 * - 单次会话内持续调用 `process()` 发送按句切片（≤ [MAX_SEND_CHUNK_LENGTH] 字）的文本，
 *   服务端按标点切句并持续回传 PCM 音频，文本发完后 `stop()` 发送结束指令并等待 FINAL 回调；
 * - 官方限制单会话总合成字数不超过 [MAX_SESSION_TEXT_LENGTH]，超长文本按句边界拆分为多个
 *   会话顺序合成，整次 [synthesize] 只上报一次 started/completed/error；
 * - 每个 Provider 实例独占一个 [SpeechClient]（SDK 约定全局唯一即可）：`SpeechClient`
 *   内部只持有单条活动连接，因此同实例的会话经 [sessionMutex] 串行执行，避免连续会话
 *   切换时旧会话 `cancel()` 误关新连接；试听与主朗读各自实例天然隔离；
 * - [SESSION_IDLE_TIMEOUT_MS] 会话空闲超时：握手 `start()` 等待上限与建连后等待回调/音频
 *   的空闲上限共用（任一回调/音频都会刷新活动时间），超时后取消会话并按失败收尾，
 *   避免协议挂起时静默卡死。
 *
 * 供应商 ID：tencentCloud
 * 供应商：腾讯云
 * 文档：https://cloud.tencent.com/document/product/1073/108595
 */
class TencentCloudProvider internal constructor(
    private val createSynthesizer: TencentSynthesizerFactory,
    private val sessionIdleTimeoutMs: Long,
) : AbstractTtsProvider() {

    constructor() : this(SdkTencentSynthesizerFactory, SESSION_IDLE_TIMEOUT_MS)

    companion object {
        /** 默认音色：云晓芙（超自然大模型 2.0 音色，音色列表首位） */
        const val DEFAULT_VOICE_ID = 402000

        /** 官方限制：同一个流式会话中总合成字数不超过 10000 字 */
        internal const val MAX_SESSION_TEXT_LENGTH = 10_000

        /** 单次 process() 发送的文本片段上限（按句边界切分，避免单帧文本过大） */
        internal const val MAX_SEND_CHUNK_LENGTH = 300

        /** 会话空闲超时：握手或等待回调/音频超过该时长未刷新活动时间视为协议挂起 */
        internal const val SESSION_IDLE_TIMEOUT_MS = 30_000L

        internal const val TIMEOUT_ERROR_MESSAGE = "语音合成失败: 合成超时，请检查网络连接"
    }

    private val providerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 网络连接代理：SDK 约定全局唯一即可；按 Provider 实例持有，惰性创建避免仅查询元数据时的开销 */
    private val speechClient: SpeechClient by lazy { SpeechClient() }

    /** SDK 单 SpeechClient 只支持一条活动连接：同实例会话串行，旧会话完全退出后才建立新连接 */
    private val sessionMutex = Mutex()

    /** 当前会话任务：新会话入口先取消，防止旧任务复活 */
    @Volatile
    private var synthesisJob: Job? = null

    @Volatile
    private var currentSynthesizer: TencentSynthesizer? = null

    override val voiceIds: List<String> by lazy {
        loadVoiceIdsFromXml(R.xml.tencent_tts_voices)
    }

    override val fallbackVoiceId: String = DEFAULT_VOICE_ID.toString()

    override val supportedLanguages: Array<String> = arrayOf("zho", "eng")

    override val configLabels: Map<String, Int> = mapOf(
        "app_id" to R.string.tencent_app_id_label,
        "secret_id" to R.string.tencent_secret_id_label,
        "secret_key" to R.string.tencent_secret_key_label
    )

    override fun getAudioConfig(): AudioConfig = AudioConfig.TENCENT_TTS

    /**
     * 腾讯云音色的采样率由 XML 的 "8k/16k/24k" 档位决定；沉浸式朗读要求所有选中
     * 音色最终采样率完全一致，因此能力必须按真实目标音色返回。
     */
    override fun getVoiceOutputCapability(
        config: BaseProviderConfig,
        voiceId: String,
    ): VoiceOutputCapability {
        val realVoiceId = extractRealVoiceName(voiceId) ?: voiceId
        if (realVoiceId.isBlank() || !isVoiceIdCorrect(realVoiceId)) {
            return VoiceOutputCapability.Unsupported(VoiceCapabilityReason.VOICE_UNSUPPORTED)
        }
        return VoiceOutputCapability.Known(
            AudioConfig.createStandard(sampleRate = getSampleRateForVoice(realVoiceId))
        )
    }

    private val voiceSampleRateMap: Map<String, Int> by lazy {
        loadVoiceSampleRatesFromResource()
    }

    private fun loadVoiceSampleRatesFromResource(): Map<String, Int> {
        val context = TalkifyAppHolder.getContext()
        return if (context != null) {
            try {
                val entries = VoiceXmlParser.parse(context, R.xml.tencent_tts_voices)
                val map = mutableMapOf<String, Int>()
                for (entry in entries) {
                    val rate = parseSampleRate(entry.sampleRate)
                    map[entry.id] = rate
                }
                map
            } catch (e: Exception) {
                TtsLogger.e("Failed to load voice sample rates from resource", throwable = e)
                emptyMap()
            }
        } else {
            TtsLogger.w("Context not available, voice sample rates will be empty")
            emptyMap()
        }
    }

    private fun parseSampleRate(sampleRateStr: String): Int {
        // 以整段 "数字+k" 精确匹配（如 8k/16k/24k），取最高支持档位
        return try {
            val rates = sampleRateStr.split("/")
                .mapNotNull { rateStr ->
                    Regex("(\\d+)k").find(rateStr.trim().lowercase())
                        ?.groupValues?.get(1)?.toIntOrNull()?.times(1000)
                }
            rates.maxOrNull() ?: 16000
        } catch (_: Exception) {
            16000
        }
    }

    private fun getSampleRateForVoice(voiceId: String): Int {
        return voiceSampleRateMap[voiceId] ?: 16000
    }

    override fun getProviderId(): String = ProviderIds.TencentCloud.providerId

    override fun getProviderName(): String = ProviderIds.TencentCloud.provider

    /**
     * 流式文本合成接口没有可自定义的 model 字段（音色 ID 决定合成模型），
     * 返回空字符串让配置界面隐藏"模型 ID"项，避免暴露无效配置。
     */
    override fun getDefaultModelId(): String = ""

    override fun synthesize(
        text: String,
        params: SynthesisParams,
        config: BaseProviderConfig,
        listener: TtsSynthesisListener
    ) {
        checkNotReleased()

        val tencentConfig = config as? TencentCloudConfig
        if (tencentConfig == null) {
            logError("Invalid config type, expected TencentCloudConfig")
            listener.onError(TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_PROVIDER_NOT_CONFIGURED))
            return
        }

        if (tencentConfig.appId.isBlank() ||
            tencentConfig.secretId.isBlank() ||
            tencentConfig.secretKey.isBlank()
        ) {
            logError("AppID or SecretID or SecretKey is not configured")
            listener.onError(TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_PROVIDER_NOT_CONFIGURED))
            return
        }

        // SDK 内部以 Integer.valueOf(appId) 解析 AppId，非纯数字会直接抛 NumberFormatException
        if (tencentConfig.appId.trim().toIntOrNull() == null) {
            logError("AppID is not a valid integer: '${tencentConfig.appId}'")
            listener.onError(
                TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_SYNTHESIS_FAILED, "App ID 必须为纯数字")
            )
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

        val configuredVoice = extractRealVoiceName(tencentConfig.voiceId)?.takeIf { it.isNotBlank() }
            ?: voiceIds.firstOrNull() ?: DEFAULT_VOICE_ID.toString()
        val requestedVoiceId = resolveRequestVoiceId(configuredVoice, params)
        // SDK voiceType 为整型：无法解析时请求会回退默认音色，采样率必须与真实请求音色一致
        val realVoiceId = requestedVoiceId.toIntOrNull()?.toString() ?: DEFAULT_VOICE_ID.toString()
        val sampleRate = getSampleRateForVoice(realVoiceId)

        logInfo("Starting synthesis: textLength=${text.length}, voiceId=$realVoiceId, sampleRate=$sampleRate, pitch=${params.pitch}, speechRate=${params.speechRate}")
        logDebug("Audio config: sampleRate=$sampleRate, format=PCM_16BIT, channel=mono")

        // 会话代际：入口取消旧任务并捕获快照，全部回调出口校验（P1-15）
        val session = beginSynthesisSession()
        val previousSynthesizer = currentSynthesizer
        currentSynthesizer = null
        synthesisJob?.cancel()
        if (previousSynthesizer != null) cancelQuietly(previousSynthesizer)

        synthesisJob = providerScope.launch {
            runSynthesis(
                text = text,
                config = tencentConfig,
                params = params,
                voiceId = realVoiceId,
                sampleRate = sampleRate,
                listener = listener,
                session = session,
            )
        }
    }

    private suspend fun runSynthesis(
        text: String,
        config: TencentCloudConfig,
        params: SynthesisParams,
        voiceId: String,
        sampleRate: Int,
        listener: TtsSynthesisListener,
        session: Long,
    ) {
        try {
            var failureMessage: String? = null
            var completed = false
            // 互斥锁只保护 SpeechClient 串行会话，监听器回调统一在锁外触发
            sessionMutex.withLock {
                val sessionTexts = TextChunkSplitter.split(text, MAX_SESSION_TEXT_LENGTH)
                logDebug("Text split into ${sessionTexts.size} streaming session(s)")
                val startedNotified = AtomicBoolean(false)

                for (sessionText in sessionTexts) {
                    if (!isSynthesisSessionActive(session)) return
                    val result = synthesizeSession(
                        sessionText = sessionText,
                        config = config,
                        params = params,
                        voiceId = voiceId,
                        sampleRate = sampleRate,
                        listener = listener,
                        session = session,
                        startedNotified = startedNotified,
                    )
                    when (result) {
                        TencentSessionResult.Completed -> Unit
                        is TencentSessionResult.Failed -> {
                            failureMessage = result.message
                            break
                        }
                        TencentSessionResult.Cancelled -> return
                    }
                }

                completed = failureMessage == null && isSynthesisSessionActive(session)
            }
            val failure = failureMessage
            if (failure != null) {
                reportError(failure, listener, session)
            } else if (completed && isSynthesisSessionActive(session)) {
                listener.onSynthesisCompleted()
                logInfo("Synthesis completed successfully")
            }
        } catch (e: CancellationException) {
            // 取消不是合成错误：stop()/新会话取消旧任务后原样上抛交由协程取消语义收尾
            throw e
        } catch (e: Exception) {
            logError("Unexpected error during synthesis", e)
            reportError("语音合成失败: ${e.message ?: "未知错误"}", listener, session)
        }
    }

    private fun reportError(message: String, listener: TtsSynthesisListener, session: Long) {
        if (!isSynthesisSessionActive(session)) return
        logError(message)
        // 错误即本场终态：先作废会话，防止后续会话循环或迟到回调再发 completed/音频
        invalidateSynthesisSession()
        listener.onError(message)
    }

    /**
     * 在单个 WebSocket 会话内完成一段文本的流式合成。
     *
     * 返回 [TencentSessionResult.Cancelled] 表示会话已被取消/作废（调用方静默退出），
     * 失败原因由调用方统一通过 [reportError] 上报，保证单终态。
     */
    private suspend fun synthesizeSession(
        sessionText: String,
        config: TencentCloudConfig,
        params: SynthesisParams,
        voiceId: String,
        sampleRate: Int,
        listener: TtsSynthesisListener,
        session: Long,
        startedNotified: AtomicBoolean,
    ): TencentSessionResult {
        val request = TencentRequestBuilder.buildRequest(
            params = params,
            voiceId = voiceId.toIntOrNull() ?: DEFAULT_VOICE_ID,
            sampleRate = sampleRate,
        )
        logDebug("Session request: voice=${request.voiceType}, sampleRate=${request.sampleRate}, speed=${request.speed}, volume=${request.volume}")

        val gate = TencentSessionGate()
        val callbacks = object : TencentSynthesisCallbacks {
            override fun onSynthesisStart() {
                gate.touch()
                logDebug("onSynthesisStart: sessionId=${request.sessionId}")
                if (isSynthesisSessionActive(session) && startedNotified.compareAndSet(false, true)) {
                    listener.onSynthesisStarted()
                }
            }

            override fun onAudioData(data: ByteArray) {
                gate.touch()
                if (data.isEmpty() || !isSynthesisSessionActive(session)) return
                logDebug("Received audio chunk: ${data.size} bytes")
                listener.onAudioAvailable(
                    data,
                    sampleRate,
                    getAudioConfig().audioFormat,
                    getAudioConfig().channelCount
                )
            }

            override fun onSynthesisEnd() {
                gate.touch()
                logDebug("onSynthesisEnd: sessionId=${request.sessionId}")
                gate.complete(TencentSessionOutcome.Completed)
            }

            override fun onSynthesisFail(code: Int?, message: String?) {
                gate.touch()
                logError("onSynthesisFail: $message, code=$code")
                gate.complete(
                    TencentSessionOutcome.Failed(TencentErrorParser.friendlyErrorMessage(code, message))
                )
            }

            override fun onSynthesisCancel() {
                gate.touch()
                logDebug("onSynthesisCancel: sessionId=${request.sessionId}")
                gate.complete(TencentSessionOutcome.Failed("语音合成失败: 合成已取消"))
            }

            override fun onConnectionClosed(code: Int, reason: String?) {
                gate.touch()
                logWarning("SDK connection closed: code=$code, reason=$reason")
                gate.complete(TencentSessionOutcome.Failed("语音合成失败: 连接已断开"))
            }
        }

        val credential = Credential(
            config.appId.trim(),
            config.secretId.trim(),
            config.secretKey.trim(),
            "",
        )
        val synthesizer = try {
            createSynthesizer.create(speechClient, credential, request, callbacks)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logError("Failed to create synthesizer", e)
            return TencentSessionResult.Failed(mapSdkException(e))
        }

        if (!isSynthesisSessionActive(session)) {
            cancelQuietly(synthesizer)
            return TencentSessionResult.Cancelled
        }

        currentSynthesizer = synthesizer
        // 登记后复查：stop() 若落在上一检查与登记之间，此时取消并退出，避免继续握手
        if (!isSynthesisSessionActive(session)) {
            cancelQuietly(synthesizer)
            if (currentSynthesizer === synthesizer) currentSynthesizer = null
            return TencentSessionResult.Cancelled
        }
        var completedNormally = false
        try {
            // start(long) 阻塞至 READY/失败/超时；服务端拒绝握手时 SDK 先回调 onSynthesisFail 再释放等待，
            // 握手等待上限与会话空闲超时保持一致（SDK 无参 start() 默认等待 60 s）
            synthesizer.start(sessionIdleTimeoutMs)
            gate.failureMessage()?.let { return TencentSessionResult.Failed(it) }
            if (!isSynthesisSessionActive(session)) return TencentSessionResult.Cancelled

            // 同一会话内持续发送文本：服务端缓存并按标点切句，边合成边回传音频
            for (chunk in TextChunkSplitter.split(sessionText, MAX_SEND_CHUNK_LENGTH)) {
                if (!isSynthesisSessionActive(session)) return TencentSessionResult.Cancelled
                gate.failureMessage()?.let { return TencentSessionResult.Failed(it) }
                synthesizer.process(chunk)
            }

            gate.touch()
            gate.failureMessage()?.let { return TencentSessionResult.Failed(it) }
            synthesizer.stop()

            val outcome = awaitSessionOutcome(gate)
            return when (outcome) {
                TencentSessionOutcome.Completed -> {
                    completedNormally = true
                    TencentSessionResult.Completed
                }
                is TencentSessionOutcome.Failed -> TencentSessionResult.Failed(outcome.message)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logError("Synthesis session failed", e)
            val recorded = gate.failureMessage()
            return TencentSessionResult.Failed(recorded ?: mapSdkException(e))
        } finally {
            if (!completedNormally) {
                // 取消本会话连接（同实例会话串行，此时不会影响其他活动会话）
                cancelQuietly(synthesizer)
            }
            if (isSynthesisSessionActive(session) && currentSynthesizer === synthesizer) {
                currentSynthesizer = null
            }
        }
    }

    private suspend fun awaitSessionOutcome(gate: TencentSessionGate): TencentSessionOutcome {
        val timeoutNanos = sessionIdleTimeoutMs * 1_000_000L
        while (true) {
            gate.currentOutcome?.let { return it }
            // 单调时钟计算空闲时长，避免系统时间被校调时误判超时或永久等待
            val elapsedSinceActivity = System.nanoTime() - gate.lastActivityNanos
            val remainingNanos = timeoutNanos - elapsedSinceActivity
            if (remainingNanos <= 0) {
                logError("Session timed out after ${sessionIdleTimeoutMs}ms without activity")
                return TencentSessionOutcome.Failed(TIMEOUT_ERROR_MESSAGE)
            }
            val remainingMs = (remainingNanos + 999_999L) / 1_000_000L
            val outcome = withTimeoutOrNull(remainingMs) { gate.await() }
            if (outcome != null) return outcome
        }
    }

    private fun cancelQuietly(synthesizer: TencentSynthesizer) {
        try {
            synthesizer.cancel()
        } catch (_: Exception) {
            // 取消用于失败/超时/停止后的资源回收，SDK 侧异常不得覆盖原始终态
        }
    }

    private fun mapSdkException(e: Exception): String {
        return if (e is SynthesizerException) {
            // start(timeout) 超时抛 START_SYNTHESIZER_FAIL 且消息包含 timeout，统一按会话超时口径提示
            if (e.code == -407 && e.message?.contains("timeout", ignoreCase = true) == true) {
                TIMEOUT_ERROR_MESSAGE
            } else {
                TencentErrorParser.friendlyErrorMessage(e.code, e.message)
            }
        } else {
            "语音合成失败: ${e.message ?: "未知错误"}"
        }
    }

    override fun stop() {
        logInfo("Stopping synthesis")
        // 作废当前会话代际：停止后到达的残留回调被出口校验静默丢弃（P1-15）
        invalidateSynthesisSession()
        val synthesizer = currentSynthesizer
        currentSynthesizer = null
        if (synthesizer != null) cancelQuietly(synthesizer)
        synthesisJob?.cancel()
        synthesisJob = null
    }

    override fun release() {
        logInfo("Releasing provider")
        invalidateSynthesisSession()
        val synthesizer = currentSynthesizer
        currentSynthesizer = null
        if (synthesizer != null) cancelQuietly(synthesizer)
        synthesisJob?.cancel()
        synthesisJob = null
        providerScope.cancel()
        super.release()
    }

    override fun isConfigured(config: BaseProviderConfig?): Boolean {
        return isConfiguredAs(config) { c: TencentCloudConfig ->
            c.appId.isNotBlank() && c.secretId.isNotBlank() && c.secretKey.isNotBlank()
        }
    }

    override fun createDefaultConfig(): BaseProviderConfig {
        return TencentCloudConfig()
    }
}

/** 单次流式合成会话句柄（对 SDK `FlowingSpeechSynthesizer` 的最小抽象，隔离 SDK 细节便于测试） */
internal interface TencentSynthesizer {
    /** 建立连接并等待 READY；[timeoutMs] 为握手等待上限 */
    @Throws(Exception::class)
    fun start(timeoutMs: Long)

    @Throws(Exception::class)
    fun process(text: String)

    @Throws(Exception::class)
    fun stop()

    fun cancel()
}

/** 会话回调（已将 SDK 监听器细节归一化：音频拷贝、错误码/消息提取） */
internal interface TencentSynthesisCallbacks {
    fun onSynthesisStart()
    fun onAudioData(data: ByteArray)
    fun onSynthesisEnd()
    fun onSynthesisFail(code: Int?, message: String?)
    fun onSynthesisCancel()
    fun onConnectionClosed(code: Int, reason: String?)
}

/** 创建单次会话的合成器；默认实现绑定腾讯云 SDK，测试可注入假实现 */
internal fun interface TencentSynthesizerFactory {
    @Throws(Exception::class)
    fun create(
        speechClient: SpeechClient,
        credential: Credential,
        request: FlowingSpeechSynthesizerRequest,
        callbacks: TencentSynthesisCallbacks,
    ): TencentSynthesizer
}

/**
 * SDK 默认工厂：使用 Provider 实例传入的 [SpeechClient] 创建官方合成器。
 *
 * `SpeechClient` 内部仅持有一条 WebSocket 连接，由 Provider 的 `sessionMutex`
 * 保证同一实例同一时刻只有一个活动会话；不同 Provider 实例各自持有独立客户端。
 */
internal object SdkTencentSynthesizerFactory : TencentSynthesizerFactory {
    override fun create(
        speechClient: SpeechClient,
        credential: Credential,
        request: FlowingSpeechSynthesizerRequest,
        callbacks: TencentSynthesisCallbacks,
    ): TencentSynthesizer {
        val listener = object : FlowingSpeechSynthesizerListener() {
            override fun onSynthesisStart(response: SpeechSynthesizerResponse?) {
                callbacks.onSynthesisStart()
            }

            override fun onSynthesisEnd(response: SpeechSynthesizerResponse?) {
                callbacks.onSynthesisEnd()
            }

            override fun onAudioResult(buffer: ByteBuffer?) {
                if (buffer == null || !buffer.hasRemaining()) return
                val data = ByteArray(buffer.remaining())
                buffer.get(data)
                callbacks.onAudioData(data)
            }

            override fun onTextResult(response: SpeechSynthesizerResponse?) {
                // 未开启时间戳（EnableSubtitle=false），文本结果不参与朗读链路
            }

            override fun onSynthesisCancel() {
                callbacks.onSynthesisCancel()
            }

            override fun onSynthesisFail(response: SpeechSynthesizerResponse?) {
                callbacks.onSynthesisFail(response?.code, response?.message)
            }

            override fun onClose(code: Int, reason: String?) {
                super.onClose(code, reason)
                callbacks.onConnectionClosed(code, reason)
            }
        }
        val synthesizer = FlowingSpeechSynthesizer(speechClient, credential, request, listener)
        return object : TencentSynthesizer {
            override fun start(timeoutMs: Long) = synthesizer.start(timeoutMs)
            override fun process(text: String) = synthesizer.process(text)
            override fun stop() = synthesizer.stop()
            override fun cancel() {
                synthesizer.cancel()
            }
        }
    }
}

/** 腾讯云流式合成请求构建（纯映射，无网络与线程副作用） */
internal object TencentRequestBuilder {
    fun buildRequest(
        params: SynthesisParams,
        voiceId: Int,
        sampleRate: Int,
    ): FlowingSpeechSynthesizerRequest {
        val request = FlowingSpeechSynthesizerRequest()
        request.codec = "pcm"
        request.sampleRate = sampleRate
        request.voiceType = voiceId
        request.enableSubtitle = false
        // EmotionCategory/EmotionIntensity 仅多情感音色支持；当前音色列表均为中性，不传由服务端取默认
        request.sessionId = UUID.randomUUID().toString()
        request.speed = TencentParamMapper.convertSpeechRate(params.speechRate)
        request.volume = TencentParamMapper.convertVolume(params.volume)
        return request
    }
}

private sealed interface TencentSessionResult {
    data object Completed : TencentSessionResult
    data class Failed(val message: String) : TencentSessionResult
    data object Cancelled : TencentSessionResult
}

private sealed interface TencentSessionOutcome {
    data object Completed : TencentSessionOutcome
    data class Failed(val message: String) : TencentSessionOutcome
}

/** 会话终态闸门：回调线程写入终态，协程等待；所有回调刷新活动时间用于空闲超时判定 */
private class TencentSessionGate {
    private val terminal = CompletableDeferred<Unit>()
    private val outcomeRef = AtomicReference<TencentSessionOutcome?>(null)

    @Volatile
    var lastActivityNanos: Long = System.nanoTime()
        private set

    val currentOutcome: TencentSessionOutcome?
        get() = outcomeRef.get()

    fun touch() {
        lastActivityNanos = System.nanoTime()
    }

    fun complete(outcome: TencentSessionOutcome) {
        if (outcomeRef.compareAndSet(null, outcome)) {
            terminal.complete(Unit)
        }
    }

    fun failureMessage(): String? = (currentOutcome as? TencentSessionOutcome.Failed)?.message

    suspend fun await(): TencentSessionOutcome {
        terminal.await()
        return outcomeRef.get() ?: TencentSessionOutcome.Failed("语音合成失败: 会话状态异常")
    }
}
