package com.github.lonepheasantwarrior.talkify.service.provider.impl

import kotlinx.coroutines.runBlocking
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class FishAudioStreamTest {
    private val frame = """data: {"alignment":{"segments":[{"start":0}]},"audio_base64":"AQI="}"""

    @Test
    fun preservesAudioOrderAcrossSnapshotsAndIgnoresHeartbeats() = runBlocking {
        val input = Buffer().writeUtf8(": ping\r\n\r\nevent: message\r\n$frame\r\n\r\n" +
            "data: {\"alignment\":null,\ndata: \"audio_base64\":\"AwQ=\"}\n\n" +
            "data: [DONE]\n\n")
        val chunks = mutableListOf<List<Byte>>()
        assertTrue(readFishAudioStream(input, { true }) { chunks.add(it.toList()) })
        assertEquals(listOf(listOf<Byte>(1, 2), listOf<Byte>(3, 4)), chunks)
    }

    @Test
    fun malformedEmptyTruncatedAndLateErrorsFail() = runBlocking {
        for (bad in listOf("", "data: {}", "data: {\"audio_base64\":\"!\"}",
            "data: {\"audio_base64\":\"AQ==\"}", "$frame\n\nevent: error\ndata: failure",
            "$frame\n\ndata: {", "$frame\n\ndata: {\"error\":\"failed\"}")) {
            assertFalse(readFishAudioStream(Buffer().writeUtf8(bad), { true }) {})
        }
    }

    @Test
    fun cancelledSessionDoesNotConsumeNextFrame() = runBlocking {
        val input = Buffer().writeUtf8("$frame\n\n$frame\n\n")
        var active = true
        assertFalse(readFishAudioStream(input, { active }) { active = false })
        assertEquals("$frame\n\n", input.readUtf8())
    }
}
