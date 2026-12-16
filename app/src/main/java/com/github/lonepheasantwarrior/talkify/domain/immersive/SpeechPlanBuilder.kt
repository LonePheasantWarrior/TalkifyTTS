package com.github.lonepheasantwarrior.talkify.domain.immersive

import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingValidator
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ProfileId
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.RoleId

/** 计划区间类型：旁白或台词。 */
enum class SegmentKind { NARRATION, SPEECH }

/** 文本是什么、用哪条声部读、是否知道人物是三个独立问题。 */
enum class ReadingLayer { NARRATOR, DIALOGUE, RESPONSE, CHARACTER }

/**
 * 预览用分析结果：保留未合并、未附着标点的原始分区与归属理由。
 * 文本始终来自原文 `substring(start, endExclusive)`，不做 trim/过滤。
 */
data class AnalyzedSegment(
    val start: Int,
    val endExclusive: Int,
    val kind: SegmentKind,
    val roleId: RoleId?,
    val roleName: String?,
    val layer: ReadingLayer,
    val voiceId: String,
    val reason: AttributionReason?,
    /** 编辑器中可供绑定的说话人标签，不代表已经保存的角色。 */
    val speakerLabel: String? = null,
    /** 无署名独立行的自动轮读；与说话人证据正交。 */
    val automaticTurn: Boolean = false,
    /** 实际送给 TTS 的区间；默认与展示区间相同。对话稿用它跳过“人物：”标签。 */
    val speakStart: Int = start,
    val speakEndExclusive: Int = endExclusive,
) {
    // 分析仍保留引语及原因；执行时可与相邻旁白合并，避免额外请求。
    val narrationFallback: Boolean
        get() = kind == SegmentKind.SPEECH && layer == ReadingLayer.NARRATOR
}

/**
 * 实际交给顺序执行器的区间；相邻同角色同音色区间已合并，纯标点已附着。
 * 展示区间始终覆盖原文；[speakStart]/[speakEndExclusive] 可跳过不朗读的标签。
 */
data class SpeechSegment(
    val start: Int,
    val endExclusive: Int,
    val kind: SegmentKind,
    val roleId: RoleId?,
    val voiceId: String,
    val speakStart: Int = start,
    val speakEndExclusive: Int = endExclusive,
)

data class PlanWarnings(
    val unclosedQuote: Boolean = false,
    val limitExceeded: Boolean = false,
    val budgetExceeded: Boolean = false,
)

data class SpeechPlan(
    val text: String,
    val segments: List<SpeechSegment>,
    val analysis: List<AnalyzedSegment>,
    val warnings: PlanWarnings,
    val hasReadableContent: Boolean,
) {
    /** 实际送入供应商的文本；展示区间可以比它更宽（含对话稿标签）。 */
    fun spokenText(segment: SpeechSegment): String =
        text.substring(segment.speakStart, segment.speakEndExclusive)
}

data class ParsedReading(
    val profileId: ProfileId,
    val plan: SpeechPlan,
    val speechCount: Int,
)

/**
 * 从原始分析区间构建执行计划。
 *
 * 不变量（文档第 4.1 节）：
 * - 有序区间覆盖 `[0, text.length)`、相邻无缝、不重叠；
 * - 每段 `substring(start, endExclusive)` 按序拼接逐 UTF-16 单元等于原文；
 * - 空白/纯标点区间附着到相邻可发声区间（优先左侧），保留每个源字符一次；
 * - 整次请求没有可发声文本时不伪造音频。
 */
object SpeechPlanBuilder {

