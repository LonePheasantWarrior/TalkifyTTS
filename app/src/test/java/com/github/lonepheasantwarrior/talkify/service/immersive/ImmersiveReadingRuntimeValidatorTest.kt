package com.github.lonepheasantwarrior.talkify.service.immersive

import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingIssueCode
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ProfileId
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingMode
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.Role
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.RoleId
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.VoiceRef
import com.github.lonepheasantwarrior.talkify.service.provider.AudioConfig
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceCapabilityReason
import com.github.lonepheasantwarrior.talkify.service.provider.VoiceOutputCapability
import com.github.lonepheasantwarrior.talkify.testutil.FakeTtsProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImmersiveReadingRuntimeValidatorTest {

    private fun profile(): ReadingProfile = ReadingProfile(
        id = ProfileId("p"),
        name = "方案",
        providerId = "fake",
        narratorVoice = VoiceRef("narrator"),
        defaultRoleVoice = VoiceRef("default"),
        roles = listOf(
            Role(RoleId("r1"), "张三", aliases = emptyList(), voice = VoiceRef("zhang")),
            Role(RoleId("r2"), "李四", aliases = emptyList(), voice = VoiceRef("li")),
        ),
    )

    @Test
    fun `all known and identical formats pass`() {
        val provider = FakeTtsProvider { _, _, _ -> }
        val result = ImmersiveReadingRuntimeValidator.validateWithProvider(
            profile(), provider, FakeTtsProvider.FakeConfig()
        )
        assertTrue(result.ok)
        assertEquals(AudioConfig(sampleRate = 24000), result.audioConfig)
    }

    @Test
    fun `unknown capability blocks immersive reading`() {
        val provider = FakeTtsProvider { _, _, _ -> }
        provider.capability = { VoiceOutputCapability.Unknown }
        val result = ImmersiveReadingRuntimeValidator.validateWithProvider(
            profile(), provider, FakeTtsProvider.FakeConfig()
        )
        assertFalse(result.ok)
        assertTrue(result.issues.any { it.code == ImmersiveReadingIssueCode.OUTPUT_FORMAT_UNKNOWN })
    }

    @Test
    fun `format mismatch blocks immersive reading`() {
        val provider = FakeTtsProvider { _, _, _ -> }
        provider.capability = { voiceId ->
            if (voiceId == "li") {
                VoiceOutputCapability.Known(AudioConfig(sampleRate = 32000))
            } else {
                VoiceOutputCapability.Known(AudioConfig(sampleRate = 24000))
            }
        }
        val result = ImmersiveReadingRuntimeValidator.validateWithProvider(
            profile(), provider, FakeTtsProvider.FakeConfig()
        )
        assertFalse(result.ok)
        assertTrue(result.issues.any { it.code == ImmersiveReadingIssueCode.OUTPUT_FORMAT_MISMATCH })
    }

    @Test
    fun `unsupported voice and provider reason are mapped`() {
        val provider = FakeTtsProvider { _, _, _ -> }
        provider.capability = { voiceId ->
            if (voiceId == "li") {
                VoiceOutputCapability.Unsupported(VoiceCapabilityReason.VOICE_UNSUPPORTED)
            } else {
                VoiceOutputCapability.Unsupported(VoiceCapabilityReason.OUTPUT_FORMAT_UNKNOWN)
            }
        }
        val result = ImmersiveReadingRuntimeValidator.validateWithProvider(
            profile(), provider, FakeTtsProvider.FakeConfig()
        )
        assertTrue(result.issues.any { it.code == ImmersiveReadingIssueCode.VOICE_UNAVAILABLE })
        assertTrue(result.issues.any { it.code == ImmersiveReadingIssueCode.OUTPUT_FORMAT_UNKNOWN })
    }

    @Test
    fun `unconfigured provider blocks`() {
        val provider = FakeTtsProvider { _, _, _ -> }
        provider.configured = false
        val result = ImmersiveReadingRuntimeValidator.validateWithProvider(
            profile(), provider, FakeTtsProvider.FakeConfig()
        )
        assertFalse(result.ok)
        assertTrue(result.issues.any { it.code == ImmersiveReadingIssueCode.PROVIDER_NOT_CONFIGURED })
    }

    @Test
    fun `field validation failure blocks before synthesis`() {
        val provider = FakeTtsProvider { _, _, _ -> }
        provider.configValidationError = "接口地址无效"
        val result = ImmersiveReadingRuntimeValidator.validateWithProvider(
            profile(), provider, FakeTtsProvider.FakeConfig()
        )
        assertFalse(result.ok)
        assertTrue(result.issues.any { it.code == ImmersiveReadingIssueCode.PROVIDER_NOT_CONFIGURED })
        assertTrue(result.audioConfig == null)
    }

    @Test
    fun `static issue is surfaced`() {
        val provider = FakeTtsProvider { _, _, _ -> }
        val broken = profile().copy(narratorVoice = null)
        val result = ImmersiveReadingRuntimeValidator.validateWithProvider(
            broken, provider, FakeTtsProvider.FakeConfig()
        )
        assertFalse(result.ok)
        assertTrue(result.issues.any { it.code == ImmersiveReadingIssueCode.VOICE_MISSING })
    }

    @Test
    fun `azure negotiates actual decoded format without claiming a fixed rate`() {
        val azure = com.github.lonepheasantwarrior.talkify.service.provider.impl.AzureProvider()
        val capability = azure.getVoiceOutputCapability(
            com.github.lonepheasantwarrior.talkify.domain.model.AzureConfig(voiceId = "zh-CN-XiaoxiaoNeural"),
            "zh-CN-XiaoxiaoNeural",
        )
        assertEquals(VoiceOutputCapability.Negotiated, capability)
        val provider = FakeTtsProvider { _, _, _ -> }
        provider.capability = { capability }
        val result = ImmersiveReadingRuntimeValidator.validateWithProvider(profile(), provider, FakeTtsProvider.FakeConfig())
        assertTrue(result.ok)
        assertTrue(result.audioConfig == null)
        azure.release()
    }

    @Test
    fun `mixed negotiated voice keeps runtime format negotiation instead of a fixed format`() {
        val provider = FakeTtsProvider { _, _, _ -> }
        provider.capability = { voiceId ->
            if (voiceId == "narrator") VoiceOutputCapability.Negotiated
            else VoiceOutputCapability.Known(AudioConfig(sampleRate = 24000))
        }
        val result = ImmersiveReadingRuntimeValidator.validateWithProvider(
            profile(), provider, FakeTtsProvider.FakeConfig()
        )
        assertTrue(result.ok)
        assertTrue(result.audioConfig == null)
    }

    @Test fun incompatibleResponseOnlyBlocksModesThatUseIt() {
        val provider = FakeTtsProvider { _, _, _ -> }
        provider.capability = { id ->
            VoiceOutputCapability.Known(AudioConfig(sampleRate = if (id == "reply") 16000 else 24000))
        }
        val novel = profile().copy(responseVoice = VoiceRef("reply"))
        fun check(mode: ReadingMode) = ImmersiveReadingRuntimeValidator.validateWithProvider(
            novel.copy(mode = mode), provider, FakeTtsProvider.FakeConfig()
        )
        assertFalse(check(ReadingMode.NOVEL).ok)
        assertTrue(check(ReadingMode.SCRIPT).ok)
    }
}
