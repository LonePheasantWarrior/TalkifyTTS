package com.github.lonepheasantwarrior.talkify.domain.immersive

import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingValidator

internal object NovelParser {
    private fun buildInitialSpans(
        text: String,
        speechSpans: List<IntRange>,
        profile: ReadingProfile,
        attributions: List<RoleAttributor.Result>,
    ): List<AnalyzedSegment> {
        val result = ArrayList<AnalyzedSegment>(speechSpans.size * 2 + 1)
        var cursor = 0
        val narrator = SpeechPlanBuilder.narratorVoice(profile)
        val defaultVoice = profile.defaultRoleVoice?.voiceId.orEmpty()
        val rolesById = profile.roles.associateBy { it.id }
        // 只给本次文本中反复出现的明确标签排声部；不生成角色、不写入方案。
        val cues = mutableMapOf<String, ReadingLayer>()
        for ((index, span) in speechSpans.withIndex()) {
            if (span.first < cursor) continue
            if (span.first > cursor) {
                result += AnalyzedSegment(
                    start = cursor,
                    endExclusive = span.first,
                    kind = SegmentKind.NARRATION,
                    roleId = null,
                    roleName = null,
                    layer = ReadingLayer.NARRATOR,
                    voiceId = narrator,
                    reason = null,
                )
            }
            val attribution = attributions[index]
            val role = attribution.roleId?.let { rolesById[it] }
            val layer = when {
                role != null -> ReadingLayer.CHARACTER
                attribution.candidate == null -> ReadingLayer.NARRATOR
                else -> cues.getOrPut(ImmersiveReadingValidator.normalizeForMatch(attribution.candidate)) {
                    if (cues.size % 2 == 0) ReadingLayer.DIALOGUE else ReadingLayer.RESPONSE
                }
            }
            result += AnalyzedSegment(
                start = span.first,
                endExclusive = span.last + 1,
                kind = SegmentKind.SPEECH,
                roleId = role?.id,
                roleName = role?.name,
                layer = layer,
                voiceId = when (layer) {
                    ReadingLayer.NARRATOR -> narrator
                    ReadingLayer.DIALOGUE -> defaultVoice
                    ReadingLayer.RESPONSE -> profile.effectiveResponse?.voiceId ?: defaultVoice
                    ReadingLayer.CHARACTER -> role?.voice?.voiceId ?: defaultVoice
                },
                reason = attribution.reason,
                speakerLabel = attribution.candidate,
            )
            cursor = span.last + 1
        }
        if (cursor < text.length) {
            result += AnalyzedSegment(
                start = cursor,
                endExclusive = text.length,
                kind = SegmentKind.NARRATION,
                roleId = null,
                roleName = null,
                layer = ReadingLayer.NARRATOR,
                voiceId = narrator,
                reason = null,
            )
        }
        return result
    }

    /** 小说：扫描 + 证据 + 归属 + 计划。 */
    fun parse(
        text: String,
        profile: ReadingProfile,
    ): ParsedReading {
        val scan = QuoteScanner.scan(text, profile.delimiters)
        if (scan.limitExceeded) {
            return ParsedReading(
                profileId = profile.id,
                plan = SpeechPlanBuilder.narrationFallback(
                    text, profile,
                    PlanWarnings(limitExceeded = true),
                ),
                speechCount = 0,
            )
        }
        val warnings = PlanWarnings(unclosedQuote = scan.unclosedTail)
        val spans = scan.speechSpans
        if (spans.isEmpty()) {
            return ParsedReading(
                profileId = profile.id,
                plan = SpeechPlanBuilder.narrationFallback(text, profile, warnings),
                speechCount = 0,
            )
        }
        val dictionary = RoleDictionary(profile.roles)
        val extractor = AttributionEvidenceExtractor(dictionary)
        val matchText = RoleDictionary.buildMatchText(text)

        // 每个 gap 只分析一次，左右两侧共用同一份证据，避免各台词独立搜索后互相争抢
        val speechEvidences = List(spans.size) { mutableListOf<AttributionEvidenceExtractor.Evidence>() }
        var totalCandidates = 0
        val gapCount = spans.size + 1
        for (gapIndex in 0 until gapCount) {
            val gapStart = if (gapIndex == 0) 0 else spans[gapIndex - 1].last + 1
            val gapEnd = if (gapIndex == spans.size) text.length else spans[gapIndex].first
            val hasLeft = gapIndex > 0
            val hasRight = gapIndex < spans.size
            val evidence = extractor.analyzeGap(text, matchText, gapStart, gapEnd, hasLeft, hasRight)
            totalCandidates += evidence.candidateCount
            if (totalCandidates > MAX_EVIDENCE_CANDIDATES) {
                return ParsedReading(
                    profileId = profile.id,
                    plan = SpeechPlanBuilder.narrationFallback(
                        text, profile,
                        warnings.copy(limitExceeded = true),
                    ),
                    speechCount = spans.size,
                )
            }
            if (hasLeft) speechEvidences[gapIndex - 1] += evidence.forLeft
            if (hasRight) speechEvidences[gapIndex] += evidence.forRight
        }

        val attributions = speechEvidences.map(RoleAttributor::attribute)
        val parts = buildInitialSpans(text, spans, profile, attributions)
        val analysis = DialogueTurns.arrange(text, parts, profile)
        val plan = SpeechPlanBuilder.build(text, analysis, profile, warnings)
        return ParsedReading(profileId = profile.id, plan = plan, speechCount = spans.size)
    }

    private const val MAX_EVIDENCE_CANDIDATES = 4096
}
