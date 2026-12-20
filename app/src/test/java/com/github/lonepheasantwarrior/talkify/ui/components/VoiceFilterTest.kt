package com.github.lonepheasantwarrior.talkify.ui.components

import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguages
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class VoiceFilterTest {
    private val chinese = VoiceInfo("zh-CN-Xiaoxiao", "晓晓", languages = VoiceLanguages.fromTags(listOf("zh-CN")))
    private val english = VoiceInfo("aria", "Aria", group = "有声书", scenario = "温柔", languages = VoiceLanguages.fromTags(listOf("en-US")))
    private val voices = listOf(chinese, english)
    private val filter = VoiceFilter(voices)

    @Test fun searchUsesDisplayedLanguageAndCatalogFields() {
        assertSame(voices, filter.results("  "))
        for (term in listOf("英语", "有声书", "温柔", " ARIA ", "en-us")) {
            assertEquals(term, listOf(english), filter.results(term))
        }
    }

    @Test fun recentSearchUsesLanguageDetailsButExactIdBypassesLanguage() {
        assertEquals(listOf(english), filter.recentResults("英语", "en", null))
        assertEquals(emptyList<VoiceInfo>(), filter.recentResults("英语", "zh", null))
        assertEquals(listOf(english), filter.recentResults("aria", "zh", "aria"))
        assertEquals(emptyList<VoiceInfo>(), filter.recentResults("ARIA", "zh", "ARIA"))
    }

    @Test fun languageAndSearchAreIntersectedWithoutChangingCatalog() {
        assertEquals(listOf("zh", "en"), filter.languages)
        assertEquals(emptyList<VoiceInfo>(), filter.results("晓", "en"))
        assertEquals(listOf(chinese), filter.results("xiaoxiao", "zh"))
        assertEquals(voices, filter.results(""))
    }
}
