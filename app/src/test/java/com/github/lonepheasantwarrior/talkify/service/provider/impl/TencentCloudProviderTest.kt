package com.github.lonepheasantwarrior.talkify.service.provider.impl

import com.github.lonepheasantwarrior.talkify.domain.model.TencentCloudConfig
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceOutputCapability
import com.github.lonepheasantwarrior.talkify.service.provider.TtsSynthesisListener
import com.tencent.cloud.stream.tts.FlowingSpeechSynthesizerRequest
import com.tencent.cloud.stream.tts.core.exception.SynthesizerException
import com.tencent.cloud.stream.tts.core.exception.SynthesizerExceptionType
import com.tencent.cloud.stream.tts.core.ws.Credential
import com.tencent.cloud.stream.tts.core.ws.SpeechClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 腾讯云流式合成供应商单测：
 * 单会话内多段 process 发送、超长文本多会话拆分、握手/流内失败、停止抑制残留回调与空闲超时。
 */
class TencentCloudProviderTest {

    private val config = TencentCloudConfig(
        appId = "1250000000",
        secretId = "secret-id",
        secretKey = "secret-key",
        voiceId = "402000",
    )

    // ==================== 测试装置 ====================

    private class RecordedSession(
        val credential: Credential,
        val request: FlowingSpeechSynthesizerRequest,
        val callbacks: TencentSynthesisCallbacks,
    ) {
        val processed = CopyOnWriteArrayList<String>()
        @Volatile
        var startCalled = false

        @Volatile
        var startTimeoutMs: Long? = null
        @Volatile
        var stopCalled = false
        @Volatile
        var cancelCalled = false
        var onStart: (() -> Unit)? = null
        var onProcess: ((String) -> Unit)? = null
        var onStop: (() -> Unit)? = null
    }

    private class FakeFactory : TencentSynthesizerFactory {
        val sessions = CopyOnWriteArrayList<RecordedSession>()
        val timeline = CopyOnWriteArrayList<String>()
        var configure: (RecordedSession) -> Unit = {}

