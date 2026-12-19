package com.github.lonepheasantwarrior.talkify.ui.viewmodel.preview

import com.github.lonepheasantwarrior.talkify.domain.model.OpenAIConfig
import com.github.lonepheasantwarrior.talkify.domain.repository.VoiceInfo
import org.junit.Assert.*
import org.junit.Test

class PreviewVoiceOptionsTest {
    private val preset = VoiceInfo("alloy", "Alloy")
    private val config = OpenAIConfig(voiceId = preset.voiceId, customVoiceId = "private")

    @Test fun customDefaultDoesNotOverrideProviderOrExpandTelemetryWhitelist() {
        val options = PreviewVoiceOptions(listOf(preset), config, "private", "自定义")
        assertEquals(VoiceInfo("private", "自定义"), options.initial)
        assertNull(options.overrideFor(options.initial))
        assertFalse(options.isCatalogVoice("private"))
        assertEquals("alloy", options.overrideFor(preset))
    }

    @Test fun existingVoiceIsNotDuplicated() {
        val other = VoiceInfo("echo", "Echo")
        val options = PreviewVoiceOptions(listOf(preset, other), config.copy(customVoiceId = "echo"), "echo", "自定义")
        assertEquals(listOf(preset, other), options.voices)
        assertEquals(other, options.initial)
        assertNull(options.overrideFor(other))
    }
}
