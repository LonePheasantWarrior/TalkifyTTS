package com.github.lonepheasantwarrior.talkify.domain.immersive

import com.github.lonepheasantwarrior.talkify.domain.model.immersive.DelimiterPair
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingJson
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingLimits
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingSettings
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingStorageFailure
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ProfileId
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.Role
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.RoleId
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.VoiceRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImmersiveReadingJsonTest {

    private val sample = ImmersiveReadingSettings(
        enabled = true,
        activeProfileId = ProfileId("p_1"),
        profiles = listOf(
            ReadingProfile(
                id = ProfileId("p_1"),
                name = "小说 A",
                providerId = "xiaomi",
                narratorVoice = VoiceRef("narrator"),
                defaultRoleVoice = VoiceRef("default"),
                roles = listOf(
                    Role(
                        id = RoleId("r_1"),
                        name = "张三",
                        aliases = listOf("三哥", "张老三"),
                        voice = VoiceRef("voice_zhang"),
                    ),
                    Role(
                        id = RoleId("r_2"),
                        name = "Alice",
                        aliases = emptyList(),
                        voice = VoiceRef("voice_alice"),
                    ),
                ),
                delimiters = listOf(
                    DelimiterPair(0x201C, 0x201D, true),
                    DelimiterPair(0x0022, 0x0022, false),
                ),
            )
        ),
    )

    private fun decode(raw: String): ImmersiveReadingJson.DecodeResult = ImmersiveReadingJson.decode(raw)

    @Test
    fun `round trip preserves all fields`() {
        val encoded = ImmersiveReadingJson.encode(sample)
        assertTrue(encoded is ImmersiveReadingJson.EncodeResult.Success)
        val json = (encoded as ImmersiveReadingJson.EncodeResult.Success).json
        val decoded = decode(json)
        assertTrue(decoded is ImmersiveReadingJson.DecodeResult.Success)
        assertEquals(sample, (decoded as ImmersiveReadingJson.DecodeResult.Success).settings)
    }

    @Test
    fun `missing optional fields use safe defaults`() {
        val decoded = decode("""{"schemaVersion":1,"profiles":[{"id":"p1","name":"n","providerId":"xiaomi","roles":[]}]}""")
        val settings = (decoded as ImmersiveReadingJson.DecodeResult.Success).settings
        assertEquals(false, settings.enabled)
        assertNull(settings.activeProfileId)
        assertEquals(1, settings.profiles.size)
        assertEquals(ImmersiveReadingSettings.defaultDelimiterPairs(), settings.profiles.first().delimiters)
        assertNull(settings.profiles.first().narratorVoice)
    }

    @Test
    fun `unknown fields are ignored`() {
        val decoded = decode("""{"schemaVersion":1,"unknown":true,"profiles":[]}""")
        assertTrue(decoded is ImmersiveReadingJson.DecodeResult.Success)
    }

    @Test
    fun `future schema version is rejected and not silently reset`() {
        val decoded = decode("""{"schemaVersion":99,"profiles":[]}""")
        assertEquals(
            ImmersiveReadingStorageFailure.UnsupportedVersion(99),
            (decoded as ImmersiveReadingJson.DecodeResult.Failure).failure,
        )
    }

    @Test
    fun `corrupt json is rejected`() {
        assertTrue(decode("{not json") is ImmersiveReadingJson.DecodeResult.Failure)
        assertTrue(decode("[]") is ImmersiveReadingJson.DecodeResult.Failure)
        assertTrue(
            decode("""{"schemaVersion":1,"profiles":[{"id":"","name":"x"}]}""")
                is ImmersiveReadingJson.DecodeResult.Failure
        )
    }

    @Test
    fun `duplicate stable ids are rejected`() {
        assertTrue(
            decode(
                """{"schemaVersion":1,"profiles":[{"id":"p1","name":"a","providerId":"x","roles":[]},{"id":"p1","name":"b","providerId":"x","roles":[]}]}"""
            ) is ImmersiveReadingJson.DecodeResult.Failure
        )
        assertTrue(
            decode(
                """{"schemaVersion":1,"profiles":[{"id":"p1","name":"a","providerId":"x","roles":[{"id":"r1","name":"n","aliases":[]},{"id":"r1","name":"m","aliases":[]}]}]}"""
            ) is ImmersiveReadingJson.DecodeResult.Failure
        )
    }

    @Test
    fun `too many roles are rejected at load`() {
        val roles = (0..ImmersiveReadingLimits.MAX_ROLES_PER_PROFILE)
            .joinToString(",") { """{"id":"r$it","name":"n$it","aliases":[]}""" }
        val raw = """{"schemaVersion":1,"profiles":[{"id":"p1","name":"n","providerId":"x","roles":[$roles]}]}"""
        assertTrue(decode(raw) is ImmersiveReadingJson.DecodeResult.Failure)
    }

    @Test
    fun `too large payload is rejected before parse`() {
        val raw = "x".repeat(ImmersiveReadingLimits.MAX_ENCODED_BYTES + 1)
        assertEquals(
            ImmersiveReadingStorageFailure.TooLarge,
            (decode(raw) as ImmersiveReadingJson.DecodeResult.Failure).failure,
        )
    }

    @Test
    fun `blank persisted value means empty settings`() {
        val decoded = decode("")
        assertEquals(
            ImmersiveReadingSettings(), (decoded as ImmersiveReadingJson.DecodeResult.Success).settings
        )
    }
}