        override fun create(
            speechClient: SpeechClient,
            credential: Credential,
            request: FlowingSpeechSynthesizerRequest,
            callbacks: TencentSynthesisCallbacks,
        ): TencentSynthesizer {
            val session = RecordedSession(credential, request, callbacks)
            configure(session)
            sessions += session
            return object : TencentSynthesizer {
                override fun start(timeoutMs: Long) {
                    session.startCalled = true
                    session.startTimeoutMs = timeoutMs
                    timeline += "start"
                    session.onStart?.invoke()
                }

                override fun process(text: String) {
                    session.processed += text
                    session.onProcess?.invoke(text)
                }

                override fun stop() {
                    session.stopCalled = true
                    session.onStop?.invoke()
                    timeline += "stop"
                }

                override fun cancel() {
                    session.cancelCalled = true
                    timeline += "cancel"
                }
            }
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

    // ==================== 请求构建 ====================

    @Test
    fun `request builder maps pcm speed volume and omits unsupported emotion fields`() {
        val request = TencentRequestBuilder.buildRequest(
            params = SynthesisParams(speechRate = 125f, volume = 1f),
            voiceId = 402000,
            sampleRate = 24000,
        )

        assertEquals("pcm", request.codec)
        assertEquals(24000, request.sampleRate)
        assertEquals(402000, request.voiceType)
        assertEquals(false, request.enableSubtitle)
        assertNull(request.emotionCategory)
        assertNull(request.emotionIntensity)
        assertNull(request.segmentRate)
        assertEquals(1.17f, request.speed)
        assertEquals(0f, request.volume)

        val firstSessionId = request.sessionId
        assertNotNull(firstSessionId)
        assertTrue(firstSessionId!!.isNotBlank())
        val next = TencentRequestBuilder.buildRequest(SynthesisParams(), 402000, 24000)
        assertNotEquals(firstSessionId, next.sessionId)
    }

    // ==================== 会话流式行为 ====================

    @Test
    fun `single session streams all text chunks via process then stops`() {
        val factory = FakeFactory()
        factory.configure = { session ->
            session.onStart = { session.callbacks.onSynthesisStart() }
            session.onStop = {
                session.callbacks.onAudioData(byteArrayOf(1, 2, 3))
                session.callbacks.onAudioData(byteArrayOf(4, 5))
                session.callbacks.onSynthesisEnd()
            }
        }
        val provider = TencentCloudProvider(factory, 1000)
        val listener = RecordingListener()
        val text = "第一句话。".repeat(100)

        // 空 voiceId 回落音色列表首位/默认音色
        provider.synthesize(
            text,
            SynthesisParams(speechRate = 150f),
            config.copy(voiceId = ""),
            listener,
        )

        assertTrue(listener.awaitTerminal())
        assertEquals(1, listener.completedCount.get())
        assertTrue(listener.errors.isEmpty())
        assertEquals(1, listener.startedCount.get())
        assertEquals(1, factory.sessions.size)

        val session = factory.sessions.single()
        assertTrue(session.startCalled)
        assertTrue(session.stopCalled)
        assertFalse(session.cancelCalled)
        assertEquals(1000L, session.startTimeoutMs)
        assertEquals(402000, session.request.voiceType)
        assertEquals("pcm", session.request.codec)
        assertEquals(2f, session.request.speed)
        assertEquals(text, session.processed.joinToString(""))
        assertTrue(session.processed.size > 1)
        assertTrue(session.processed.all { it.length <= TencentCloudProvider.MAX_SEND_CHUNK_LENGTH })

        assertEquals("secret-id", session.credential.secretId)
        assertEquals(2, listener.audioChunks.size)
        assertEquals(listOf<Byte>(1, 2), listener.audioChunks[0].data.toList())
        assertEquals(listOf<Byte>(3, 4), listener.audioChunks[1].data.toList())
        assertEquals(1, listener.audioChunks[0].channelCount)

        provider.release()
    }

    @Test
    fun `voice override is applied to request`() {
        val factory = FakeFactory()
        factory.configure = { session ->
            session.onStop = {
                session.callbacks.onAudioData(byteArrayOf(1, 2))
                session.callbacks.onSynthesisEnd()
            }
        }
        val provider = TencentCloudProvider(factory, 1000)
        val listener = RecordingListener()

        provider.synthesize(
            "你好。",
            SynthesisParams(voiceOverride = "101001::zho"),
            config,
            listener,
        )

        assertTrue(listener.awaitTerminal())
        assertEquals(101001, factory.sessions.single().request.voiceType)
        assertEquals(1, listener.completedCount.get())
        provider.release()
    }

    @Test
    fun `text over session limit splits into sequential sessions preserving text`() {
        val factory = FakeFactory()
        factory.configure = { session ->
            session.onStart = { session.callbacks.onSynthesisStart() }
            session.onStop = {
                session.callbacks.onAudioData(byteArrayOf(1, 2))
                session.callbacks.onSynthesisEnd()
            }
        }
        val provider = TencentCloudProvider(factory, 1000)
        val listener = RecordingListener()
        val text = "你好。".repeat(4000) // 12000 字 > 单会话 10000 字上限

        provider.synthesize(text, SynthesisParams(), config, listener)

        assertTrue(listener.awaitTerminal())
        assertEquals(1, listener.completedCount.get())
        assertEquals(1, listener.startedCount.get())
        assertEquals(2, factory.sessions.size)
        assertEquals(listOf("start", "stop", "start", "stop"), factory.timeline.toList())
        val sessionTexts = factory.sessions.map { it.processed.joinToString("") }
        assertTrue(sessionTexts.all { it.length <= TencentCloudProvider.MAX_SESSION_TEXT_LENGTH })
        assertEquals(text, sessionTexts.joinToString(""))
        assertTrue(factory.sessions.all { session ->
            session.processed.all { it.length <= TencentCloudProvider.MAX_SEND_CHUNK_LENGTH }
        })
        assertTrue(factory.sessions.none { it.cancelCalled })

        provider.release()
    }

    // ==================== 失败与取消 ====================

    @Test
    fun `handshake failure reports mapped error once and does not send text`() {
        val factory = FakeFactory()
        factory.configure = { session ->
            // 模拟 SDK：握手失败时先回调 onSynthesisFail 再释放 start() 阻塞等待
            session.onStart = { session.callbacks.onSynthesisFail(10003, "auth failed") }
        }
        val provider = TencentCloudProvider(factory, 1000)
        val listener = RecordingListener()

        provider.synthesize("你好。", SynthesisParams(), config, listener)

        assertTrue(listener.awaitTerminal())
        assertEquals(1, listener.errors.size)
        assertEquals(
            "语音合成失败: 认证失败，请检查 App ID、Secret ID 与 Secret Key (错误码: 10003)",
            listener.errors.single(),
        )
        assertEquals(0, listener.completedCount.get())
        val session = factory.sessions.single()
        assertTrue(session.processed.isEmpty())
        assertFalse(session.stopCalled)
        assertTrue(session.cancelCalled)
        provider.release()
    }

    @Test
    fun `mid stream failure prefers recorded server error over thrown sdk exception`() {
        val factory = FakeFactory()
        factory.configure = { session ->
            session.onProcess = {
                session.callbacks.onSynthesisFail(20002, "engine failed")
                throw SynthesizerException(SynthesizerExceptionType.SEND_TEXT_FAIL)
            }
        }
        val provider = TencentCloudProvider(factory, 1000)
        val listener = RecordingListener()

        provider.synthesize("你好。", SynthesisParams(), config, listener)

        assertTrue(listener.awaitTerminal())
        assertEquals(1, listener.errors.size)
        assertEquals(
            "语音合成失败: 语音合成引擎处理失败，请稍后重试 (错误码: 20002)",
            listener.errors.single(),
        )
        assertEquals(0, listener.completedCount.get())
        assertTrue(factory.sessions.single().cancelCalled)
        provider.release()
    }

    @Test
    fun `stop cancels active session and suppresses late callbacks`() {
        val factory = FakeFactory()
        val stopEntered = CountDownLatch(1)
        factory.configure = { session ->
            session.onStart = { session.callbacks.onSynthesisStart() }
            session.onStop = { stopEntered.countDown() }
        }
        val provider = TencentCloudProvider(factory, 5000)
        val listener = RecordingListener()

        provider.synthesize("你好。", SynthesisParams(), config, listener)
        assertTrue(stopEntered.await(2000, TimeUnit.MILLISECONDS))
        val session = factory.sessions.single()
        provider.stop()

        // 停止后 SDK 仍送达的残留回调不得触达监听器
        session.callbacks.onAudioData(byteArrayOf(9))
        session.callbacks.onSynthesisEnd()
        session.callbacks.onSynthesisFail(50000, "late")

        assertTrue(session.cancelCalled)
        assertTrue(listener.audioChunks.isEmpty())
        assertTrue(listener.errors.isEmpty())
        assertEquals(0, listener.completedCount.get())
        assertFalse(listener.terminalLatch.await(150, TimeUnit.MILLISECONDS))
        provider.release()
    }

    @Test
    fun `late audio cannot turn an empty stream into success`() {
        val factory = FakeFactory()
        factory.configure = { session ->
            session.onStart = { session.callbacks.onSynthesisStart() }
            session.onStop = {
                session.callbacks.onSynthesisEnd()
                // 终态之后 SDK 仍可能派发残留音频帧：不得越过已完成终态
                session.callbacks.onAudioData(byteArrayOf(1, 2))
            }
        }
        val provider = TencentCloudProvider(factory, 1000)
        val listener = RecordingListener()

        provider.synthesize("你好。", SynthesisParams(), config, listener)

        assertTrue(listener.awaitTerminal())
        assertEquals(0, listener.completedCount.get())
        assertEquals(1, listener.errors.size)
        assertTrue(listener.audioChunks.isEmpty())
        provider.release()
    }

    @Test
    fun `replacement interrupts a blocked handshake and ignores old callbacks`() {
        val factory = FakeFactory()
        val entered = CountDownLatch(1)
        val unblock = CountDownLatch(1)
        factory.configure = { session ->
            if (factory.sessions.isEmpty()) {
                session.onStart = {
                    entered.countDown()
                    unblock.await(10, TimeUnit.SECONDS)
                }
            } else {
                session.onStop = {
                    session.callbacks.onAudioData(byteArrayOf(1, 2))
                    session.callbacks.onSynthesisEnd()
                }
            }
        }
        val provider = TencentCloudProvider(factory, 30000)
        val first = RecordingListener()
        val second = RecordingListener()
        try {
            provider.synthesize("旧", SynthesisParams(), config, first)
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            provider.synthesize("新", SynthesisParams(), config, second)
            assertTrue(second.awaitTerminal())
            factory.sessions.first().callbacks.onSynthesisFail(50000, "late")
            assertTrue(first.errors.isEmpty())
            assertEquals(0, first.completedCount.get())
            assertEquals(1, second.startedCount.get())
            assertEquals(1, second.completedCount.get())
        } finally {
            unblock.countDown()
            provider.release()
        }
    }

    @Test
    fun `idle timeout reports timeout and cancels session`() {
        val factory = FakeFactory()
        factory.configure = { session ->
            // 握手成功但会话始终不返回 FINAL/失败
            session.onStart = { session.callbacks.onSynthesisStart() }
        }
        val provider = TencentCloudProvider(factory, sessionIdleTimeoutMs = 100)
        val listener = RecordingListener()

        provider.synthesize("你好。", SynthesisParams(), config, listener)

        assertTrue(listener.awaitTerminal(2000))
        assertEquals(1, listener.errors.size)
        assertEquals(TencentCloudProvider.TIMEOUT_ERROR_MESSAGE, listener.errors.single())
        assertEquals(0, listener.completedCount.get())
        assertTrue(factory.sessions.single().cancelCalled)
        provider.release()
    }

    @Test
    fun `start timeout maps to session timeout message and cancels synthesizer`() {
        val factory = FakeFactory()
        factory.configure = { session ->
            session.onStart = {
                throw SynthesizerException(
                    SynthesizerExceptionType.START_SYNTHESIZER_FAIL,
                    "timeout after 100 ms waiting for start confirmation",
                )
            }
        }
        val provider = TencentCloudProvider(factory, sessionIdleTimeoutMs = 100)
        val listener = RecordingListener()

        provider.synthesize("你好。", SynthesisParams(), config, listener)

        assertTrue(listener.awaitTerminal())
        assertEquals(1, listener.errors.size)
        assertEquals(TencentCloudProvider.TIMEOUT_ERROR_MESSAGE, listener.errors.single())
        assertEquals(0, listener.completedCount.get())
        val session = factory.sessions.single()
        assertEquals(100L, session.startTimeoutMs)
        assertTrue(session.cancelCalled)
        assertFalse(session.stopCalled)
        assertTrue(session.processed.isEmpty())
        provider.release()
    }

    @Test
    fun `invalid non numeric voice fails before creating synthesizer`() {
        val factory = FakeFactory()
        val provider = TencentCloudProvider(factory, 1000)
        val listener = RecordingListener()

        provider.synthesize(
            "你好。",
            SynthesisParams(voiceOverride = "not-a-number"),
            config,
            listener,
        )

        assertTrue(listener.awaitTerminal())
        assertEquals(1, listener.errors.size)
        assertTrue(listener.errors.single().contains("音色 ID 必须为纯数字"))
        assertEquals(0, listener.completedCount.get())
        assertTrue(factory.sessions.isEmpty())
        provider.release()
    }

    @Test
    fun `capability accepts custom numeric voice with fallback sample rate`() {
        val provider = TencentCloudProvider(FakeFactory(), 1000)
        val capability = provider.getVoiceOutputCapability(config, "200000400")
        assertTrue(capability is VoiceOutputCapability.Known)
        assertEquals(
            TencentCloudProvider.DEFAULT_SAMPLE_RATE,
            (capability as VoiceOutputCapability.Known).audioConfig.sampleRate,
        )
        assertTrue(
            provider.getVoiceOutputCapability(config, "custom-not-number")
                is VoiceOutputCapability.Unsupported
        )
        provider.release()
    }

    @Test
    fun `unsupported model and api url stay blank for config sheet`() {
        val provider = TencentCloudProvider(FakeFactory(), 1000)
        assertEquals("", provider.getDefaultModelId())
        assertEquals("", provider.getDefaultApiUrl())
        provider.release()
    }

    @Test
    fun `invalid numeric app id fails before creating synthesizer`() {
        val factory = FakeFactory()
        val provider = TencentCloudProvider(factory, 1000)
        val listener = RecordingListener()

        provider.synthesize(
            "你好。",
            SynthesisParams(),
            config.copy(appId = "not-a-number"),
            listener,
        )

        assertTrue(listener.awaitTerminal())
        assertEquals(1, listener.errors.size)
        assertTrue(listener.errors.single().contains("App ID 必须为纯数字"))
        assertTrue(factory.sessions.isEmpty())
        provider.release()
    }
}
