package com.github.lonepheasantwarrior.talkify.service.provider.impl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VolcengineStreamParserTest {

    @Test
    fun `parses ready event`() {
        val event = VolcengineStreamParser.parse("""{"event":"ready","session_id":"s-1"}""")
        assertEquals(VolcengineStreamParser.Event.Ready("s-1"), event)
    }

    @Test
    fun `parses audio event`() {
        val event = VolcengineStreamParser.parse("""{"event":"audio","audio":"QUJD"}""")
        assertEquals(VolcengineStreamParser.Event.Audio("QUJD"), event)
    }

    @Test
    fun `parses final event`() {
        val event = VolcengineStreamParser.parse(
            """{"event":"final","is_final":true,"reason":"TTS_STREAM_FINAL_REASON_CLOSED"}"""
        )
        assertEquals(
            VolcengineStreamParser.Event.Final("TTS_STREAM_FINAL_REASON_CLOSED"),
            event
        )
    }

    @Test
    fun `parses error event through error parser`() {
        val event = VolcengineStreamParser.parse(
            """{"event":"error","error":{"type":"validation_error","code":"invalid_voice_id","message":"bad voice","param":"voice_id","request_id":"r1"}}"""
        )
        assertEquals(
            VolcengineStreamParser.Event.Error("invalid_voice_id", "validation_error", "bad voice"),
            event
        )
    }

    @Test
    fun `parses alignment and unknown events as non error`() {
        assertEquals(VolcengineStreamParser.Event.Alignment, VolcengineStreamParser.parse("""{"event":"alignment","text":"hi"}"""))
        assertTrue(VolcengineStreamParser.parse("""{"event":"unknown"}""") is VolcengineStreamParser.Event.Ignored)
    }

    @Test
    fun `invalid json returns null`() {
        assertNull(VolcengineStreamParser.parse("not-json"))
    }
}
