package com.github.lonepheasantwarrior.talkify.service.provider.impl

import com.github.lonepheasantwarrior.talkify.domain.model.VolcengineConfig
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

class VolcengineStreamProcessingTest {

    private class RecordingListener : TtsSynthesisListener {
        val errors = CopyOnWriteArrayList<String>()
        val audioChunks = CopyOnWriteArrayList<ByteArray>()

        override fun onSynthesisStarted() = Unit

        override fun onAudioAvailable(
            audioData: ByteArray,
            sampleRate: Int,
            audioFormat: Int,
            channelCount: Int,
        ) {
            audioChunks += audioData
        }

        override fun onSynthesisCompleted() = Unit

        override fun onError(error: String) {
            errors += error
        }
    }

    private fun responseWithBody(body: String): Response = Response.Builder()
        .request(Request.Builder().url("https://voice.example.com/test").build())
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .body(body.toResponseBody("application/json".toMediaType()))
        .build()

    @Test
    fun `error event reports server message through injected dispatcher`() = runBlocking {
        // 注入 Unconfined 验证不再依赖 Dispatchers.Main（JVM 单测无主线程 Looper）
        val provider = VolcengineProvider(Dispatchers.Unconfined)
        val listener = RecordingListener()
        val body = """{"event":"error","error":{"type":"validation_error","code":"invalid_voice_id","message":"bad voice"}}"""

        val ok = provider.processStreamResponse(
            response = responseWithBody(body),
            chunkIndex = 0,
            config = VolcengineConfig(apiKey = "k"),
            params = SynthesisParams(),
            listener = listener,
        )

        assertFalse(ok)
        assertEquals(listOf("bad voice"), listener.errors.toList())
        provider.release()
    }

    @Test
    fun `stream ended without final event returns false`() = runBlocking {
        val provider = VolcengineProvider(Dispatchers.Unconfined)
        val listener = RecordingListener()
        val body = """{"event":"ready","session_id":"s-1"}"""

        val ok = provider.processStreamResponse(
            response = responseWithBody(body),
            chunkIndex = 0,
            config = VolcengineConfig(apiKey = "k"),
            params = SynthesisParams(),
            listener = listener,
        )

        assertFalse(ok)
        assertTrue(listener.errors.isEmpty())
        provider.release()
    }

    @Test
    fun `invalid frames and abnormal final cannot be masked by a valid close`() = runBlocking {
        val provider = VolcengineProvider(Dispatchers.Unconfined)
        val close = """{"event":"final","reason":"TTS_STREAM_FINAL_REASON_CLOSED"}"""
        try {
            for (bad in listOf(
                "not-json", "{}", """{"event":"audio","audio":"!"}""",
                """{"event":"final","reason":"failed"}""",
                """{"event":"final","is_final":false,"reason":"TTS_STREAM_FINAL_REASON_CLOSED"}""",
            )) {
                val listener = RecordingListener()
                val body = """{"event":"audio","audio":"AQI="}""" + "\n$bad\n$close"
                assertFalse(provider.processStreamResponse(
                    responseWithBody(body), 0, VolcengineConfig(apiKey = "k"), SynthesisParams(), listener,
                ))
                assertEquals(listOf<Byte>(1, 2), listener.audioChunks.single().toList())
            }
        } finally {
            provider.release()
        }
    }

    @Test
    fun `final event without audio returns true`() = runBlocking {
        val provider = VolcengineProvider(Dispatchers.Unconfined)
        val listener = RecordingListener()
        val body = """{"event":"final","reason":"TTS_STREAM_FINAL_REASON_CLOSED"}"""

        val ok = provider.processStreamResponse(
            response = responseWithBody(body),
            chunkIndex = 0,
            config = VolcengineConfig(apiKey = "k"),
            params = SynthesisParams(),
            listener = listener,
        )

        assertTrue(ok)
        assertTrue(listener.errors.isEmpty())
        provider.release()
    }
}
