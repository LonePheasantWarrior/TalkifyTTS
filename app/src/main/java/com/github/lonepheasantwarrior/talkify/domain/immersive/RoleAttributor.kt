package com.github.lonepheasantwarrior.talkify.domain.immersive

import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingValidator
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.RoleId

/**
 * 确定性归属：汇总每条台词来自左右两侧的有效证据。
 *
 * - 唯一角色（或多个证据指向同一角色）→ 采用；
 * - 不同角色冲突 → 旁白，不按距离/配置顺序决胜；
 * - 无证据 → 先尝试独立行轮读，否则由旁白接续。
 */
internal object RoleAttributor {

    data class Result(
        val roleId: RoleId?,
        val reason: AttributionReason,
        val candidate: String? = null,
    )

    fun attribute(
        evidences: List<AttributionEvidenceExtractor.Evidence>,
    ): Result {
        val first = evidences.firstOrNull() ?: return Result(null, AttributionReason.NO_EVIDENCE)
        val conflict = evidences.any {
            it.speakerRoleId != first.speakerRoleId || (first.speakerRoleId == null &&
                ImmersiveReadingValidator.normalizeForMatch(it.speakerName) !=
                ImmersiveReadingValidator.normalizeForMatch(first.speakerName))
        }
        if (conflict) return Result(null, AttributionReason.CONFLICT)
        val directions = evidences.map { it.direction }.toSet()
        val reason = when {
            directions.any { it == AttributionEvidenceExtractor.Direction.BOTH } -> AttributionReason.BOTH_SIDES
            AttributionEvidenceExtractor.Direction.LEFT in directions &&
                AttributionEvidenceExtractor.Direction.RIGHT in directions -> AttributionReason.BOTH_SIDES
            AttributionEvidenceExtractor.Direction.RIGHT in directions -> AttributionReason.RIGHT_LABEL
            else -> AttributionReason.LEFT_LABEL
        }
        return Result(first.speakerRoleId, reason, first.speakerName.takeIf { first.speakerRoleId == null })
    }
}

enum class AttributionReason {
    LEFT_LABEL,
    RIGHT_LABEL,
    BOTH_SIDES,
    CONFLICT,
    NO_EVIDENCE,
}
