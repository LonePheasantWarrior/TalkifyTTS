package com.github.lonepheasantwarrior.talkify.domain.multirole

import com.github.lonepheasantwarrior.talkify.domain.model.multirole.MultiRoleIssue
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.MultiRoleIssueCode
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.MultiRoleState
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.MultiRoleValidator
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.ReadingProfile

/** 纯配置决策：选择候选方案，不读取磁盘、不创建供应商，也不承诺运行时可用。 */
object TtsRoutingPolicy {

    data class Selection(
        val providerId: String,
        val profile: ReadingProfile?,
        val fallback: Fallback? = null,
    )

    data class Fallback(
        val reason: FallbackReason,
        val detail: MultiRoleIssue? = null,
    )

    enum class FallbackReason {
        SETTINGS_UNREADABLE,
        NO_ACTIVE_PROFILE,
        PROFILE_INVALID,
        PROVIDER_UNKNOWN,
        PROVIDER_NOT_CONFIGURED,
        MODEL_NOT_READY,
        VOICE_UNAVAILABLE,
        OUTPUT_FORMAT_UNKNOWN,
        OUTPUT_FORMAT_MISMATCH,
    }

    fun resolve(mainProviderId: String, state: MultiRoleState?): Selection {
        if (state == null || state.failure != null) {
            return Selection(
                providerId = mainProviderId,
                profile = null,
                fallback = Fallback(FallbackReason.SETTINGS_UNREADABLE),
            )
        }
        val settings = state.settings
        if (!settings.enabled) {
            return Selection(mainProviderId, null)
        }
        val active = settings.activeProfile()
            ?: return Selection(
                mainProviderId, null,
                Fallback(FallbackReason.NO_ACTIVE_PROFILE),
            )
        val issues = MultiRoleValidator.validateProfile(active, settings.profiles)
        if (issues.isNotEmpty()) {
            return Selection(
                mainProviderId, null,
                Fallback(FallbackReason.PROFILE_INVALID, issues.first()),
            )
        }
        return Selection(active.providerId, active)
    }

    fun fallbackReasonFor(issue: MultiRoleIssue): FallbackReason = when (issue.code) {
        MultiRoleIssueCode.PROVIDER_UNKNOWN -> FallbackReason.PROVIDER_UNKNOWN
        MultiRoleIssueCode.PROVIDER_NOT_CONFIGURED -> FallbackReason.PROVIDER_NOT_CONFIGURED
        MultiRoleIssueCode.MODEL_NOT_READY -> FallbackReason.MODEL_NOT_READY
        MultiRoleIssueCode.VOICE_UNAVAILABLE -> FallbackReason.VOICE_UNAVAILABLE
        MultiRoleIssueCode.OUTPUT_FORMAT_UNKNOWN -> FallbackReason.OUTPUT_FORMAT_UNKNOWN
        MultiRoleIssueCode.OUTPUT_FORMAT_MISMATCH -> FallbackReason.OUTPUT_FORMAT_MISMATCH
        else -> FallbackReason.PROFILE_INVALID
    }
}
