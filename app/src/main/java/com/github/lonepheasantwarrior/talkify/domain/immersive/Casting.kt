package com.github.lonepheasantwarrior.talkify.domain.immersive

import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingLimits
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingValidator
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.Role
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.VoiceRef
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo

/** 只根据用户确认的名单追加角色。分配结果随方案保存，不依赖下次请求的人物出场顺序。 */
object Casting {
    private fun VoiceInfo.matches(anchor: VoiceInfo) =
        group == anchor.group && sampleRate == anchor.sampleRate &&
            if (anchor.languages.tags.isEmpty()) {
                languages.tags.isEmpty() && languages.label == anchor.languages.label
            } else anchor.languages.tags.any(::supportsLanguageTag)

    /** 新方案从当前音色出发，优先选择同语言、同组、同采样率的不同声音。 */
    fun seed(profile: ReadingProfile, catalog: List<VoiceInfo>, preferredId: String?): ReadingProfile {
        val anchorId = profile.narratorVoice?.voiceId ?: preferredId
        val anchor = catalog.firstOrNull { it.voiceId == anchorId } ?: catalog.firstOrNull() ?: return profile
        val narrator = profile.narratorVoice ?: VoiceRef(anchor.voiceId)
        val alternatives = catalog.asSequence().filter { it.matches(anchor) && it.voiceId.isNotBlank() }
            .map { VoiceRef(it.voiceId) }.filter { it != narrator }.distinct()
        val dialogue = profile.defaultRoleVoice ?: alternatives.firstOrNull() ?: narrator
        val seeded = profile.copy(
            narratorVoice = narrator,
            defaultRoleVoice = dialogue,
            responseVoice = profile.responseVoice ?: alternatives.firstOrNull { it != dialogue },
        )
        if (seeded.roles.none { it.voice == null }) return seeded
        val pool = voicePool(seeded, catalog)
        var next = 0
        return seeded.copy(roles = seeded.roles.map { role ->
            if (role.voice != null) role else role.copy(voice = pool[next++ % pool.size])
        })
    }

    /** 先让每个新人物有不同的声音，尽量留出旁白。没有相同分组的候选时仍可用基础配音。 */
    fun voicePool(profile: ReadingProfile, catalog: List<VoiceInfo>): List<VoiceRef> {
        val primary = profile.defaultRoleVoice ?: return emptyList()
        val narrator = profile.narratorVoice
        val anchor = catalog.firstOrNull { it.voiceId == primary.voiceId }
        val used = profile.roles.mapNotNullTo(mutableSetOf()) { it.voice }
        val pool = linkedSetOf(primary)
        if (anchor != null) {
            catalog.asSequence()
                .filter { it.matches(anchor) }
                .filter { it.voiceId.isNotBlank() && it.voiceId != narrator?.voiceId }
                .mapTo(pool) { VoiceRef(it.voiceId) }
        }
        if (narrator != null) pool.add(narrator)
        val (fresh, reused) = pool.partition { it !in used }
        return fresh + reused
    }

    fun suggestions(plan: SpeechPlan): List<String> = plan.analysis.asSequence()
        .mapNotNull { it.speakerLabel }
        .distinctBy(ImmersiveReadingValidator::normalizeForMatch)
        .toList()

    fun assign(profile: ReadingProfile, names: List<String>, voices: List<VoiceRef>): ReadingProfile {
        if (voices.isEmpty()) return profile
        val known = profile.roles.flatMap { it.aliases + it.name }
            .mapTo(mutableSetOf(), ImmersiveReadingValidator::normalizeForMatch)
        val additions = names.asSequence()
            .filter { known.add(ImmersiveReadingValidator.normalizeForMatch(it)) }
            .take(ImmersiveReadingLimits.MAX_ROLES_PER_PROFILE - profile.roles.size)
            .mapIndexed { index, name ->
                Role(ImmersiveReadingValidator.newRoleId(), name, voice = voices[index % voices.size])
            }.toList()
        return profile.copy(roles = profile.roles + additions)
    }
}
