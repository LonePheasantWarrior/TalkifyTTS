package com.github.lonepheasantwarrior.talkify.service.provider.impl

import android.media.AudioFormat
import com.github.lonepheasantwarrior.talkify.domain.model.AliyunBailianConfig
import com.github.lonepheasantwarrior.talkify.service.provider.AudioConfig
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import com.github.lonepheasantwarrior.talkify.service.provider.TtsSynthesisListener
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceOutputCapability
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 阿里云百炼 Qwen-Audio-TTS 流式供应商单测：
 * 请求报文、文本分片与多任务顺序、错误映射、取消/超时与单终态、请求级音色覆盖。
 */
class AliyunBailianProviderTest {

    private val config = AliyunBailianConfig(
        apiKey = "sk-test",
        voiceId = "longanhuan_v3.1",
    )

    private class StartCall(
        val token: Long,
        val ticket: JSONObject,
        val parameters: JSONObject,
        val sessionId: String,
        val callbacks: AliyunStreamCallbacks,
    )

    private class RecordingEngine : AliyunStreamTtsEngine {
        val starts = CopyOnWriteArrayList<StartCall>()
        val sends = CopyOnWriteArrayList<Pair<Long, String>>()
        val stops = CopyOnWriteArrayList<Long>()
        val cancels = CopyOnWriteArrayList<Long>()
        val completes = CopyOnWriteArrayList<Long>()
        val releases = AtomicInteger()

        @Volatile
        var onStart: (StartCall) -> Int = { 0 }

        @Volatile
        var onSend: (StartCall, String) -> Int = { _, _ -> 0 }

        @Volatile
        var onStop: (StartCall) -> Int = { call ->
            call.callbacks.onAudio(byteArrayOf(1, 2))
            call.callbacks.onEvent(AliyunStreamEvent.SYNTHESIS_COMPLETE, 0, null, null, null)
            0
        }

        override fun start(
            token: Long,
            ticket: String,
            parameters: String,
            sessionId: String,
            callbacks: AliyunStreamCallbacks,
        ): Int {
            val call = StartCall(token, JSONObject(ticket), JSONObject(parameters), sessionId, callbacks)
            starts += call
            return onStart(call)
        }

        override fun send(token: Long, text: String): Int {
            sends += token to text
            val call = starts.lastOrNull() ?: return 144500
            return onSend(call, text)
        }

        override fun asyncStop(token: Long): Int {
            stops += token
            val call = starts.lastOrNull() ?: return 144500
            return onStop(call)
        }

        override fun cancel(token: Long) {
            cancels += token
        }

        override fun complete(token: Long) {
            completes += token
        }

        override fun release() {
            releases.incrementAndGet()
        }
    }

    private data class AudioChunk(
        val data: ByteArray,
        val sampleRate: Int,
        val audioFormat: Int,
        val channelCount: Int,
    )

    private class RecordingListener : TtsSynthesisListener {
        val terminalLatch = CountDownLatch(1)
        val startedCount = AtomicInteger()
        val completedCount = AtomicInteger()
        val audioChunks = CopyOnWriteArrayList<AudioChunk>()
        val errors = CopyOnWriteArrayList<String>()

        override fun onSynthesisStarted() {
            startedCount.incrementAndGet()
        }

        override fun onAudioAvailable(
            audioData: ByteArray,
            sampleRate: Int,
            audioFormat: Int,
            channelCount: Int,
        ) {
            audioChunks += AudioChunk(audioData, sampleRate, audioFormat, channelCount)
        }

        override fun onSynthesisCompleted() {
            completedCount.incrementAndGet()
            terminalLatch.countDown()
        }

        override fun onError(error: String) {
            errors += error
            terminalLatch.countDown()
        }

        fun awaitTerminal(timeoutMs: Long = 3000): Boolean =
            terminalLatch.await(timeoutMs, TimeUnit.MILLISECONDS)
    }

    private fun newProvider(
        engine: RecordingEngine,
        idleTimeoutMs: Long = 1000L,
    ): AliyunBailianProvider = AliyunBailianProvider(
        engineFactory = AliyunStreamTtsEngineFactory { engine },
        deviceIdProvider = { "device-1" },
        sessionIdleTimeoutMs = idleTimeoutMs,
    )

