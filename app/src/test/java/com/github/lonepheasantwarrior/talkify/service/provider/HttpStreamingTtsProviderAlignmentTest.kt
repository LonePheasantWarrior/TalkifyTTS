package com.github.lonepheasantwarrior.talkify.service.provider

import android.media.AudioFormat
import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import kotlinx.coroutines.Dispatchers
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 走完整 synthesize 流水线的帧对齐集成测试：
 * 验证生产代码为每个 fetch 协程注入独立的 [PcmAlignmentElement]，
 * 而不是仅验证 [PcmFrameAssembler] 自身的拼接逻辑。
 */
class HttpStreamingTtsProviderAlignmentTest {

    @Test
    fun `failed first chunk interrupts a blocked prefetch before reporting fallback error`() {
        val fetching = CountDownLatch(1)
        val cancelled = CountDownLatch(1)
        val unblock = CountDownLatch(1)
        val client = OkHttpClient.Builder()
            .eventListener(object : EventListener() {
                override fun canceled(call: Call) {
                    if (call.request().header("X-Test-Chunk") == "second") {
                        cancelled.countDown()
                        unblock.countDown()
                    }
                }
            })
            .addInterceptor { chain ->
                if (chain.request().header("X-Test-Chunk") == "second") {
                    fetching.countDown()
                    unblock.await(10, TimeUnit.SECONDS)
                } else {
                    check(fetching.await(3, TimeUnit.SECONDS))
                }
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(byteArrayOf().toResponseBody()).build()
            }.build()
        val provider = AlignmentTestProvider(readBufferSize = 3, client = client)
        val listener = CollectingListener()
        try {
            provider.synthesize("测试测试", SynthesisParams(), TestConfig(), listener)
            assertTrue("blocked prefetch was not cancelled", cancelled.await(5, TimeUnit.SECONDS))
            assertTrue(listener.completion.await(5, TimeUnit.SECONDS))
            assertEquals(1, listener.errors.size)
            assertTrue(listener.audio.isEmpty())
        } finally {
            unblock.countDown()
            provider.release()
        }
    }

    @Test
    fun `empty readable response cannot silently skip a chunk`() {
        val provider = AlignmentTestProvider(readBufferSize = 3, emptySecond = true)
        val listener = CollectingListener()
        try {
            provider.synthesize("测试测试", SynthesisParams(), TestConfig(), listener)
            assertTrue(listener.completion.await(5, TimeUnit.SECONDS))
            assertTrue(listener.audio.isNotEmpty())
            assertEquals(1, listener.errors.size)
        } finally {
            provider.release()
        }
    }

    @Test
    fun `production pipeline aligns each chunk with an isolated assembler`() {
        val provider = AlignmentTestProvider(readBufferSize = 3)
        val listener = CollectingListener()
        try {
            provider.synthesize("测试测试", SynthesisParams(), TestConfig(), listener)

            assertTrue(
                "synthesis did not complete, errors=${listener.errors}",
                listener.completion.await(10, TimeUnit.SECONDS)
            )
            assertTrue("unexpected errors: ${listener.errors}", listener.errors.isEmpty())
            assertTrue(listener.started.get())

            assertEquals(
                listOf(Triple(24000, AudioFormat.ENCODING_PCM_16BIT, 1)),
                listener.formats.distinct()
            )

            // 每块响应 5 字节、读取边界 3 字节、帧长 2 字节。若每个 fetch
            // 各持一个对齐器，每块只输出前 4 字节（末尾半帧丢弃）；
            // 若对齐器被跨块共享，奇字节日志会串到相邻块，输出必然不同。
            val flattened = listener.audio.fold(ByteArray(0)) { acc, chunk -> acc + chunk }
            assertArrayEquals(
                byteArrayOf(0, 1, 2, 3, 10, 11, 12, 13),
                flattened
            )
            assertTrue(
                "every emitted chunk must contain whole frames: " +
                    listener.audio.map { it.size },
                listener.audio.all { it.size % 2 == 0 }
            )
        } finally {
            provider.release()
        }
    }

    @Test
    fun `shared http client refuses redirects to protect credential headers`() {
        val provider = AlignmentTestProvider(readBufferSize = 3)
        try {
            assertFalse(provider.baseClient.followRedirects)
            assertFalse(provider.baseClient.followSslRedirects)
        } finally {
            provider.release()
        }
    }

