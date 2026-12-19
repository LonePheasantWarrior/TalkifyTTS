package com.github.lonepheasantwarrior.talkify.service.provider

import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProxyConfigurable
import com.github.lonepheasantwarrior.talkify.infrastructure.provider.ProviderHttpClients
import com.github.lonepheasantwarrior.talkify.infrastructure.provider.sharedOkHttpClient
import com.github.lonepheasantwarrior.talkify.service.TtsErrorCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * HTTP 流式合成供应商模板基类
 *
 * 适用于「单块文本一次 HTTP 请求、响应体内嵌音频数据」的供应商
 * （如火山引擎、小米 MiMo）。基类统一负责：
 * - 合成入口校验（配置/空文本/可读文本）与文本分块
 * - 分块预取流水线（见 [ChunkPipelineExecutor]）：当前块音频流式传输时，
 *   后续块请求已在服务端排队，消除块间网络往返空窗；音频严格按块序 flush
 * - OkHttp 连接池共享、请求级取消（stop/release）
 * - 首个音频块时触发 [TtsSynthesisListener.onSynthesisStarted]
 *
 * 子类只需实现差异化部分：
 * - [validateConfig]：配置校验
 * - [buildHttpRequest]：单块请求构建
 * - [processStreamResponse]：流式响应解析（经 [emitAudio] 回传音频）
 * - [mapHttpError]：HTTP 错误响应体 → 用户可读消息
 * - [chunkMaxLength] / [defaultAudioConfig] 等元数据
 *
 * @param callbackDispatcher 监听器回调派发器，默认使用共享后台调度器，测试可注入。
 */
