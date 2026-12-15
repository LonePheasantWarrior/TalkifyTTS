package com.github.lonepheasantwarrior.talkify.domain.multirole

import com.github.lonepheasantwarrior.talkify.domain.model.multirole.MultiRoleValidator
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.ProfileId
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.RoleId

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
) {
    // 分析仍保留引语及原因；执行时可与相邻旁白合并，避免额外请求。
    val narrationFallback: Boolean
        get() = kind == SegmentKind.SPEECH && layer == ReadingLayer.NARRATOR
}

/** 实际交给顺序执行器的区间；相邻同角色同音色区间已合并，纯标点已附着。 */
data class SpeechSegment(
    val start: Int,
    val endExclusive: Int,
    val kind: SegmentKind,
    val roleId: RoleId?,
    val voiceId: String,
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
)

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
        val readable = MultiRoleValidator.hasReadableContent(text)
        if (analysis.isEmpty()) {
            return SpeechPlan(
                text = text,
                segments = emptyList(),
                analysis = emptyList(),
                warnings = warnings,
                hasReadableContent = readable,
            )
        }

        if (!readable) {
            // 没有可发声文本时保留完整原文；服务层按既有契约报错/结束，不伪造音频
            val segment = SpeechSegment(0, text.length, SegmentKind.NARRATION, null, narratorVoice(profile))
            return SpeechPlan(text, listOf(segment), analysis, warnings, hasReadableContent = false)
        }

        val initial = analysis.map {
            SpeechSegment(it.start, it.endExclusive, if (it.narrationFallback) SegmentKind.NARRATION else it.kind, it.roleId, it.voiceId)
        }
        val attached = attachUnreadableSpans(text, initial)
        val merged = mergeAdjacentSameVoice(attached)
        if (!coversExactlyOnce(merged, text.length)) {
            // 防御性兜底：任何内部错误都退回旁白完整原文，绝不截断
            val segment = SpeechSegment(0, text.length, SegmentKind.NARRATION, null, narratorVoice(profile))
            return SpeechPlan(text, listOf(segment), analysis, warnings, hasReadableContent = true)
        }
        return SpeechPlan(text, merged, analysis, warnings, hasReadableContent = true)
    }

    /** 片段试听保留全篇分析时的归属；单独重解析会丢失引号前后的说话人。 */
    fun excerpt(plan: SpeechPlan, segment: AnalyzedSegment): SpeechPlan {
        val source = plan.text.substring(segment.start, segment.endExclusive)
        val clip = segment.copy(start = 0, endExclusive = source.length)
        return SpeechPlan(
            source,
            listOf(SpeechSegment(0, source.length, clip.kind, clip.roleId, clip.voiceId)),
            listOf(clip), PlanWarnings(), MultiRoleValidator.hasReadableContent(source),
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
            hasReadableContent = MultiRoleValidator.hasReadableContent(text),
        )
    }

    fun narratorVoice(profile: ReadingProfile): String = profile.narratorVoice?.voiceId.orEmpty()

    private fun attachUnreadableSpans(text: String, segments: List<SpeechSegment>): List<SpeechSegment> {
        val result = ArrayList<SpeechSegment>(segments.size)
        var pendingStart: Int? = null
        for (segment in segments) {
            val spanText = text.substring(segment.start, segment.endExclusive)
            if (!MultiRoleValidator.hasReadableContent(spanText)) {
                if (result.isNotEmpty()) {
                    val last = result.removeAt(result.lastIndex)
                    result += last.copy(endExclusive = segment.endExclusive)
                } else if (pendingStart == null) {
                    pendingStart = segment.start
                }
            } else {
                result += segment.copy(start = pendingStart ?: segment.start)
                pendingStart = null
            }
        }
        if (result.isEmpty() && pendingStart != null) {
            // 全部为纯标点：保留完整区间，由 hasReadableContent 判断不合成
            result += SpeechSegment(pendingStart, text.length, SegmentKind.NARRATION, null, "")
        }
        return result
    }

    private fun mergeAdjacentSameVoice(segments: List<SpeechSegment>): List<SpeechSegment> {
        val result = ArrayList<SpeechSegment>(segments.size)
        for (segment in segments) {
            val last = result.lastOrNull()
            if (last != null &&
                last.endExclusive == segment.start &&
                last.voiceId == segment.voiceId &&
                last.roleId == segment.roleId &&
                last.kind == segment.kind
            ) {
                result[result.lastIndex] = last.copy(endExclusive = segment.endExclusive)
            } else {
                result += segment
            }
        }
        return result
    }

    private fun coversExactlyOnce(segments: List<SpeechSegment>, textLength: Int): Boolean {
        var cursor = 0
        for (segment in segments) {
            if (segment.start != cursor || segment.endExclusive <= segment.start) return false
            cursor = segment.endExclusive
        }
        return cursor == textLength
    }
}