    @Test
    fun `silent punctuation suffix is not a missing sentence`() {
        val provider = AlignmentTestProvider(readBufferSize = 3, emptySecond = true)
        val listener = CollectingListener()
        try {
            provider.synthesize("测试测。", SynthesisParams(), TestConfig(), listener)
            assertTrue(listener.completion.await(5, TimeUnit.SECONDS))
            assertTrue(listener.errors.isEmpty())
            assertTrue(listener.audio.isNotEmpty())
            assertEquals(1, provider.requests.get())
        } finally {
            provider.release()
        }
    }

    @Test
    fun `specific provider error wins over duplicate errors and pipeline fallback`() {
        val provider = AlignmentTestProvider(readBufferSize = 3, failExplicitly = true)
        val listener = CollectingListener()
        try {
            provider.synthesize("测试测试", SynthesisParams(), TestConfig(), listener)
            assertTrue(listener.completion.await(5, TimeUnit.SECONDS))
            assertTrue(provider.errorsSent.await(5, TimeUnit.SECONDS))
            assertEquals(listOf("specific"), listener.errors.toList())
        } finally {
            provider.release()
        }
    }

    @Test
    fun `prefetch starts next chunk while listener is blocked on audio`() {
        val provider = PrefetchTestProvider()
        val listener = BlockingSecondAudioListener()
        try {
            provider.synthesize("测试测试测试试", SynthesisParams(), TestConfig(), listener)
            assertTrue(
                "listener did not reach second audio callback",
                listener.secondAudioSeen.await(5, TimeUnit.SECONDS)
            )
            // 监听器阻塞（如 AudioTrack 写入）时，滑动窗口补发的第三块请求必须仍能发出；
            // 若流水线与回调共用同一个 limitedParallelism(1) 线程，第三块会被饿死到回调返回。
            assertTrue(
                "third chunk request starved while listener was blocked",
                provider.thirdRequested.await(5, TimeUnit.SECONDS)
            )
            listener.release.countDown()
            assertTrue("synthesis did not complete", listener.completion.await(5, TimeUnit.SECONDS))
            assertTrue("unexpected errors: ${listener.errors}", listener.errors.isEmpty())
        } finally {
            listener.release.countDown()
            provider.release()
        }
    }

    private class TestConfig : BaseProviderConfig()

