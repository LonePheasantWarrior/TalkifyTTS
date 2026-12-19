package com.github.lonepheasantwarrior.talkify.service.provider.impl

import android.speech.tts.Voice
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.AzureConfig
import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.service.TtsErrorCode
import com.github.lonepheasantwarrior.talkify.service.TtsLanguages
import com.github.lonepheasantwarrior.talkify.service.provider.AbstractTtsProvider
import com.github.lonepheasantwarrior.talkify.service.provider.AudioConfig
import com.github.lonepheasantwarrior.talkify.service.provider.AzureDrm
import com.github.lonepheasantwarrior.talkify.service.provider.AzureParamMapper
import com.github.lonepheasantwarrior.talkify.service.provider.Mp3StreamDecoder
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import com.github.lonepheasantwarrior.talkify.service.provider.TtsSynthesisListener
import com.github.lonepheasantwarrior.talkify.service.provider.TtsVoiceDiscovery
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceCapabilityReason
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceOutputCapability
import com.github.lonepheasantwarrior.talkify.service.provider.isValidWssEndpoint
import com.github.lonepheasantwarrior.talkify.service.provider.synthesisCallbackDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.Random
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * 微软语音合成供应商实现
 *
 * 继承 [AbstractTtsProvider]，实现 TTS 供应商接口
 * 支持真正的流式音频合成，边接收边播放
 *
 * 核心优化：
 * 1. 跨 synthesize() 调用复用同一条 WebSocket 长连接，消除重复握手延迟
 * 2. 请求流水线（Pipelining）：提前发送下一个 chunk 的 SSML 请求，
 *    让服务端在当前 chunk 音频传输期间就开始处理下一个 chunk，
 *    将 chunk 间的间隔从 ~3s 降低到 <1s
 *
 * 供应商：Azure
 */
class AzureProvider : AbstractTtsProvider() {

