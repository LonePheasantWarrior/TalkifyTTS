package com.github.lonepheasantwarrior.talkify.domain.immersive

import com.github.lonepheasantwarrior.talkify.domain.model.immersive.*
import com.github.lonepheasantwarrior.talkify.domain.model.VoiceLanguages
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import org.junit.Assert.*
import org.junit.Test

class ReadingStudioTest {
    private val profile = ReadingProfile(
        ProfileId("p"), "访谈", "xiaomi", VoiceRef("n"), VoiceRef("d"),
        listOf(Role(RoleId("a"), "阿晴", listOf("Qing"), VoiceRef("q"))),
        mode = ReadingMode.SCRIPT,
    )

    @Test fun copyNamesStayUniqueWithinUnicodeLimit() {
        val full = "𠀀".repeat(ImmersiveReadingLimits.MAX_NAME_CODE_POINTS)
        val first = profile.copy(name = full)
        val second = ImmersiveReadingValidator.uniqueProfileName("$full 副本", listOf(first))
        val third = ImmersiveReadingValidator.uniqueProfileName("$full 副本", listOf(first, profile.copy(name = second)))
        assertEquals("𠀀".repeat(36) + " (2)", second)
        assertEquals("𠀀".repeat(36) + " (3)", third)
    }

    @Test fun providerChangeSeedsUnassignedRolesAndKeepsExistingBindings() {
        val draft = profile.copy(narratorVoice = null, defaultRoleVoice = null,
            roles = profile.roles + Role(RoleId("b"), "小林", listOf("林")))
        val seeded = Casting.seed(draft, listOf("n", "d", "q").map { VoiceInfo(it, it) }, "n")
        assertEquals(profile.roles.first(), seeded.roles.first())
        assertEquals(draft.roles.last().copy(voice = VoiceRef("d")), seeded.roles.last())
        assertEquals(seeded, Casting.seed(seeded, emptyList(), null))
    }

    @Test fun scriptPreservesOffsetsAliasesAndLineEndings() {
        val text = "雨停了。\r\n  QING : 好！🌟\n小林：出发吧。\r旁白：上车了。"
        val reading = ImmersiveReadingParser.parse(text, profile)
        assertEquals(2, reading.speechCount)
        assertEquals(listOf("n", "q", "d", "n"), reading.plan.segments.map { it.voiceId })
        assertEquals(listOf("小林"), Casting.suggestions(reading.plan))
        assertEquals(text, reading.plan.segments.joinToString("") { text.substring(it.start, it.endExclusive) })
    }

    @Test fun pastedUnicodeSeparatorsPreserveEachSpeakerAndSource() {
        val text = "阿晴：好！\u2028小林：出发。\u2029旁白：天亮了。"
        val plan = ImmersiveReadingParser.parse(text, profile).plan
        assertEquals(listOf("q", "d", "n"), plan.segments.map { it.voiceId })
        assertEquals(text, plan.segments.joinToString("") { text.substring(it.start, it.endExclusive) })
    }

    @Test fun invalidLabelsDoNotCreateRoles() {
        val text = "12:30\nhttps://example.org\n：空\n小林：…\n旁白：天亮了。\n" + "人".repeat(41) + "：好"
        val plan = ImmersiveReadingParser.parse(text, profile).plan
        assertTrue(plan.segments.isNotEmpty())
        assertTrue(plan.segments.all { it.voiceId == "n" })
        assertTrue(Casting.suggestions(plan).isEmpty())
    }

    @Test fun scriptSpeechSkipsSpeakerLabelsButKeepsSourceOffsets() {
        val text = "雨停了。\n阿晴：好！\n旁白：天亮了。\n小林：出发吧。"
        val reading = ImmersiveReadingParser.parse(text, profile)
        val plan = reading.plan
        assertEquals(text, plan.segments.joinToString("") { text.substring(it.start, it.endExclusive) })
        assertEquals(listOf("雨停了。\n", "好！", "天亮了。", "出发吧。"), plan.segments.map { plan.spokenText(it) })

        val speech = plan.analysis.single { it.layer == ReadingLayer.CHARACTER }
        val clip = SpeechPlanBuilder.excerpt(plan, speech)
        assertEquals("好！", clip.text)
        assertEquals("好！", clip.spokenText(clip.segments.single()))
    }

