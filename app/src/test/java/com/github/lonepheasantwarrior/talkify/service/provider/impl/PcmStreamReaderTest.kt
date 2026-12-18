package com.github.lonepheasantwarrior.talkify.service.provider.impl

import kotlinx.coroutines.runBlocking
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PcmStreamReaderTest {
    @Test
    fun streamsRawPcmInOrderAcrossNetworkReads() = runBlocking {
        val data = ByteArray(8194) { it.toByte() }
        val input = Buffer().write(data)
        val chunks = mutableListOf<ByteArray>()
        assertTrue(readPcmStream(input, frameSizeBytes = 2, active = { true }) { chunks.add(it) })
        assertEquals(2, chunks.size)
        assertEquals(data.toList(), chunks.flatMap { it.toList() })
    }

    @Test
    fun rejectsEmptyAndTruncatedStreams() = runBlocking {
        assertFalse(readPcmStream(Buffer(), 2, { true }) {})
        assertFalse(readPcmStream(Buffer().write(byteArrayOf(1)), 2, { true }) {})
    }

    @Test
    fun stopsWhenSessionCancelled() = runBlocking {
        val input = Buffer().write(byteArrayOf(1, 2, 3, 4))
        var active = true
        val chunks = mutableListOf<List<Byte>>()
        assertFalse(readPcmStream(input, 2, { active }) {
            chunks.add(it.toList())
            active = false
        })
        assertEquals(1, chunks.size)
    }
}
