package com.github.lonepheasantwarrior.talkify.domain.multirole

import com.github.lonepheasantwarrior.talkify.domain.model.multirole.MultiRoleSettings
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.MultiRoleState
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.ProfileId
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.VoiceRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TtsRoutingPolicyTest {

    private fun profile(): ReadingProfile = ReadingProfile(
        id = ProfileId("p"),
        name = "方案",
        providerId = "xiaomi",
        narratorVoice = VoiceRef("narrator"),
        defaultRoleVoice = VoiceRef("default"),
    )

    @Test
    fun `disabled uses main provider and no fallback`() {
        val target = TtsRoutingPolicy.resolve(
            "azure", MultiRoleState(settings = MultiRoleSettings())
        )
        assertEquals("azure", target.providerId)
        assertNull(target.profile)
        assertNull(target.fallback)
    }

    @Test
    fun `unreadable settings fall back to main with reason`() {
        val target = TtsRoutingPolicy.resolve("azure", null)
        assertEquals("azure", target.providerId)
        assertEquals(
            TtsRoutingPolicy.FallbackReason.SETTINGS_UNREADABLE,
            target.fallback?.reason,
        )
    }

    @Test
    fun `enabled without active profile falls back`() {
        val target = TtsRoutingPolicy.resolve(
            "azure",
            MultiRoleState(settings = MultiRoleSettings(enabled = true)),
        )
        assertEquals("azure", target.providerId)
        assertEquals(
            TtsRoutingPolicy.FallbackReason.NO_ACTIVE_PROFILE,
            target.fallback?.reason,
        )
    }

    @Test
    fun `valid active profile uses its provider even when main differs`() {
        val profile = profile()
        val settings = MultiRoleSettings(
            enabled = true,
            activeProfileId = profile.id,
            profiles = listOf(profile),
        )
        val target = TtsRoutingPolicy.resolve("azure", MultiRoleState(settings = settings))
        assertEquals("xiaomi", target.providerId)
        assertNotNull(target.profile)
        assertNull(target.fallback)
    }

    @Test
    fun `invalid active profile falls back to main`() {
        val broken = profile().copy(narratorVoice = null)
        val settings = MultiRoleSettings(
            enabled = true,
            activeProfileId = broken.id,
            profiles = listOf(broken),
        )
        val target = TtsRoutingPolicy.resolve("azure", MultiRoleState(settings = settings))
        assertEquals("azure", target.providerId)
        assertEquals(
            TtsRoutingPolicy.FallbackReason.PROFILE_INVALID,
            target.fallback?.reason,
        )
    }
}