    @Test fun sameRoleAdjacentScriptLinesDoNotMergeAcrossLabels() {
        val text = "阿晴：好。\n阿晴：走吧。"
        val plan = ImmersiveReadingParser.parse(text, profile).plan
        assertEquals(listOf("好。", "走吧。"), plan.segments.map { plan.spokenText(it) })
    }

    @Test fun adjacentUnlabeledScriptNarrationKeepsFullSpokenText() {
        val text = "第一行。\n第二行。\n"
        val plan = ImmersiveReadingParser.parse(text, profile).plan
        assertEquals(listOf(text), plan.segments.map { plan.spokenText(it) })
    }

    @Test fun silentLabeledScriptLineNeverLeaksLabelIntoTts() {
        val text = "阿晴：\n雨停了。\n小林：……\n旁白：天亮了。"
        val plan = ImmersiveReadingParser.parse(text, profile).plan
        val spoken = plan.segments.joinToString("") { plan.spokenText(it) }
        assertFalse(spoken.contains("阿晴"))
        assertFalse(spoken.contains("小林"))
        assertFalse(spoken.contains("旁白"))
        assertTrue(spoken.contains("雨停了。"))
        assertTrue(spoken.contains("天亮了。"))
    }

    @Test fun scriptAndNovelAreIndependent() {
        val text = "小林：你好。"
        assertEquals(0, ImmersiveReadingParser.parse(text, profile.copy(mode = ReadingMode.NOVEL)).speechCount)
        assertEquals(1, ImmersiveReadingParser.parse(text, profile).speechCount)
        assertEquals(0, ImmersiveReadingParser.parse("“你好。”", profile).speechCount)
    }

    @Test fun castingIsStableAcrossRequestsAndNeverReassignsAliases() {
        val names = listOf("QING", "小林", "Bob", "BOB")
        val assigned = Casting.assign(profile, names, listOf(VoiceRef("1"), VoiceRef("2")))
        assertEquals(3, assigned.roles.size)
        assertEquals(profile.roles.first(), assigned.roles.first())
        assertEquals("2", ImmersiveReadingParser.parse("bob: Hi", assigned).plan.segments.single().voiceId)
        assertEquals(assigned, Casting.assign(assigned, names, listOf(VoiceRef("3"))))
        assertEquals(1, profile.roles.size)
    }

    @Test fun suggestionsDoNotChangeVoicesUntilConfirmed() {
        val novel = profile.copy(mode = ReadingMode.NOVEL, roles = emptyList())
        val text = "雨停了。\n小林问：“现在出发吗？”\n阿晴说：“等一下。”\n他说：“好。”"
        val preview = ImmersiveReadingParser.parse(text, novel).plan
        assertTrue(preview.analysis.none { it.roleId != null })
        assertEquals(listOf("小林", "阿晴"), Casting.suggestions(preview))
        val cast = Casting.assign(novel, listOf("小林"), listOf(VoiceRef("x")))
        assertEquals("x", ImmersiveReadingParser.parse(text, cast).plan.analysis.first { it.kind == SegmentKind.SPEECH }.voiceId)
    }

    @Test fun excerptRetainsVoiceThatDependsOnSurroundingNarration() {
        val novel = profile.copy(mode = ReadingMode.NOVEL)
        val plan = ImmersiveReadingParser.parse("阿晴说：“出发吧！”", novel).plan
        val line = plan.analysis.single { it.kind == SegmentKind.SPEECH }
        val clip = SpeechPlanBuilder.excerpt(plan, line)
        assertEquals("“出发吧！”", clip.text)
        assertEquals("q", clip.segments.single().voiceId)
        assertEquals(0, clip.segments.single().start)
        assertEquals(clip.text.length, clip.segments.single().endExclusive)
        assertEquals("d", ImmersiveReadingParser.parse(clip.text, novel).plan.segments.single().voiceId)
    }