    companion object {
        private const val BASE_URL = "speech.platform.bing.com/consumer/speech/synthesize/readaloud"
        const val DEFAULT_WSS_URL =
            "wss://$BASE_URL/edge/v1?TrustedClientToken=${AzureDrm.TRUSTED_CLIENT_TOKEN}"
        private const val CHROMIUM_FULL_VERSION = "143.0.3650.75"
        private const val CHROMIUM_MAJOR_VERSION = "143"

        /**
         * DRM 令牌版本串。`2-` 前缀对应微软已启用的 Sec-MS-GEC v2；
         * 版本 1 与旧版令牌会被服务端以 403 拒绝（令牌由 [AzureDrm] 生成）。
         */
        private const val SEC_MS_GEC_VERSION = "2-$CHROMIUM_FULL_VERSION"

        private const val DEFAULT_VOICE = "zh-CN-XiaoxiaoNeural"
        private const val MAX_TEXT_LENGTH = 4096
        private const val PIPE_BUFFER_SIZE = 65536 // 64KB 扩容管道，防止 OkHttp 接收线程阻塞拖慢网络

        /** 连接空闲超时时间（毫秒），超过此时间未使用则主动关闭连接释放资源 */
        private const val CONNECTION_IDLE_TIMEOUT_MS = 60_000L

        /**
         * 预取窗口大小：同时在服务端排队处理的 chunk 数量
         * 设为 3 表示当前 chunk 正在接收音频时，后续 2 个 chunk 已经在服务端排队/处理中
         * 更大的窗口确保服务端始终有待处理的请求，消除 chunk 间的等待间隔
         */
        private const val PREFETCH_WINDOW = 3

        private val random = Random()

        private fun generateMuid(): String {
            val bytes = ByteArray(16)
            random.nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it).uppercase(Locale.US) }
        }

        private fun getHeadersWithMuid(): Map<String, String> {
            return mapOf(
                "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/$CHROMIUM_MAJOR_VERSION.0.0.0 Safari/537.36 " +
                        "Edg/$CHROMIUM_MAJOR_VERSION.0.0.0",
                "Accept-Encoding" to "gzip, deflate, br, zstd",
                "Accept-Language" to "en-US,en;q=0.9",
                "Pragma" to "no-cache",
                "Cache-Control" to "no-cache",
                "Origin" to "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold",
                "Sec-WebSocket-Version" to "13",
                "Cookie" to "muid=${generateMuid()};"
            )
        }

        /** UTC 时间格式化器（线程安全，可跨线程复用）；OkHttp 回调线程与合成协程共用 */
        private val utcDateTimeFormatter: DateTimeFormatter =
            DateTimeFormatter.ofPattern(
                "EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'",
                Locale.US
            ).withZone(ZoneOffset.UTC)

        private fun dateToString(): String {
            return utcDateTimeFormatter.format(Instant.now())
        }

        private fun connectId(): String {
            return UUID.randomUUID().toString().replace("-", "")
        }

        private fun mkssml(voice: String, rate: String, volume: String, pitch: String, text: String): String {
            return "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='en-US'>" +
                    "<voice name='$voice'>" +
                    "<prosody pitch='$pitch' rate='$rate' volume='$volume'>" +
                    escapeXml(text) +
                    "</prosody>" +
                    "</voice>" +
                    "</speak>"
        }

        private fun escapeXml(text: String): String {
            return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;")
        }

        private fun ssmlHeadersPlusData(requestId: String, timestamp: String, ssml: String): String {
            return "X-RequestId:$requestId\r\n" +
                    "Content-Type:application/ssml+xml\r\n" +
                    "X-Timestamp:${timestamp}Z\r\n" +
                    "Path:ssml\r\n\r\n" +
                    ssml
        }

        private fun removeIncompatibleCharacters(text: String): String {
            val chars = text.toCharArray()
            for (i in chars.indices) {
                val code = chars[i].code
                if ((code in 0..8) || (code in 11..12) || (code in 14..31)) {
                    chars[i] = ' '
                }
            }
            return String(chars)
        }

        private fun splitTextByByteLength(text: String): List<String> {
            val chunks = mutableListOf<String>()
            val utf8Bytes = text.toByteArray(Charsets.UTF_8)
            var offset = 0
            while (offset < utf8Bytes.size) {
                var end = min(offset + MAX_TEXT_LENGTH, utf8Bytes.size)
                end = findSafeUtf8SplitPoint(utf8Bytes, end)
                end = findBestSplitPoint(utf8Bytes, offset, end)
                if (end <= offset) {
                    end = min(offset + MAX_TEXT_LENGTH, utf8Bytes.size)
                    end = findSafeUtf8SplitPoint(utf8Bytes, end)
                }
                val chunk = String(utf8Bytes, offset, end - offset, Charsets.UTF_8).trim()
                if (chunk.isNotEmpty()) {
                    chunks.add(chunk)
                }
                offset = end
            }
            return chunks
        }

        /**
         * 找到不会切断多字节 UTF-8 字符的安全切分点。
         *
         * [String] 构造器对非法 UTF-8 序列采用替换（U+FFFD）而非抛异常语义，
         * 无法用 try/catch 检测边界；改为直接检查 [end] 前最后一个字节：
         * 若落在多字节序列的中间，则回退到该序列的首字节处切分。
         */
        private fun findSafeUtf8SplitPoint(bytes: ByteArray, end: Int): Int {
            if (end <= 0) return 0
            // 从 end-1 向前回退，跳过 UTF-8 续字节（10xxxxxx），定位当前序列首字节
            var lead = end - 1
            while (lead >= 0 && (bytes[lead].toInt() and 0xC0) == 0x80) lead--
            if (lead < 0) return end
            val firstByte = bytes[lead].toInt() and 0xFF
            val charLength = when {
                firstByte and 0x80 == 0 -> 1
                firstByte and 0xE0 == 0xC0 -> 2
                firstByte and 0xF0 == 0xE0 -> 3
                firstByte and 0xF8 == 0xF0 -> 4
                else -> return end
            }
            return if (lead + charLength <= end) end else lead
        }

        private fun findBestSplitPoint(bytes: ByteArray, start: Int, end: Int): Int {
            var splitAt = lastIndexOfByte(bytes, '\n'.code.toByte(), start, end)
            if (splitAt >= start) {
                return splitAt + 1
            }
            splitAt = lastIndexOfByte(bytes, ' '.code.toByte(), start, end)
            if (splitAt >= start) {
                return splitAt + 1
            }
            return end
        }

        /** 在 [start, end) 范围内从后向前查找指定字节，未找到返回 -1 */
        private fun lastIndexOfByte(bytes: ByteArray, needle: Byte, start: Int, end: Int): Int {
            for (i in end - 1 downTo start) {
                if (bytes[i] == needle) return i
            }
            return -1
        }
    }

    // ==================== 持久化 WebSocket 连接 ====================

    // 连接、端点及空闲计时器均在同一把锁下交接；回调只访问其所属连接的绑定。
    private val connectionMutex = Mutex()
    private var persistentWebSocket: WebSocket? = null
    private var persistentListener: PersistentWebSocketListener? = null
    private var idleTimeoutJob: Job? = null
    private var currentApiUrl: String = DEFAULT_WSS_URL

    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS) // 心跳保活，防止中间网络设备超时断连
        .build()

    private val providerJob = SupervisorJob()
    private val providerScope = CoroutineScope(Dispatchers.IO + providerJob)

    private var synthesisJob: Job? = null

    init {
        // DNS 预热：前置网络层握手准备，显著降低首次合成请求时的 DNS 解析延迟
        providerScope.launch {
            try {
                java.net.InetAddress.getByName("speech.platform.bing.com")
            } catch (_: Exception) {
                // 忽略预热异常，不影响主流程
            }
        }
    }

    override fun getProviderId(): String = ProviderIds.Azure.providerId
    override fun getProviderName(): String = ProviderIds.Azure.displayName
    override fun getDefaultModelId(): String = ProviderIds.Azure.defaultModelId

    override fun getDefaultApiUrl(): String = DEFAULT_WSS_URL

    override fun validateConfig(config: BaseProviderConfig): String? {
        if (config !is AzureConfig) {
            return TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_PROVIDER_NOT_CONFIGURED)
        }
        val endpoint = config.apiUrl.trim().ifBlank { DEFAULT_WSS_URL }
        if (!isValidWssEndpoint(endpoint)) {
            return "接口地址无效：请使用 wss:// 开头的 WebSocket 地址"
        }
        return null
    }

    @Synchronized
    override fun synthesize(
        text: String, params: SynthesisParams, config: BaseProviderConfig, listener: TtsSynthesisListener
    ) {
        checkNotReleased()

        val validationError = validateConfig(config)
        if (validationError != null) {
            logError("Config validation failed: $validationError")
            listener.onError(validationError)
            return
        }
        val msConfig = config as AzureConfig

        val cleanedText = removeIncompatibleCharacters(text)
        val textChunks = splitTextByByteLength(cleanedText)

        if (textChunks.isEmpty()) {
            logWarning("待朗读文本内容为空")
            listener.onSynthesisCompleted()
            return
        }

        logInfo("Starting Microsoft TTS synthesis: textLength=${text.length}, chunks=${textChunks.size}")

        val session = beginSynthesisSession()
        synthesisJob?.cancel()
        synthesisJob = providerScope.launch(synthesisCallbackDispatcher) {
            if (!isSynthesisSessionActive(session)) return@launch
            try {
                listener.onSynthesisStarted()
                processChunks(textChunks, params, msConfig, listener, session)
                if (finishSynthesisSession(session)) listener.onSynthesisCompleted()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (finishSynthesisSession(session)) {
                    logError("Synthesis error", e)
                    listener.onError("合成失败：${e.message}")
                }
            }
        }
    }

    /**
     * 流水线式处理多个 chunk —— 零间隔版本
     *
     * 核心思路：
     * - 活跃 chunk（队列头部）的音频在 OkHttp 回调线程上直接写入管道，零延迟
     * - 预取 chunk 的音频暂存到内存缓冲区
     * - 当活跃 chunk 收到 turn.end 时，下一个 chunk 立即被提升为活跃，
     *   其已缓冲的音频在同一个回调中被一次性 drain 到管道，后续音频也直接写入
     * - 整个提升 + drain 过程发生在 OkHttp 回调线程内，不经过协程调度，
     *   消除了之前 deferred.await() → flushChunkAudio() 的协程切换延迟
     *
     * processChunks 协程只负责：发送 SSML 请求 + 等待所有 chunk 完成 + 资源清理
     */
    private suspend fun processChunks(
        chunks: List<String>,
        params: SynthesisParams,
        config: AzureConfig,
        listener: TtsSynthesisListener,
        session: Long
    ) {
        val pipedOutputStream = PipedOutputStream()
        val pipedInputStream = PipedInputStream(pipedOutputStream, PIPE_BUFFER_SIZE)

        val requestIds = chunks.map { connectId() }
        val stream = AzureStreamSession(requestIds, pipedOutputStream) { isSynthesisSessionActive(session) }
        val decodeJob = providerScope.launch(synthesisCallbackDispatcher) {
            decodeMp3Stream(pipedInputStream, listener, session)
        }
        var completed = false
        try {
            val endpoint = config.apiUrl.trim().ifBlank { DEFAULT_WSS_URL }
            val socket = getOrCreateConnection(session, endpoint, stream)
            val voice = resolveRequestVoiceId(config.voiceId, params).ifEmpty { DEFAULT_VOICE }
            val rate = AzureParamMapper.convertRate(params.speechRate)
            val volume = AzureParamMapper.convertVolume(params.volume)
            val pitch = AzureParamMapper.convertPitch(params.pitch)

            // 一次填满窗口，每消费一块补发一块。
            var next = 0
            for (index in chunks.indices) {
                while (next < chunks.size && next - index < PREFETCH_WINDOW) {
                    if (!isSynthesisSessionActive(session)) return
                    sendSsmlMessageWithId(socket, session, requestIds[next], voice, rate, volume, pitch, chunks[next])
                    next++
                }
                stream.await(index)
            }
            completed = true
        } finally {
            // 即使取消也要释放归本次朗读所有的连接绑定，不能清理后继请求的管道。
            try {
                pipedOutputStream.close()
            } catch (_: java.io.IOException) {
                // 已断开的管道不应阻止连接解绑。
            }
            withContext(NonCancellable) {
                connectionMutex.withLock {
                    if (persistentListener?.binding?.detach(stream) == true) {
                        if (completed) scheduleIdleTimeout() else closeConnectionInternal()
                    }
                }
                decodeJob.join()
            }
        }
    }

    // ==================== 持久化连接管理 ====================

    private suspend fun getOrCreateConnection(
        session: Long,
        endpoint: String,
        stream: AzureStreamSession,
    ): WebSocket = connectionMutex.withLock {
        if (!isSynthesisSessionActive(session)) throw CancellationException()
        idleTimeoutJob?.cancel()
        idleTimeoutJob = null

        val existing = persistentWebSocket
        if (existing != null && endpoint == currentApiUrl && persistentListener?.binding?.attach(stream) == true) {
            return@withLock existing
        }

        // 中断的合成可能还有大量响应在路上；仅复用已正常排空的连接。
        closeConnectionInternal()
        currentApiUrl = endpoint
        val listener = PersistentWebSocketListener()
        check(listener.binding.attach(stream))
        val socket = openWebSocket(listener)
        if (!isSynthesisSessionActive(session)) {
            socket.cancel()
            throw CancellationException()
        }
        persistentWebSocket = socket
        persistentListener = listener
        socket
    }

    /**
     * 打开新的 WebSocket 连接并等待握手完成
     */
    private suspend fun openWebSocket(listener: PersistentWebSocketListener): WebSocket {
        val connectionId = connectId()
        // 自定义 URL 可能不带查询串：无条件用 "&" 拼接会把参数沦为路径的一部分（P2-B16）
        val separator = if (currentApiUrl.contains('?')) "&" else "?"
        val url = "$currentApiUrl${separator}ConnectionId=$connectionId" +
                "&Sec-MS-GEC=${AzureDrm.generateSecMsGecV2()}&Sec-MS-GEC-Version=$SEC_MS_GEC_VERSION"

        val requestBuilder = Request.Builder().url(url)
        getHeadersWithMuid().forEach { (key, value) ->
            requestBuilder.addHeader(key, value)
        }

        // 捕获 newWebSocket 返回值：握手窗口期协程被取消（stop/release/120s 兜底）时，
        // awaitConnection 抛出而 persistentWebSocket 尚未赋值，握手中的连接将无持有者
        // 去 close，还被 pingInterval 长期保活——取消路径显式 cancel 该连接（P2-B17）
        val webSocket = client.newWebSocket(requestBuilder.build(), listener)
        try {
            return listener.awaitConnection()
        } catch (e: Throwable) {
            webSocket.cancel()
            throw e
        }
    }

    /** 仅在持有 connectionMutex 时登记。定时器醒来后必须重新核实所有权。 */
    private fun scheduleIdleTimeout() {
        idleTimeoutJob?.cancel()
        idleTimeoutJob = providerScope.launch {
            kotlinx.coroutines.delay(CONNECTION_IDLE_TIMEOUT_MS)
            val timer = coroutineContext[Job]
            connectionMutex.withLock {
                if (idleTimeoutJob === timer) closeConnectionInternal()
            }
        }
    }

    private fun closeConnectionInternal() {
        idleTimeoutJob?.cancel()
        idleTimeoutJob = null
        persistentWebSocket?.close(1000, "Done")
        persistentWebSocket = null
        persistentListener = null
    }

    private inner class PersistentWebSocketListener : WebSocketListener() {
        val binding = AzureStreamBinding()
        private val connectionDeferred = CompletableDeferred<Result<WebSocket>>()

        suspend fun awaitConnection(): WebSocket = connectionDeferred.await().getOrThrow()

        override fun onOpen(webSocket: WebSocket, response: Response) {
            try {
                sendConfigMessage(webSocket)
                connectionDeferred.complete(Result.success(webSocket))
            } catch (e: Exception) {
                disconnected(e)
            }
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            dispatch(webSocket) { it.onAudio(bytes) }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            dispatch(webSocket) { it.onText(text) }
        }

        private inline fun dispatch(webSocket: WebSocket, handle: (AzureStreamSession) -> Unit) {
            val stream = binding.current ?: return
            try {
                handle(stream)
            } catch (e: Exception) {
                // 管道已关闭时不能让等待 turn.end 的协程永久挂起。
                if (binding.current === stream) {
                    disconnected(e)
                    webSocket.cancel()
                }
            }
        }

        private fun disconnected(cause: Throwable) {
            binding.close(cause)
            connectionDeferred.complete(Result.failure(cause))
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            disconnected(java.io.IOException("WebSocket closing: $code, $reason"))
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            disconnected(java.io.IOException("WebSocket closed: $code, $reason"))
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            disconnected(t)
        }
    }

    // ==================== 音频解码 ====================

    /**
     * 解码 MP3 流并输出 PCM 音频数据
     *
     * @param session 会话代际快照：stop() 作废会话后，解码线程在取消探测生效前
     * 已产出的尾帧不得穿透到监听器（G1/N1）
     */
    private fun decodeMp3Stream(
        inputStream: PipedInputStream,
        listener: TtsSynthesisListener,
        session: Long
    ) {
        Mp3StreamDecoder.decodeMp3Stream(
            inputStream,
            isCancelled = { !isSynthesisSessionActive(session) }
        ) { pcmBytes, sampleRate, channelCount ->
            if (!isSynthesisSessionActive(session)) return@decodeMp3Stream
            listener.onAudioAvailable(
                pcmBytes,
                sampleRate,
                AudioConfig.DEFAULT_AUDIO_FORMAT,
                channelCount
            )
        }
    }

    // ==================== WebSocket 消息构建 ====================

    private fun sendConfigMessage(webSocket: WebSocket) {
        val configMessage = "X-Timestamp:${dateToString()}\r\n" +
                "Content-Type:application/json; charset=utf-8\r\n" +
                "Path:speech.config\r\n\r\n" +
                "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{" +
                "\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"false\"}," +
                "\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}"
        check(webSocket.send(configMessage)) { "WebSocket 已关闭" }
    }

    /**
     * 发送带指定 RequestId 的 SSML 消息（流水线模式使用）
     */
    private fun sendSsmlMessageWithId(
        webSocket: WebSocket,
        session: Long,
        requestId: String,
        voice: String,
        rate: String,
        volume: String,
        pitch: String,
        text: String
    ) {
        val ssml = mkssml(voice, rate, volume, pitch, text)
        val message = ssmlHeadersPlusData(requestId, dateToString(), ssml)
        synchronized(this) {
            if (!isSynthesisSessionActive(session)) throw CancellationException()
            check(webSocket.send(message)) { "WebSocket 已关闭" }
        }
    }

    // ==================== 供应商元数据 ====================

    override val defaultAudioConfig: AudioConfig get() = AudioConfig.PCM_16BIT_24K_MONO

    /** 请求指定单声道 MP3，但只相信解码器随每包 PCM 给出的实际格式。 */
    override fun getVoiceOutputCapability(
        config: BaseProviderConfig,
        voiceId: String,
    ): VoiceOutputCapability = if (config is AzureConfig && voiceId.isNotBlank()) {
        VoiceOutputCapability.Negotiated
    } else {
        VoiceOutputCapability.Unsupported(VoiceCapabilityReason.VOICE_UNSUPPORTED)
    }

    override fun discoveryFor(config: BaseProviderConfig?): TtsVoiceDiscovery = discovery

    private val discovery = object : TtsVoiceDiscovery {
        override fun getDefaultLanguage() = createDefaultLanguage()

        private val catalog by lazy { loadVoiceCatalog(R.xml.microsoft_tts_voices) }
        private val languages by lazy {
            catalog.voices.mapTo(linkedSetOf()) { TtsLanguages.languageCode(it.languages.primary) }
                .ifEmpty { setOf("zho") }
        }

        override fun getSupportedLanguages(): Set<String> = languages

        private val systemVoicesCache: List<Voice> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            if (catalog.voices.isEmpty()) {
                listOf(
                    Voice(
                        DEFAULT_VOICE,
                        Locale.SIMPLIFIED_CHINESE,
                        Voice.QUALITY_NORMAL,
                        Voice.LATENCY_NORMAL,
                        true,
                        emptySet()
                    )
                )
            } else {
                catalog.voices.map { entry ->
                    val locale = Locale.forLanguageTag(entry.languages.primary)
                    Voice(
                        entry.voiceId,
                        locale,
                        Voice.QUALITY_NORMAL,
                        Voice.LATENCY_NORMAL,
                        true,
                        emptySet()
                    )
                }
            }
        }

        override fun getSupportedVoices(): List<Voice> = systemVoicesCache

        /**
         * 返回必须存在于 [getSupportedVoices] 中的默认声音名：
         * 优先同语种的当前音色，再按目录顺序回退。查询不需实例化 Android Voice。
         */
        override fun getDefaultVoiceId(lang: String?, country: String?, variant: String?, currentVoiceId: String?): String {
            val current = extractRealVoiceName(currentVoiceId)?.trim()?.let { catalog[it] }
            val language = lang?.let(TtsLanguages::languageCode)
            if (language in languages) {
                if (current != null && TtsLanguages.languageCode(current.languages.primary) == language) return current.voiceId
                catalog.voices.firstOrNull { TtsLanguages.languageCode(it.languages.primary) == language }
                    ?.let { return it.voiceId }
            }
            return current?.voiceId ?: catalog.ids.firstOrNull() ?: DEFAULT_VOICE
        }

        override fun isVoiceIdCorrect(voiceId: String?): Boolean {
            return voiceId != null && (catalog[voiceId] != null || (catalog.voices.isEmpty() && voiceId == DEFAULT_VOICE))
        }
    }

    // ==================== 生命周期管理 ====================

    @Synchronized
    override fun stop() {
        logInfo("Stopping synthesis")
        // 作废当前会话代际：停止后到达的残留回调被出口校验静默丢弃（P1-15）
        invalidateSynthesisSession()
        synthesisJob?.cancel()
        synthesisJob = null
    }

    @Synchronized
    override fun release() {
        logInfo("Releasing provider")
        invalidateSynthesisSession()
        // 先取消在飞作业再关闭连接：合成协程可能挂起在 connectionMutex 上等待握手，
        // 取消使其立即释放锁，避免释放路径被阻塞到连接超时
        synthesisJob?.cancel()
        synthesisJob = null
        providerJob.cancel()
        // P2-B13：不在调用线程（主线程 onDestroy）runBlocking 等待优雅关闭帧完成——
        // WebSocket.close 本身非阻塞，关闭帧由 OkHttp 线程异步收尾；
        // 连接池仅 evictAll：dispatcher 线程池为 60s keepalive 的缓存池无需 shutdown，
        // 且 shutdown 会丢弃尚未发完的关闭帧
        // 连接关闭收口进 connectionMutex（与 getOrCreateConnection 的赋值路径互斥）：
        // 无锁直关时"握手恰在 release 期间返回"的协程会把新连接写入已被清空的字段，
        // 该连接此后无持有者关闭、还被 pingInterval 长期保活（泄漏）。在飞协程已被
        // 上方 cancel，awaitConnection 挂起点随即抛 CancellationException 释放锁，
        // 此处锁等待有界，不构成 P2-B13 所避免的关闭帧等待
        runBlocking {
            connectionMutex.withLock {
                closeConnectionInternal()
            }
        }
        client.connectionPool.evictAll()
        super.release()
    }

    override fun isConfigured(config: BaseProviderConfig?): Boolean {
        return isConfiguredAs(config) { _: AzureConfig -> true }
    }

    override fun createDefaultConfig(): BaseProviderConfig {
        return AzureConfig()
    }

    override fun createDefaultLanguage(): Array<String> {
        return arrayOf(Locale.SIMPLIFIED_CHINESE.isO3Language, Locale.SIMPLIFIED_CHINESE.isO3Country, "")
    }

    override val configLabels: Map<String, Int>
        get() = mapOf("voice_id" to R.string.voice_select_label)
}