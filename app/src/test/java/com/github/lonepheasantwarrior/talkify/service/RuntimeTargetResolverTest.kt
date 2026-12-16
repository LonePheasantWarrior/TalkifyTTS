package com.github.lonepheasantwarrior.talkify.service

import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingSettings
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingStorageState
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ProfileId
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.VoiceRef
import com.github.lonepheasantwarrior.talkify.domain.immersive.TtsRoutingPolicy.FallbackReason
import com.github.lonepheasantwarrior.talkify.service.provider.ProviderPool
import com.github.lonepheasantwarrior.talkify.testutil.FakeTtsProvider
import org.junit.Assert.*
import org.junit.Test

class RuntimeTargetResolverTest {
    private val profile = ReadingProfile(
        id = ProfileId("p"), name = "方案", providerId = "xiaomi",
        narratorVoice = VoiceRef("narrator"), defaultRoleVoice = VoiceRef("default"),
    )
    private val state = ImmersiveReadingStorageState(settings = ImmersiveReadingSettings(
        enabled = true, activeProfileId = profile.id, profiles = listOf(profile),
    ))

    @Test
    fun validProfileDoesNotRequireMainProvider() {
        val provider = FakeTtsProvider { _, _, _ -> }
        ProviderPool { if (it == "xiaomi") provider else null }.use { pool ->
            val resolver = RuntimeTargetResolver(pool) { FakeTtsProvider.FakeConfig() }
            resolver.acquire("azure", state).use {
                assertSame(provider, it.provider)
                assertEquals(profile, it.profile)
                assertNotNull(it.audioConfig)
                assertNull(it.fallback)
            }
            assertFalse(provider.released)
        }
        assertTrue(provider.released)
    }

    @Test
    fun failedCandidateIsReleasedAndMainProviderIsUsed() {
        val candidate = FakeTtsProvider { _, _, _ -> }
        val main = FakeTtsProvider { _, _, _ -> }
        ProviderPool { if (it == "xiaomi") candidate else main }.use { pool ->
            val resolver = RuntimeTargetResolver(pool) { if (it == "xiaomi") null else FakeTtsProvider.FakeConfig() }
            resolver.acquire("azure", state).use {
                assertTrue(candidate.released)
                assertSame(main, it.provider)
                assertNull(it.profile)
                assertEquals(FallbackReason.PROVIDER_NOT_CONFIGURED, it.fallback?.reason)
            }
        }
    }

    @Test
    fun sameProviderFallbackDoesNotReadDifferentConfiguration() {
        val candidate = FakeTtsProvider { _, _, _ -> }.apply { configured = false }
        var reads = 0
        ProviderPool { candidate }.use { pool ->
            val resolver = RuntimeTargetResolver(pool) { reads++; FakeTtsProvider.FakeConfig() }
            resolver.acquire("xiaomi", state).use {
                assertSame(candidate, it.provider)
                assertNull(it.profile)
                assertNotNull(it.fallback)
                assertEquals(1, reads)
            }
        }
    }

    @Test
    fun switchAndShutdownRespectOutstandingLeases() {
        val first = FakeTtsProvider { _, _, _ -> }
        val second = FakeTtsProvider { _, _, _ -> }
        val pool = ProviderPool { if (it == "first") first else second }
        val synthesis = pool.acquire("first")!!
        pool.retain("first")
        val discovery = pool.acquire("first")!!
        assertSame(synthesis.provider, discovery.provider)
        discovery.close()
        discovery.close()
        val other = pool.acquire("second")!!
        pool.retain("second")
        assertFalse(first.released)
        pool.close()
        assertNull(pool.acquire("first"))
        assertFalse(second.released)
        synthesis.close()
        other.close()
        assertTrue(first.released)
        assertTrue(second.released)
    }

    @Test
    fun languageChecksPreserveEachRequestedTag() {
        val (available, unavailable) = TtsLanguages.partition(
            setOf("zho", "eng"), listOf("zh-CN", "eng-USA-FEMALE", "en", "fra-FRA"),
        )
        assertEquals(listOf("zh-CN", "eng-USA-FEMALE", "en"), available)
        assertEquals(listOf("fra-FRA"), unavailable)
    }
}