    @Test fun staticLimitsPreserveFullSource() {
        val text = "A: x\n".repeat(4097)
        val plan = ImmersiveReadingParser.parse(text, profile).plan
        assertTrue(plan.warnings.limitExceeded)
        assertEquals(text.length, plan.segments.single().endExclusive)
        assertTrue(ImmersiveReadingParser.parse(text, profile, 20).plan.warnings.budgetExceeded)
        val many = Casting.assign(profile, (1..200).map { "R$it" }, listOf(VoiceRef("x")))
        assertEquals(ImmersiveReadingLimits.MAX_ROLES_PER_PROFILE, many.roles.size)
    }

    @Test fun legacyProfilesRemainNovelAndNewModesRoundTrip() {
        val settings = ImmersiveReadingSettings(true, profile.id, listOf(profile))
        val encoded = (ImmersiveReadingJson.encode(settings) as ImmersiveReadingJson.EncodeResult.Success).json
        assertEquals(settings, (ImmersiveReadingJson.decode(encoded) as ImmersiveReadingJson.DecodeResult.Success).settings)
        val legacy = org.json.JSONObject(encoded)
        legacy.getJSONArray("profiles").getJSONObject(0).remove("mode")
        val decoded = ImmersiveReadingJson.decode(legacy.toString()) as ImmersiveReadingJson.DecodeResult.Success
        assertEquals(profile.copy(mode = ReadingMode.NOVEL), decoded.settings.activeProfile())
    }

    private fun novel(text: String, roles: List<Role> = emptyList()) =
        ImmersiveReadingParser.parse(text, profile.copy(mode = ReadingMode.NOVEL, roles = roles)).plan

    @Test fun suggestionsRespectBothSidesAndSharedPunctuation() {
        fun names(text: String) = novel(text).analysis
            .filter { it.kind == SegmentKind.SPEECH }.map { it.speakerLabel }
        assertEquals(listOf("小林", "阿晴"), names("小林问：“走吗？”\n“好。”阿晴答道。"))
        assertEquals(listOf("Alice"), names("\"Go,\" said Alice."))
        assertEquals(listOf(null, "小林"), names("“等一下。”小林说：“好。”"))
        assertEquals(listOf("小林", "小林"), names("“等一下。”小林说，“我还没好。”"))
        assertEquals(listOf(null), names("小林说：“好。”阿晴答道。"))
        assertEquals(listOf(null), names("“好。”她说。"))
    }

    @Test fun anonymousTurnTakingIsLocalAndNeverAssignsIdentities() {
        val text = "“出发”\r\n  “好”\n“跟上”\n“来了”"
        val plan = novel(text, profile.roles)
        assertEquals(listOf("d", "n", "d", "n"), plan.segments.map { it.voiceId })
        assertEquals(text, plan.segments.joinToString("") { text.substring(it.start, it.endExclusive) })
        val lines = plan.analysis.filter { it.kind == SegmentKind.SPEECH }
        assertTrue(lines.all { it.automaticTurn && it.roleId == null })
        assertEquals("n", SpeechPlanBuilder.excerpt(plan, lines[1]).segments.single().voiceId)
        assertFalse(novel("“好”").analysis.single().automaticTurn)
    }

