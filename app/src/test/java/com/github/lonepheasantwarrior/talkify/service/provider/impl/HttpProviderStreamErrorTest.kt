package com.github.lonepheasantwarrior.talkify.service.provider.impl

import com.github.lonepheasantwarrior.talkify.domain.model.GoogleConfig
import com.github.lonepheasantwarrior.talkify.domain.model.XiaomiConfig
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import com.github.lonepheasantwarrior.talkify.service.provider.TtsSynthesisListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Google / 小米 SSE 错误事件必须经可注入的 callbackDispatcher 派发，
 * 不得硬编码 Dispatchers.Main（JVM 单测无主线程 Looper，且与基类约定不一致）。
 */
class HttpProviderStreamErrorTest {

    private class RecordingListener : TtsSynthesisListener {
        val errors = CopyOnWriteArrayList<String>()
        val audio = CopyOnWriteArrayList<ByteArray>()

        override fun onSynthesisStarted() = Unit
        override fun onAudioAvailable(
            audioData: ByteArray,
            sampleRate: Int,
            audioFormat: Int,
            channelCount: Int,
        ) { audio.add(audioData) }

        override fun onSynthesisCompleted() = Unit
        override fun onError(error: String) {
            errors += error
        }
    }

    private fun sseResponse(lines: String): Response = Response.Builder()
        .request(Request.Builder().url("https://provider.example.com/stream").build())
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .body(lines.toResponseBody("text/event-stream".toMediaType()))
        .build()

    @Test
    fun `raw PCM providers reject mislabeled success responses before the first sample`() = runBlocking {
        for (provider in listOf(OpenAIProvider(), FishAudioProvider(), ElevenLabsProvider())) {
            try {
                val listener = RecordingListener()
                for (mime in listOf("text/html", "application/problem+json", "audio/mpeg", "audio/wav", "application/octet-stream", "audio/pcm")) {
                    val response = Response.Builder()
                        .request(Request.Builder().url("https://provider.example.com/stream").build())
                        .protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body(byteArrayOf(1, 2).toResponseBody(mime.toMediaType())).build()
                    val success = response.use {
                        provider.processStreamResponse(it, 0, provider.createDefaultConfig(), SynthesisParams(), listener)
                    }
                    val raw = mime == "application/octet-stream" || mime == "audio/pcm"
                    assertEquals(mime, raw, success)
                    assertEquals(mime, if (raw) 1 else 0, listener.audio.size)
                    listener.audio.clear()
                }
            } finally {
                provider.release()
            }
        }
    }

    @Test
    fun `google error event uses injected dispatcher and reports server message`() = runBlocking {
        val provider = GoogleProvider(Dispatchers.Unconfined)
        val listener = RecordingListener()
        val body = """data: {"error":{"message":"quota exceeded","status":"RESOURCE_EXHAUSTED"}}"""

        val ok = provider.processStreamResponse(
            response = sseResponse(body),
            chunkIndex = 0,
            config = GoogleConfig(apiKey = "k"),
            params = SynthesisParams(),
            listener = listener,
        )

        assertFalse(ok)
        assertEquals(listOf("quota exceeded"), listener.errors.toList())
        provider.release()
    }

    @Test
    fun `xiaomi error event uses injected dispatcher and reports server message`() = runBlocking {
        val provider = XiaomiProvider(Dispatchers.Unconfined)
        val listener = RecordingListener()
        val body = """data: {"error":{"message":"invalid api key"}}"""

        val ok = provider.processStreamResponse(
            response = sseResponse(body),
            chunkIndex = 0,
            config = XiaomiConfig(apiKey = "k"),
            params = SynthesisParams(),
            listener = listener,
        )

        assertFalse(ok)
        assertEquals(listOf("invalid api key"), listener.errors.toList())
        assertTrue(listener.errors.isNotEmpty())
        provider.release()
    }
}
