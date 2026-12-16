package com.github.lonepheasantwarrior.talkify.ui.viewmodel.multirole

import com.github.lonepheasantwarrior.talkify.domain.model.multirole.ProfileId
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.ReadingProfile
import com.github.lonepheasantwarrior.talkify.domain.multirole.MultiRoleParser
import com.github.lonepheasantwarrior.talkify.domain.model.multirole.ReadingMode
import org.junit.Assert.*
import org.junit.Test

class ReadingStateTest {
    private val profile = ReadingProfile(ProfileId("p"), "故事", "azure")

    @Test fun firstRunModeRoundTripIsNotAnEdit() {
        val initial = ImmersiveReadingState(draft = profile, initialDraft = profile)
        val script = initial.copy(draft = profile.copy(mode = ReadingMode.SCRIPT))
        assertFalse(initial.dirty)
        assertTrue(script.dirty)
        assertFalse(script.copy(draft = profile).dirty)
        assertTrue(initial.copy(draft = profile.copy(name = "新方案")).dirty)
    }

    @Test fun onlyUnparsedNonBlankInputSchedulesWork() {
        val state = ImmersiveReadingState(previewText = "“好。”")
        assertNull(state.pendingReading)
        assertNull(state.copy(draft = profile, previewText = "  ").pendingReading)
        val pending = state.copy(draft = profile)
        assertEquals(profile to state.previewText, pending.pendingReading)
        val ready = pending.copy(analysis = MultiRoleParser.parse(state.previewText, profile))
        assertNull(ready.copy(previewPlaying = true).pendingReading)
        assertEquals(pending.pendingReading, ready.copy(analysis = null).pendingReading)
    }

    @Test fun editingDefersParsingUntilDone() {
        val editing = ImmersiveReadingState(draft = profile, previewText = "新文本", previewEditing = true)
        assertNull(editing.pendingReading)
        val done = editing.copy(previewEditing = false)
        assertEquals(profile to "新文本", done.pendingReading)
        // 再次进入编辑态时不应解析，直到再次结束编辑
        assertNull(done.copy(previewEditing = true).pendingReading)
    }

    @Test fun newAnalysisRevisionIsDistinctFromInitial() {
        val initial = ImmersiveReadingState(previewText = "文本")
        assertEquals(0L, initial.analysisRevision)
        assertEquals(1L, initial.copy(analysisRevision = initial.analysisRevision + 1).analysisRevision)
    }
}
