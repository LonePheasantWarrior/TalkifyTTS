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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteBuffer
import java.util.UUID

class TencentCloudProvider : AbstractTtsProvider() {

    companion object {
        const val DEFAULT_VOICE_ID = 101027

        private const val MAX_TEXT_LENGTH = 300

        /** 单块合成等待 SDK 回调的超时时间 */
        private const val CHUNK_COMPLETION_TIMEOUT_MS = 30_000L

        private val speechClient = SpeechClient()
    }

    private val providerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 当前串行分块任务：新会话入口先取消，防止旧任务复活（P1-15） */
    private var synthesisJob: Job? = null

    @Volatile
    private var isCancelled = false

    @Volatile
    private var hasCompleted = false

    @Volatile
    private var currentSynthesizer: FlowingSpeechSynthesizer? = null

    @Volatile
    private var isFirstChunk = true

    @Volatile
    private var firstErrorMessage: String? = null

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

    private val voiceSampleRateMap: MutableMap<String, Int> by lazy {
        loadVoiceSampleRatesFromResource()
    }

    private fun loadVoiceSampleRatesFromResource(): MutableMap<String, Int> {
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
                mutableMapOf()
            }
        } else {
            TtsLogger.w("Context not available, voice sample rates will be empty")
            mutableMapOf()
        }
    }

    private fun parseSampleRate(sampleRateStr: String): Int {
        // 以整段 "数字+k" 精确匹配（如 8k/16k/24k/48k）；
        // 旧实现 contains("8k") 会把 "48k" 误判为 8000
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

    override fun getDefaultModelId(): String = ProviderIds.TencentCloud.defaultModelId

    override fun synthesize(
        text: String, params: SynthesisParams, config: BaseProviderConfig, listener: TtsSynthesisListener
    ) {
        checkNotReleased()

        val tencentConfig = config as? TencentCloudConfig
        if (tencentConfig == null) {
            logError("Invalid config type, expected TencentCloudConfig")
            listener.onError(TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_PROVIDER_NOT_CONFIGURED))
            return
        }

        if (tencentConfig.appId.isEmpty() || tencentConfig.secretId.isEmpty() || tencentConfig.secretKey.isEmpty()) {
            logError("AppID or SecretID or SecretKey is not configured")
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

        val configuredVoice = extractRealVoiceName(tencentConfig.voiceId)
            ?: voiceIds.firstOrNull() ?: DEFAULT_VOICE_ID.toString()
        val realVoiceId = resolveRequestVoiceId(configuredVoice, params)
        val sampleRate = getSampleRateForVoice(realVoiceId)

        logInfo("Starting synthesis: textLength=${text.length}, voiceId=$realVoiceId, sampleRate=$sampleRate, pitch=${params.pitch}, speechRate=${params.speechRate}")
        logDebug("Audio config: sampleRate=$sampleRate, format=PCM_16BIT, channel=mono")

        // 会话代际：入口取消旧任务并捕获快照，回调出口校验（P1-15）
        val session = beginSynthesisSession()
        isCancelled = false
        hasCompleted = false
        isFirstChunk = true
        firstErrorMessage = null

        val textChunks = TextChunkSplitter.split(text, MAX_TEXT_LENGTH)

        logDebug("Text split into ${textChunks.size} chunks")

        synthesisJob?.cancel()
        synthesisJob = providerScope.launch {
            processChunksSequentially(textChunks, tencentConfig, params, realVoiceId, sampleRate, listener, session)
        }
    }

    private suspend fun processChunksSequentially(
        chunks: List<String>,
        config: TencentCloudConfig,
        params: SynthesisParams,
        voiceId: String,
        sampleRate: Int,
        listener: TtsSynthesisListener,
        session: Long
    ) {
        for ((index, chunk) in chunks.withIndex()) {
            if (isCancelled || hasCompleted || !isSynthesisSessionActive(session)) {
                logDebug("Synthesis cancelled or completed, stopping chunk processing")
                return
            }

            logDebug("Processing chunk $index/${chunks.size}, length=${chunk.length}")

            val success = processSingleChunk(chunk, config, params, voiceId, sampleRate, listener, session)
            if (!success) {
                logError("Failed to process chunk $index")
                return
            }
        }

        if (!isCancelled && !hasCompleted && isSynthesisSessionActive(session)) {
            hasCompleted = true
            withContext(Dispatchers.Main) {
                listener.onSynthesisCompleted()
            }
            logInfo("Synthesis completed successfully")
        }
    }

    private suspend fun processSingleChunk(
        text: String,
        config: TencentCloudConfig,
        params: SynthesisParams,
        voiceId: String,
        sampleRate: Int,
        listener: TtsSynthesisListener,
        session: Long
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val credential = Credential(config.appId, config.secretId, config.secretKey, "")
            val request = buildTtsRequest(params, voiceId, sampleRate)

            // 须为可变标志：SDK 回调线程会写入（onSynthesisFail 置 hasError，
            // onSynthesisEnd 据此判定块成败；CompletableDeferred 仅首次 complete 生效，
            // fail 先于 end 时靠 hasError 保证结果不被误判为成功）
            var chunkStarted = false
            var hasError = false
            val chunkCompleted = CompletableDeferred<Boolean>()

            val ttsListener = object : FlowingSpeechSynthesizerListener() {
                // G4/N1：SDK 匿名回调运行在 SDK 自己的线程上，外层协程的会话校验
                // 覆盖不到此处——每个 listener 出口独立校验会话代际，stop() 作废
                // 会话后 SDK 在取消生效前送达的残留回调一律静默丢弃
                override fun onSynthesisStart(response: SpeechSynthesizerResponse?) {
                    logDebug("onSynthesisStart: sessionId=${response?.sessionId}")
                    if (!chunkStarted && isFirstChunk && isSynthesisSessionActive(session)) {
                        chunkStarted = true
                        isFirstChunk = false
                        listener.onSynthesisStarted()
                    }
                }

                override fun onSynthesisEnd(response: SpeechSynthesizerResponse?) {
                    logDebug("onSynthesisEnd: sessionId=${response?.sessionId}")
                    chunkCompleted.complete(!hasError)
                }

                override fun onAudioResult(buffer: ByteBuffer?) {
                    if (buffer != null && buffer.remaining() > 0 && isSynthesisSessionActive(session)) {
                        val data = ByteArray(buffer.remaining())
                        buffer.get(data)
                        logDebug("Received audio chunk: ${data.size} bytes")
                        listener.onAudioAvailable(
                            data,
                            sampleRate,
                            getAudioConfig().audioFormat,
                            getAudioConfig().channelCount
                        )
                    }
                }

                override fun onTextResult(response: SpeechSynthesizerResponse?) {
                    logDebug("onTextResult: ${response?.result}")
                }

                override fun onSynthesisCancel() {
                    logDebug("onSynthesisCancel")
                    chunkCompleted.complete(false)
                }

                override fun onSynthesisFail(response: SpeechSynthesizerResponse?) {
                    val errorMsg = response?.message ?: "Unknown error"
                    val errorCode = response?.code
                    logError("onSynthesisFail: $errorMsg, code=$errorCode")
                    hasError = true

                    val friendlyError = TencentErrorParser.friendlyErrorMessage(errorCode, errorMsg)
                    if (firstErrorMessage == null) {
                        firstErrorMessage = friendlyError
                        val message = friendlyError
                        providerScope.launch(Dispatchers.Main) {
                            if (isSynthesisSessionActive(session)) {
                                listener.onError(message)
                            }
                        }
                    }
                    chunkCompleted.complete(false)
                }
            }

            currentSynthesizer = FlowingSpeechSynthesizer(speechClient, credential, request, ttsListener)

            if (isCancelled) {
                return@withContext false
            }

            currentSynthesizer?.start()
            currentSynthesizer?.process(text)
            currentSynthesizer?.stop()

            // 超时保护：SDK 异常时可能既不回调 onSynthesisEnd 也不 onSynthesisFail，
            // 无超时的 await() 会永久挂起（只能靠服务层 120s 兜底，整段朗读卡死）
            val success = withTimeoutOrNull(CHUNK_COMPLETION_TIMEOUT_MS) {
                chunkCompleted.await()
            } ?: run {
                logError("Chunk completion timed out after ${CHUNK_COMPLETION_TIMEOUT_MS}ms")
                currentSynthesizer?.cancel()
                // 超时也必须给出终态：既不回调 onError 也不回调 completed 会让整次
                // 合成静默终止——服务层表现为无错误无音频（P2-B2）
                if (firstErrorMessage == null && isSynthesisSessionActive(session)) {
                    firstErrorMessage = "分块合成超时"
                    withContext(Dispatchers.Main) {
                        listener.onError("语音合成失败: 分块合成超时")
                    }
                }
                false
            }

            currentSynthesizer = null

            success
        } catch (e: CancellationException) {
            // 取消不是合成错误：stop() 作废会话后 await() 以 CE 结束，原样上抛交由
            // 协程取消语义收尾，不得落入下方 Exception 分支记为错误
            throw e
        } catch (e: Exception) {
            logError("Unexpected error during synthesis", e)
            val message = "语音合成失败: ${e.message ?: "未知错误"}"
            if (firstErrorMessage == null && isSynthesisSessionActive(session)) {
                firstErrorMessage = message
                withContext(Dispatchers.Main) {
                    listener.onError(message)
                }
            }
            false
        } finally {
            currentSynthesizer = null
        }
    }

    private fun buildTtsRequest(
        params: SynthesisParams,
        voiceId: String,
        sampleRate: Int
    ): FlowingSpeechSynthesizerRequest {
        val request = FlowingSpeechSynthesizerRequest()

        request.codec = "pcm"
        request.sampleRate = sampleRate
        request.voiceType = voiceId.toIntOrNull() ?: DEFAULT_VOICE_ID
        request.enableSubtitle = false
        request.emotionCategory = "neutral"
        request.emotionIntensity = 100
        request.sessionId = UUID.randomUUID().toString()

        val speed = TencentParamMapper.convertSpeechRate(params.speechRate)
        request.speed = speed
        logDebug("ttsSpeechRate: ${params.speechRate}, tencentSpeed: $speed")

        val volume = TencentParamMapper.convertVolume(params.volume)
        request.volume = volume
        logDebug("ttsVolume: ${params.volume}, tencentVolume: $volume")

        return request
    }

    override fun stop() {
        logInfo("Stopping synthesis")
        isCancelled = true
        // 作废当前会话代际：停止后到达的残留回调被出口校验静默丢弃（P1-15）
        invalidateSynthesisSession()
        currentSynthesizer?.cancel()
        currentSynthesizer = null
        synthesisJob?.cancel()
        synthesisJob = null
    }

    override fun release() {
        logInfo("Releasing provider")
        isCancelled = true
        currentSynthesizer?.cancel()
        currentSynthesizer = null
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
