package com.github.lonepheasantwarrior.talkify.domain.immersive

import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguages
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.*
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import org.junit.Assert.*
import org.junit.Test

class ImmersiveReadingTest {
    private val profile = ReadingProfile(
        ProfileId("test"), "故事", "azure", VoiceRef("n"), VoiceRef("d"),
        responseVoice = VoiceRef("r"),
    )
    private fun parse(text: String) = ImmersiveReadingParser.parse(text, profile).plan

    @Test fun implicitExchangeDoesNotInventIdentitiesOrSwallowTrailingNarration() {
        val text = """
            程恺奕则跪在一旁服侍
            “嗯，今天我下山去看看，在家好好练功”
            “是，弟子明白”看似随意的回答，实则他是很想出去的。从他记事起就生活在这座大山里，从未出去过半步。
            陆淮自然是知道程恺奕在想什么，心中有些发酸，毕竟孩子本来也不属于这里。
        """.trimIndent()
        val plan = parse(text)
        assertEquals(listOf("n", "d", "r", "n"), plan.segments.map { it.voiceId })
        assertEquals(text.indexOf("看似"), plan.segments.last().start)
        assertEquals(text, plan.segments.joinToString("") { text.substring(it.start, it.endExclusive) })
        assertTrue(plan.analysis.all { it.roleId == null && it.speakerLabel == null })
        val reply = plan.analysis.single { it.layer == ReadingLayer.RESPONSE }
        assertEquals("r", SpeechPlanBuilder.excerpt(plan, reply).segments.single().voiceId)
    }

    @Test fun separateRequestsRecognizeDialogueButNeverBorrowTheLastTurn() {
        assertEquals("d", parse("“走吧”").segments.single().voiceId)
        assertEquals(listOf("d", "n"), parse("“是，弟子明白”他低下头。").segments.map { it.voiceId })
        assertEquals("d", parse("“好”").segments.single().voiceId)
        assertEquals("n", parse("“勇气”是一个名词。").segments.single().voiceId)
        assertEquals("n", parse("她提到了“出发！”这句话。").segments.single().voiceId)
        assertEquals(listOf("d", "r", "d"), parse("“走”\n“好”\n\n“等一下”").segments.map { it.voiceId })
    }

    @Test fun seedRespectsLanguageRateAndDeduplicatesWithoutRequiringThreeVoices() {
        fun voice(id: String, lang: String = "zh", rate: Int = 24000) =
            VoiceInfo(id, id, sampleRate = rate, languages = VoiceLanguages.fromCatalog(lang, tags = listOf(lang)))
        val empty = ReadingProfile(profile.id, profile.name, profile.providerId)
        val catalog = listOf(voice("en", "en"), voice("n"), voice("d"), voice("d"), voice("low", rate = 8000))
        val two = Casting.seed(empty, catalog, "n")
        assertEquals(VoiceRef("n"), two.effectiveResponse)
        assertEquals(VoiceRef("d"), two.defaultRoleVoice)
        assertEquals(profile, Casting.seed(empty, catalog + voice("r"), "n"))
        val single = Casting.seed(empty, listOf(voice("n")), "n")
        assertEquals(single.narratorVoice, single.defaultRoleVoice)
        assertEquals(single.narratorVoice, single.effectiveResponse)
    }

    @Test fun automaticCastingUsesSharedLanguageTagsAndKeepsExplicitBindings() {
        fun voice(id: String, vararg tags: String) = VoiceInfo(id, id, languages = VoiceLanguages.fromTags(tags.toList()))
        val voices = listOf(voice("n", "zh_CN"), voice("en", "en"), voice("unknown"),
            voice("d", "ja", "zh-Hant"), voice("r", "zh"))
        val empty = ReadingProfile(profile.id, profile.name, profile.providerId)
        assertEquals(profile, Casting.seed(empty, voices, "n"))
        assertEquals(listOf(VoiceRef("d"), VoiceRef("r"), VoiceRef("n")), Casting.voicePool(profile, voices))
        assertEquals(profile, Casting.seed(profile, voices.drop(4), "r"))
    }

    @Test fun optionalResponseSurvivesStorageAndOldProfilesStillWork() {
        for (p in listOf(profile, profile.copy(responseVoice = null))) {
            val settings = ImmersiveReadingSettings(true, p.id, listOf(p))
            val raw = (ImmersiveReadingJson.encode(settings) as ImmersiveReadingJson.EncodeResult.Success).json
            val restored = (ImmersiveReadingJson.decode(raw) as ImmersiveReadingJson.DecodeResult.Success).settings
            assertEquals(settings, restored)
            val plan = ImmersiveReadingParser.parse("“走”\n“好”", restored.activeProfile()!!).plan
            assertEquals(p.effectiveResponse?.voiceId, plan.segments.last().voiceId)
        }
    }

    @Test fun providerSwitchClosesEnabledModeWithoutDroppingProfiles() {
        val settings = ImmersiveReadingSettings(
            enabled = true,
            activeProfileId = profile.id,
            profiles = listOf(profile),
        )
        val closed = settings.disabledOnProviderSwitch()
        assertFalse(closed.enabled)
        assertEquals(profile.id, closed.activeProfileId)
        assertEquals(listOf(profile), closed.profiles)
        assertSame(closed, closed.disabledOnProviderSwitch())
    }

    @Test fun distinctCuesUseLocalVoicesWithoutCreatingPersistentIdentities() {
        val plan = parse("小林说：“出发。”阿晴问：“去哪？”小林答：“山顶。”")
        val lines = plan.analysis.filter { it.kind == SegmentKind.SPEECH }
        assertEquals(listOf("d", "r", "d"), lines.map { it.voiceId })
        assertTrue(lines.all { it.roleId == null })
        assertEquals(listOf("小林", "阿晴"), Casting.suggestions(plan))
        assertEquals("d", parse("阿晴问：“去哪？”").analysis.last().voiceId)
    }
}
