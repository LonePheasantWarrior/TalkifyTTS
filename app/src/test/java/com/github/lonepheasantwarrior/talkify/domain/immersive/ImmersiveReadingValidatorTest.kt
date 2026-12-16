package com.github.lonepheasantwarrior.talkify.domain.immersive

import com.github.lonepheasantwarrior.talkify.domain.model.immersive.DelimiterPair
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingIssueCode
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingLimits
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingSettings
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ImmersiveReadingValidator
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ProfileId
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingMode
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.Role
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.RoleId
import com.github.lonepheasantwarrior.talkify.domain.model.immersive.VoiceRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImmersiveReadingValidatorTest {

    private fun role(name: String, aliases: List<String> = emptyList()): Role = Role(
        id = RoleId("r_$name"),
        name = name,
        aliases = aliases,
        voice = VoiceRef("v_$name"),
    )

    private fun profile(
        name: String = "方案",
        roles: List<Role> = emptyList(),
        delimiters: List<DelimiterPair> = ImmersiveReadingSettings.defaultDelimiterPairs(),
    ): ReadingProfile = ReadingProfile(
        id = ProfileId("p_$name"),
        name = name,
        providerId = "xiaomi",
        narratorVoice = VoiceRef("narrator"),
        defaultRoleVoice = VoiceRef("default"),
        roles = roles,
        delimiters = delimiters,
    )

    @Test
    fun `normalization trims unicode whitespace and lowercases ascii only`() {
        assertEquals("alice", ImmersiveReadingValidator.normalizeForMatch("  Alice\u3000"))
        assertEquals("Ä", ImmersiveReadingValidator.normalizeForMatch("Ä"))
        assertEquals("Ａ", ImmersiveReadingValidator.normalizeForMatch("Ａ"))
        assertEquals("abc", ImmersiveReadingValidator.normalizeForMatch("ABC"))
    }

    @Test
    fun `default delimiters are three enabled pairs`() {
        val pairs = ImmersiveReadingSettings.defaultDelimiterPairs()
        assertEquals(3, pairs.size)
        assertTrue(pairs.all { it.enabled })
    }

    @Test
    fun `valid profile passes`() {
        val p = profile(roles = listOf(role("张三", listOf("三哥")), role("李四")))
        assertTrue(ImmersiveReadingValidator.validateProfile(p).isEmpty())
    }

    @Test
    fun `duplicate role names and aliases are rejected case insensitively`() {
        assertTrue(
            ImmersiveReadingValidator.validateProfile(
                profile(roles = listOf(role("Alice"), role("alice")))
            ).any { it.code == ImmersiveReadingIssueCode.NAME_DUPLICATE }
        )
        assertTrue(
            ImmersiveReadingValidator.validateProfile(
                profile(roles = listOf(role("Alice", listOf("alice"))))
            ).any { it.code == ImmersiveReadingIssueCode.NAME_DUPLICATE }
        )
        assertTrue(
            ImmersiveReadingValidator.validateProfile(
                profile(roles = listOf(role("Alice"), role("Bob", listOf("alice"))))
            ).any { it.code == ImmersiveReadingIssueCode.NAME_DUPLICATE }
        )
    }

    @Test
    fun `reserved names are rejected`() {
        assertTrue(
            ImmersiveReadingValidator.validateProfile(profile(roles = listOf(role("旁白"))))
                .any { it.code == ImmersiveReadingIssueCode.NAME_RESERVED }
        )
        assertTrue(
            ImmersiveReadingValidator.validateProfile(profile(roles = listOf(role("默认角色"))))
                .any { it.code == ImmersiveReadingIssueCode.NAME_RESERVED }
        )
    }

    @Test
    fun `missing voices are reported`() {
        val p = profile().copy(narratorVoice = null)
        assertTrue(ImmersiveReadingValidator.validateProfile(p)
            .any { it.code == ImmersiveReadingIssueCode.VOICE_MISSING })
    }

    @Test
    fun `profile name must be non-empty and unique`() {
        val settings = ImmersiveReadingSettings(
            profiles = listOf(profile("同名"), profile("同名"))
        )
        val issues = ImmersiveReadingValidator.validate(settings)
        assertTrue(issues.any { it.code == ImmersiveReadingIssueCode.PROFILE_NAME_DUPLICATE })
        assertTrue(
            ImmersiveReadingValidator.validate(ImmersiveReadingSettings(profiles = listOf(profile(" "))))
                .any { it.code == ImmersiveReadingIssueCode.PROFILE_NAME_EMPTY }
        )
    }

    @Test
    fun `enabled requires existing valid active profile`() {
        val settings = ImmersiveReadingSettings(enabled = true, activeProfileId = null)
        assertTrue(ImmersiveReadingValidator.validate(settings)
            .any { it.code == ImmersiveReadingIssueCode.ENABLED_REQUIRES_VALID_PROFILE })

        val broken = profile(roles = listOf(role("张三"))).copy(narratorVoice = null)
        val enabledBroken = ImmersiveReadingSettings(
            enabled = true,
            activeProfileId = broken.id,
            profiles = listOf(broken),
        )
        assertTrue(ImmersiveReadingValidator.validate(enabledBroken)
            .any { it.code == ImmersiveReadingIssueCode.ENABLED_REQUIRES_VALID_PROFILE })
    }

    @Test
    fun `resource limits are enforced`() {
        val tooManyProfiles = ImmersiveReadingSettings(
            profiles = (0..ImmersiveReadingLimits.MAX_PROFILES).map { profile("p$it") }
        )
        assertTrue(ImmersiveReadingValidator.validate(tooManyProfiles)
            .any { it.code == ImmersiveReadingIssueCode.PROFILE_COUNT_LIMIT })

        val tooManyRoles = (0..ImmersiveReadingLimits.MAX_ROLES_PER_PROFILE)
            .map { role("r$it") }
        assertTrue(ImmersiveReadingValidator.validateProfile(profile(roles = tooManyRoles))
            .any { it.code == ImmersiveReadingIssueCode.ROLE_COUNT_LIMIT })

        val tooManyAliases = (0..ImmersiveReadingLimits.MAX_ALIASES_PER_ROLE)
            .map { "a$it" }
        assertTrue(ImmersiveReadingValidator.validateProfile(profile(roles = listOf(role("r", tooManyAliases))))
            .any { it.code == ImmersiveReadingIssueCode.ROLE_ALIAS_COUNT_LIMIT })

        val tooLong = "长".repeat(ImmersiveReadingLimits.MAX_NAME_CODE_POINTS + 1)
        assertTrue(ImmersiveReadingValidator.validateProfile(profile(roles = listOf(role(tooLong))))
            .any { it.code == ImmersiveReadingIssueCode.ROLE_NAME_TOO_LONG })
    }

    @Test
    fun `delimiter validity rejects whitespace letters digits controls and surrogates`() {
        val invalid = listOf(
            ' '.code, '\n'.code, 'a'.code, '1'.code, 0x0007,
            0xD800, 0xDFFF, -1, Character.MAX_CODE_POINT + 1,
        )
        invalid.forEach { cp ->
            assertFalse("cp=$cp", ImmersiveReadingValidator.isValidDelimiterCodePoint(cp))
        }
        assertTrue(ImmersiveReadingValidator.isValidDelimiterCodePoint('“'.code))
        assertTrue(ImmersiveReadingValidator.isValidDelimiterCodePoint('"'.code))
        assertTrue(ImmersiveReadingValidator.isValidDelimiterCodePoint("😀".codePointAt(0)))
    }

    @Test
    fun `delimiter conflicts and duplicates are rejected`() {
        val conflict = listOf(
            DelimiterPair('“'.code, '”'.code, enabled = true),
            DelimiterPair('“'.code, '」'.code, enabled = true),
        )
        assertTrue(ImmersiveReadingValidator.validateDelimiters(conflict)
            .any { it.code == ImmersiveReadingIssueCode.DELIMITER_CONFLICT })

        val duplicate = listOf(
            DelimiterPair('「'.code, '」'.code, enabled = true),
            DelimiterPair('「'.code, '」'.code, enabled = true),
        )
        assertTrue(ImmersiveReadingValidator.validateDelimiters(duplicate)
            .any { it.code == ImmersiveReadingIssueCode.DELIMITER_DUPLICATE })

        val none = listOf(DelimiterPair('“'.code, '”'.code, enabled = false))
        assertTrue(ImmersiveReadingValidator.validateDelimiters(none)
            .any { it.code == ImmersiveReadingIssueCode.DELIMITER_NONE_ENABLED })
    }

    @Test
    fun `script mode does not depend on dialogue delimiters`() {
        val disabled = listOf(DelimiterPair('“'.code, '”'.code, enabled = false))
        assertTrue(ImmersiveReadingValidator.validateProfile(profile(delimiters = disabled))
            .any { it.code == ImmersiveReadingIssueCode.DELIMITER_NONE_ENABLED })
        assertTrue(ImmersiveReadingValidator.validateProfile(
            profile(delimiters = disabled).copy(mode = ReadingMode.SCRIPT)
        ).isEmpty())
    }

    @Test
    fun `symmetric delimiter may repeat only within its own pair`() {
        val pairs = listOf(
            DelimiterPair('"'.code, '"'.code, enabled = true),
            DelimiterPair('「'.code, '」'.code, enabled = true),
        )
        assertTrue(ImmersiveReadingValidator.validateDelimiters(pairs).isEmpty())
    }

    @Test
    fun `readable content uses unicode letters and digits`() {
        assertTrue(ImmersiveReadingValidator.hasReadableContent("123"))
        assertTrue(ImmersiveReadingValidator.hasReadableContent("\uD840\uDC00"))
        assertTrue(ImmersiveReadingValidator.hasReadableContent("中文"))
        assertFalse(ImmersiveReadingValidator.hasReadableContent("“”，。！"))
        assertFalse(ImmersiveReadingValidator.hasReadableContent("😀"))
    }
}
