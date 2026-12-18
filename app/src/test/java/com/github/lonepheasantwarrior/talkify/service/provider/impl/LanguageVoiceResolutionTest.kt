package com.github.lonepheasantwarrior.talkify.service.provider.impl

import com.github.lonepheasantwarrior.talkify.service.provider.baseLanguageTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LanguageVoiceResolutionTest {

    @Test
    fun `base language strips region suffix`() {
        assertEquals("zh", baseLanguageTag("zh-CN"))
        assertEquals("zh", baseLanguageTag("zh_CN"))
        assertEquals("en", baseLanguageTag("en-US"))
        assertEquals("zho", baseLanguageTag("zho"))
        assertEquals("eng", baseLanguageTag("eng"))
        assertNull(baseLanguageTag(null))
        assertNull(baseLanguageTag("  "))
        assertNull(baseLanguageTag("-US"))
    }

    @Test
    fun `xiaomi default voice follows base language even with region tag`() {
        assertEquals("Mia", resolveXiaomiVoiceForLanguage("mimo_default", "en-US"))
        assertEquals("Mia", resolveXiaomiVoiceForLanguage("", "eng"))
        assertEquals("冰糖", resolveXiaomiVoiceForLanguage("mimo_default", "zh-CN"))
        assertEquals("冰糖", resolveXiaomiVoiceForLanguage("mimo_default", "Auto"))
        // 已明确选择具体音色时不受语言影响
        assertEquals("Mia", resolveXiaomiVoiceForLanguage("Mia", "zh-CN"))
        assertEquals("冰糖", resolveXiaomiVoiceForLanguage("冰糖", "en-US"))
    }

    @Test
    fun `minimax default voice follows base language even with region tag`() {
        val presets = listOf("male-qn-qingse", "English_Graceful_Lady")
        assertEquals(
            "English_Graceful_Lady",
            resolveMiniMaxVoiceForLanguage("", "en-US", presets),
        )
        assertEquals(
            "male-qn-qingse",
            resolveMiniMaxVoiceForLanguage("", "zh-CN", presets),
        )
        assertEquals(
            "male-qn-qingse",
            resolveMiniMaxVoiceForLanguage("", "ja-JP", presets),
        )
        assertEquals(
            "custom-voice",
            resolveMiniMaxVoiceForLanguage("custom-voice", "ja-JP", presets),
        )
    }
}