    private class AlignmentTestProvider(
        private val readBufferSize: Int,
        private val emptySecond: Boolean = false,
        private val failExplicitly: Boolean = false,
        private val client: OkHttpClient? = null,
    ) : HttpStreamingTtsProvider(callbackDispatcher = Dispatchers.Unconfined) {

        val baseClient get() = super.httpClientFor(TestConfig())

        val errorsSent = CountDownLatch(1)
        val requests = AtomicInteger()
        override val chunkMaxLength: Int = 3

        override fun getProviderId(): String = "alignment-test"

        override fun getProviderName(): String = "Alignment Test"

        override fun isConfigured(config: BaseProviderConfig?): Boolean = true

        override fun createDefaultConfig(): BaseProviderConfig = TestConfig()

        override val defaultAudioConfig: AudioConfig get() = AudioConfig.PCM_16BIT_24K_MONO

        override fun validateConfig(config: BaseProviderConfig): String? = null

        override fun buildHttpRequest(
            text: String,
            config: BaseProviderConfig,
            params: SynthesisParams
        ): Request = Request.Builder()
            .url("https://tts.test/v1/audio/speech")
            // OkHttp 请求头只接受 ASCII，用块标记驱动假响应的内容
            .header(CHUNK_HEADER, if (text == "测试测") FIRST_CHUNK else SECOND_CHUNK)
            .build()

        override suspend fun processStreamResponse(
            response: Response,
            chunkIndex: Int,
            config: BaseProviderConfig,
            params: SynthesisParams,
            listener: TtsSynthesisListener
        ): Boolean {
            if (failExplicitly) {
                listener.onError("specific")
                listener.onError("duplicate")
                errorsSent.countDown()
                return false
            }
            val body = response.body ?: return false
            val buffer = ByteArray(readBufferSize)
            body.byteStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    // 模拟真实供应商：HTTP 读取边界任意，直接交给生产 emitAudio
                    emitAudio(buffer.copyOf(read), listener)
                }
            }
            return true
        }

        override fun mapHttpError(errorBody: String): String = errorBody

        override fun httpClientFor(config: BaseProviderConfig): OkHttpClient =
            client ?: OkHttpClient.Builder()
                .addInterceptor { chain ->
                    requests.incrementAndGet()
                    val payload = if (chain.request().header(CHUNK_HEADER) == FIRST_CHUNK) {
                        byteArrayOf(0, 1, 2, 3, 4)
                    } else if (emptySecond) {
                        byteArrayOf()
                    } else {
                        byteArrayOf(10, 11, 12, 13, 14)
                    }
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(payload.toResponseBody("audio/pcm".toMediaType()))
                        .build()
                }
                .build()

        private companion object {
            const val CHUNK_HEADER = "X-Test-Chunk"
            const val FIRST_CHUNK = "first"
            const val SECOND_CHUNK = "second"
        }
    }


    /**
     * 默认 callbackDispatcher（每实例 limitedParallelism(1)）的测试供应商，
     * 三块文本各返回一帧 PCM，用于验证回调阻塞不会阻断后续块预取。
     */
    private class PrefetchTestProvider : HttpStreamingTtsProvider() {
        val requestCount = AtomicInteger()
        val thirdRequested = CountDownLatch(1)

        override val chunkMaxLength: Int = 3

        override fun getProviderId(): String = "prefetch-test"
        override fun getProviderName(): String = "Prefetch Test"
        override fun isConfigured(config: BaseProviderConfig?): Boolean = true
        override fun createDefaultConfig(): BaseProviderConfig = TestConfig()
        override val defaultAudioConfig: AudioConfig get() = AudioConfig.PCM_16BIT_24K_MONO
        override fun validateConfig(config: BaseProviderConfig): String? = null

        override fun buildHttpRequest(
            text: String,
            config: BaseProviderConfig,
            params: SynthesisParams
        ): Request = Request.Builder().url("https://tts.test/prefetch").build()

        override suspend fun processStreamResponse(
            response: Response,
            chunkIndex: Int,
            config: BaseProviderConfig,
            params: SynthesisParams,
            listener: TtsSynthesisListener
        ): Boolean {
            val bytes = response.body?.bytes() ?: return false
            if (bytes.isNotEmpty()) emitAudio(bytes, listener)
            return true
        }

        override fun mapHttpError(errorBody: String): String = errorBody

        override fun httpClientFor(config: BaseProviderConfig): OkHttpClient =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    if (requestCount.incrementAndGet() >= 3) thirdRequested.countDown()
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(byteArrayOf(1, 2).toResponseBody("audio/pcm".toMediaType()))
                        .build()
                }
                .build()
    }

    private class BlockingSecondAudioListener : TtsSynthesisListener {
        private val audioCount = AtomicInteger()
        val secondAudioSeen = CountDownLatch(1)
        val release = CountDownLatch(1)
        val completion = CountDownLatch(1)
        val errors = CopyOnWriteArrayList<String>()

        override fun onSynthesisStarted() = Unit

        override fun onAudioAvailable(
            audioData: ByteArray,
            sampleRate: Int,
            audioFormat: Int,
            channelCount: Int
        ) {
            if (audioCount.incrementAndGet() == 2) {
                secondAudioSeen.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
        }

        override fun onSynthesisCompleted() {
            completion.countDown()
        }

        override fun onError(error: String) {
            errors.add(error)
            completion.countDown()
        }
    }

    private class CollectingListener : TtsSynthesisListener {
        val audio = CopyOnWriteArrayList<ByteArray>()
        val errors = CopyOnWriteArrayList<String>()
        val formats = CopyOnWriteArrayList<Triple<Int, Int, Int>>()
        val started = AtomicBoolean(false)
        val completion = CountDownLatch(1)

        override fun onSynthesisStarted() {
            started.set(true)
        }

        override fun onAudioAvailable(
            audioData: ByteArray,
            sampleRate: Int,
            audioFormat: Int,
            channelCount: Int
        ) {
            audio.add(audioData)
            formats.add(Triple(sampleRate, audioFormat, channelCount))
        }

        override fun onSynthesisCompleted() {
            completion.countDown()
        }

        override fun onError(error: String) {
            errors.add(error)
            completion.countDown()
        }
    }
}