    @Test fun anonymousTurnsStopAtSceneBreaksAndRespectNamedVoices() {
        for (gap in listOf(" ", "，", "\n \n", "\n天亮了。\n", "\u2029")) {
            assertFalse(novel("“走”${gap}“好”").analysis.any { it.automaticTurn })
        }
        val roles = listOf(profile.roles.first().copy(voice = VoiceRef("d")))
        fun voices(text: String) = novel(text, roles).analysis.filter { it.kind == SegmentKind.SPEECH }
            .map { it.voiceId }
        assertEquals(listOf("d", "n"), voices("阿晴说：“出发”\n“好”"))
        assertEquals(listOf("n", "d"), voices("“出发”\n“好”阿晴答道。"))
        assertEquals(listOf("n", "d"), voices("“走”\n“好”小林说。"))
        assertEquals(listOf("n", "d", "n", "d"), voices("“走”\n“好”\n“跟上”\n“来了”阿晴说。"))
        assertEquals(listOf("n", "d"), voices("“……”\n“好”"))
        assertEquals(listOf("d", "d"), voices("阿晴说：“出发”\n“好”阿晴答道。"))
    }

    @Test fun sharedCueAndTwoSidedHandoffUseTheSameRulesBeforeAndAfterCasting() {
        val text = "“等等，”小林顿了顿，接着说，“别走。”阿晴问，老周却问：“去哪儿？”"
        val plan = novel(text)
        // 第二句同时被小林与阿晴认领，不按距离猜人。
        assertEquals(listOf("小林", "老周"), Casting.suggestions(plan))
        assertTrue(plan.analysis.filter { it.kind == SegmentKind.SPEECH }[1].narrationFallback)
        val exchange = "“等一下，”小林笑着说，“还没到。”\n“走吧。”阿晴说，老周却问：“去哪儿？”"
        val names = listOf("小林", "阿晴", "老周")
        assertEquals(names, Casting.suggestions(novel(exchange)))
        val cast = Casting.assign(profile.copy(roles = emptyList()), names, listOf(VoiceRef("x"), VoiceRef("y"), VoiceRef("z")))
        val lines = novel(exchange, cast.roles).analysis.filter { it.kind == SegmentKind.SPEECH }
        assertEquals(listOf("小林", "小林", "阿晴", "老周"), lines.map { it.roleName })
        assertEquals(listOf("x", "x", "y", "z"), lines.map { it.voiceId })
    }

    @Test fun conflictAndAmbiguousProseMergeIntoNarration() {
        for (text in listOf("阿晴说：“走。”小林答道。", "他对阿晴说：“走。”", "他们把“出发”写在纸上。")) {
            val plan = novel(text, profile.roles)
            assertEquals("n", plan.segments.single().voiceId)
            assertEquals(text.length, plan.segments.single().endExclusive)
            assertTrue(Casting.suggestions(plan).isEmpty())
        }
        val line = novel("阿晴对小林说：“走。”", profile.roles).analysis.last()
        assertEquals("阿晴", line.roleName)
    }

    @Test fun batchPrioritizesDistinctMatchingVoicesAndPreservesPreviousCast() {
        fun voice(id: String, rate: Int = 24000, language: String = "zh") =
            VoiceInfo(id, id, sampleRate = rate, languages = VoiceLanguages.fromCatalog(language, tags = listOf(language)))
        val pool = Casting.voicePool(profile, listOf(
            voice("n"), voice("q"), voice("d"), voice("x"), voice("x"), voice("y"),
            voice("slow", 16000), voice("other", language = "en"),
        ))
        assertEquals(listOf("d", "x", "y", "n", "q"), pool.map { it.voiceId })
        assertEquals(listOf("q", "d", "x", "y"), Casting.assign(profile, listOf("甲", "乙", "丙"), pool)
            .roles.map { it.voice?.voiceId })
        assertEquals(listOf(VoiceRef("d"), VoiceRef("n")), Casting.voicePool(profile, emptyList()))
    }

    @Test fun punctuationOutsideQuotesAlsoSupportsInterruptedSpeech() {
        val plan = novel("“等等”，阿晴说，“别走。”", profile.roles)
        assertEquals(listOf("阿晴", "阿晴"), plan.analysis.filter { it.kind == SegmentKind.SPEECH }.map { it.roleName })
    }
}
