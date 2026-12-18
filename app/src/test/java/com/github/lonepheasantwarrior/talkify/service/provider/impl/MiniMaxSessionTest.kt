package com.github.lonepheasantwarrior.talkify.service.provider.impl

import com.github.lonepheasantwarrior.talkify.domain.model.MiniMaxConfig
import com.github.lonepheasantwarrior.talkify.service.provider.SynthesisParams
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okio.ByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.PipedOutputStream
import java.util.concurrent.atomic.AtomicBoolean

class MiniMaxSessionTest {

    private class StubWebSocket : WebSocket {
        val messages = mutableListOf<String>()
        override fun request(): Request = error("No network")
        override fun queueSize() = 0L
        override fun send(text: String): Boolean {
            messages.add(text)
            return true
        }
        override fun send(bytes: ByteString): Boolean = error("Unexpected binary message")
        override fun close(code: Int, reason: String?): Boolean = true
        override fun cancel() = Unit
    }

    private class Harness(val provider: MiniMaxProvider = MiniMaxProvider()) {
        val connection = CompletableDeferred<WebSocket>()
        val taskStarted = CompletableDeferred<Unit>()
        val taskFinished = CompletableDeferred<Unit>()
        val error = CompletableDeferred<String>()
        val listener = provider.MiniMaxWebSocketListener(
            0L,
            PipedOutputStream(),
            AtomicBoolean(),
            connection,
            taskStarted,
            taskFinished,
            error,
            MiniMaxConfig(voiceId = "test"),
            SynthesisParams(),
        )
    }

    @Test
    fun staleTaskCannotEnqueueStartOrTextAfterStop() {
        val messages = mutableListOf<String>()
        val socket = object : WebSocket {
            override fun request(): Request = error("No network")
            override fun queueSize() = 0L
            override fun send(text: String) = messages.add(text)
            override fun send(bytes: ByteString) = error("Unexpected binary message")
            override fun close(code: Int, reason: String?) = true
            override fun cancel() = Unit
        }
        val provider = MiniMaxProvider()
        try {
            val listener = provider.MiniMaxWebSocketListener(
                0L, PipedOutputStream(), AtomicBoolean(), CompletableDeferred(), CompletableDeferred(),
                CompletableDeferred(), CompletableDeferred(), MiniMaxConfig(voiceId = "test"), SynthesisParams(),
            )
            provider.stop()
            val start = runCatching { listener.sendTaskStart(socket) }
            assertTrue(start.exceptionOrNull() is CancellationException)
            listener.sendTextChunks(socket, listOf("test"))
            assertTrue(messages.isEmpty())
        } finally {
            provider.release()
        }
    }

    @Test
    fun handshakeFailureExposesMappedMessageInsteadOfRawOkHttpError() {
        val harness = Harness()
        val request = Request.Builder().url("wss://api.minimaxi.com/ws/v1/t2a_v2").build()
        val response = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(401)
            .message("Unauthorized")
            .build()
        try {
            harness.listener.onFailure(StubWebSocket(), IOException("raw handshake failure"), response)
            val failure = runCatching { runBlocking { harness.connection.await() } }.exceptionOrNull()
            assertEquals("WebSocket连接失败: HTTP 401", failure?.message)
            assertEquals("WebSocket连接失败: HTTP 401", runBlocking { harness.error.await() })
        } finally {
            harness.provider.release()
        }
    }

    @Test
    fun handshakeErrorPreventsTaskStartAndPreservesServerMessage() {
        val harness = Harness()
        val socket = StubWebSocket()
        try {
            val payload = """{"event":"connected_success","base_resp":{"status_code":1004,"status_msg":""}}"""
            harness.listener.onMessage(socket, payload)
            assertEquals("鉴权失败，请检查 API Key", harness.listener.pendingError())

            val start = runCatching { harness.listener.sendTaskStart(socket) }
            assertTrue(start.exceptionOrNull() is IOException)
            assertEquals("鉴权失败，请检查 API Key", start.exceptionOrNull()?.message)
            assertTrue("task_start must not be enqueued after handshake error", socket.messages.isEmpty())
        } finally {
            harness.provider.release()
        }
    }
}
