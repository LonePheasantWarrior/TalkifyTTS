package com.github.lonepheasantwarrior.talkify.service.provider.impl

import com.github.lonepheasantwarrior.talkify.infrastructure.xml.AliyunVoiceLanguages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AliyunVoiceLanguagesTest {

    private val supported = listOf(
        "zho", "eng", "yue", "jpn", "kor", "fra", "deu", "spa", "ita", "por", "rus",
        "tha", "ind", "vie", "msa", "fil", "ara",
    )

    @Test
    fun `maps single and bilingual labels to declared codes`() {
        assertEquals(listOf("zho"), AliyunVoiceLanguages.localesFor("中文", supported))
        assertEquals(listOf("eng"), AliyunVoiceLanguages.localesFor("英文", supported))
        assertEquals(listOf("zho", "eng"), AliyunVoiceLanguages.localesFor("中英文", supported))
        assertEquals(listOf("spa"), AliyunVoiceLanguages.localesFor("墨西哥西班牙语", supported))
        assertEquals(listOf("por"), AliyunVoiceLanguages.localesFor("巴西葡萄牙语", supported))
        assertEquals(listOf("fil"), AliyunVoiceLanguages.localesFor("菲律宾语（他加禄语）", supported))
        assertEquals(listOf("yue"), AliyunVoiceLanguages.localesFor("粤语", supported))
    }

    @Test
    fun `multilingual flagship voices cover every declared language`() {
        assertEquals(supported, AliyunVoiceLanguages.localesFor("多语种与方言", supported))
    }

    @Test
    fun `undeclared small languages are not exposed to system discovery`() {
        assertTrue(AliyunVoiceLanguages.localesFor("乌克兰语", supported).isEmpty())
        assertTrue(AliyunVoiceLanguages.localesFor("", supported).isEmpty())
        assertTrue(AliyunVoiceLanguages.localesFor("unknown", supported).isEmpty())
    }
}
