package com.github.lonepheasantwarrior.talkify.infrastructure.xml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceSampleRateParserTest {

    @Test
    fun `parses highest supported sample rate`() {
        assertEquals(24000, VoiceSampleRateParser.parseMaxHz("8k/16k/24k"))
        assertEquals(16000, VoiceSampleRateParser.parseMaxHz("8k/16k"))
        assertEquals(48000, VoiceSampleRateParser.parseMaxHz("48k"))
        assertNull(VoiceSampleRateParser.parseMaxHz(""))
        assertNull(VoiceSampleRateParser.parseMaxHz("unknown"))
    }
}