    fun build(
        text: String,
        analysis: List<AnalyzedSegment>,
        profile: ReadingProfile,
        warnings: PlanWarnings = PlanWarnings(),
    ): SpeechPlan {
        // 先检查来源区间，再读取字符。回退时预览和实际合成必须使用同一份旁白计划。
        val segments = ArrayList<SpeechSegment>()
        var cursor = 0
        var includeLeading = true
        for (part in analysis) {
            val end = part.endExclusive
            if (part.start != cursor || end <= cursor || end > text.length ||
                part.speakStart < part.start || part.speakEndExclusive > end ||
                part.speakStart > part.speakEndExclusive
            ) {
                return narrationFallback(text, profile, warnings)
            }
            cursor = end
            val last = segments.lastOrNull()
            if (!ImmersiveReadingValidator.hasReadableContent(text, part.speakStart, part.speakEndExclusive)) {
                // 开头的标点随首个可读段；其余附到左侧。标签等不可朗读片段不并入朗读范围。
                if (last != null) {
                    val extendsSpeech = last.speakEndExclusive == last.endExclusive &&
                        part.speakStart == part.start
                    segments[segments.lastIndex] = last.copy(
                        endExclusive = end,
                        speakEndExclusive = if (extendsSpeech) end else last.speakEndExclusive,
                    )
                } else if (part.speakStart != part.start || part.speakEndExclusive != part.endExclusive) {
                    // 前导空白/标点可随首段进入朗读范围；显式跳过标签的前导片段不可。
                    includeLeading = false
                }
                continue
            }
            val kind = if (part.narrationFallback) SegmentKind.NARRATION else part.kind
            val spokenStart = if (last == null) {
                if (includeLeading && part.speakStart == part.start) 0 else part.speakStart
            } else {
                part.speakStart
            }
            val mergeable = last != null &&
                last.voiceId == part.voiceId && last.roleId == part.roleId && last.kind == kind &&
                last.endExclusive == part.start && last.speakEndExclusive == part.speakStart
            if (mergeable) {
                val tail = segments.last()
                segments[segments.lastIndex] = tail.copy(
                    endExclusive = end,
                    speakEndExclusive = part.speakEndExclusive,
                )
            } else {
                segments += SpeechSegment(
                    start = last?.endExclusive ?: 0,
                    endExclusive = end,
                    kind = kind,
                    roleId = part.roleId,
                    voiceId = part.voiceId,
                    speakStart = spokenStart,
                    speakEndExclusive = part.speakEndExclusive,
                )
            }
        }
        if (cursor != text.length) return narrationFallback(text, profile, warnings)
        if (segments.isEmpty()) {
            return narrationFallback(text, profile, warnings).copy(analysis = analysis)
        }
        return SpeechPlan(text, segments, analysis, warnings, hasReadableContent = true)
    }

    /** 片段试听保留全篇分析时的归属；单独重解析会丢失引号前后的说话人。 */
    fun excerpt(plan: SpeechPlan, segment: AnalyzedSegment): SpeechPlan {
        val source = plan.text.substring(segment.speakStart, segment.speakEndExclusive)
        val clip = segment.copy(
            start = 0,
            endExclusive = source.length,
            speakStart = 0,
            speakEndExclusive = source.length,
        )
        return SpeechPlan(
            source,
            listOf(
                SpeechSegment(
                    0, source.length, clip.kind, clip.roleId, clip.voiceId,
                    speakStart = 0, speakEndExclusive = source.length,
                )
            ),
            listOf(clip), PlanWarnings(), ImmersiveReadingValidator.hasReadableContent(source),
        )
    }

    /** 旁白完整原文回退（预算超限/解析失败时使用；绝不截断）。 */
    fun narrationFallback(
        text: String,
        profile: ReadingProfile,
        warnings: PlanWarnings,
    ): SpeechPlan = narration(text, narratorVoice(profile), warnings)

    /** 单音色与旁白回退共享同一覆盖规则；空音色表示使用供应商配置。 */
    fun narration(
        text: String,
        voice: String = "",
        warnings: PlanWarnings = PlanWarnings(),
    ): SpeechPlan {
        val analysis = if (text.isEmpty()) {
            emptyList()
        } else {
            listOf(
                AnalyzedSegment(
                    start = 0,
                    endExclusive = text.length,
                    kind = SegmentKind.NARRATION,
                    roleId = null,
                    roleName = null,
                    layer = ReadingLayer.NARRATOR,
                    voiceId = voice,
                    reason = null,
                )
            )
        }
        val segments = if (text.isEmpty()) emptyList() else {
            listOf(SpeechSegment(0, text.length, SegmentKind.NARRATION, null, voice))
        }
        return SpeechPlan(
            text = text,
            segments = segments,
            analysis = analysis,
            warnings = warnings,
            hasReadableContent = ImmersiveReadingValidator.hasReadableContent(text),
        )
    }

    fun narratorVoice(profile: ReadingProfile): String = profile.narratorVoice?.voiceId.orEmpty()
}
