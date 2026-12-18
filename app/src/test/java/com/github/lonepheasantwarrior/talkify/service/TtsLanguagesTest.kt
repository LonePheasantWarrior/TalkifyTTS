package com.github.lonepheasantwarrior.talkify.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TtsLanguagesTest {

    @Test
    fun `request tag keeps region for dialect hints`() {
        assertEquals("zh-HK", TtsLanguages.requestTag("zh", "HK"))
        assertEquals("zh-CN", TtsLanguages.requestTag("zh", "CN"))
        assertEquals("zho", TtsLanguages.requestTag("zho", null))
        assertEquals("zho", TtsLanguages.requestTag("zho", " "))
        assertNull(TtsLanguages.requestTag(null, "HK"))
        assertNull(TtsLanguages.requestTag(" ", "HK"))
    }
}