    @Test
    fun `builds streaming request and forwards audio with single terminal`() {
        val engine = RecordingEngine()
        engine.onStart = { call ->
            call.callbacks.onEvent(AliyunStreamEvent.SYNTHESIS_STARTED, 0, null, null, null)
            0
        }
        engine.onStop = { call ->
            call.callbacks.onAudio(byteArrayOf(1, 2, 3, 4))
            call.callbacks.onEvent(AliyunStreamEvent.SYNTHESIS_COMPLETE, 0, null, null, null)
            0
        }
        val provider = newProvider(engine)
        val listener = RecordingListener()

        provider.synthesize(
            "你好，世界。",
            SynthesisParams(
                speechRate = 125f,
                pitch = 80f,
                volume = 0.5f,
                language = "zh-CN",
            ),
            AliyunBailianConfig(
                apiKey = " sk-test ",
                voiceId = "",
                apiUrl = "",
                modelId = "",
            ),
            listener,
        )

        assertTrue(listener.awaitTerminal())
        assertEquals(1, listener.startedCount.get())
        assertEquals(1, listener.completedCount.get())
        assertTrue(listener.errors.isEmpty())
        val chunk = listener.audioChunks.single()
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), chunk.data)
        assertEquals(24000, chunk.sampleRate)
        assertEquals(AudioFormat.ENCODING_PCM_16BIT, chunk.audioFormat)
        assertEquals(1, chunk.channelCount)

        val start = engine.starts.single()
        assertEquals("wss://dashscope.aliyuncs.com/api-ws/v1/inference", start.ticket.getString("url"))
        assertEquals("sk-test", start.ticket.getString("apikey"))
        assertEquals("device-1", start.ticket.getString("device_id"))
        assertEquals(1, start.ticket.getInt("service_protocol"))
        assertTrue(start.sessionId.isNotBlank())

        val params = start.parameters
        assertEquals("qwen-audio-3.1-tts-flash", params.getString("model"))
        assertEquals("longanhuan_v3.1", params.getString("voice"))
        assertEquals("pcm", params.getString("format"))
        assertEquals(24000, params.getInt("sample_rate"))
        assertEquals(25, params.getInt("volume"))
        assertEquals(1.25, params.getDouble("rate"), 1e-4)
        assertEquals(0.8, params.getDouble("pitch"), 1e-4)
        assertEquals("zh", params.getJSONArray("language_hints").getString(0))
        assertEquals(1, params.getJSONArray("language_hints").length())

        assertEquals(listOf("你好，世界。"), engine.sends.map { it.second })
        assertEquals(1, engine.stops.size)
        assertTrue(engine.cancels.isEmpty())
        assertEquals(1, engine.completes.size)
        provider.release()
        assertEquals(1, engine.releases.get())
    }

    @Test
    fun `request level voice override wins and strips android suffix`() {
        val engine = RecordingEngine()
        val provider = newProvider(engine)
        val listener = RecordingListener()

        provider.synthesize(
            "你好",
            SynthesisParams(voiceOverride = "yuxiaoyun_v3.1::zho"),
            config,
            listener,
        )

        assertTrue(listener.awaitTerminal())
        assertEquals("yuxiaoyun_v3.1", engine.starts.single().parameters.getString("voice"))
        provider.release()
    }

    @Test
    fun `splits long text into send chunks within one task`() {
        val engine = RecordingEngine()
        val provider = newProvider(engine)
        val listener = RecordingListener()
        val text = "a".repeat(AliyunBailianProvider.MAX_SEND_TEXT_CHARS * 2 + 5)

        provider.synthesize(text, SynthesisParams(), config, listener)

        assertTrue(listener.awaitTerminal())
        assertEquals(1, engine.starts.size)
        assertEquals(3, engine.sends.size)
        assertTrue(engine.sends.all { it.second.length <= AliyunBailianProvider.MAX_SEND_TEXT_CHARS })
        assertEquals(text, engine.sends.joinToString("") { it.second })
        assertEquals(1, listener.startedCount.get())
        assertEquals(1, listener.completedCount.get())
        provider.release()
    }

    @Test
    fun `splits over task limit into sequential tasks with one started and completed`() {
        val engine = RecordingEngine()
        val provider = newProvider(engine)
        val listener = RecordingListener()
        val text = "b".repeat(AliyunBailianProvider.MAX_TASK_TEXT_CHARS + 1)

        provider.synthesize(text, SynthesisParams(), config, listener)

        assertTrue(listener.awaitTerminal())
        assertEquals(2, engine.starts.size)
        assertEquals(2, engine.starts.map { it.token }.distinct().size)
        assertEquals(11, engine.sends.size)
        assertEquals(text, engine.sends.joinToString("") { it.second })
        assertEquals(2, engine.stops.size)
        assertEquals(1, listener.startedCount.get())
        assertEquals(1, listener.completedCount.get())
        assertTrue(engine.cancels.isEmpty())
        provider.release()
    }

    @Test
    fun `supported languages cover qwen audio tts base languages and cantonese`() {
        val provider = newProvider(RecordingEngine())
        val languages = provider.discoveryFor(null).getSupportedLanguages()
        assertEquals(
            setOf(
                "zho", "eng", "yue", "jpn", "kor", "fra", "deu", "spa", "ita", "por",
                "rus", "tha", "ind", "vie", "msa", "fil", "ara",
            ),
            languages,
        )
        provider.release()
    }

    @Test
    fun `empty text completes without calling engine`() {
        val engine = RecordingEngine()
        val provider = newProvider(engine)
        val listener = RecordingListener()

        provider.synthesize("", SynthesisParams(), config, listener)

        assertEquals(1, listener.completedCount.get())
        assertTrue(engine.starts.isEmpty())
        provider.release()
    }

    @Test
    fun `missing api key reports not configured without calling engine`() {
        val engine = RecordingEngine()
        val provider = newProvider(engine)
        val listener = RecordingListener()

        provider.synthesize("你好", SynthesisParams(), config.copy(apiKey = " "), listener)

        assertEquals(listOf("请先配置 API Key"), listener.errors.toList())
        assertEquals(0, listener.completedCount.get())
        assertTrue(engine.starts.isEmpty())
        provider.release()
    }

    @Test
    fun `rejects non wss endpoint before calling engine`() {
        val engine = RecordingEngine()
        val provider = newProvider(engine)
        val listener = RecordingListener()

        provider.synthesize(
            "你好",
            SynthesisParams(),
            config.copy(apiUrl = "https://dashscope.aliyuncs.com/api/v1"),
            listener,
        )

        assertEquals(listOf(AliyunBailianProvider.INVALID_ENDPOINT_MESSAGE), listener.errors.toList())
        assertTrue(engine.starts.isEmpty())
        provider.release()
    }

    @Test
    fun `start failure maps sdk code and cancels session`() {
        val engine = RecordingEngine()
        engine.onStart = { 144203 }
        val provider = newProvider(engine)
        val listener = RecordingListener()

        provider.synthesize("你好", SynthesisParams(), config, listener)

        assertTrue(listener.awaitTerminal())
        assertEquals(listOf("认证失败，请检查 API Key 配置"), listener.errors.toList())
        assertEquals(0, listener.completedCount.get())
        val token = engine.starts.single().token
        assertTrue(engine.cancels.contains(token))
        assertTrue(engine.completes.isEmpty())
        provider.release()
    }

    @Test
    fun `task failed event maps server header error and emits single error`() {
        val engine = RecordingEngine()
        engine.onStart = { call ->
            call.callbacks.onEvent(
                AliyunStreamEvent.TASK_FAILED,
                240080,
                "raw",
                null,
                """{"header":{"error_code":"InvalidParameter","error_message":"[tts:]Engine return error code: 418"},"payload":{}}"""
            )
            0
        }
        val provider = newProvider(engine)
        val listener = RecordingListener()

        provider.synthesize("你好", SynthesisParams(), config, listener)

        assertTrue(listener.awaitTerminal())
        assertEquals(
            listOf("请求参数错误：请检查模型、音色与文本内容"),
            listener.errors.toList()
        )
        assertEquals(0, listener.completedCount.get())
        assertTrue(engine.sends.isEmpty())
        assertTrue(engine.stops.isEmpty())
        provider.release()
    }

    @Test
    fun `send failure maps network error and cancels`() {
        val engine = RecordingEngine()
        engine.onSend = { _, _ -> 144501 }
        val provider = newProvider(engine)
        val listener = RecordingListener()

        provider.synthesize("你好", SynthesisParams(), config, listener)

        assertTrue(listener.awaitTerminal())
        assertEquals(listOf("网络连接失败，请检查网络连接"), listener.errors.toList())
        assertTrue(engine.stops.isEmpty())
        val token = engine.starts.single().token
        assertTrue(engine.cancels.contains(token))
        provider.release()
    }

    @Test
    fun `complete without PCM cannot silently skip readable text`() {
        val engine = RecordingEngine()
        engine.onStop = { call ->
            call.callbacks.onEvent(AliyunStreamEvent.SYNTHESIS_COMPLETE, 0, null, null, null)
            0
        }
        val provider = newProvider(engine)
        val listener = RecordingListener()
        try {
            provider.synthesize("你好", SynthesisParams(), config, listener)
            assertTrue(listener.awaitTerminal())
            assertEquals(1, listener.errors.size)
            assertEquals(0, listener.completedCount.get())
        } finally {
            provider.release()
        }
    }

    @Test
    fun `silent session times out and cancels`() {
        val engine = RecordingEngine()
        engine.onStop = { 0 }
        val provider = newProvider(engine, idleTimeoutMs = 100L)
        val listener = RecordingListener()

        provider.synthesize("你好", SynthesisParams(), config, listener)

        assertTrue(listener.awaitTerminal(2000))
        assertEquals(listOf(AliyunBailianProvider.TIMEOUT_ERROR_MESSAGE), listener.errors.toList())
        assertTrue(engine.cancels.contains(engine.starts.single().token))
        provider.release()
    }

    @Test
    fun `stop cancels active synthesis without terminal callback`() {
        val engine = RecordingEngine()
        val reachedStop = CountDownLatch(1)
        engine.onStop = {
            reachedStop.countDown()
            0
        }
        val provider = newProvider(engine, idleTimeoutMs = 5000L)
        val listener = RecordingListener()

        provider.synthesize("你好", SynthesisParams(), config, listener)
        assertTrue(reachedStop.await(2, TimeUnit.SECONDS))
        provider.stop()

        val token = engine.starts.single().token
        assertTrue(engine.cancels.contains(token))
        assertFalse(listener.awaitTerminal(100))
        assertEquals(0, listener.completedCount.get())
        assertTrue(listener.errors.isEmpty())
        provider.release()
    }

    @Test
    fun `audio arriving before started event still notifies started once and drops post terminal audio`() {
        val engine = RecordingEngine()
        var captured: StartCall? = null
        engine.onStart = { call ->
            captured = call
            call.callbacks.onAudio(byteArrayOf(9, 8))
            0
        }
        engine.onStop = { call ->
            call.callbacks.onAudio(byteArrayOf(7))
            call.callbacks.onAudio(byteArrayOf(6))
            call.callbacks.onEvent(AliyunStreamEvent.SYNTHESIS_COMPLETE, 0, null, null, null)
            0
        }
        val provider = newProvider(engine)
        val listener = RecordingListener()

        provider.synthesize("你好", SynthesisParams(), config, listener)
        assertTrue(listener.awaitTerminal())
        // 终态事件后迟到的音频必须被丢弃
        captured?.callbacks?.onAudio(byteArrayOf(6))
        assertArrayEquals(byteArrayOf(9, 8), listener.audioChunks[0].data)
        assertArrayEquals(byteArrayOf(7, 6), listener.audioChunks[1].data)
        assertEquals(2, listener.audioChunks.size)
        assertEquals(1, listener.startedCount.get())
        assertEquals(1, listener.completedCount.get())
        provider.release()
    }

    @Test
    fun `request builder validates endpoint and maps defaults`() {
        assertTrue(
            AliyunBailianRequestBuilder.isValidEndpoint(
                "wss://dashscope.aliyuncs.com/api-ws/v1/inference"
            )
        )
        assertTrue(
            AliyunBailianRequestBuilder.isValidEndpoint(
                "wss://ws-test.cn-beijing.maas.aliyuncs.com/api-ws/v1/inference"
            )
        )
        assertFalse(AliyunBailianRequestBuilder.isValidEndpoint("ws://example.com/ws"))
        assertFalse(AliyunBailianRequestBuilder.isValidEndpoint("https://example.com"))
        assertFalse(AliyunBailianRequestBuilder.isValidEndpoint("wss://"))
        assertFalse(AliyunBailianRequestBuilder.isValidEndpoint("wss://host:70000/ws"))
        assertFalse(AliyunBailianRequestBuilder.isValidEndpoint("wss://host/ws#fragment"))
        assertEquals(
            AliyunBailianRequestBuilder.DEFAULT_API_URL,
            AliyunBailianRequestBuilder.resolveApiUrl("  ")
        )
        assertEquals(
            AliyunBailianRequestBuilder.DEFAULT_MODEL_ID,
            AliyunBailianRequestBuilder.resolveModelId("")
        )
        assertEquals(
            AliyunBailianRequestBuilder.DEFAULT_VOICE_ID,
            AliyunBailianRequestBuilder.resolveVoiceId("", SynthesisParams(), "")
        )
    }

    @Test
    fun `complete event with non zero code reports error instead of success`() {
        val engine = RecordingEngine()
        engine.onStart = { call ->
            call.callbacks.onEvent(AliyunStreamEvent.SYNTHESIS_COMPLETE, 144008, "stream broken", null, null)
            0
        }
        val provider = newProvider(engine)
        val listener = RecordingListener()

        provider.synthesize("你好", SynthesisParams(), config, listener)

        assertTrue(listener.awaitTerminal())
        assertEquals(listOf("网络连接失败，请检查网络连接"), listener.errors.toList())
        assertEquals(0, listener.completedCount.get())
        assertEquals(1, engine.cancels.size)
        assertEquals(0, engine.completes.size)
        provider.release()
    }

    @Test
    fun `capability accepts non builtin custom voice with fixed pcm format`() {
        val provider = newProvider(RecordingEngine())
        val capability = provider.getVoiceOutputCapability(config, "custom-clone-voice")
        assertTrue(capability is VoiceOutputCapability.Known)
        assertEquals(AudioConfig.PCM_16BIT_24K_MONO, (capability as VoiceOutputCapability.Known).audioConfig)
        assertTrue(
            provider.getVoiceOutputCapability(config, " ")
                is VoiceOutputCapability.Unsupported
        )
        provider.release()
    }

    @Test
    fun `parameters omit language hints when language is auto or unknown`() {
        val audioConfig = AudioConfig.PCM_16BIT_24K_MONO
        val auto = AliyunBailianRequestBuilder.buildParameters(
            "qwen-audio-3.1-tts-flash",
            "longanhuan_v3.1",
            SynthesisParams(language = "Auto"),
            audioConfig,
        )
        assertFalse(auto.has("language_hints"))
        val unknown = AliyunBailianRequestBuilder.buildParameters(
            "qwen-audio-3.1-tts-flash",
            "longanhuan_v3.1",
            SynthesisParams(language = "xx-YY"),
            audioConfig,
        )
        assertFalse(unknown.has("language_hints"))
        val english = AliyunBailianRequestBuilder.buildParameters(
            "qwen-audio-3.1-tts-flash",
            "longanhuan_v3.1",
            SynthesisParams(language = "en-US"),
            audioConfig,
        )
        assertEquals("en", english.getJSONArray("language_hints").getString(0))
        assertNull(
            AliyunBailianRequestBuilder.buildParameters(
                "qwen-audio-3.1-tts-flash",
                "longanhuan_v3.1",
                SynthesisParams(),
                audioConfig,
            ).opt("language_hints")
        )
    }
}
