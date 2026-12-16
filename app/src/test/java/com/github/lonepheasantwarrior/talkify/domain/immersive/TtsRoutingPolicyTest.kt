package com.github.lonepheasantwarrior.talkify.domain.immersive

import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingSettings
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingStorageState
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ProfileId
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.VoiceRef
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
            "azure", ImmersiveReadingStorageState(settings = ImmersiveReadingSettings())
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
            ImmersiveReadingStorageState(settings = ImmersiveReadingSettings(enabled = true)),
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
        val settings = ImmersiveReadingSettings(
            enabled = true,
            activeProfileId = profile.id,
            profiles = listOf(profile),
        )
        val target = TtsRoutingPolicy.resolve("azure", ImmersiveReadingStorageState(settings = settings))
        assertEquals("xiaomi", target.providerId)
        assertNotNull(target.profile)
        assertNull(target.fallback)
    }

    @Test
    fun `invalid active profile falls back to main`() {
        val broken = profile().copy(narratorVoice = null)
        val settings = ImmersiveReadingSettings(
            enabled = true,
            activeProfileId = broken.id,
            profiles = listOf(broken),
        )
        val target = TtsRoutingPolicy.resolve("azure", ImmersiveReadingStorageState(settings = settings))
        assertEquals("azure", target.providerId)
        assertEquals(
            TtsRoutingPolicy.FallbackReason.PROFILE_INVALID,
            target.fallback?.reason,
        )
    }
}
