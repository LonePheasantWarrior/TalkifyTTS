package com.github.lonepheasantwarrior.talkify.service.provider.impl

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class AzureStreamSessionTest {
    private fun audio(id: String, data: String): okio.ByteString {
        val header = "X-RequestId:$id\r\nPath: audio\r\n"
        return Buffer().writeShort(header.length).writeUtf8(header).writeUtf8(data).readByteString()
    }

    private fun end(id: String) = "X-RequestId: $id\r\nPath:turn.end\r\n\r\n"

    @Test(timeout = 5000)
    fun oldDuplicateAndUnidentifiedEventsCannotAdvanceReusedConnection() = runBlocking {
        val binding = AzureStreamBinding()
        val output = ByteArrayOutputStream()
        val old = AzureStreamSession(listOf("old"), ByteArrayOutputStream()) { true }
        val current = AzureStreamSession(listOf("one", "two"), output) { true }
        assertTrue(binding.attach(old))
        assertFalse(binding.attach(current))
        old.onText(end("old"))
        old.await(0)
        assertTrue(binding.detach(old))
        assertTrue(binding.attach(current))
        assertFalse(binding.detach(old))
        assertSame(current, binding.current)
        val first = async(start = CoroutineStart.UNDISPATCHED) { current.await(0) }
        current.onText(end("old"))
        current.onText("Path:turn.end\r\n\r\nX-RequestId:one")
        current.onText("Path:turn.end.extra\r\nX-RequestId:one")
        current.onAudio(audio("old", "stale"))
        current.onAudio(audio("", "unknown"))
        current.onAudio(audio("two", "b"))
        assertFalse(first.isCompleted)
        assertEquals(0, output.size())
        current.onAudio(audio("one", "a"))
        current.onText(end("one"))
        first.await()
        current.onText(end("one"))
        current.onAudio(audio("two", "c"))
        current.onText(end("two"))
        current.await(1)
        assertEquals("abc", output.toString())
    }

    @Test(timeout = 5000)
    fun outOfOrderEndIsDeferredUntilEarlierAudioHasDrained() = runBlocking {
        val output = ByteArrayOutputStream()
        val stream = AzureStreamSession(listOf("a", "b", "c"), output) { true }
        stream.onAudio(audio("c", "3"))
        stream.onAudio(audio("b", "2"))
        stream.onText(end("b"))
        stream.onText(end("b"))
        stream.onAudio(audio("b", "late"))
        stream.onText(end("c"))
        assertEquals(0, output.size())
        stream.onAudio(audio("a", "1"))
        stream.onText(end("a"))
        repeat(3) { stream.await(it) }
        assertEquals("123", output.toString())
    }

    @Test(timeout = 5000)
    fun unrecognizedEndCannotLeaveLiveConnectionWaitingIndefinitely() = runBlocking {
        val stream = AzureStreamSession(listOf("one"), ByteArrayOutputStream()) { true }
        stream.onText(end("old"))
        val result = runCatching { stream.await(0, idleTimeoutMs = 30) }
        assertTrue(result.exceptionOrNull() is java.net.SocketTimeoutException)
    }

    @Test(timeout = 5000)
    fun invalidGenerationAndConnectionFailureCannotCompletePendingChunksSuccessfully() = runBlocking {
        var active = true
        val output = ByteArrayOutputStream()
        val binding = AzureStreamBinding()
        val stream = AzureStreamSession(listOf("one", "two"), output) { active }
        assertTrue(binding.attach(stream))
        active = false
        stream.onAudio(audio("one", "stale"))
        stream.onText(end("one"))
        val failure = IOException("disconnected")
        binding.close(failure)
        assertFalse(binding.attach(stream))
        repeat(2) { assertSame(failure, runCatching { stream.await(it) }.exceptionOrNull()) }
        assertEquals(0, output.size())
    }
}
