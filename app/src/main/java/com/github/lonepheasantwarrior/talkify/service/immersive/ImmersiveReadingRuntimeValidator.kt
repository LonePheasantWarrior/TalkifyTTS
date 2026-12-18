package com.github.lonepheasantwarrior.talkify.service.immersive

import android.content.Context
import com.github.lonepheasantwarrior.talkify.domain.model.BaseProviderConfig
import com.github.lonepheasantwarrior.talkify.domain.model.ProviderIds
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingIssue
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingIssueCode
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingValidator
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingMode
import com.github.lonepheasantwarrior.talkify.service.provider.AudioConfig
import com.github.lonepheasantwarrior.talkify.service.provider.TtsProviderApi
import com.github.lonepheasantwarrior.talkify.service.provider.TtsSynthesisCapability
import com.github.lonepheasantwarrior.talkify.service.provider.TtsProviderFactory
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceCapabilityReason
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceOutputCapability

/**
 * 运行期方案校验：供应商已注册、配置就绪、每个实际使用音色可用，
 * 且所有音色的输出 PCM 格式完全一致。
 */
object ImmersiveReadingRuntimeValidator {

    data class Result(
        val issues: List<ImmersiveReadingIssue>,
        val audioConfig: AudioConfig?,
        val negotiated: Boolean = false,
    ) {
        val ok: Boolean get() = issues.isEmpty() && (audioConfig != null || negotiated)
    }

    /** UI/检查页使用：创建临时 Provider 后释放，不泄漏资源。 */
    fun validateProfile(
        context: Context,
        profile: ReadingProfile,
    ): Result {
        val staticIssues = ImmersiveReadingValidator.validateProfile(profile, listOf(profile))
        val provider = TtsProviderFactory.createProvider(profile.providerId)
            ?: return Result(
                staticIssues + ImmersiveReadingIssue(
                    ImmersiveReadingIssueCode.PROVIDER_UNKNOWN,
                    profile.id,
                ),
                null,
            )
        return try {
            val config = TtsProviderFactory.createConfigRepository(profile.providerId, context)
                ?.getConfig(profile.providerId)
            validateWithProvider(profile, provider, config, staticIssues)
        } catch (e: Exception) {
            Result(
                staticIssues + ImmersiveReadingIssue(
                    ImmersiveReadingIssueCode.PROVIDER_NOT_CONFIGURED,
                    profile.id,
                ),
                null,
            )
        } finally {
            try {
                provider.release()
            } catch (_: Exception) {
            }
        }
    }

    fun validateWithProvider(
        profile: ReadingProfile,
        provider: TtsSynthesisCapability,
        config: BaseProviderConfig?,
        staticIssues: List<ImmersiveReadingIssue> = ImmersiveReadingValidator.validateProfile(
            profile, listOf(profile)
        ),
    ): Result {
        if (staticIssues.any { it.code == ImmersiveReadingIssueCode.PROVIDER_UNKNOWN }) {
            return Result(staticIssues, null)
        }
        if (config == null || !provider.isConfigured(config)) {
            val code = if (profile.providerId == ProviderIds.LocalModel.providerId) {
                ImmersiveReadingIssueCode.MODEL_NOT_READY
            } else {
                ImmersiveReadingIssueCode.PROVIDER_NOT_CONFIGURED
            }
            return Result(staticIssues + ImmersiveReadingIssue(code, profile.id), null)
        }
        // 配置字段校验与服务层预检同口径：非法端点/非数字 AppID/残缺代理等
        // 必须在启动前拦住，否则界面校验通过后运行期才失败
        if (provider.validateConfig(config) != null) {
            return Result(
                staticIssues + ImmersiveReadingIssue(
                    ImmersiveReadingIssueCode.PROVIDER_NOT_CONFIGURED,
                    profile.id,
                ),
                null,
            )
        }

        val issues = staticIssues.toMutableList()
        var negotiated = false
        val formats = mutableListOf<AudioConfig>()
        val voices = buildList {
            profile.narratorVoice?.let { add(it.voiceId) }
            profile.defaultRoleVoice?.let { add(it.voiceId) }
            if (profile.mode == ReadingMode.NOVEL) profile.responseVoice?.let { add(it.voiceId) }
            addAll(profile.roles.mapNotNull { role -> role.voice?.voiceId })
        }.filter { it.isNotBlank() }.distinct()

        for (voiceId in voices) {
            val capability = try {
                provider.getVoiceOutputCapability(config, voiceId)
            } catch (_: Exception) {
                VoiceOutputCapability.Unknown
            }
            when (capability) {
                VoiceOutputCapability.Negotiated -> negotiated = true
                is VoiceOutputCapability.Known -> formats += capability.audioConfig
                is VoiceOutputCapability.Unsupported -> {
                    val code = when (capability.reason) {
                        VoiceCapabilityReason.VOICE_UNSUPPORTED -> ImmersiveReadingIssueCode.VOICE_UNAVAILABLE
                        VoiceCapabilityReason.PROVIDER_UNSUPPORTED,
                        VoiceCapabilityReason.OUTPUT_FORMAT_UNKNOWN,
                        VoiceCapabilityReason.OUTPUT_FORMAT_VARIES -> ImmersiveReadingIssueCode.OUTPUT_FORMAT_UNKNOWN
                    }
                    issues += ImmersiveReadingIssue(code, profile.id, field = voiceId)
                }
                VoiceOutputCapability.Unknown ->
                    issues += ImmersiveReadingIssue(ImmersiveReadingIssueCode.OUTPUT_FORMAT_UNKNOWN, profile.id, field = voiceId)
            }
        }
        val distinctFormats = formats.distinct()
        if (distinctFormats.size > 1) {
            issues += ImmersiveReadingIssue(ImmersiveReadingIssueCode.OUTPUT_FORMAT_MISMATCH, profile.id)
        }
        val audioConfig = if (negotiated) null else distinctFormats.singleOrNull()?.takeIf { issues.isEmpty() }
        return Result(issues, audioConfig, negotiated)
    }
}
