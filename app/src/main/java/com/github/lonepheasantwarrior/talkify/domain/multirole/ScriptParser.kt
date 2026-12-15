package com.github.lonepheasantwarrior.talkify.domain.multirole

import com.github.lonepheasantwarrior.talkify.domain.model.multirole.MultiRoleLimits
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.MultiRoleValidator
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.Role

/** 一行一人。标签与换行仍属于原文，不为标签单独发起合成请求。 */
internal object ScriptParser {
    fun parse(text: String, profile: ReadingProfile): ParsedReading {
        val cast = buildMap<String, Role> {
            for (role in profile.roles) {
                for (name in role.aliases + role.name) put(MultiRoleValidator.normalizeForMatch(name), role)
            }
        }
        val spans = mutableListOf<AnalyzedSegment>()
        var start = 0
        var count = 0
        while (start < text.length) {
            var end = start
            while (end < text.length && text[end] !in "\r\n\u2028\u2029") end++
            val line = text.substring(start, end)
            if (end < text.length) {
                val separator = text[end++]
                if (separator == '\r' && text.getOrNull(end) == '\n') end++
            }
            val label = speaker(line)
            val role = label?.let { cast[MultiRoleValidator.normalizeForMatch(it)] }
            val speech = label != null && label != MultiRoleValidator.RESERVED_NARRATOR_NAME
            if (speech && ++count > QuoteScanner.MAX_SPEECH_SPANS) {
                val plan = SpeechPlanBuilder.narrationFallback(text, profile, PlanWarnings(limitExceeded = true))
                return ParsedReading(profile.id, plan, 0)
            }
            if (!speech && spans.lastOrNull()?.kind == SegmentKind.NARRATION) {
                spans[spans.lastIndex] = spans.last().copy(endExclusive = end)
            } else {
                val voice = if (speech) role?.voice ?: profile.defaultRoleVoice else profile.narratorVoice
                spans += AnalyzedSegment(
                    start, end, if (speech) SegmentKind.SPEECH else SegmentKind.NARRATION,
                    role?.id, role?.name, layer = when {
                        !speech -> ReadingLayer.NARRATOR
                        role != null -> ReadingLayer.CHARACTER
                        else -> ReadingLayer.DIALOGUE
                    },
                    voiceId = voice?.voiceId.orEmpty(), reason = null,
                    speakerLabel = label?.takeIf { speech && role == null && it != MultiRoleValidator.RESERVED_DEFAULT_ROLE_NAME },
                )
            }
            start = end
        }
        return ParsedReading(profile.id, SpeechPlanBuilder.build(text, spans, profile), count)
    }

    private fun speaker(line: String): String? {
        val colon = line.indexOfFirst { it == ':' || it == '：' }
        if (colon <= 0 || line.startsWith("//", colon + 1)) return null
        val name = line.substring(0, colon).trim()
        if (MultiRoleValidator.codepointCount(name) !in 1..MultiRoleLimits.MAX_NAME_CODE_POINTS ||
            name.all { it.isDigit() } || name.any { it in "。！？；，、“”「」!?,;/" }
        ) return null
        return name.takeIf { MultiRoleValidator.hasReadableContent(line, colon + 1, line.length) }
    }
}
