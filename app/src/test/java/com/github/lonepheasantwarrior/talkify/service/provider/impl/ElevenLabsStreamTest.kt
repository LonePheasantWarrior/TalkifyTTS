package com.github.lonepheasantwarrior.talkify.service.provider.impl

import kotlinx.coroutines.runBlocking
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class ElevenLabsStreamTest {
    private val frame = """{"alignment":{"characters":["你"]},"audio_base64":"AQI=","normalized_alignment":null}"""

    @Test
    fun streamsInOrderIncludingUnterminatedLastLine() = runBlocking {
        val input = Buffer().writeUtf8("\r\n$frame\r\n" + """{"audio_base64":"AwQ="}""")
        val chunks = mutableListOf<List<Byte>>()
        assertTrue(readElevenLabsStream(input, { true }) { chunks.add(it.toList()) })
        assertEquals(listOf(listOf<Byte>(1, 2), listOf<Byte>(3, 4)), chunks)
    }

    @Test
    fun rejectsTruncationMalformedFramesAndLateErrors() = runBlocking {
        for (bad in listOf("", "{}", """{"audio_base64":"!"}""", """{"audio_base64":"AQ=="}""",
            "$frame\n{", "$frame\n{\"error\":\"failed\"}", "$frame\n{\"audio_base64\":null}")) {
            assertFalse(readElevenLabsStream(Buffer().writeUtf8(bad), { true }) {})
        }
    }

    @Test
    fun cancellationLeavesNextFrameUnread() = runBlocking {
        val input = Buffer().writeUtf8("$frame\n$frame\n")
        var active = true
        assertFalse(readElevenLabsStream(input, { active }) { active = false })
        assertEquals("$frame\n", input.readUtf8())
    }
}
