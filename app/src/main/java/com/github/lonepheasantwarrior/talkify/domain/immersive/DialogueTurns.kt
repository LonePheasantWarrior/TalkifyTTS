package com.github.lonepheasantwarrior.talkify.domain.immersive

import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingValidator
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingProfile

/** 只对当前请求排声部，不生成身份。独立对白即使被阅读器逐行发送，也不必退成旁白。 */
internal object DialogueTurns {
    fun arrange(text: String, parts: List<AnalyzedSegment>, profile: ReadingProfile): List<AnalyzedSegment> {
        val dialogue = profile.defaultRoleVoice?.voiceId ?: return parts
        val response = profile.effectiveResponse?.voiceId ?: dialogue
        val result = parts.toMutableList()

        fun arrangeRun(first: Int, last: Int) {
            val start = parts[first]
            val end = parts[last]
            val paired = first != last
            // 书名、术语或夹在叙述里的引文不单独换声。对话末句可紧跟「看似随意的回答…」。
            val startsLine = lineEdge(text, start.start - 1, -1)
            if (!paired) {
                if (!startsLine || start.reason != AttributionReason.NO_EVIDENCE) return
                // 阅读器按段提交时也保留句子式引语；“勇气”是…这类短语仍按旁白。
                if (!lineEdge(text, end.endExclusive, 1) &&
                    (start.start until start.endExclusive).none { text[it] in "，。！？…,.!?" }
                ) return
            }
            val fixedStart = start.reason != AttributionReason.NO_EVIDENCE || !startsLine
            val fixedEnd = end.reason != AttributionReason.NO_EVIDENCE
            val oddTransitions = ((last - first) / 2) % 2 == 1
            var reply = when {
                fixedStart -> start.voiceId != dialogue
                fixedEnd && (end.voiceId == dialogue || end.voiceId == response) ->
                    (end.voiceId == response) xor oddTransitions
                else -> false
            }
            for (index in first..last step 2) {
                val part = parts[index]
                if (part.reason == AttributionReason.NO_EVIDENCE && (index != first || !fixedStart)) {
                    result[index] = part.copy(
                        layer = if (reply) ReadingLayer.RESPONSE else ReadingLayer.DIALOGUE,
                        voiceId = if (reply) response else dialogue,
                        automaticTurn = paired,
                    )
                }
                reply = !reply
            }
        }

        var first = -1
        var last = -1
        for ((index, part) in parts.withIndex()) {
            if (part.kind != SegmentKind.SPEECH || part.reason == AttributionReason.CONFLICT) continue
            val line = text.substring(part.start, part.endExclusive)
            if (line.any { it in breaks } || !ImmersiveReadingValidator.hasReadableContent(line)) continue
            if (first < 0 || index != last + 2 ||
                !singleBreak.matches(text.substring(parts[last].endExclusive, part.start))
            ) {
                if (first >= 0) arrangeRun(first, last)
                first = index
            }
            last = index
        }
        if (first >= 0) arrangeRun(first, last)
        return result
    }

    private fun lineEdge(text: String, start: Int, step: Int): Boolean {
        var i = start
        while (i in text.indices && text[i] !in breaks) {
            if (!text[i].isWhitespace()) return false
            i += step
        }
        return true
    }

    private const val breaks = "\r\n\u2028\u2029"
    private val singleBreak = Regex("""\h*(?:\r\n|[\r\n\u2028])\h*""")
}