abstract class HttpStreamingTtsProvider(
    callbackDispatcher: CoroutineDispatcher? = null
) : AbstractTtsProvider() {

    // 每个实例独立串行派发：预取错误不能与在途 PCM 同时回调，网络读取仍在 IO 并行。
    protected val callbackDispatcher: CoroutineDispatcher =
        callbackDispatcher ?: synthesisCallbackDispatcher.limitedParallelism(1)

    /** 单块文本最大字符数 */
    protected abstract val chunkMaxLength: Int

    /** 校验配置是否可发起合成；返回错误消息，null 表示通过 */
    abstract override fun validateConfig(config: BaseProviderConfig): String?

    /** 构建单块文本的流式 HTTP 请求 */
    protected abstract fun buildHttpRequest(
        text: String,
        config: BaseProviderConfig,
        params: SynthesisParams
    ): Request

    /**
     * 处理流式响应；返回该块是否成功。
     * 音频数据必须通过 [emitAudio] 回传：流水线模式下它会写入块缓冲并
     * 由流水线按序 flush，保证跨块音频顺序。
     */
    abstract suspend fun processStreamResponse(
        response: Response,
        chunkIndex: Int,
        config: BaseProviderConfig,
        params: SynthesisParams,
        listener: TtsSynthesisListener
    ): Boolean

    /** HTTP 非 2xx 时将错误响应体解析为用户可读消息 */
    protected abstract fun mapHttpError(errorBody: String): String

    private val httpClients by lazy { ProviderHttpClients() }

    protected open fun httpClientFor(config: BaseProviderConfig): OkHttpClient =
        if (config is ProxyConfigurable) httpClients.forProxy(config) else sharedOkHttpClient

    /** 与请求构建使用同一 URL 解析器，拒绝无效地址及明文协议的非标准写法。 */
    protected fun validateHttpsEndpoint(apiUrl: String): String? {
        if (apiUrl.isBlank()) return null
        val url = apiUrl.trim().toHttpUrlOrNull() ?: return "API 地址无效，请填写完整的 https:// 地址"
        return if (url.isHttps) null else "系统安全策略禁止明文 HTTP 端点，请改用 https:// 地址"
    }

    // ==================== 共享设施 ====================

    private val providerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var isCancelled = false

    // 仅串行化会话切换；网络 I/O 和监听器回调均在锁外。
    private val sessionLock = Any()
    private var synthesisJob: Job? = null

    final override fun synthesize(
        text: String,
        params: SynthesisParams,
        config: BaseProviderConfig,
        listener: TtsSynthesisListener
    ) {
        checkNotReleased()

        val validationError = validateConfig(config)
        if (validationError != null) {
            logError("Config validation failed: $validationError")
            listener.onError(validationError)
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

        logInfo("Starting synthesis: textLength=${text.length}, pitch=${params.pitch}, speechRate=${params.speechRate}")
        logDebug("Audio config: ${defaultAudioConfig.getFormatDescription()}")

        synchronized(sessionLock) {
            checkNotReleased()
            val session = beginSynthesisSession()
            isCancelled = false
            synthesisJob?.cancel()
            // 预取留在 IO 池，不被串行的播放回调阻塞。
            synthesisJob = providerScope.launch {
                val guarded = SessionListener(session, listener, coroutineContext.job)
                try {
                    // 纯标点独立成块时不发请求，避免把空响应误报为失败。
                    val chunks = TextChunkSplitter.split(text, chunkMaxLength)
                    val readable = if (chunks.size == 1) chunks else chunks.filter(::containsReadableText)
                    logDebug("Text split into ${readable.size} chunks")
                    synthesizePipelined(readable, config, params, guarded)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (guarded.active) {
                        logError("Synthesis error", e)
                        withContext(callbackDispatcher) { guarded.onError(TtsErrorMessages.synthesisFailed()) }
                    }
                }
            }
        }
    }

    override fun stop() {
        synchronized(sessionLock) {
            isCancelled = true
            invalidateSynthesisSession()
            synthesisJob?.cancel()
            synthesisJob = null
        }
    }

    override fun release() {
        synchronized(sessionLock) {
            isCancelled = true
            super.release()
            providerScope.cancel()
            synthesisJob = null
        }
    }

    /**
     * 供子类回传音频数据。
     *
     * 流水线模式下写入当前块缓冲（fetch 协程挂起于背压水位），由流水线
     * 按块序 flush；首个音频块自动触发 onSynthesisStarted。
     * 写入通道与帧对齐器均经协程上下文传递（[AudioSinkElement] /
     * [PcmAlignmentElement]），并发 fetch 天然隔离。
     *
     * HTTP 响应体按任意字节边界分块，可能切断采样帧。此处统一经
     * [PcmFrameAssembler] 只输出完整帧，避免下游 AudioTrack 丢弃尾字节后
     * 全部样本错位（持续刺耳噪声）。
     */
    protected suspend fun emitAudio(audioData: ByteArray, listener: TtsSynthesisListener) {
        val context = currentCoroutineContext()
        val aligned = context[PcmAlignmentElement]?.assembler?.feed(audioData) ?: audioData
        if (aligned.isEmpty()) return

        val sink = context[AudioSinkElement]
        if (sink != null) {
            sink.send(aligned)
            return
        }

        // 无 sink 回退：当前编排下不可达——fetch 协程恒在注入 AudioSinkElement 的
        // 上下文内启动（ChunkPipelineExecutor）。刻意保留为防御分支（N11 注释固化）：
        // 子类若绕过流水线直接调用 emitAudio（如单块直连路径实验），仍能得到正确的
        // 直投监听器行为而非静默丢失
        withContext(callbackDispatcher) {
            listener.onSynthesisStarted()
            val audioConfig = defaultAudioConfig
            listener.onAudioAvailable(
                aligned,
                audioConfig.sampleRate,
                audioConfig.audioFormat,
                audioConfig.channelCount
            )
        }
    }

    // ==================== 流水线合成 ====================

    /** 供子类的阻塞读取循环判断当前监听器所属会话是否仍有效（新会话/停止后及时退出） */
    protected fun TtsSynthesisListener.isStreamSessionActive(): Boolean =
        (this as? SessionListener)?.active ?: !isCancelled

    /** 预取失败、正常完成与兜底错误共享同一终态，不能覆盖另一会话。 */
    private inner class SessionListener(
        private val session: Long,
        private val delegate: TtsSynthesisListener,
        private val job: Job,
    ) : TtsSynthesisListener by delegate {
        private val terminal = AtomicBoolean()
        val active: Boolean get() = job.isActive && !terminal.get() && !isCancelled && isSynthesisSessionActive(session)

        private val started = AtomicBoolean()

        override fun onSynthesisStarted() {
            if (active && started.compareAndSet(false, true)) delegate.onSynthesisStarted()
        }

        override fun onAudioAvailable(
            audioData: ByteArray,
            sampleRate: Int,
            audioFormat: Int,
            channelCount: Int,
        ) {
            if (active) delegate.onAudioAvailable(audioData, sampleRate, audioFormat, channelCount)
        }

        override fun onError(error: String) {
            if (active && terminal.compareAndSet(false, true)) {
                // 预取也可能先报错。只取消本次合成，不能误伤回调中新启动的会话。
                job.cancel()
                delegate.onError(error)
            }
        }

        override fun onSynthesisCompleted() {
            if (active && terminal.compareAndSet(false, true)) {
                delegate.onSynthesisCompleted()
                logInfo("Synthesis completed successfully")
            }
        }
    }

    private suspend fun synthesizePipelined(
        chunks: List<String>,
        config: BaseProviderConfig,
        params: SynthesisParams,
        listener: SessionListener,
    ) {
        val executor = ChunkPipelineExecutor()

        val allSucceeded = executor.execute(
            chunkCount = chunks.size,
            isCancelled = { !listener.active },
            fetch = { index, sink ->
                var hasAudio = false
                val frames = PcmFrameAssembler(defaultAudioConfig.frameSizeBytes)
                // 每块 HTTP 响应独立成流：帧对齐器随 fetch 协程隔离，
                // 并发预取不会互相串扰
                withContext(
                    Dispatchers.IO +
                        AudioSinkElement { data ->
                            sink(data)
                            hasAudio = true
                        } +
                        PcmAlignmentElement(frames)
                ) {
                    val success = fetchChunk(chunks[index], index, config, params, listener)
                    success && hasAudio
                }
            },
            emit = { data ->
                // 过期会话的残留音频静默丢弃：取消是协作式的，旧协程在取消
                // 信号生效前可能已产出音频（P1-15）
                if (listener.active) {
                    withContext(callbackDispatcher) {
                        listener.onSynthesisStarted()
                        val audioConfig = defaultAudioConfig
                        listener.onAudioAvailable(
                            data,
                            audioConfig.sampleRate,
                            audioConfig.audioFormat,
                            audioConfig.channelCount
                        )
                    }
                }
            }
        )

        withContext(callbackDispatcher) {
            if (allSucceeded) listener.onSynthesisCompleted()
            else listener.onError(TtsErrorMessages.synthesisFailed())
        }
    }

    /**
     * 拉取单块文本：发起 HTTP 请求并流式解析响应。
     * 音频数据经子类 [processStreamResponse] → [emitAudio] 写入当前块缓冲。
     * [listener] 用于错误出口的会话代际校验——stop() 后被取消的在飞请求会以
     * IOException 形态抵达此处，旧会话的错误不得上报给监听器（P1-15 契约闭环）
     */
    private suspend fun fetchChunk(
        text: String,
        chunkIndex: Int,
        config: BaseProviderConfig,
        params: SynthesisParams,
        listener: SessionListener
    ): Boolean {
        try {
            val request = buildHttpRequest(text, config, params)

            // 地址路径、查询参数和任意请求/响应头都可能携带凭据或私有音色 ID。
            logDebug("HTTP request host: ${request.url.host}")
            val call = httpClientFor(config).newCall(request)
            // execute() 与响应体读取都是阻塞操作。用一个无协程体的子 Job 绑定 Call，
            // 让流水线淘汰预取块、替换会话和 stop 都能立即中断 I/O，而不是等读超时。
            val lifetime = Job(currentCoroutineContext().job)
            lifetime.invokeOnCompletion { cause -> if (cause != null) call.cancel() }

            try {
                if (!lifetime.isActive || !listener.active) return false
                // use{} 收拢 Response 生命周期：成功路径的关闭不再依赖子类自觉，
                // body-null 早退与异常路径不再泄漏连接（P2-B1）
                val response = call.execute()
                response.use { resp ->
                    if (!resp.isSuccessful) {
                        val errorBody = resp.peekBody(MAX_ERROR_BODY_BYTES).string()
                        logError("HTTP error: ${resp.code}")

                        val errorMessage = mapHttpError(errorBody)
                        if (listener.active) {
                            withContext(callbackDispatcher) {
                                listener.onError(errorMessage)
                            }
                        }
                        return false
                    }

                    logDebug("HTTP Response Code: ${resp.code}")
                    return processStreamResponse(resp, chunkIndex, config, params, listener)
                }
            } finally {
                lifetime.complete()
            }
        } catch (e: SocketTimeoutException) {
            logError("Network timeout", e)
            if (listener.active) {
                withContext(callbackDispatcher) {
                    listener.onError(TtsErrorMessages.networkTimeout())
                }
            }
            return false
        } catch (e: IOException) {
            // 仅 isCancelled 判定不够：stop→synthesize 交错时新会话入口会把 isCancelled
            // 复位为 false，旧会话被取消的在飞请求会误报为网络错误——以会话代际为准
            if (listener.active) {
                logError("Network error", e)
                withContext(callbackDispatcher) {
                    listener.onError(TtsErrorMessages.networkUnavailable())
                }
            }
            return false
        } catch (e: CancellationException) {
            // 协程取消（stop/release）不是合成错误，必须原样重抛由取消机制处理
            throw e
        } catch (e: Exception) {
            logError("Unexpected error during synthesis", e)
            if (listener.active) {
                withContext(callbackDispatcher) {
                    listener.onError(TtsErrorMessages.synthesisFailed())
                }
            }
            return false
        }
    }
}

/** 通用网络/合成错误消息（取自 [TtsErrorCode] 的统一文案） */
internal object TtsErrorMessages {
    fun networkTimeout(): String = TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_NETWORK_TIMEOUT)

    fun networkUnavailable(): String = TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_NETWORK_UNAVAILABLE)

    fun synthesisFailed(): String = TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_SYNTHESIS_FAILED)
}

// 网关错误页或异常大响应不应整体载入内存。
private const val MAX_ERROR_BODY_BYTES = 64L * 1024

/**
 * 音频写入通道的协程上下文元素：
 * 将当前块的音频 sink 沿 fetch 协程传递给子类的 [HttpStreamingTtsProvider.emitAudio] 调用
 */
internal class AudioSinkElement(
    val send: suspend (ByteArray) -> Unit
) : kotlin.coroutines.AbstractCoroutineContextElement(AudioSinkElement) {
    companion object Key : kotlin.coroutines.CoroutineContext.Key<AudioSinkElement>
}

/**
 * PCM 帧对齐器的协程上下文元素：
 * 每个 fetch 协程持有独立实例，[HttpStreamingTtsProvider.emitAudio] 据此
 * 跨网络分块拼接不足一帧的尾字节
 */
internal class PcmAlignmentElement(
    val assembler: PcmFrameAssembler
) : kotlin.coroutines.AbstractCoroutineContextElement(PcmAlignmentElement) {
    companion object Key : kotlin.coroutines.CoroutineContext.Key<PcmAlignmentElement>
}
