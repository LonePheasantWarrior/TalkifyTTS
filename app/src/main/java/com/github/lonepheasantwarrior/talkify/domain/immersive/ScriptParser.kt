package com.github.lonepheasantwarrior.talkify.domain.immersive

import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingLimits
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingValidator
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.Role

/** 一行一人。标签与换行仍属于原文展示区间，但“人物：”标签不送入 TTS。 */
internal object ScriptParser {
    fun parse(text: String, profile: ReadingProfile): ParsedReading {
        val cast = buildMap<String, Role> {
            for (role in profile.roles) {
                for (name in role.aliases + role.name) put(ImmersiveReadingValidator.normalizeForMatch(name), role)
            }
        }
        val spans = mutableListOf<AnalyzedSegment>()
        var start = 0
        var count = 0
        while (start < text.length) {
            val lineStart = start
            var end = start
            while (end < text.length && text[end] !in "\r\n\u2028\u2029") end++
            val line = text.substring(lineStart, end)
            if (end < text.length) {
                val separator = text[end++]
                if (separator == '\r' && text.getOrNull(end) == '\n') end++
            }
            val match = speaker(line)
            val label = match?.takeIf {
                ImmersiveReadingValidator.hasReadableContent(line, it.contentStart, it.contentEnd)
            }?.name
            val role = label?.let { cast[ImmersiveReadingValidator.normalizeForMatch(it)] }
            val speech = label != null && label != ImmersiveReadingValidator.RESERVED_NARRATOR_NAME
            if (speech && ++count > QuoteScanner.MAX_SPEECH_SPANS) {
                val plan = SpeechPlanBuilder.narrationFallback(text, profile, PlanWarnings(limitExceeded = true))
                return ParsedReading(profile.id, plan, 0)
            }
            val previous = spans.lastOrNull()
            val mergeNarration = !speech && match == null &&
                previous?.kind == SegmentKind.NARRATION &&
                previous.speakStart == previous.start &&
                previous.speakEndExclusive == previous.endExclusive
            if (mergeNarration) {
                spans[spans.lastIndex] = spans.last().copy(endExclusive = end, speakEndExclusive = end)
            } else {
                val voice = if (speech) role?.voice ?: profile.defaultRoleVoice else profile.narratorVoice
                val speakStart = match?.let { lineStart + it.contentStart } ?: lineStart
                val speakEnd = match?.let { lineStart + it.contentEnd } ?: end
                spans += AnalyzedSegment(
                    start = lineStart,
                    endExclusive = end,
                    kind = if (speech) SegmentKind.SPEECH else SegmentKind.NARRATION,
                    roleId = role?.id,
                    roleName = role?.name,
                    layer = when {
                        !speech -> ReadingLayer.NARRATOR
                        role != null -> ReadingLayer.CHARACTER
                        else -> ReadingLayer.DIALOGUE
                    },
                    voiceId = voice?.voiceId.orEmpty(),
                    reason = null,
                    speakerLabel = label?.takeIf { speech && role == null && it != ImmersiveReadingValidator.RESERVED_DEFAULT_ROLE_NAME },
                    speakStart = speakStart,
                    speakEndExclusive = speakEnd,
                )
            }
            start = end
        }
        return ParsedReading(profile.id, SpeechPlanBuilder.build(text, spans, profile), count)
    }

    private data class Speaker(val name: String, val contentStart: Int, val contentEnd: Int)

    private fun speaker(line: String): Speaker? {
        val colon = line.indexOfFirst { it == ':' || it == '：' }
        if (colon <= 0 || line.startsWith("//", colon + 1)) return null
        val name = line.substring(0, colon).trim()
        if (ImmersiveReadingValidator.codepointCount(name) !in 1..ImmersiveReadingLimits.MAX_NAME_CODE_POINTS ||
            name.all { it.isDigit() } || name.any { it in "。！？；，、“”「」!?,;/" }
        ) return null
        val contentStart = colon + 1
        var spoken = contentStart
        while (spoken < line.length) {
            val cp = line.codePointAt(spoken)
            if (!ImmersiveReadingValidator.isUnicodeWhitespace(cp)) break
            spoken += Character.charCount(cp)
        }
        var spokenEnd = line.length
        while (spokenEnd > spoken) {
            val cp = line.codePointBefore(spokenEnd)
            if (!ImmersiveReadingValidator.isUnicodeWhitespace(cp)) break
            spokenEnd -= Character.charCount(cp)
        }
        return Speaker(name, spoken, spokenEnd)
    }
}
